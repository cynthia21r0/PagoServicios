package com.proyecto.servicios.service.Impl;

import com.proyecto.servicios.service.EmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailServiceImpl implements EmailService {

    private static final DateTimeFormatter FECHA_FMT = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss");
    private static final String LEYENDA_DEFECTO =
            "Para dudas o aclaraciones comunícate con atención a clientes de GestoPago presentando tu folio UPC.";

    private final JavaMailSender mailSender;
    private final RestTemplate restTemplate = new RestTemplate();

    @Value("${spring.mail.username:}")
    private String remitente;

    @Value("${app.email.resend-api-key:${RESEND_API_KEY:}}")
    private String resendApiKey;

    @Value("${app.email.brevo-api-key:${BREVO_API_KEY:}}")
    private String brevoApiKey;

    @Async
    @Override
    public void enviarCodigoOtp(String destinatario, String codigoOtp) {
        String asunto = "GestoPago - Código de Seguridad 2FA";
        String contenidoPlano =
                "Estimado cliente,\n\n" +
                "Su código de verificación para acceso seguro a GestoPago es:\n\n" +
                "   >>>  " + codigoOtp + "  <<<\n\n" +
                "Este código tiene una vigencia de 3 minutos y es de un solo uso.\n" +
                "Por motivos de seguridad, nunca comparta este código con nadie.\n\n" +
                "Atentamente,\n" +
                "Equipo de Seguridad Transaccional\n" +
                "GestoPago";

        String contenidoHtml = construirHtmlOtp(codigoOtp);
        despacharCorreo(destinatario, asunto, contenidoPlano, contenidoHtml, "EMAIL 2FA");
    }

    @Async
    @Override
    public void enviarCorreoTransaccion(DetalleCorreoTransaccion detalle) {
        if (detalle == null || detalle.destinatario() == null || detalle.destinatario().trim().isEmpty()) {
            return;
        }

        boolean exitosa = detalle.exitosa();
        String estadoTexto = valorOLimpio(detalle.estado(), exitosa ? "OPERACIÓN EXITOSA" : "OPERACIÓN RECHAZADA");
        String mensajeTexto = valorOLimpio(detalle.mensaje(),
                exitosa ? "Pago realizado correctamente" : "La operación no pudo completarse.");
        String servicioTexto = valorOLimpio(detalle.servicio(), "GestoPago");
        String productoTexto = valorOLimpio(detalle.producto(), "Servicio GestoPago");
        String destinoTexto = valorOLimpio(detalle.destinoReferencia(), "N/A");
        String cuentaEnmascarada = enmascararCuenta(detalle.cuentaOrigen());
        String fechaTexto = (detalle.fecha() != null ? detalle.fecha() : LocalDateTime.now()).format(FECHA_FMT);
        String codigoTexto = valorOLimpio(detalle.codigoRespuesta(), "N/A");
        String montoTexto = formatearMoneda(detalle.monto());
        String saldoTexto = detalle.saldoEnCuenta() != null ? formatearMoneda(detalle.saldoEnCuenta()) : "N/A";
        String upcTexto = valorOLimpio(detalle.upc(), "N/A");
        String autorizacionTexto = (detalle.numAutorizacion() != null && !detalle.numAutorizacion().isBlank())
                ? detalle.numAutorizacion().trim()
                : null;
        String leyendaTexto = valorOLimpio(detalle.leyendaAclaraciones(), LEYENDA_DEFECTO);

        String etiquetaMonto = exitosa ? "Monto pagado:" : "Monto intentado:";
        String etiquetaSaldo = exitosa ? "Saldo disponible:" : "Saldo en cuenta:";
        String tituloTicket = exitosa ? "Ticket de Operación Exitosa" : "Ticket de Operación Rechazada";
        String asunto = exitosa
                ? "GestoPago - Comprobante de Operación Exitosa (" + productoTexto + ")"
                : "GestoPago - Aviso de Operación Rechazada (" + productoTexto + ")";

        StringBuilder plano = new StringBuilder();
        plano.append(tituloTicket).append("\n\n");
        plano.append("Estado: ").append(estadoTexto).append("\n");
        plano.append("Mensaje: ").append(mensajeTexto).append("\n");
        plano.append("Servicio: ").append(servicioTexto).append("\n");
        plano.append("Producto: ").append(productoTexto).append("\n");
        plano.append("Destino / Referencia: ").append(destinoTexto).append("\n");
        plano.append("Cuenta origen: ").append(cuentaEnmascarada).append("\n");
        plano.append("Fecha y Hora: ").append(fechaTexto).append("\n");
        plano.append("Código de respuesta: ").append(codigoTexto).append("\n");
        if (autorizacionTexto != null) {
            plano.append("Número de autorización: ").append(autorizacionTexto).append("\n");
        }
        plano.append(etiquetaMonto).append(" ").append(montoTexto).append("\n");
        plano.append(etiquetaSaldo).append(" ").append(saldoTexto).append("\n");
        if (!"N/A".equals(upcTexto)) {
            plano.append("Folio UPC: ").append(upcTexto).append("\n");
        }
        plano.append("\nDudas y aclaraciones:\n").append(leyendaTexto).append("\n\n");
        plano.append("Este es un mensaje automático, por favor no respondas a este correo.\n");
        plano.append("© 2026 GestoPago. Todos los derechos reservados.");

        String contenidoHtml = construirHtmlTransaccion(
                exitosa,
                tituloTicket,
                estadoTexto,
                mensajeTexto,
                servicioTexto,
                productoTexto,
                resolverLogoPublico(detalle.urlLogo()),
                destinoTexto,
                cuentaEnmascarada,
                fechaTexto,
                codigoTexto,
                autorizacionTexto,
                etiquetaMonto,
                montoTexto,
                etiquetaSaldo,
                saldoTexto,
                upcTexto,
                leyendaTexto
        );

        String etiquetaLog = exitosa ? "EMAIL TX EXITOSA" : "EMAIL TX RECHAZADA";
        despacharCorreo(detalle.destinatario().trim(), asunto, plano.toString(), contenidoHtml, etiquetaLog);
    }

    private static String resolverLogoPublico(String urlLogo) {
        if (urlLogo == null || urlLogo.trim().isEmpty()) {
            return null;
        }
        String limpia = urlLogo.trim();
        if (limpia.startsWith("http://") || limpia.startsWith("https://")) {
            return limpia;
        }
        if (limpia.startsWith("/gestopago/logo/")) {
            String idServicio = limpia.substring("/gestopago/logo/".length()).trim();
            if (!idServicio.isEmpty()) {
                return "https://gestopago.portalventas.net/sistema/images/gestopago/servicios/" + idServicio + ".png";
            }
        }
        return null;
    }

    private static String valorOLimpio(String valor, String defecto) {
        return (valor != null && !valor.trim().isEmpty()) ? valor.trim() : defecto;
    }

    private static String enmascararCuenta(String numeroCuenta) {
        if (numeroCuenta == null || numeroCuenta.trim().isEmpty()) {
            return "N/A";
        }
        String limpia = numeroCuenta.trim();
        if (limpia.length() <= 4) {
            return "•••• " + limpia;
        }
        return "•••• " + limpia.substring(limpia.length() - 4);
    }

    private static String formatearMoneda(BigDecimal monto) {
        if (monto == null) {
            return "N/A";
        }
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.US);
        DecimalFormat df = new DecimalFormat("#,##0.00", symbols);
        return "$" + df.format(monto.setScale(2, RoundingMode.HALF_UP)) + " MXN";
    }

    private void despacharCorreo(
            String destinatario,
            String asunto,
            String contenidoPlano,
            String contenidoHtml,
            String etiquetaLog) {
        if (resendApiKey != null && !resendApiKey.trim().isEmpty()
                && enviarConResend(destinatario, asunto, contenidoPlano, contenidoHtml, etiquetaLog)) {
            return;
        }

        if (brevoApiKey != null && !brevoApiKey.trim().isEmpty()
                && enviarConBrevo(destinatario, asunto, contenidoPlano, contenidoHtml, etiquetaLog)) {
            return;
        }

        enviarConSmtp(destinatario, asunto, contenidoPlano, contenidoHtml, etiquetaLog);
    }

    private String construirHtmlOtp(String codigoOtp) {
        String plantilla = """
            <!DOCTYPE html>
            <html lang="es">
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <title>Código de Verificación - GestoPago</title>
            </head>
            <body style="margin:0; padding:0; background-color:#F3F0FA; font-family:'Segoe UI', Roboto, Helvetica, Arial, sans-serif; color:#1F2937;">
              <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="background-color:#F3F0FA; padding:40px 0;">
                <tr>
                  <td align="center">
                    <table role="presentation" width="520" cellpadding="0" cellspacing="0" border="0" style="max-width:520px; width:100%; background-color:#FFFFFF; border-radius:12px; border:1px solid #DDD6FE; overflow:hidden;">

                      <tr>
                        <td align="center" style="background-color:#5B21B6; padding:32px 32px 24px;">
                          <h1 style="margin:0; font-size:20px; font-weight:700; letter-spacing:2px; color:#FFFFFF; text-transform:uppercase;">GestoPago Banco Digital</h1>
                          <div style="margin-top:6px; font-size:11px; letter-spacing:1px; color:#DDD6FE; text-transform:uppercase;">Portal Transaccional Corporativo</div>
                        </td>
                      </tr>
                      <tr><td style="height:4px; background-color:#A78BFA; font-size:0; line-height:0;">&nbsp;</td></tr>

                      <tr>
                        <td align="center" style="padding:36px 32px 12px;">
                          <h2 style="margin:0 0 12px; font-size:18px; font-weight:700; color:#4C1D95;">Código de Seguridad 2FA</h2>
                          <p style="margin:0 0 28px; font-size:14px; line-height:1.6; color:#4B5563;">Estimado cliente, utilice el siguiente código único de verificación para autenticar su acceso al portal:</p>

                          <table role="presentation" cellpadding="0" cellspacing="0" border="0" align="center" style="margin:0 auto 28px;">
                            <tr>
                              <td align="center" style="background-color:#F5F3FF; border:2px solid #7C3AED; border-radius:10px; padding:18px 28px;">
                                <span style="font-family:'SF Mono', Consolas, Monaco, monospace; font-size:34px; font-weight:700; letter-spacing:10px; color:#5B21B6; padding-left:10px;">{{CODIGO_OTP}}</span>
                              </td>
                            </tr>
                          </table>
                        </td>
                      </tr>

                      <tr>
                        <td style="padding:0 32px 32px;">
                          <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
                            <tr>
                              <td style="background-color:#FAF5FF; border-left:4px solid #7C3AED; border-radius:6px; padding:14px 16px;">
                                <p style="margin:0; font-size:12.5px; line-height:1.6; color:#4C1D95;"><strong>Seguridad bancaria:</strong> este código expira en <strong>3 minutos</strong> y es de un solo uso. Nuestro personal jamás le solicitará este código por teléfono o mensaje.</p>
                              </td>
                            </tr>
                          </table>
                        </td>
                      </tr>

                      <tr>
                        <td align="center" style="background-color:#F5F3FF; border-top:1px solid #DDD6FE; padding:22px 32px;">
                          <p style="margin:0; font-size:11px; line-height:1.6; color:#6B7280;">Este es un mensaje automático, por favor no respondas a este correo.<br>&copy; 2026 GestoPago. Todos los derechos reservados.</p>
                        </td>
                      </tr>

                    </table>
                  </td>
                </tr>
              </table>
            </body>
            </html>
            """;
        return plantilla.replace("{{CODIGO_OTP}}", escaparHtml(codigoOtp));
    }

    private String construirHtmlTransaccion(
            boolean exitosa,
            String tituloTicket,
            String estado,
            String mensaje,
            String servicio,
            String producto,
            String urlLogoPublico,
            String destino,
            String cuentaOrigen,
            String fecha,
            String codigoRespuesta,
            String numAutorizacion,
            String etiquetaMonto,
            String monto,
            String etiquetaSaldo,
            String saldoEnCuenta,
            String upc,
            String leyendaAclaraciones) {

        String colorEstado = exitosa ? "#047857" : "#B91C1C";
        String colorBordeCard = exitosa ? "#D1FAE5" : "#F3D4D8";
        String colorHeaderBg = exitosa ? "#065F46" : "#991B1B";
        String colorAclaracionBg = exitosa ? "#ECFDF5" : "#FEF2F2";
        String colorAclaracionBorder = exitosa ? "#A7F3D0" : "#FECACA";
        String colorAclaracionTexto = exitosa ? "#065F46" : "#991B1B";

        String bloqueLogo = (urlLogoPublico != null && !urlLogoPublico.isBlank())
                ? "<tr><td align=\"center\" style=\"padding:20px 28px 4px;\">"
                  + "<div style=\"display:inline-block; background-color:#FFFFFF; border:1px solid #E5E7EB; border-radius:14px; padding:10px 14px; box-shadow:0 2px 6px rgba(0,0,0,0.06);\">"
                  + "<img src=\"" + escaparHtml(urlLogoPublico) + "\" alt=\"" + escaparHtml(servicio) + "\" width=\"64\" height=\"64\" style=\"display:block; width:64px; height:64px; object-fit:contain; border:0;\" />"
                  + "</div></td></tr>"
                : "";

        String filaAutorizacion = (numAutorizacion != null && !numAutorizacion.isBlank())
                ? "<tr>"
                  + "<td style=\"padding:12px 0; color:#6B7280; border-bottom:1px solid #F1F2F6; vertical-align:top;\">Autorización:</td>"
                  + "<td align=\"right\" style=\"padding:12px 0; font-family:Consolas, monospace; font-weight:700; color:#111827; border-bottom:1px solid #F1F2F6;\">"
                  + escaparHtml(numAutorizacion) + "</td>"
                  + "</tr>"
                : "";

        String bloqueUpc = (!"N/A".equals(upc))
                ? "<tr><td style=\"padding:18px 28px 6px;\">"
                  + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\">"
                  + "<tr><td align=\"center\" style=\"background-color:#F3F2FA; border-radius:12px; padding:14px 16px;\">"
                  + "<div style=\"font-size:11px; letter-spacing:1px; color:#6B7280; text-transform:uppercase; margin-bottom:6px;\">FOLIO UPC (" + upc.length() + " DÍGITOS)</div>"
                  + "<div style=\"font-family:'SF Mono', Consolas, Monaco, monospace; font-size:22px; font-weight:700; letter-spacing:4px; color:#1E1B4B;\">" + escaparHtml(upc) + "</div>"
                  + "</td></tr></table>"
                  + "</td></tr>"
                : "";

        String plantilla = """
            <!DOCTYPE html>
            <html lang="es">
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <title>{{TITULO}} - GestoPago</title>
            </head>
            <body style="margin:0; padding:0; background-color:#F3F4F6; font-family:'Segoe UI', Roboto, Helvetica, Arial, sans-serif; color:#111827;">
              <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="background-color:#F3F4F6; padding:28px 12px;">
                <tr>
                  <td align="center">
                    <table role="presentation" width="520" cellpadding="0" cellspacing="0" border="0" style="max-width:520px; width:100%; background-color:#FFFFFF; border-radius:16px; border:1px solid {{COLOR_BORDE_CARD}}; overflow:hidden;">

                      <!-- Encabezado -->
                      <tr>
                        <td align="center" style="background-color:{{COLOR_HEADER_BG}}; padding:24px 28px;">
                          <div style="font-size:12px; letter-spacing:1.5px; color:#E5E7EB; text-transform:uppercase; margin-bottom:6px;">GestoPago</div>
                          <h1 style="margin:0; font-size:20px; font-weight:700; color:#FFFFFF;">{{TITULO}}</h1>
                        </td>
                      </tr>

                      <!-- Logo del producto -->
                      {{BLOQUE_LOGO}}

                      <!-- Detalles -->
                      <tr>
                        <td style="padding:20px 28px 6px;">
                          <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="font-size:14px; border-collapse:collapse;">
                            <tr>
                              <td style="padding:12px 0; color:#6B7280; border-bottom:1px solid #F1F2F6; vertical-align:top;">Estado:</td>
                              <td align="right" style="padding:12px 0; font-weight:800; color:{{COLOR_ESTADO}}; border-bottom:1px solid #F1F2F6; letter-spacing:0.3px;">{{ESTADO}}</td>
                            </tr>
                            <tr>
                              <td style="padding:12px 0; color:#6B7280; border-bottom:1px solid #F1F2F6; vertical-align:top;">Mensaje:</td>
                              <td align="right" style="padding:12px 0; font-weight:600; color:#111827; border-bottom:1px solid #F1F2F6;">{{MENSAJE}}</td>
                            </tr>
                            <tr>
                              <td style="padding:12px 0; color:#6B7280; border-bottom:1px solid #F1F2F6; vertical-align:top;">Servicio:</td>
                              <td align="right" style="padding:12px 0; font-weight:600; color:#111827; border-bottom:1px solid #F1F2F6;">{{SERVICIO}}</td>
                            </tr>
                            <tr>
                              <td style="padding:12px 0; color:#6B7280; border-bottom:1px solid #F1F2F6; vertical-align:top;">Producto:</td>
                              <td align="right" style="padding:12px 0; font-weight:600; color:#111827; border-bottom:1px solid #F1F2F6;">{{PRODUCTO}}</td>
                            </tr>
                            <tr>
                              <td style="padding:12px 0; color:#6B7280; border-bottom:1px solid #F1F2F6; vertical-align:top;">Destino / Referencia:</td>
                              <td align="right" style="padding:12px 0; font-weight:700; color:#111827; border-bottom:1px solid #F1F2F6;">{{DESTINO}}</td>
                            </tr>
                            <tr>
                              <td style="padding:12px 0; color:#6B7280; border-bottom:1px solid #F1F2F6; vertical-align:top;">Cuenta origen:</td>
                              <td align="right" style="padding:12px 0; font-weight:600; color:#111827; border-bottom:1px solid #F1F2F6;">{{CUENTA}}</td>
                            </tr>
                            <tr>
                              <td style="padding:12px 0; color:#6B7280; border-bottom:1px solid #F1F2F6; vertical-align:top;">Fecha y Hora:</td>
                              <td align="right" style="padding:12px 0; font-weight:600; color:#111827; border-bottom:1px solid #F1F2F6;">{{FECHA}}</td>
                            </tr>
                            <tr>
                              <td style="padding:12px 0; color:#6B7280; border-bottom:1px solid #F1F2F6; vertical-align:top;">Código de respuesta:</td>
                              <td align="right" style="padding:12px 0; font-weight:700; color:{{COLOR_ESTADO}}; border-bottom:1px solid #F1F2F6;">{{CODIGO}}</td>
                            </tr>
                            {{FILA_AUTORIZACION}}
                            <tr>
                              <td style="padding:14px 0; font-weight:700; color:#374151; border-bottom:1px solid #F1F2F6; vertical-align:middle;">{{ETIQUETA_MONTO}}</td>
                              <td align="right" style="padding:14px 0; font-size:18px; font-weight:800; color:{{COLOR_ESTADO}}; border-bottom:1px solid #F1F2F6;">{{MONTO}}</td>
                            </tr>
                            <tr>
                              <td style="padding:14px 0; color:#6B7280; vertical-align:middle;">{{ETIQUETA_SALDO}}</td>
                              <td align="right" style="padding:14px 0; font-size:15px; font-weight:700; color:#111827;">{{SALDO}}</td>
                            </tr>
                          </table>
                        </td>
                      </tr>

                      <!-- Folio UPC -->
                      {{BLOQUE_UPC}}

                      <!-- Dudas y aclaraciones -->
                      <tr>
                        <td style="padding:16px 28px 24px;">
                          <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
                            <tr>
                              <td style="background-color:{{COLOR_ACLARACION_BG}}; border:1px solid {{COLOR_ACLARACION_BORDER}}; border-radius:12px; padding:16px 18px;">
                                <div style="font-size:13px; font-weight:700; color:{{COLOR_ACLARACION_TEXT}}; margin-bottom:6px;">Dudas y aclaraciones:</div>
                                <p style="margin:0; font-size:13px; line-height:1.55; color:{{COLOR_ACLARACION_TEXT}};">{{LEYENDA}}</p>
                              </td>
                            </tr>
                          </table>
                        </td>
                      </tr>

                      <!-- Pie -->
                      <tr>
                        <td align="center" style="background-color:#F9FAFB; border-top:1px solid #F1F2F6; padding:20px 28px;">
                          <p style="margin:0; font-size:11.5px; line-height:1.6; color:#9CA3AF;">Este es un mensaje automático, por favor no respondas a este correo.<br>&copy; 2026 GestoPago. Todos los derechos reservados.</p>
                        </td>
                      </tr>

                    </table>
                  </td>
                </tr>
              </table>
            </body>
            </html>
            """;

        return plantilla
                .replace("{{TITULO}}", escaparHtml(tituloTicket))
                .replace("{{COLOR_BORDE_CARD}}", colorBordeCard)
                .replace("{{COLOR_HEADER_BG}}", colorHeaderBg)
                .replace("{{COLOR_ESTADO}}", colorEstado)
                .replace("{{BLOQUE_LOGO}}", bloqueLogo)
                .replace("{{ESTADO}}", escaparHtml(estado))
                .replace("{{MENSAJE}}", escaparHtml(mensaje))
                .replace("{{SERVICIO}}", escaparHtml(servicio))
                .replace("{{PRODUCTO}}", escaparHtml(producto))
                .replace("{{DESTINO}}", escaparHtml(destino))
                .replace("{{CUENTA}}", escaparHtml(cuentaOrigen))
                .replace("{{FECHA}}", escaparHtml(fecha))
                .replace("{{CODIGO}}", escaparHtml(codigoRespuesta))
                .replace("{{FILA_AUTORIZACION}}", filaAutorizacion)
                .replace("{{ETIQUETA_MONTO}}", escaparHtml(etiquetaMonto))
                .replace("{{MONTO}}", escaparHtml(monto))
                .replace("{{ETIQUETA_SALDO}}", escaparHtml(etiquetaSaldo))
                .replace("{{SALDO}}", escaparHtml(saldoEnCuenta))
                .replace("{{BLOQUE_UPC}}", bloqueUpc)
                .replace("{{COLOR_ACLARACION_BG}}", colorAclaracionBg)
                .replace("{{COLOR_ACLARACION_BORDER}}", colorAclaracionBorder)
                .replace("{{COLOR_ACLARACION_TEXT}}", colorAclaracionTexto)
                .replace("{{LEYENDA}}", escaparHtml(leyendaAclaraciones));
    }

    private static String escaparHtml(String texto) {
        if (texto == null) {
            return "";
        }
        return texto
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private boolean enviarConResend(
            String destinatario,
            String asunto,
            String contenidoPlano,
            String contenidoHtml,
            String etiquetaLog) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(resendApiKey.trim());

            String sender = (remitente != null && remitente.contains("@") && !remitente.endsWith("@gmail.com"))
                    ? remitente
                    : "GestoPago <onboarding@resend.dev>";

            Map<String, Object> body = new HashMap<>();
            body.put("from", sender);
            body.put("to", Collections.singletonList(destinatario));
            body.put("subject", asunto);
            body.put("text", contenidoPlano);
            body.put("html", contenidoHtml);

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);
            restTemplate.postForEntity("https://api.resend.com/emails", request, String.class);
            log.info("[{}] Correo enviado exitosamente a {} vía Resend HTTPS API", etiquetaLog, destinatario);
            return true;
        } catch (Exception e) {
            log.warn("[{} RESEND ERROR] No se pudo enviar vía Resend: {}. Intentando siguiente método...", etiquetaLog, e.getMessage());
            return false;
        }
    }

    private boolean enviarConBrevo(
            String destinatario,
            String asunto,
            String contenidoPlano,
            String contenidoHtml,
            String etiquetaLog) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("api-key", brevoApiKey.trim());

            if (remitente == null || remitente.trim().isEmpty()) {
                log.warn("[{} BREVO ERROR] MAIL_USERNAME no configurado. Intentando fallback...", etiquetaLog);
                return false;
            }
            String senderEmail = remitente.trim();

            Map<String, Object> body = new HashMap<>();
            body.put("sender", Map.of("name", "GestoPago", "email", senderEmail));
            body.put("to", List.of(Map.of("email", destinatario)));
            body.put("subject", asunto);
            body.put("textContent", contenidoPlano);
            body.put("htmlContent", contenidoHtml);

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);
            restTemplate.postForEntity("https://api.brevo.com/v3/smtp/email", request, String.class);
            log.info("[{}] Correo enviado exitosamente a {} vía Brevo HTTPS API", etiquetaLog, destinatario);
            return true;
        } catch (org.springframework.web.client.HttpStatusCodeException e) {
            log.warn("[{} BREVO ERROR] Rechazado por Brevo HTTP {}: {}. Intentando fallback...", etiquetaLog, e.getStatusCode(), e.getResponseBodyAsString());
            return false;
        } catch (Exception e) {
            log.warn("[{} BREVO ERROR] Error inesperado vía Brevo: {}. Intentando fallback...", etiquetaLog, e.getMessage());
            return false;
        }
    }

    private void enviarConSmtp(
            String destinatario,
            String asunto,
            String contenidoPlano,
            String contenidoHtml,
            String etiquetaLog) {
        try {
            jakarta.mail.internet.MimeMessage mimeMessage = mailSender.createMimeMessage();
            org.springframework.mail.javamail.MimeMessageHelper helper =
                    new org.springframework.mail.javamail.MimeMessageHelper(mimeMessage, true, "UTF-8");

            if (remitente != null && !remitente.trim().isEmpty()) {
                helper.setFrom(remitente, "GestoPago");
            }
            helper.setTo(destinatario);
            helper.setSubject(asunto);
            helper.setText(contenidoPlano, contenidoHtml);

            mailSender.send(mimeMessage);
            log.info("[{}] Correo enviado exitosamente a {} vía SMTP convencional", etiquetaLog, destinatario);
        } catch (Exception e) {
            log.error("[{} SMTP ERROR] Error enviando a {} vía SMTP: {}", etiquetaLog, destinatario, e.getMessage());
        }
    }
}
