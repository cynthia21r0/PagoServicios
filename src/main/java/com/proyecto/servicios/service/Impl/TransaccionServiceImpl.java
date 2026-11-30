package com.proyecto.servicios.service.Impl;

import com.proyecto.servicios.entity.transaccion.EstatusTransaccion;
import com.proyecto.servicios.entity.transaccion.Transaccion;
import com.proyecto.servicios.exception.CuentaInactivaException;
import com.proyecto.servicios.exception.MontoNoPermitidoException;
import com.proyecto.servicios.exception.ProveedorNoDisponibleException;
import com.proyecto.servicios.exception.ProveedorRechazoException;
import com.proyecto.servicios.exception.SaldoInsuficienteException;
import com.proyecto.servicios.exception.UnauthorizedAccessException;
import com.proyecto.servicios.model.transaccion.HistorialTransaccionesRequestDTO;
import com.proyecto.servicios.model.transaccion.PagarServicioRequestDTO;
import com.proyecto.servicios.model.transaccion.TransaccionHistorialDTO;
import com.proyecto.servicios.model.transaccion.TransaccionResponseDTO;
import com.proyecto.servicios.repository.transaccion.TransaccionRepository;
import com.proyecto.servicios.service.EmailService;
import com.proyecto.servicios.service.TransaccionService;
import com.proyecto.servicios.service.pago.AutorizacionClienteValidator;
import com.proyecto.servicios.service.pago.GestoPagoGateway;
import com.proyecto.servicios.service.pago.PagoLedgerService;
import com.proyecto.servicios.service.pago.PagoPlan;
import com.proyecto.servicios.service.pago.ProductoPagoValidator;
import com.proyecto.servicios.service.pago.ResultadoProveedor;
import com.proyecto.servicios.util.HuellaSolicitud;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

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

    @Autowired
    public TransaccionServiceImpl(AutorizacionClienteValidator autorizacionValidator,
                                  ProductoPagoValidator productoValidator,
                                  PagoLedgerService ledger,
                                  GestoPagoGateway gateway,
                                  TransaccionRepository transaccionRepository,
                                  EmailService emailService) {
        this.autorizacionValidator = autorizacionValidator;
        this.productoValidator = productoValidator;
        this.ledger = ledger;
        this.gateway = gateway;
        this.transaccionRepository = transaccionRepository;
        this.emailService = emailService;
    }

    public TransaccionServiceImpl(AutorizacionClienteValidator autorizacionValidator,
                                  ProductoPagoValidator productoValidator,
                                  PagoLedgerService ledger,
                                  GestoPagoGateway gateway,
                                  TransaccionRepository transaccionRepository) {
        this(autorizacionValidator, productoValidator, ledger, gateway, transaccionRepository, null);
    }

    @Override
    public TransaccionResponseDTO pagarServicio(PagarServicioRequestDTO request, String correoAutenticado) {
        try {
            autorizacionValidator.autorizar(correoAutenticado, request.getNumeroCuenta(), request.getPasswordOPin());
        } catch (UnauthorizedAccessException ex) {
            notificarFalloDirecto(
                    correoAutenticado,
                    request.getNumeroCuenta(),
                    "Producto " + request.getIdProducto(),
                    request.getTelefonoOreferencia(),
                    request.getMonto(),
                    "RECHAZADA",
                    "PIN transaccional o contraseña de autorización incorrectos."
            );
            throw ex;
        }

        PagoPlan plan;
        try {
            plan = productoValidator.validar(request);
        } catch (MontoNoPermitidoException ex) {
            notificarFalloDirecto(
                    correoAutenticado,
                    request.getNumeroCuenta(),
                    "Producto " + request.getIdProducto(),
                    request.getTelefonoOreferencia(),
                    request.getMonto(),
                    "RECHAZADA",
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
            String nombreProd = plan.producto() != null && plan.producto().getNombreProducto() != null
                    ? plan.producto().getNombreProducto()
                    : "Producto " + request.getIdProducto();
            notificarFalloDirecto(
                    correoAutenticado,
                    request.getNumeroCuenta(),
                    nombreProd,
                    request.getTelefonoOreferencia(),
                    plan.monto(),
                    "RECHAZADA",
                    ex.getMessage()
            );
            throw ex;
        }

        if (!reserva.nueva()) {
            log.info("Solicitud repetida con la misma clave de idempotencia: tx={}", reserva.transaccion().getId());
            return reproducir(reserva.transaccion());
        }

        Transaccion tx = reserva.transaccion();
        ResultadoProveedor resultado = gateway.enviar(payload, tx.getUpc());

        Transaccion cerrada = cerrar(tx, resultado);
        return switch (resultado.tipo()) {
            case EXITO, INCIERTO -> aRespuesta(cerrada);
            case RECHAZO -> {
                notificarFalloTransaccion(
                        correoAutenticado,
                        cerrada,
                        "La operación fue rechazada por el proveedor. No se aplicó ningún cargo definitivo.",
                        resultado.codigo()
                );
                throw new ProveedorRechazoException(resultado.codigo());
            }
            case NO_ENVIADO -> {
                notificarFalloTransaccion(
                        correoAutenticado,
                        cerrada,
                        "No fue posible conectar con el proveedor. Su saldo no fue debitado.",
                        resultado.codigo()
                );
                throw new ProveedorNoDisponibleException("El proveedor no recibio la solicitud");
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
                .map(TransaccionServiceImpl::aHistorial)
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

    private void notificarFalloTransaccion(
            String correo,
            Transaccion tx,
            String motivo,
            String codigoProveedor) {
        if (emailService == null || correo == null || correo.isBlank()) {
            return;
        }
        try {
            String referencia = tx.getTelefono() != null && !tx.getTelefono().isBlank()
                    ? tx.getTelefono()
                    : tx.getReferencia();
            emailService.enviarCorreoTransaccionFallida(
                    correo,
                    tx.getNumeroCuenta(),
                    tx.getNombreProducto(),
                    referencia,
                    tx.getMonto(),
                    tx.getId(),
                    tx.getUpc(),
                    tx.getEstatus() != null ? tx.getEstatus().name() : "RECHAZADA",
                    motivo,
                    codigoProveedor,
                    tx.getFechaCreacion() != null ? tx.getFechaCreacion() : LocalDateTime.now()
            );
        } catch (Exception ex) {
            log.warn("No se pudo despachar el correo de transaccion fallida (tx={}): {}",
                    tx.getId(), ex.getMessage());
        }
    }

    private void notificarFalloDirecto(
            String correo,
            String numeroCuenta,
            String producto,
            String referencia,
            BigDecimal monto,
            String estatus,
            String motivo) {
        if (emailService == null || correo == null || correo.isBlank()) {
            return;
        }
        try {
            emailService.enviarCorreoTransaccionFallida(
                    correo,
                    numeroCuenta,
                    producto,
                    referencia,
                    monto,
                    null,
                    null,
                    estatus,
                    motivo,
                    null,
                    LocalDateTime.now()
            );
        } catch (Exception ex) {
            log.warn("No se pudo despachar el correo de intento rechazado para {}: {}",
                    correo, ex.getMessage());
        }
    }

    private TransaccionResponseDTO reproducir(Transaccion tx) {
        return switch (tx.getEstatus()) {
            case RECHAZADA -> throw new ProveedorRechazoException(tx.getCodigoRespuesta());
            case FALLIDA -> throw new ProveedorNoDisponibleException("El proveedor no recibio la solicitud original");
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
                .mensaje(mensajePara(tx.getEstatus()))
                .build();
    }

    private static String mensajePara(EstatusTransaccion estatus) {
        return switch (estatus) {
            case EXITOSA -> "Pago realizado correctamente";
            case PENDIENTE, PENDIENTE_CONCILIACION ->
                    "La operacion esta en proceso de confirmacion. El monto permanece retenido; no la repita con otra clave. "
                            + "Reenvie la misma solicitud con la misma clave para consultar el resultado.";
            case RECHAZADA -> "El proveedor rechazo la operacion";
            case FALLIDA -> "La operacion no pudo enviarse al proveedor";
        };
    }

    private static TransaccionHistorialDTO aHistorial(Transaccion tx) {
        return TransaccionHistorialDTO.builder()
                .folioTransaccion(tx.getId())
                .upc(tx.getUpc())
                .producto(tx.getNombreProducto())
                .monto(tx.getMonto())
                .estatus(tx.getEstatus())
                .numAutorizacion(tx.getNumAutorizacion())
                .fecha(tx.getFechaCreacion())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public com.proyecto.servicios.model.transaccion.TicketResponseDTO generarTicket(Long folioTransaccion, String correoAutenticado) {
        Transaccion tx = transaccionRepository.findById(folioTransaccion)
                .orElseThrow(() -> new com.proyecto.servicios.exception.ResourceNotFoundException("Transacción no encontrada con folio: " + folioTransaccion));

        autorizacionValidator.autorizar(correoAutenticado, tx.getNumeroCuenta(), null);

        String tituloComprobante = switch (tx.getEstatus()) {
            case EXITOSA -> "COMPROBANTE OFICIAL DE PAGO";
            case RECHAZADA -> "COMPROBANTE DE PAGO RECHAZADO";
            case FALLIDA -> "COMPROBANTE DE OPERACIÓN FALLIDA";
            case PENDIENTE_CONCILIACION, PENDIENTE -> "COMPROBANTE DE PAGO EN PROCESO";
        };

        String leyendaComprobante = switch (tx.getEstatus()) {
            case EXITOSA -> "Transacción procesada y liquidada a través de GestoPago. Conserve este comprobante.";
            case RECHAZADA -> "La operación fue rechazada por el proveedor. No se aplicó ningún cargo a su cuenta.";
            case FALLIDA -> "No fue posible conectar con el proveedor. Su saldo no fue debitado.";
            case PENDIENTE_CONCILIACION, PENDIENTE -> "La transacción se encuentra en validación.";
        };

        String estatusTexto = switch (tx.getEstatus()) {
            case EXITOSA -> "PAGADO / APROBADO";
            case RECHAZADA -> "RECHAZADA";
            case FALLIDA -> "FALLIDA";
            case PENDIENTE_CONCILIACION -> "EN CONCILIACIÓN";
            case PENDIENTE -> "PENDIENTE";
        };

        return com.proyecto.servicios.model.transaccion.TicketResponseDTO.builder()
                .titulo(tituloComprobante)
                .folio(tx.getId())
                .upc(tx.getUpc())
                .numeroAutorizacion(tx.getNumAutorizacion() != null ? tx.getNumAutorizacion() : "N/A")
                .idTransaccionProveedor(tx.getIdTxGestoPago() != null ? tx.getIdTxGestoPago() : "N/A")
                .servicio(tx.getIdServicio())
                .producto(tx.getNombreProducto())
                .referenciaOTelefono(tx.getTelefono() != null ? tx.getTelefono() : tx.getReferencia())
                .monto(tx.getMonto())
                .numeroCuenta(tx.getNumeroCuenta())
                .fechaOperacion(tx.getFechaCreacion())
                .estatus(estatusTexto)
                .leyenda(leyendaComprobante)
                .emisor("GestoPago Banco Digital")
                .build();
    }
}
