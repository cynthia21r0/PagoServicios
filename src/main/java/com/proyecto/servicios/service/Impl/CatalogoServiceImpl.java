package com.proyecto.servicios.service.Impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proyecto.servicios.entity.gestopago.CatalogoProducto;
import com.proyecto.servicios.service.CatalogoService;
import com.proyecto.servicios.util.LogoServicioResolver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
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

    private final List<CatalogoProducto> catalogo;

    @Autowired
    public CatalogoServiceImpl(ObjectMapper objectMapper) {
        this(cargarDesdeJson(objectMapper, RUTA_CATALOGO_JSON));
    }

    public CatalogoServiceImpl(List<CatalogoProducto> productos) {
        this.catalogo = productos == null ? Collections.emptyList() : Collections.unmodifiableList(productos);
    }

    @Override
    public List<CatalogoProducto> obtenerCatalogo() {
        return catalogo;
    }

    @Override
    public Optional<CatalogoProducto> buscarPorProductoYServicio(String idProducto, String idServicio) {
        if (idProducto == null || idServicio == null) {
            return Optional.empty();
        }
        String prod = idProducto.trim();
        String serv = idServicio.trim();
        return catalogo.stream()
                .filter(p -> Objects.equals(prod, normalizar(p.getIdProducto()))
                        && Objects.equals(serv, normalizar(p.getIdServicio())))
                .findFirst();
    }

    @Override
    public Optional<CatalogoProducto> buscarPorIdServicio(String idServicio) {
        if (idServicio == null) {
            return Optional.empty();
        }
        String serv = idServicio.trim();
        return catalogo.stream()
                .filter(p -> Objects.equals(serv, normalizar(p.getIdServicio())))
                .findFirst();
    }

    private static List<CatalogoProducto> cargarDesdeJson(ObjectMapper objectMapper, String ruta) {
        ClassPathResource resource = new ClassPathResource(ruta);
        try (InputStream is = resource.getInputStream()) {
            List<CatalogoProducto> lista = objectMapper.readValue(is, new TypeReference<>() {});
            for (CatalogoProducto prod : lista) {
                if (prod.getUrlLogo() == null || prod.getUrlLogo().isBlank()) {
                    prod.setUrlLogo(LogoServicioResolver.resolverLogo(prod.getIdServicio()));
                }
            }
            log.info("Catalogo de productos cargado desde JSON local '{}' ({} productos)", ruta, lista.size());
            return lista;
        } catch (IOException ex) {
            throw new IllegalStateException("No fue posible cargar el catalogo de productos desde " + ruta, ex);
        }
    }

    private static String normalizar(String valor) {
        return valor == null ? null : valor.trim();
    }
}
