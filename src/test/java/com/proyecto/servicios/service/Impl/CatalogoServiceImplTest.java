package com.proyecto.servicios.service.Impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.proyecto.servicios.entity.gestopago.CatalogoProducto;
import com.proyecto.servicios.repository.gestopago.CatalogoProductoRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Pruebas de CatalogoServiceImpl (MongoDB Atlas poblado desde JSON)")
class CatalogoServiceImplTest {

    @Mock
    private CatalogoProductoRepository catalogoProductoRepository;

    @Test
    @DisplayName("sincronizarJsonEnMongo borra el catalogo anterior e inserta los 101 productos del JSON")
    void sincronizarJsonEnMongo_reemplazaCon101Productos() {
        CatalogoServiceImpl servicio = new CatalogoServiceImpl(catalogoProductoRepository, new ObjectMapper());

        servicio.sincronizarJsonEnMongo();

        verify(catalogoProductoRepository, times(1)).deleteAll();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<CatalogoProducto>> captor = ArgumentCaptor.forClass(List.class);
        verify(catalogoProductoRepository, times(1)).saveAll(captor.capture());

        List<CatalogoProducto> guardados = captor.getValue();
        assertEquals(101, guardados.size());
        assertEquals("ABIB", guardados.get(0).getServicio());
        assertEquals("ABIB 100", guardados.get(0).getNombreProducto());
        assertEquals("14302", guardados.get(0).getIdProducto());
    }

    @Test
    @DisplayName("obtenerCatalogo consulta MongoDB")
    void obtenerCatalogo_consultaMongo() {
        CatalogoProducto doc = new CatalogoProducto();
        doc.setServicio("ABIB");
        doc.setNombreProducto("ABIB 100");
        doc.setIdServicio("2284");
        doc.setUrlLogo("/gestopago/logo/2284");
        when(catalogoProductoRepository.findAll()).thenReturn(List.of(doc));

        CatalogoServiceImpl servicio = new CatalogoServiceImpl(catalogoProductoRepository, new ObjectMapper());
        List<CatalogoProducto> catalogo = servicio.obtenerCatalogo();

        assertEquals(1, catalogo.size());
        assertEquals("ABIB 100", catalogo.get(0).getNombreProducto());
        verify(catalogoProductoRepository).findAll();
    }

    @Test
    @DisplayName("obtenerCatalogo usa respaldo JSON si MongoDB falla")
    void obtenerCatalogo_respaldoJsonSiFallaMongo() {
        when(catalogoProductoRepository.findAll()).thenThrow(new RuntimeException("Mongo caido"));

        CatalogoServiceImpl servicio = new CatalogoServiceImpl(catalogoProductoRepository, new ObjectMapper());
        List<CatalogoProducto> catalogo = servicio.obtenerCatalogo();

        assertEquals(101, catalogo.size());
    }

    @Test
    @DisplayName("buscarPorProductoYServicio consulta MongoDB")
    void buscarPorProductoYServicio_consultaMongo() {
        CatalogoProducto doc = new CatalogoProducto();
        doc.setIdProducto("14302");
        doc.setIdServicio("2284");
        doc.setNombreProducto("ABIB 100");
        when(catalogoProductoRepository.findByIdProductoAndIdServicio("14302", "2284"))
                .thenReturn(Optional.of(doc));

        CatalogoServiceImpl servicio = new CatalogoServiceImpl(catalogoProductoRepository, new ObjectMapper());
        Optional<CatalogoProducto> encontrado = servicio.buscarPorProductoYServicio("14302", "2284");

        assertTrue(encontrado.isPresent());
        assertEquals("ABIB 100", encontrado.get().getNombreProducto());
    }
}
