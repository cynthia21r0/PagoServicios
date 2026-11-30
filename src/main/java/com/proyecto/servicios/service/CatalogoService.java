package com.proyecto.servicios.service;

import com.proyecto.servicios.entity.gestopago.CatalogoProducto;

import java.util.List;
import java.util.Optional;

public interface CatalogoService {

    List<CatalogoProducto> obtenerCatalogo();

    Optional<CatalogoProducto> buscarPorProductoYServicio(String idProducto, String idServicio);

    Optional<CatalogoProducto> buscarPorIdServicio(String idServicio);
}
