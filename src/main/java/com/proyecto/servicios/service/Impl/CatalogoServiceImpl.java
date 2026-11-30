package com.proyecto.servicios.service.Impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proyecto.servicios.entity.gestopago.CatalogoProducto;
import com.proyecto.servicios.repository.gestopago.CatalogoProductoRepository;
import com.proyecto.servicios.service.CatalogoService;
import com.proyecto.servicios.util.LogoServicioResolver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
@Slf4j
public class CatalogoServiceImpl implements CatalogoService {

    private static final String RUTA_CATALOGO_JSON = "catalogo_productos.json";

    private final CatalogoProductoRepository catalogoProductoRepository;
    private final List<CatalogoProducto> catalogoJsonRespaldo;

    @Autowired
    public CatalogoServiceImpl(CatalogoProductoRepository catalogoProductoRepository,
                               ObjectMapper objectMapper) {
        this(catalogoProductoRepository, leerDesdeJson(objectMapper, RUTA_CATALOGO_JSON));
    }

    public CatalogoServiceImpl(CatalogoProductoRepository catalogoProductoRepository,
                               List<CatalogoProducto> catalogoJsonRespaldo) {
        this.catalogoProductoRepository = catalogoProductoRepository;
        this.catalogoJsonRespaldo = catalogoJsonRespaldo == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(catalogoJsonRespaldo);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void poblarCatalogoEnMongoAlInicio() {
        sincronizarJsonEnMongo();
    }

    public void sincronizarJsonEnMongo() {
        if (catalogoJsonRespaldo.isEmpty()) {
            log.warn("El archivo {} no contiene productos para cargar en MongoDB", RUTA_CATALOGO_JSON);
            return;
        }
        try {
            catalogoProductoRepository.deleteAll();
            catalogoProductoRepository.saveAll(catalogoJsonRespaldo);
            log.info("Catalogo cargado en MongoDB desde '{}' ({} productos)",
                    RUTA_CATALOGO_JSON, catalogoJsonRespaldo.size());
        } catch (Exception ex) {
            log.error("No fue posible sincronizar '{}' en MongoDB: {}", RUTA_CATALOGO_JSON, ex.getMessage());
        }
    }

    @Override
    public List<CatalogoProducto> obtenerCatalogo() {
        try {
            List<CatalogoProducto> lista = catalogoProductoRepository.findAll();
            if (lista.isEmpty() && !catalogoJsonRespaldo.isEmpty()) {
                sincronizarJsonEnMongo();
                lista = catalogoProductoRepository.findAll();
            }
            boolean huboCambios = false;
            for (CatalogoProducto prod : lista) {
                if (prod.getUrlLogo() == null || prod.getUrlLogo().isBlank()) {
                    prod.setUrlLogo(LogoServicioResolver.resolverLogo(prod.getIdServicio()));
                    huboCambios = true;
                }
            }
            if (huboCambios) {
                catalogoProductoRepository.saveAll(lista);
            }
            return lista;
        } catch (Exception ex) {
            log.warn("No se pudo leer catalogo desde MongoDB ({}); usando respaldo JSON local", ex.getMessage());
            return catalogoJsonRespaldo;
        }
    }

    @Override
    public Optional<CatalogoProducto> buscarPorProductoYServicio(String idProducto, String idServicio) {
        if (idProducto == null || idServicio == null) {
            return Optional.empty();
        }
        String prod = idProducto.trim();
        String serv = idServicio.trim();
        try {
            return catalogoProductoRepository.findByIdProductoAndIdServicio(prod, serv);
        } catch (Exception ex) {
            log.warn("Error consultando producto en MongoDB ({}); buscando en respaldo JSON local", ex.getMessage());
            return catalogoJsonRespaldo.stream()
                    .filter(p -> Objects.equals(prod, normalizar(p.getIdProducto()))
                            && Objects.equals(serv, normalizar(p.getIdServicio())))
                    .findFirst();
        }
    }

    @Override
    public Optional<CatalogoProducto> buscarPorIdServicio(String idServicio) {
        if (idServicio == null) {
            return Optional.empty();
        }
        String serv = idServicio.trim();
        try {
            return catalogoProductoRepository.findFirstByIdServicio(serv);
        } catch (Exception ex) {
            log.warn("Error consultando servicio en MongoDB ({}); buscando en respaldo JSON local", ex.getMessage());
            return catalogoJsonRespaldo.stream()
                    .filter(p -> Objects.equals(serv, normalizar(p.getIdServicio())))
                    .findFirst();
        }
    }

    private static List<CatalogoProducto> leerDesdeJson(ObjectMapper objectMapper, String ruta) {
        ClassPathResource resource = new ClassPathResource(ruta);
        try (InputStream is = resource.getInputStream()) {
            List<CatalogoProducto> lista = objectMapper.readValue(is, new TypeReference<>() {});
            for (CatalogoProducto prod : lista) {
                if (prod.getUrlLogo() == null || prod.getUrlLogo().isBlank()) {
                    prod.setUrlLogo(LogoServicioResolver.resolverLogo(prod.getIdServicio()));
                }
            }
            return lista;
        } catch (IOException ex) {
            throw new IllegalStateException("No fue posible leer el catalogo de productos desde " + ruta, ex);
        }
    }

    private static String normalizar(String valor) {
        return valor == null ? null : valor.trim();
    }
}
