package com.proyecto.servicios.service.Impl;

import com.proyecto.servicios.entity.gestopago.CatalogoProducto;
import com.proyecto.servicios.entity.onboarding.Cuenta;
import com.proyecto.servicios.entity.transaccion.EstatusTransaccion;
import com.proyecto.servicios.entity.transaccion.Transaccion;
import com.proyecto.servicios.exception.CuentaInactivaException;
import com.proyecto.servicios.exception.MontoNoPermitidoException;
import com.proyecto.servicios.exception.ProveedorNoDisponibleException;
import com.proyecto.servicios.exception.ProveedorRechazoException;
import com.proyecto.servicios.exception.ResourceNotFoundException;
import com.proyecto.servicios.exception.SaldoInsuficienteException;
import com.proyecto.servicios.exception.UnauthorizedAccessException;
import com.proyecto.servicios.model.transaccion.HistorialTransaccionesRequestDTO;
import com.proyecto.servicios.model.transaccion.PagarServicioRequestDTO;
import com.proyecto.servicios.model.transaccion.TicketResponseDTO;
import com.proyecto.servicios.model.transaccion.TransaccionHistorialDTO;
import com.proyecto.servicios.model.transaccion.TransaccionResponseDTO;
import com.proyecto.servicios.repository.onboarding.CuentaRepository;
import com.proyecto.servicios.repository.transaccion.TransaccionRepository;
import com.proyecto.servicios.service.CatalogoService;
import com.proyecto.servicios.service.EmailService;
import com.proyecto.servicios.service.EmailService.DetalleCorreoTransaccion;
import com.proyecto.servicios.service.TransaccionService;
import com.proyecto.servicios.service.pago.AutorizacionClienteValidator;
import com.proyecto.servicios.service.pago.GestoPagoGateway;
import com.proyecto.servicios.service.pago.PagoLedgerService;
import com.proyecto.servicios.service.pago.PagoPlan;
import com.proyecto.servicios.service.pago.ProductoPagoValidator;
import com.proyecto.servicios.service.pago.ResultadoProveedor;
import com.proyecto.servicios.util.GestoPagoMessageTranslator;
import com.proyecto.servicios.util.HuellaSolicitud;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
public class TransaccionServiceImpl implements TransaccionService {

    private static final int LIMITE_HISTORIAL_POR_DEFECTO = 50;

    private final AutorizacionClienteValidator autorizacionValidator;
    private final ProductoPagoValidator productoValidator;
    private final PagoLedgerService ledger;
    private final GestoPagoGateway gateway;
    private final TransaccionRepository transaccionRepository;
    private final EmailService emailService;
    private final CatalogoService catalogoService;
    private final CuentaRepository cuentaRepository;

    @Autowired
    public TransaccionServiceImpl(AutorizacionClienteValidator autorizacionValidator,
                                  ProductoPagoValidator productoValidator,
                                  PagoLedgerService ledger,
                                  GestoPagoGateway gateway,
                                  TransaccionRepository transaccionRepository,
                                  EmailService emailService,
                                  CatalogoService catalogoService,
                                  CuentaRepository cuentaRepository) {
        this.autorizacionValidator = autorizacionValidator;
        this.productoValidator = productoValidator;
        this.ledger = ledger;
        this.gateway = gateway;
        this.transaccionRepository = transaccionRepository;
        this.emailService = emailService;
        this.catalogoService = catalogoService;
        this.cuentaRepository = cuentaRepository;
    }

    public TransaccionServiceImpl(AutorizacionClienteValidator autorizacionValidator,
                                  ProductoPagoValidator productoValidator,
                                  PagoLedgerService ledger,
                                  GestoPagoGateway gateway,
                                  TransaccionRepository transaccionRepository,
                                  EmailService emailService) {
        this(autorizacionValidator, productoValidator, ledger, gateway, transaccionRepository, emailService, null, null);
    }

    public TransaccionServiceImpl(AutorizacionClienteValidator autorizacionValidator,
                                  ProductoPagoValidator productoValidator,
                                  PagoLedgerService ledger,
                                  GestoPagoGateway gateway,
                                  TransaccionRepository transaccionRepository) {
        this(autorizacionValidator, productoValidator, ledger, gateway, transaccionRepository, null, null, null);
    }

