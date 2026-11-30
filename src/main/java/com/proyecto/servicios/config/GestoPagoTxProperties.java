package com.proyecto.servicios.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;

@Validated
@Component
@ConfigurationProperties(prefix = "gestopago.tx")
public class GestoPagoTxProperties {

    @NotBlank
    private String unidad;

    @NotBlank
    private String apiKey;

    @NotNull
    @DecimalMin("0.01")
    private BigDecimal montoMinimo = new BigDecimal("1.00");

    @NotNull
    @DecimalMin("0.01")
    private BigDecimal montoMaximo = new BigDecimal("10000.00");

    @Min(0)
    private int ventanaDuplicadoSegundos = 60;

    private Set<String> codigosPendientes = new HashSet<>();

    private boolean mockSandbox = false;

    @Valid
    private Conciliacion conciliacion = new Conciliacion();

    public String getUnidad() {
        return unidad;
    }

    public void setUnidad(String unidad) {
        this.unidad = unidad;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public BigDecimal getMontoMinimo() {
        return montoMinimo;
    }

    public void setMontoMinimo(BigDecimal montoMinimo) {
        this.montoMinimo = montoMinimo;
    }

    public BigDecimal getMontoMaximo() {
        return montoMaximo;
    }

    public void setMontoMaximo(BigDecimal montoMaximo) {
        this.montoMaximo = montoMaximo;
    }

    public int getVentanaDuplicadoSegundos() {
        return ventanaDuplicadoSegundos;
    }

    public void setVentanaDuplicadoSegundos(int ventanaDuplicadoSegundos) {
        this.ventanaDuplicadoSegundos = ventanaDuplicadoSegundos;
    }

    public Set<String> getCodigosPendientes() {
        return codigosPendientes;
    }

    public void setCodigosPendientes(Set<String> codigosPendientes) {
        this.codigosPendientes = codigosPendientes;
    }

    public boolean isMockSandbox() {
        return mockSandbox;
    }

    public void setMockSandbox(boolean mockSandbox) {
        this.mockSandbox = mockSandbox;
    }

    public Conciliacion getConciliacion() {
        return conciliacion;
    }

    public void setConciliacion(Conciliacion conciliacion) {
        this.conciliacion = conciliacion;
    }

    public static class Conciliacion {
        private boolean habilitada = true;
        @Min(1)
        private int esperaMinutos = 5;
        @Min(1)
        private int maxIntentos = 5;
        private boolean reenvioMismoUpc = false;

        public boolean isHabilitada() {
            return habilitada;
        }

        public void setHabilitada(boolean habilitada) {
            this.habilitada = habilitada;
        }

        public int getEsperaMinutos() {
            return esperaMinutos;
        }

        public void setEsperaMinutos(int esperaMinutos) {
            this.esperaMinutos = esperaMinutos;
        }

        public int getMaxIntentos() {
            return maxIntentos;
        }

        public void setMaxIntentos(int maxIntentos) {
            this.maxIntentos = maxIntentos;
        }

        public boolean isReenvioMismoUpc() {
            return reenvioMismoUpc;
        }

        public void setReenvioMismoUpc(boolean reenvioMismoUpc) {
            this.reenvioMismoUpc = reenvioMismoUpc;
        }
    }

    @Override
    public String toString() {
        return "GestoPagoTxProperties[unidad=" + unidad + ", apiKey=***]";
    }
}
