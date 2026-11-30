package com.proyecto.servicios.service.Impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.proyecto.servicios.entity.gestopago.CatalogoProducto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Pruebas de CatalogoServiceImpl (catalogo JSON local)")
class CatalogoServiceImplTest {

    @Test
    @DisplayName("Carga el catalogo completo desde catalogo_productos.json")
    void cargarDesdeJsonLocal() {
        CatalogoServiceImpl servicio = new CatalogoServiceImpl(new ObjectMapper());

        List<CatalogoProducto> catalogo = servicio.obtenerCatalogo();

        assertNotNull(catalogo);
        assertEquals(101, catalogo.size());
        assertEquals("ABIB", catalogo.get(0).getServicio());
        assertEquals("ABIB 100", catalogo.get(0).getNombreProducto());
        assertEquals("14302", catalogo.get(0).getIdProducto());
        assertEquals("2284", catalogo.get(0).getIdServicio());
        assertNotNull(catalogo.get(0).getLegend());
    }

    @Test
    @DisplayName("buscarPorProductoYServicio encuentra productos del JSON local")
    void buscarPorProductoYServicio() {
        CatalogoServiceImpl servicio = new CatalogoServiceImpl(new ObjectMapper());

        Optional<CatalogoProducto> encontrado = servicio.buscarPorProductoYServicio("14302", "2284");
        assertTrue(encontrado.isPresent());
        assertEquals("ABIB 100", encontrado.get().getNombreProducto());

        assertTrue(servicio.buscarPorProductoYServicio("999999", "999999").isEmpty());
    }

    @Test
    @DisplayName("buscarPorIdServicio devuelve un producto del servicio solicitado")
    void buscarPorIdServicio() {
        CatalogoServiceImpl servicio = new CatalogoServiceImpl(new ObjectMapper());

        Optional<CatalogoProducto> encontrado = servicio.buscarPorIdServicio("115");
        assertTrue(encontrado.isPresent());
        assertEquals("AT-T", encontrado.get().getServicio());
    }
}
