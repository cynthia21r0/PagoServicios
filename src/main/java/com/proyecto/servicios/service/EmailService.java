package com.proyecto.servicios.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public interface EmailService {
    void enviarCodigoOtp(String destinatario, String codigoOtp);

    void enviarCorreoTransaccionFallida(
            String destinatario,
            String numeroCuenta,
            String producto,
            String referencia,
            BigDecimal monto,
            Long folio,
            String upc,
            String estatus,
            String motivo,
            String codigoProveedor,
            LocalDateTime fecha);
}
