package com.proyecto.servicios.service.pago;

import com.proyecto.servicios.config.GestoPagoTxProperties;
import com.proyecto.servicios.entity.onboarding.Cuenta;
import com.proyecto.servicios.entity.onboarding.catalogos.EstatusCuenta;
import com.proyecto.servicios.entity.transaccion.EstatusTransaccion;
import com.proyecto.servicios.entity.transaccion.Transaccion;
import com.proyecto.servicios.exception.AccesoDenegadoException;
import com.proyecto.servicios.exception.CuentaInactivaException;
import com.proyecto.servicios.exception.DuplicateResourceException;
import com.proyecto.servicios.exception.ResourceNotFoundException;
import com.proyecto.servicios.exception.SaldoInsuficienteException;
import com.proyecto.servicios.model.transaccion.PagarServicioRequestDTO;
import com.proyecto.servicios.repository.onboarding.CuentaRepository;
import com.proyecto.servicios.repository.transaccion.TransaccionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.EnumSet;

@Slf4j
@Service
public class PagoLedgerService {

    private static final ZoneId ZONA_MX = ZoneId.of("America/Mexico_City");

    private final CuentaRepository cuentaRepository;
    private final TransaccionRepository transaccionRepository;
    private final GestoPagoTxProperties properties;

    public PagoLedgerService(CuentaRepository cuentaRepository,
                             TransaccionRepository transaccionRepository,
                             GestoPagoTxProperties properties) {
        this.cuentaRepository = cuentaRepository;
        this.transaccionRepository = transaccionRepository;
        this.properties = properties;
    }

    public record Reserva(Transaccion transaccion, boolean nueva) {
    }

    @Transactional
    public Reserva reservar(PagarServicioRequestDTO request, PagoPlan plan, String huella, String upc, String payload) {
        Cuenta cuenta = cuentaRepository.findByNumeroCuentaForUpdate(request.getNumeroCuenta())
                .orElseThrow(() -> new AccesoDenegadoException("No tiene permiso para operar esta cuenta"));

        var existente = transaccionRepository
                .findByNumeroCuentaAndClaveIdempotencia(cuenta.getNumeroCuenta(), request.getClaveIdempotencia());
        if (existente.isPresent()) {
            if (!huella.equals(existente.get().getHuellaSolicitud())) {
                throw new DuplicateResourceException(
                        "La clave de idempotencia ya fue usada con datos distintos; genere una clave nueva");
            }
            return new Reserva(existente.get(), false);
        }

        int ventana = properties.getVentanaDuplicadoSegundos();
        if (ventana > 0 && transaccionRepository
                .findFirstByNumeroCuentaAndHuellaSolicitudAndEstatusInAndFechaCreacionAfter(
                        cuenta.getNumeroCuenta(), huella,
                        EnumSet.of(EstatusTransaccion.PENDIENTE, EstatusTransaccion.PENDIENTE_CONCILIACION,
                                EstatusTransaccion.EXITOSA),
                        LocalDateTime.now(ZONA_MX).minusSeconds(ventana))
                .isPresent()) {
            throw new DuplicateResourceException(
                    "Se detecto una solicitud identica reciente; espere unos segundos antes de repetirla");
        }

        if (cuenta.getEstatus() != EstatusCuenta.ACTIVA) {
            throw new CuentaInactivaException();
        }
        BigDecimal saldoActual = cuenta.getSaldo();
        if (saldoActual.compareTo(plan.monto()) < 0) {
            throw new SaldoInsuficienteException();
        }

        Transaccion tx = transaccionRepository.save(Transaccion.builder()
                .numeroCuenta(cuenta.getNumeroCuenta())
                .upc(upc)
                .claveIdempotencia(request.getClaveIdempotencia())
                .huellaSolicitud(huella)
                .idProducto(plan.producto().getIdProducto())
                .idServicio(plan.producto().getIdServicio())
                .nombreProducto(plan.producto().getNombreProducto())
                .telefono(plan.telefono())
                .referencia(plan.referencia())
                .monto(plan.monto())
                .saldoAnterior(saldoActual)
                .saldoNuevo(saldoActual)
                .payloadEnviado(payload)
                .estatus(EstatusTransaccion.PENDIENTE)
                .build());
        log.info("Operación registrada en estado PENDIENTE: tx={}, upc={}", tx.getId(), tx.getUpc());
        return new Reserva(tx, true);
    }

