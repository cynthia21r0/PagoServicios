package com.proyecto.servicios.entity.gestopago;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CatalogoProducto {

    private String id;

    private String servicio;
    private String nombreProducto;
    private String idServicio;
    private String idProducto;
    private String idCatTipoServicio;
    private String tipoFront;
    private String hasDigitoVerificador;
    private String precio;
    private String showAyuda;
    private String tipoReferencia;
    private String legend;
    private String urlLogo;
}