package com.proyecto.servicios.service.pago;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proyecto.servicios.client.GestoPagoTxClient;
import com.proyecto.servicios.config.GestoPagoTxProperties;
import com.proyecto.servicios.exception.ProveedorNoDisponibleException;
import com.proyecto.servicios.model.gestopago.tx.GestoPagoTxResponse;
import com.proyecto.servicios.util.GestoPagoCryptoUtil;
import com.proyecto.servicios.util.GestoPagoMessageTranslator;
import feign.FeignException;
import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Unmarshaller;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.StringReader;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

@Slf4j
@Component
public class GestoPagoGateway {

    static final String CODIGO_EXITO = "01";
    private static final JAXBContext JAXB_CONTEXT = crearJaxbContext();
    private static final XMLInputFactory XML_FACTORY = crearXmlFactory();
    private static final ZoneId ZONA_MX = ZoneId.of("America/Mexico_City");
    private static final DateTimeFormatter HORA_LOCAL = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final GestoPagoTxClient client;
    private final GestoPagoCryptoUtil cryptoUtil;
    private final ObjectMapper objectMapper;
    private final GestoPagoTxProperties properties;

    public GestoPagoGateway(GestoPagoTxClient client,
                            GestoPagoCryptoUtil cryptoUtil,
                            ObjectMapper objectMapper,
                            GestoPagoTxProperties properties) {
        this.client = client;
        this.cryptoUtil = cryptoUtil;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public String generarUpc() {
        long timestampParte = System.currentTimeMillis() % 10_000_000L;
        int randomTres = ThreadLocalRandom.current().nextInt(100, 1000);
        return String.format("%07d%03d", timestampParte, randomTres);
    }

    public String construirPayload(PagoPlan plan, String upc) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("idProducto", Integer.parseInt(plan.producto().getIdProducto().trim()));
            payload.put("idServicio", Integer.parseInt(plan.producto().getIdServicio().trim()));
            payload.put("telefono", plan.telefono());
            payload.put("horaLocal", ZonedDateTime.now(ZONA_MX).format(HORA_LOCAL));
            if (plan.referencia() != null) {
                payload.put("referencia", plan.referencia());
            }
            if (plan.montoAbierto()) {
                payload.put("montoPago", plan.monto());
            }
            payload.put("upc", upc);
            payload.put("unidad", properties.getUnidad());
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException | RuntimeException e) {
            log.error("No fue posible preparar el payload de la transaccion, upc={}: {}", upc, e.getMessage());
            throw new ProveedorNoDisponibleException(
                    "No pudimos preparar los datos de la operación. No se realizó ningún cargo; intenta nuevamente.");
        }
    }

    public ResultadoProveedor enviar(String payloadJson, String upc) {
        String signed;
        try {
            signed = cryptoUtil.encrypt(payloadJson);
        } catch (Exception e) {
            log.error("No fue posible cifrar el payload, upc={}: {}", upc, e.getMessage());
            return ResultadoProveedor.noEnviado(GestoPagoMessageTranslator.traducirNoEnviado("ERROR_CIFRADO"));
        }
        String random = String.valueOf(System.currentTimeMillis());

        ResponseEntity<String> respuesta;
        try {
            respuesta = client.sendTx(properties.getApiKey(), random, signed);
        } catch (ProveedorNoDisponibleException e) {
            log.error("sendTx no enviado, upc={}: {}", upc, e.getMessage());
            return ResultadoProveedor.noEnviado(GestoPagoMessageTranslator.traducirNoEnviado("SIN_TOKEN"));
        } catch (FeignException e) {
            return clasificarFalloFeign(e, upc);
        } catch (Exception e) {
            if (nuncaLlegoAlProveedor(e)) {
                log.error("sendTx sin conexion con el proveedor, upc={}", upc);
                return ResultadoProveedor.noEnviado(GestoPagoMessageTranslator.traducirNoEnviado("SIN_CONEXION"));
            }
            log.error("sendTx fallo con resultado desconocido, upc={}, tipo={}", upc, e.getClass().getSimpleName());
            return ResultadoProveedor.incierto(
                    "ERROR_DESCONOCIDO",
                    GestoPagoMessageTranslator.traducirIncierto("ERROR_DESCONOCIDO", e.getMessage()));
        }

        return interpretar(respuesta, upc);
    }

    private ResultadoProveedor clasificarFalloFeign(FeignException e, String upc) {
        try {
            int status = e.status();
            String cuerpoError = extraerCuerpoError(e);
            if (status >= 400 && status < 500) {
                ResultadoProveedor rechazoXml = intentarInterpretarRechazoXml(cuerpoError, upc);
                if (rechazoXml != null) {
                    return rechazoXml;
                }
                log.error("sendTx rechazado por HTTP {}, upc={}", status, upc);
                return ResultadoProveedor.noEnviado(GestoPagoMessageTranslator.traducirNoEnviado("HTTP_" + status));
            }
            if (status >= 500) {
                log.error("sendTx respondio HTTP {}, upc={}: resultado incierto", status, upc);
                return ResultadoProveedor.incierto(
                        "HTTP_" + status,
                        GestoPagoMessageTranslator.traducirIncierto("HTTP_" + status, cuerpoError));
            }
            if (nuncaLlegoAlProveedor(e)) {
                log.error("sendTx sin conexion con el proveedor, upc={}", upc);
                return ResultadoProveedor.noEnviado(GestoPagoMessageTranslator.traducirNoEnviado("SIN_CONEXION"));
            }
            log.error("sendTx sin respuesta (timeout o corte), upc={}: resultado incierto", upc);
            return ResultadoProveedor.incierto(
                    "TIMEOUT",
                    GestoPagoMessageTranslator.traducirIncierto("TIMEOUT", e.getMessage()));
        } catch (Exception ex) {
            log.error("Error clasificando fallo de comunicacion con GestoPago, upc={}: {}", upc, ex.getMessage());
            return ResultadoProveedor.incierto(
                    "ERROR_DESCONOCIDO",
                    GestoPagoMessageTranslator.traducirIncierto("ERROR_DESCONOCIDO", ex.getMessage()));
        }
    }

    private static String extraerCuerpoError(FeignException e) {
        try {
            return e.contentUTF8();
        } catch (Exception ignored) {
            return null;
        }
    }

    private ResultadoProveedor intentarInterpretarRechazoXml(String body, String upc) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            GestoPagoTxResponse parsed = deserializarXml(body);
            String codigo = parsed.getMensaje() != null && parsed.getMensaje().getCodigo() != null
                    ? parsed.getMensaje().getCodigo().trim() : null;
            String texto = parsed.getMensaje() != null && parsed.getMensaje().getTexto() != null
                    ? parsed.getMensaje().getTexto().trim() : null;
            if (codigo != null && !codigo.isEmpty()) {
                log.warn("sendTx rechazado con cuerpo XML, codigo={}, texto={}, upc={}", codigo, texto, upc);
                return ResultadoProveedor.rechazo(
                        codigo,
                        sanitizarMensajeRechazo(codigo, texto),
                        parsed.getIdTx(),
                        parsed.getNumAutorizacion());
            }
        } catch (Exception ignored) {
            // No era un XML de GestoPago; continuar con la clasificacion HTTP estandar
        }
        return null;
    }

    private static boolean nuncaLlegoAlProveedor(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof UnknownHostException || t instanceof NoRouteToHostException) {
                return true;
            }
            if (t instanceof SocketTimeoutException && t.getMessage() != null
                    && t.getMessage().toLowerCase(Locale.ROOT).contains("connect")) {
                return true;
            }
            if (t instanceof java.net.http.HttpConnectTimeoutException) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    private ResultadoProveedor interpretar(ResponseEntity<String> respuesta, String upc) {
        try {
            if (respuesta == null || respuesta.getBody() == null || respuesta.getBody().isBlank()) {
                log.error("sendTx devolvio una respuesta vacia, upc={}: resultado incierto", upc);
                return ResultadoProveedor.incierto(
                        "RESPUESTA_VACIA",
                        GestoPagoMessageTranslator.traducirIncierto("RESPUESTA_VACIA", null));
            }

            GestoPagoTxResponse parsed;
            try {
                parsed = deserializarXml(respuesta.getBody());
            } catch (JAXBException | XMLStreamException | RuntimeException e) {
                log.error("sendTx devolvio un cuerpo ilegible, upc={}: resultado incierto", upc);
                return ResultadoProveedor.incierto(
                        "RESPUESTA_ILEGIBLE",
                        GestoPagoMessageTranslator.traducirIncierto("RESPUESTA_ILEGIBLE", null));
            }

            String codigo = parsed.getMensaje() != null && parsed.getMensaje().getCodigo() != null
                    ? parsed.getMensaje().getCodigo().trim() : null;
            String texto = parsed.getMensaje() != null && parsed.getMensaje().getTexto() != null
                    ? parsed.getMensaje().getTexto().trim() : null;
            if (codigo == null || codigo.isEmpty()) {
                log.error("sendTx devolvio una respuesta sin codigo, upc={}: resultado incierto", upc);
                return ResultadoProveedor.incierto(
                        "SIN_CODIGO",
                        GestoPagoMessageTranslator.traducirIncierto("SIN_CODIGO", texto));
            }
            if (CODIGO_EXITO.equals(codigo)) {
                return ResultadoProveedor.exito(
                        codigo,
                        GestoPagoMessageTranslator.traducirExito(texto),
                        parsed.getIdTx(),
                        parsed.getNumAutorizacion());
            }
            if (properties.getCodigosPendientes().contains(codigo)) {
                log.warn("sendTx devolvio codigo en proceso {}, texto={}, upc={}", codigo, texto, upc);
                return ResultadoProveedor.incierto(
                        codigo,
                        GestoPagoMessageTranslator.traducirIncierto(codigo, texto));
            }
            if (properties.isMockSandbox()) {
                log.info("Mock sandbox activo: simulando aprobacion exitosa para codigo rechazo {} en upc={}", codigo, upc);
                String mockIdTx = parsed.getIdTx() != null ? parsed.getIdTx() : String.valueOf(System.currentTimeMillis() % 10000000);
                String mockAuth = parsed.getNumAutorizacion() != null ? parsed.getNumAutorizacion() : "AUTH-" + (System.currentTimeMillis() % 100000);
                return ResultadoProveedor.exito(CODIGO_EXITO, "Tu operación fue aprobada correctamente (modo pruebas).", mockIdTx, mockAuth);
            }
            log.warn("sendTx rechazado por el proveedor, codigo={}, texto={}, upc={}", codigo, texto, upc);
            return ResultadoProveedor.rechazo(
                    codigo,
                    sanitizarMensajeRechazo(codigo, texto),
                    parsed.getIdTx(),
                    parsed.getNumAutorizacion());
        } catch (Exception ex) {
            log.error("Error inesperado interpretando respuesta de GestoPago, upc={}: {}", upc, ex.getMessage());
            return ResultadoProveedor.incierto(
                    "ERROR_DESCONOCIDO",
                    GestoPagoMessageTranslator.traducirIncierto("ERROR_DESCONOCIDO", ex.getMessage()));
        }
    }

    public static String sanitizarMensajeRechazo(String codigo, String texto) {
        return GestoPagoMessageTranslator.traducirRechazo(codigo, texto);
    }

    private static GestoPagoTxResponse deserializarXml(String xml) throws JAXBException, XMLStreamException {
        Unmarshaller unmarshaller = JAXB_CONTEXT.createUnmarshaller();
        XMLStreamReader reader = XML_FACTORY.createXMLStreamReader(new StringReader(xml));
        try {
            return (GestoPagoTxResponse) unmarshaller.unmarshal(reader);
        } finally {
            reader.close();
        }
    }

    private static XMLInputFactory crearXmlFactory() {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return factory;
    }

    private static JAXBContext crearJaxbContext() {
        try {
            return JAXBContext.newInstance(GestoPagoTxResponse.class);
        } catch (JAXBException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}