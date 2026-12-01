package com.proyecto.servicios.entity.transaccion;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Entity
@Table(name = "transacciones",
        indexes = {
                @Index(name = "idx_tx_upc", columnList = "upc"),
                @Index(name = "idx_tx_cuenta", columnList = "numero_cuenta"),
                @Index(name = "idx_tx_estatus", columnList = "estatus"),
                @Index(name = "idx_tx_huella", columnList = "numero_cuenta,huella_solicitud,fecha_creacion")
        },
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_tx_cuenta_clave", columnNames = {"numero_cuenta", "clave_idempotencia"})
        })
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Transaccion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "numero_cuenta", nullable = false, length = 50)
    private String numeroCuenta;

    @Column(nullable = false, unique = true, length = 100)
    private String upc;

    @Column(name = "clave_idempotencia", length = 64)
    private String claveIdempotencia;

    @Column(name = "huella_solicitud", length = 64)
    private String huellaSolicitud;

    @Column(name = "id_producto", nullable = false, length = 50)
    private String idProducto;

    @Column(name = "id_servicio", nullable = false, length = 50)
    private String idServicio;

    @Column(name = "nombre_producto", length = 150)
    private String nombreProducto;

    @Column(length = 50)
    private String telefono;

    @Column(length = 100)
    private String referencia;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal monto;

    @Column(name = "saldo_anterior", precision = 15, scale = 2)
    private BigDecimal saldoAnterior;

    @Column(name = "saldo_nuevo", precision = 15, scale = 2)
    private BigDecimal saldoNuevo;

    @Column(name = "payload_enviado", columnDefinition = "TEXT")
    private String payloadEnviado;

    @Column(name = "id_tx_gestopago", length = 100)
    private String idTxGestoPago;

    @Column(name = "num_autorizacion", length = 100)
    private String numAutorizacion;

    @Column(name = "codigo_respuesta", length = 20)
    private String codigoRespuesta;

    @Column(name = "mensaje_respuesta", columnDefinition = "TEXT")
    private String mensajeRespuesta;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private EstatusTransaccion estatus;

    @Column(name = "intentos_conciliacion", nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private Integer intentosConciliacion = 0;

    @Column(name = "fecha_creacion", nullable = false, updatable = false)
    private LocalDateTime fechaCreacion;

    @Column(name = "fecha_actualizacion")
    private LocalDateTime fechaActualizacion;

    private static final ZoneId ZONA_MX = ZoneId.of("America/Mexico_City");

    @PrePersist
    protected void onCreate() {
        LocalDateTime ahoraMx = LocalDateTime.now(ZONA_MX);
        if (this.fechaCreacion == null) {
            this.fechaCreacion = ahoraMx;
        }
        this.fechaActualizacion = ahoraMx;
    }

    @PreUpdate
    protected void onUpdate() {
        this.fechaActualizacion = LocalDateTime.now(ZONA_MX);
    }
}
