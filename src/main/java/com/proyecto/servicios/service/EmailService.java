package com.proyecto.servicios.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public interface EmailService {

    void enviarCodigoOtp(String destinatario, String codigoOtp);

    void enviarCorreoTransaccion(DetalleCorreoTransaccion detalle);

    record DetalleCorreoTransaccion(
            String destinatario,
            boolean exitosa,
            String estado,
            String mensaje,
            String servicio,
            String producto,
            String urlLogo,
            String destinoReferencia,
            String cuentaOrigen,
            LocalDateTime fecha,
            String codigoRespuesta,
            BigDecimal monto,
            BigDecimal saldoEnCuenta,
            String upc,
            Long folio,
            String numAutorizacion,
            String leyendaAclaraciones
    ) {
    }
}