    @Override
    public TransaccionResponseDTO pagarServicio(PagarServicioRequestDTO request, String correoAutenticado) {
        try {
            autorizacionValidator.autorizar(correoAutenticado, request.getNumeroCuenta(), request.getPasswordOPin());
        } catch (UnauthorizedAccessException ex) {
            CatalogoProducto prodInfo = buscarProductoEnCatalogo(request.getIdProducto(), request.getIdServicio()).orElse(null);
            notificarFalloDirecto(
                    correoAutenticado,
                    request.getNumeroCuenta(),
                    prodInfo,
                    request.getIdProducto(),
                    request.getTelefonoOreferencia(),
                    request.getMonto(),
                    "OPERACIÓN RECHAZADA",
                    "PIN transaccional o contraseña de autorización incorrectos."
            );
            throw ex;
        }

        PagoPlan plan;
        try {
            plan = productoValidator.validar(request);
        } catch (MontoNoPermitidoException ex) {
            CatalogoProducto prodInfo = buscarProductoEnCatalogo(request.getIdProducto(), request.getIdServicio()).orElse(null);
            notificarFalloDirecto(
                    correoAutenticado,
                    request.getNumeroCuenta(),
                    prodInfo,
                    request.getIdProducto(),
                    request.getTelefonoOreferencia(),
                    request.getMonto(),
                    "OPERACIÓN RECHAZADA",
                    ex.getMessage()
            );
            throw ex;
        }

        String huella = HuellaSolicitud.de(request);
        String upc = gateway.generarUpc();
        String payload = gateway.construirPayload(plan, upc);

        PagoLedgerService.Reserva reserva;
        try {
            reserva = ledger.reservar(request, plan, huella, upc, payload);
        } catch (SaldoInsuficienteException | CuentaInactivaException ex) {
            notificarFalloDirecto(
                    correoAutenticado,
                    request.getNumeroCuenta(),
                    plan.producto(),
                    request.getIdProducto(),
                    request.getTelefonoOreferencia(),
                    plan.monto(),
                    "OPERACIÓN RECHAZADA",
                    ex.getMessage()
            );
            throw ex;
        }

        if (!reserva.nueva()) {
            log.info("Solicitud repetida con la misma clave de idempotencia: tx={}", reserva.transaccion().getId());
            return reproducir(reserva.transaccion());
        }

        Transaccion tx = reserva.transaccion();
        ResultadoProveedor resultado;
        try {
            resultado = gateway.enviar(payload, tx.getUpc());
        } catch (Exception ex) {
            log.error("Error inesperado al enviar transaccion a GestoPago, tx={}, upc={}: {}",
                    tx.getId(), tx.getUpc(), ex.getMessage());
            resultado = ResultadoProveedor.incierto(
                    "ERROR_DESCONOCIDO",
                    GestoPagoMessageTranslator.traducirIncierto("ERROR_DESCONOCIDO", ex.getMessage()));
        }

        Transaccion cerrada = cerrar(tx, resultado);
        return switch (resultado.tipo()) {
            case EXITO -> {
                String mensajeApi = GestoPagoMessageTranslator.traducirExito(resultado.texto());
                notificarTransaccion(
                        correoAutenticado,
                        cerrada,
                        plan.producto(),
                        true,
                        "OPERACIÓN EXITOSA",
                        mensajeApi,
                        resultado.codigo()
                );
                yield aRespuesta(cerrada);
            }
            case INCIERTO -> aRespuesta(cerrada);
            case RECHAZO -> {
                String mensajeApi = GestoPagoMessageTranslator.traducirRechazo(resultado.codigo(), resultado.texto());
                notificarTransaccion(
                        correoAutenticado,
                        cerrada,
                        plan.producto(),
                        false,
                        "OPERACIÓN RECHAZADA",
                        mensajeApi,
                        resultado.codigo()
                );
                throw new ProveedorRechazoException(resultado.codigo(), mensajeApi);
            }
            case NO_ENVIADO -> {
                String mensajeError = GestoPagoMessageTranslator.traducirNoEnviado(resultado.texto());
                notificarTransaccion(
                        correoAutenticado,
                        cerrada,
                        plan.producto(),
                        false,
                        "OPERACIÓN FALLIDA",
                        mensajeError,
                        resultado.codigo()
                );
                throw new ProveedorNoDisponibleException(mensajeError);
            }
        };
    }

    @Override
    public List<TransaccionHistorialDTO> obtenerHistorial(HistorialTransaccionesRequestDTO request,
                                                          String correoAutenticado) {
        autorizacionValidator.autorizar(correoAutenticado, request.getNumeroCuenta(), null);
        int limite = request.getLimite() == null ? LIMITE_HISTORIAL_POR_DEFECTO : request.getLimite();
        int pagina = request.getPagina() == null ? 0 : request.getPagina();
        PageRequest pageable = PageRequest.of(pagina, limite);
        List<Transaccion> registros = Boolean.TRUE.equals(request.getSoloExitosas())
                ? transaccionRepository.findByNumeroCuentaAndEstatusOrderByFechaCreacionDesc(
                        request.getNumeroCuenta(), EstatusTransaccion.EXITOSA, pageable)
                : transaccionRepository.findByNumeroCuentaOrderByFechaCreacionDesc(
                        request.getNumeroCuenta(), pageable);
        return registros.stream()
                .map(this::aHistorial)
                .toList();
    }