    @Transactional
    public Transaccion confirmar(Long idTransaccion, ResultadoProveedor resultado) {
        Transaccion tx = bloquear(idTransaccion);
        if (tx.getEstatus().esFinal()) {
            return tx;
        }

        Cuenta cuenta = cuentaRepository.findByNumeroCuentaForUpdate(tx.getNumeroCuenta())
                .orElseThrow(() -> new ResourceNotFoundException("Cuenta de la transacción no encontrada"));

        BigDecimal saldoAnterior = cuenta.getSaldo();
        if (saldoAnterior.compareTo(tx.getMonto()) < 0) {
            throw new SaldoInsuficienteException();
        }

        BigDecimal nuevoSaldo = saldoAnterior.subtract(tx.getMonto());
        cuenta.setSaldo(nuevoSaldo);
        cuentaRepository.save(cuenta);

        tx.setSaldoAnterior(saldoAnterior);
        tx.setSaldoNuevo(nuevoSaldo);
        tx.setEstatus(EstatusTransaccion.EXITOSA);
        registrarRespuesta(tx, resultado);
        log.info("Transacción aprobada y saldo debitado exitosamente: tx={}, upc={}, nuevoSaldo={}",
                tx.getId(), tx.getUpc(), nuevoSaldo);
        return transaccionRepository.save(tx);
    }

    @Transactional
    public Transaccion devolver(Long idTransaccion, EstatusTransaccion estatusFinal, ResultadoProveedor resultado) {
        if (estatusFinal != EstatusTransaccion.RECHAZADA && estatusFinal != EstatusTransaccion.FALLIDA) {
            throw new IllegalArgumentException("Estatus final inválido para un rechazo: " + estatusFinal);
        }
        Transaccion tx = bloquear(idTransaccion);
        if (tx.getEstatus().esFinal()) {
            return tx;
        }

        Cuenta cuenta = cuentaRepository.findByNumeroCuenta(tx.getNumeroCuenta()).orElse(null);
        if (cuenta != null) {
            tx.setSaldoAnterior(cuenta.getSaldo());
            tx.setSaldoNuevo(cuenta.getSaldo());
        }

        tx.setEstatus(estatusFinal);
        registrarRespuesta(tx, resultado);
        log.info("Operación cerrada sin cobro: tx={}, upc={}, estatus={}", tx.getId(), tx.getUpc(), estatusFinal);
        return transaccionRepository.save(tx);
    }

    @Transactional
    public Transaccion marcarPendienteConciliacion(Long idTransaccion, ResultadoProveedor resultado) {
        Transaccion tx = bloquear(idTransaccion);
        if (tx.getEstatus().esFinal()) {
            return tx;
        }
        tx.setEstatus(EstatusTransaccion.PENDIENTE_CONCILIACION);
        tx.setCodigoRespuesta(resultado.codigo());
        tx.setMensajeRespuesta(resultado.texto());
        log.warn("Transaccion pendiente de conciliacion: tx={}, upc={}, motivo={}",
                tx.getId(), tx.getUpc(), resultado.codigo());
        return transaccionRepository.save(tx);
    }

    @Transactional
    public Transaccion registrarIntentoConciliacion(Long idTransaccion, ResultadoProveedor resultado) {
        Transaccion tx = bloquear(idTransaccion);
        if (tx.getEstatus().esFinal()) {
            return tx;
        }
        tx.setEstatus(EstatusTransaccion.PENDIENTE_CONCILIACION);
        tx.setIntentosConciliacion(tx.getIntentosConciliacion() + 1);
        tx.setCodigoRespuesta(resultado.codigo());
        tx.setMensajeRespuesta(resultado.texto());
        return transaccionRepository.save(tx);
    }

    private Transaccion bloquear(Long idTransaccion) {
        return transaccionRepository.findByIdForUpdate(idTransaccion)
                .orElseThrow(() -> new ResourceNotFoundException("Transaccion no encontrada"));
    }

    private static void registrarRespuesta(Transaccion tx, ResultadoProveedor resultado) {
        tx.setCodigoRespuesta(resultado.codigo());
        tx.setMensajeRespuesta(resultado.texto());
        tx.setIdTxGestoPago(resultado.idTx());
        tx.setNumAutorizacion(resultado.numAutorizacion());
    }
}