    private Transaccion cerrar(Transaccion tx, ResultadoProveedor resultado) {
        try {
            return switch (resultado.tipo()) {
                case EXITO -> ledger.confirmar(tx.getId(), resultado);
                case RECHAZO -> ledger.devolver(tx.getId(), EstatusTransaccion.RECHAZADA, resultado);
                case NO_ENVIADO -> ledger.devolver(tx.getId(), EstatusTransaccion.FALLIDA, resultado);
                case INCIERTO -> ledger.marcarPendienteConciliacion(tx.getId(), resultado);
            };
        } catch (RuntimeException e) {
            log.error("CRITICO: no se pudo registrar el resultado. tx={}, upc={}, resultado={}, codigo={}, idTx={}, "
                            + "numAutorizacion={}. Requiere conciliacion.",
                    tx.getId(), tx.getUpc(), resultado.tipo(), resultado.codigo(), resultado.idTx(),
                    resultado.numAutorizacion(), e);
            throw e;
        }
    }

    private void notificarTransaccion(
            String correo,
            Transaccion tx,
            CatalogoProducto productoCatalogo,
            boolean exitosa,
            String estado,
            String mensaje,
            String codigoRespuesta) {
        if (emailService == null || correo == null || correo.isBlank()) {
            return;
        }
        try {
            String referencia = (tx.getReferencia() != null && !tx.getReferencia().isBlank())
                    ? tx.getReferencia()
                    : tx.getTelefono();
            String servicioNombre = productoCatalogo != null && productoCatalogo.getServicio() != null
                    ? productoCatalogo.getServicio()
                    : tx.getIdServicio();
            String urlLogo = resolverUrlLogo(productoCatalogo, tx.getIdServicio());
            String leyenda = productoCatalogo != null ? productoCatalogo.getLegend() : null;
            BigDecimal saldo = tx.getSaldoNuevo() != null ? tx.getSaldoNuevo() : obtenerSaldoActual(tx.getNumeroCuenta());

            emailService.enviarCorreoTransaccion(new DetalleCorreoTransaccion(
                    correo,
                    exitosa,
                    estado,
                    mensaje,
                    servicioNombre,
                    tx.getNombreProducto(),
                    urlLogo,
                    referencia,
                    tx.getNumeroCuenta(),
                    tx.getFechaCreacion() != null ? tx.getFechaCreacion() : LocalDateTime.now(),
                    codigoRespuesta,
                    tx.getMonto(),
                    saldo,
                    tx.getUpc(),
                    tx.getId(),
                    tx.getNumAutorizacion(),
                    leyenda
            ));
        } catch (Exception ex) {
            log.warn("No se pudo despachar el correo de transaccion (tx={}): {}",
                    tx.getId(), ex.getMessage());
        }
    }

    private void notificarFalloDirecto(
            String correo,
            String numeroCuenta,
            CatalogoProducto productoCatalogo,
            String idProductoFallback,
            String referencia,
            BigDecimal monto,
            String estado,
            String motivo) {
        if (emailService == null || correo == null || correo.isBlank()) {
            return;
        }
        try {
            String servicioNombre = productoCatalogo != null && productoCatalogo.getServicio() != null
                    ? productoCatalogo.getServicio()
                    : "GestoPago";
            String nombreProducto = productoCatalogo != null && productoCatalogo.getNombreProducto() != null
                    ? productoCatalogo.getNombreProducto()
                    : "Producto " + idProductoFallback;
            String urlLogo = resolverUrlLogo(productoCatalogo, null);
            String leyenda = productoCatalogo != null ? productoCatalogo.getLegend() : null;
            BigDecimal saldo = obtenerSaldoActual(numeroCuenta);

            emailService.enviarCorreoTransaccion(new DetalleCorreoTransaccion(
                    correo,
                    false,
                    estado,
                    motivo,
                    servicioNombre,
                    nombreProducto,
                    urlLogo,
                    referencia,
                    numeroCuenta,
                    LocalDateTime.now(),
                    null,
                    monto,
                    saldo,
                    null,
                    null,
                    null,
                    leyenda
            ));
        } catch (Exception ex) {
            log.warn("No se pudo despachar el correo de intento rechazado para {}: {}",
                    correo, ex.getMessage());
        }
    }

    private Optional<CatalogoProducto> buscarProductoEnCatalogo(String idProducto, String idServicio) {
        if (catalogoService == null) {
            return Optional.empty();
        }
        return catalogoService.buscarPorProductoYServicio(idProducto, idServicio);
    }

    private BigDecimal obtenerSaldoActual(String numeroCuenta) {
        if (cuentaRepository == null || numeroCuenta == null || numeroCuenta.isBlank()) {
            return null;
        }
        return cuentaRepository.findByNumeroCuenta(numeroCuenta)
                .map(Cuenta::getSaldo)
                .orElse(null);
    }

    private static String resolverUrlLogo(CatalogoProducto producto, String idServicioFallback) {
        if (producto != null && producto.getUrlLogo() != null && !producto.getUrlLogo().isBlank()) {
            return producto.getUrlLogo().trim();
        }
        String idServicio = (producto != null && producto.getIdServicio() != null && !producto.getIdServicio().isBlank())
                ? producto.getIdServicio().trim()
                : (idServicioFallback != null && !idServicioFallback.isBlank() ? idServicioFallback.trim() : null);
        if (idServicio == null) {
            return null;
        }
        return com.proyecto.servicios.util.LogoServicioResolver.resolverLogo(idServicio);
    }

    private static String valorNoVacio(String valor, String defecto) {
        return (valor != null && !valor.isBlank()) ? valor.trim() : defecto;
    }

    private TransaccionResponseDTO reproducir(Transaccion tx) {
        return switch (tx.getEstatus()) {
            case RECHAZADA -> throw new ProveedorRechazoException(
                    tx.getCodigoRespuesta(),
                    GestoPagoMessageTranslator.traducirRechazo(tx.getCodigoRespuesta(), tx.getMensajeRespuesta()));
            case FALLIDA -> throw new ProveedorNoDisponibleException(
                    GestoPagoMessageTranslator.traducirNoEnviado(tx.getMensajeRespuesta()));
            default -> aRespuesta(tx);
        };
    }

    private static TransaccionResponseDTO aRespuesta(Transaccion tx) {
        return TransaccionResponseDTO.builder()
                .folioTransaccion(tx.getId())
                .numeroCuenta(tx.getNumeroCuenta())
                .claveIdempotencia(tx.getClaveIdempotencia())
                .upc(tx.getUpc())
                .idTxGestoPago(tx.getIdTxGestoPago())
                .numAutorizacion(tx.getNumAutorizacion())
                .producto(tx.getNombreProducto())
                .monto(tx.getMonto())
                .saldoAnterior(tx.getSaldoAnterior())
                .nuevoSaldo(tx.getSaldoNuevo())
                .fecha(tx.getFechaCreacion())
                .estatus(tx.getEstatus())
                .mensaje(mensajePara(tx))
                .build();
    }

    private static String mensajePara(Transaccion tx) {
        return switch (tx.getEstatus()) {
            case EXITOSA -> GestoPagoMessageTranslator.traducirExito(tx.getMensajeRespuesta());
            case PENDIENTE, PENDIENTE_CONCILIACION ->
                    "Tu operación está en proceso de confirmación con el proveedor. El monto permanece retenido; consulta tu historial en unos minutos antes de reintentar.";
            case RECHAZADA -> GestoPagoMessageTranslator.traducirRechazo(
                    tx.getCodigoRespuesta(), tx.getMensajeRespuesta());
            case FALLIDA -> GestoPagoMessageTranslator.traducirNoEnviado(tx.getMensajeRespuesta());
        };
    }

    private TransaccionHistorialDTO aHistorial(Transaccion tx) {
        String referencia = (tx.getReferencia() != null && !tx.getReferencia().isBlank())
                ? tx.getReferencia().trim()
                : (tx.getTelefono() != null && !tx.getTelefono().isBlank() ? tx.getTelefono().trim() : null);

        String numAuth = (tx.getNumAutorizacion() != null && !tx.getNumAutorizacion().isBlank())
                ? tx.getNumAutorizacion().trim()
                : null;
        String motivoRechazo = null;
        if (tx.getEstatus() == EstatusTransaccion.RECHAZADA) {
            motivoRechazo = GestoPagoMessageTranslator.traducirRechazo(
                    tx.getCodigoRespuesta(), tx.getMensajeRespuesta());
        } else if (tx.getEstatus() == EstatusTransaccion.FALLIDA) {
            motivoRechazo = GestoPagoMessageTranslator.traducirNoEnviado(tx.getMensajeRespuesta());
        }

        CatalogoProducto prod = buscarProductoEnCatalogo(tx.getIdProducto(), tx.getIdServicio())
                .or(() -> catalogoService != null ? catalogoService.buscarPorIdServicio(tx.getIdServicio()) : Optional.empty())
                .orElse(null);

        return TransaccionHistorialDTO.builder()
                .folioTransaccion(tx.getId())
                .upc(tx.getUpc())
                .producto(tx.getNombreProducto())
                .monto(tx.getMonto())
                .estatus(tx.getEstatus())
                .numAutorizacion(numAuth)
                .fecha(tx.getFechaCreacion())
                .motivoRechazo(motivoRechazo)
                .codigoProveedor(tx.getCodigoRespuesta())
                .referencia(referencia)
                .servicio(prod != null ? prod.getServicio() : null)
                .leyenda(prod != null ? prod.getLegend() : null)
                .urlLogo(resolverUrlLogo(prod, tx.getIdServicio()))
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public TicketResponseDTO generarTicket(Long folioTransaccion, String correoAutenticado) {
        Transaccion tx = transaccionRepository.findById(folioTransaccion)
                .orElseThrow(() -> new ResourceNotFoundException("Transacción no encontrada con folio: " + folioTransaccion));

        autorizacionValidator.autorizar(correoAutenticado, tx.getNumeroCuenta(), null);

        CatalogoProducto prod = buscarProductoEnCatalogo(tx.getIdProducto(), tx.getIdServicio())
                .or(() -> catalogoService != null ? catalogoService.buscarPorIdServicio(tx.getIdServicio()) : Optional.empty())
                .orElse(null);

        String tituloComprobante = switch (tx.getEstatus()) {
            case EXITOSA -> "Ticket de Operación Exitosa";
            case RECHAZADA -> "Ticket de Operación Rechazada";
            case FALLIDA -> "Ticket de Operación Fallida";
            case PENDIENTE_CONCILIACION, PENDIENTE -> "Ticket de Operación en Proceso";
        };

        String leyendaPorDefecto = switch (tx.getEstatus()) {
            case EXITOSA -> "Transacción procesada y liquidada a través de GestoPago. Conserve este comprobante.";
            case RECHAZADA -> "La operación fue rechazada por el proveedor. No se aplicó ningún cargo a su cuenta.";
            case FALLIDA -> "No fue posible conectar con el proveedor. Su saldo no fue debitado.";
            case PENDIENTE_CONCILIACION, PENDIENTE -> "La transacción se encuentra en validación.";
        };

        String leyendaComprobante = (prod != null && prod.getLegend() != null && !prod.getLegend().isBlank())
                ? prod.getLegend()
                : leyendaPorDefecto;

        String estatusTexto = switch (tx.getEstatus()) {
            case EXITOSA -> "OPERACIÓN EXITOSA";
            case RECHAZADA -> "OPERACIÓN RECHAZADA";
            case FALLIDA -> "OPERACIÓN FALLIDA";
            case PENDIENTE_CONCILIACION -> "EN CONCILIACIÓN";
            case PENDIENTE -> "PENDIENTE";
        };

        String servicioNombre = (prod != null && prod.getServicio() != null && !prod.getServicio().isBlank())
                ? prod.getServicio()
                : tx.getIdServicio();

        String referencia = (tx.getReferencia() != null && !tx.getReferencia().isBlank())
                ? tx.getReferencia()
                : tx.getTelefono();

        return TicketResponseDTO.builder()
                .titulo(tituloComprobante)
                .folio(tx.getId())
                .upc(tx.getUpc())
                .numeroAutorizacion(tx.getNumAutorizacion() != null && !tx.getNumAutorizacion().isBlank()
                        ? tx.getNumAutorizacion().trim() : "N/A")
                .idTransaccionProveedor(tx.getIdTxGestoPago() != null ? tx.getIdTxGestoPago() : "N/A")
                .servicio(servicioNombre)
                .producto(tx.getNombreProducto())
                .urlLogo(resolverUrlLogo(prod, tx.getIdServicio()))
                .referenciaOTelefono(referencia)
                .monto(tx.getMonto())
                .saldoDisponible(tx.getSaldoNuevo())
                .numeroCuenta(tx.getNumeroCuenta())
                .fechaOperacion(tx.getFechaCreacion())
                .estatus(estatusTexto)
                .mensaje(mensajePara(tx))
                .codigoRespuesta(tx.getCodigoRespuesta())
                .leyenda(leyendaComprobante)
                .emisor("GestoPago")
                .build();
    }
}
