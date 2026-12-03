package com.proyecto.servicios.service.Impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proyecto.servicios.entity.gestopago.CatalogoProducto;
import com.proyecto.servicios.repository.gestopago.CatalogoProductoRepository;
import com.proyecto.servicios.service.CatalogoService;
import com.proyecto.servicios.util.LogoServicioResolver;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Service
@Slf4j
public class CatalogoServiceImpl implements CatalogoService {

    private static final String RUTA_CATALOGO_JSON = "catalogo_productos.json";
    private static final List<String> COLECCIONES_CATALOGO = List.of("cat_products", "catalogo_productos");
    private static final long CACHE_TTL_MS = 10L * 60L * 1000L;

    private final CatalogoProductoRepository catalogoProductoRepository;
    private final MongoTemplate mongoTemplate;
    private final List<CatalogoProducto> catalogoJsonRespaldo;
    private volatile List<CatalogoProducto> cacheCatalogo = Collections.emptyList();
    private volatile long cacheExpiraEnMs = 0L;

    @Autowired
    public CatalogoServiceImpl(CatalogoProductoRepository catalogoProductoRepository,
                               ObjectMapper objectMapper,
                               @Nullable MongoTemplate mongoTemplate) {
        this(catalogoProductoRepository, leerDesdeJson(objectMapper, RUTA_CATALOGO_JSON), mongoTemplate);
    }

    public CatalogoServiceImpl(CatalogoProductoRepository catalogoProductoRepository,
                               ObjectMapper objectMapper) {
        this(catalogoProductoRepository, leerDesdeJson(objectMapper, RUTA_CATALOGO_JSON), null);
    }

    public CatalogoServiceImpl(CatalogoProductoRepository catalogoProductoRepository,
                               List<CatalogoProducto> catalogoJsonRespaldo) {
        this(catalogoProductoRepository, catalogoJsonRespaldo, null);
    }

    public CatalogoServiceImpl(CatalogoProductoRepository catalogoProductoRepository,
                               List<CatalogoProducto> catalogoJsonRespaldo,
                               @Nullable MongoTemplate mongoTemplate) {
        this.catalogoProductoRepository = catalogoProductoRepository;
        this.mongoTemplate = mongoTemplate;
        this.catalogoJsonRespaldo = catalogoJsonRespaldo == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(catalogoJsonRespaldo);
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
            if (mongoTemplate != null) {
                long ahora = System.currentTimeMillis();
                List<CatalogoProducto> enCache = cacheCatalogo;
                if (!enCache.isEmpty() && ahora < cacheExpiraEnMs) {
                    return enCache;
                }
                List<CatalogoProducto> lista = leerCatalogoDesdeColecciones();
                if (lista.isEmpty() && !catalogoJsonRespaldo.isEmpty()) {
                    log.warn("Las colecciones de catalogo en MongoDB estan vacias; usando respaldo JSON local");
                    return catalogoJsonRespaldo;
                }
                for (CatalogoProducto prod : lista) {
                    asegurarUrlLogo(prod);
                }
                List<CatalogoProducto> inmutable = Collections.unmodifiableList(lista);
                cacheCatalogo = inmutable;
                cacheExpiraEnMs = ahora + CACHE_TTL_MS;
                return inmutable;
            }

            List<CatalogoProducto> lista = catalogoProductoRepository.findAll();
            if (lista.isEmpty() && !catalogoJsonRespaldo.isEmpty()) {
                log.warn("Las colecciones de catalogo en MongoDB estan vacias; usando respaldo JSON local");
                return catalogoJsonRespaldo;
            }

            for (CatalogoProducto prod : lista) {
                asegurarUrlLogo(prod);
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
            if (mongoTemplate != null) {
                Optional<CatalogoProducto> desdeCache = buscarEnListaPorProductoYServicio(obtenerCatalogo(), prod, serv);
                if (desdeCache.isPresent()) {
                    return desdeCache;
                }
                return buscarEnColeccionesPorProductoYServicio(prod, serv);
            }
            Optional<CatalogoProducto> encontrado = catalogoProductoRepository.findByIdProductoAndIdServicio(prod, serv);
            encontrado.ifPresent(CatalogoServiceImpl::asegurarUrlLogo);
            return encontrado;
        } catch (Exception ex) {
            log.warn("Error consultando producto en MongoDB ({}); buscando en respaldo JSON local", ex.getMessage());
            return buscarEnListaPorProductoYServicio(catalogoJsonRespaldo, prod, serv);
        }
    }

    @Override
    public Optional<CatalogoProducto> buscarPorIdServicio(String idServicio) {
        if (idServicio == null) {
            return Optional.empty();
        }
        String serv = idServicio.trim();
        try {
            if (mongoTemplate != null) {
                Optional<CatalogoProducto> desdeCache = buscarEnListaPorIdServicio(obtenerCatalogo(), serv);
                if (desdeCache.isPresent()) {
                    return desdeCache;
                }
                return buscarEnColeccionesPorIdServicio(serv);
            }
            Optional<CatalogoProducto> encontrado = catalogoProductoRepository.findFirstByIdServicio(serv);
            encontrado.ifPresent(CatalogoServiceImpl::asegurarUrlLogo);
            return encontrado;
        } catch (Exception ex) {
            log.warn("Error consultando servicio en MongoDB ({}); buscando en respaldo JSON local", ex.getMessage());
            return buscarEnListaPorIdServicio(catalogoJsonRespaldo, serv);
        }
    }

    private static Optional<CatalogoProducto> buscarEnListaPorProductoYServicio(
            List<CatalogoProducto> lista, String prod, String serv) {
        return lista.stream()
                .filter(p -> Objects.equals(prod, normalizar(p.getIdProducto()))
                        && Objects.equals(serv, normalizar(p.getIdServicio())))
                .findFirst();
    }

    private static Optional<CatalogoProducto> buscarEnListaPorIdServicio(
            List<CatalogoProducto> lista, String serv) {
        return lista.stream()
                .filter(p -> Objects.equals(serv, normalizar(p.getIdServicio())))
                .findFirst();
    }

    private List<CatalogoProducto> leerCatalogoDesdeColecciones() {
        Map<String, CatalogoProducto> combinados = new LinkedHashMap<>();

        for (String coleccion : COLECCIONES_CATALOGO) {
            List<Document> docs = mongoTemplate.findAll(Document.class, coleccion);
            for (Document doc : docs) {
                if (!esActivo(doc)) {
                    continue;
                }
                CatalogoProducto producto = mapearDocumento(doc);
                if (producto == null) {
                    continue;
                }
                String clave = construirClaveUnica(producto);
                CatalogoProducto existente = combinados.get(clave);
                if (existente == null) {
                    combinados.put(clave, producto);
                } else {
                    fusionarCamposFaltantes(existente, producto);
                }
            }
        }

        List<CatalogoProducto> resultado = new ArrayList<>(combinados.values());
        resultado.sort(Comparator
                .comparing((CatalogoProducto p) -> textoOrden(p.getServicio()))
                .thenComparing(p -> textoOrden(p.getNombreProducto())));
        return resultado;
    }

    private Optional<CatalogoProducto> buscarEnColeccionesPorProductoYServicio(String idProducto, String idServicio) {
        Query query = Query.query(Criteria.where("idProducto").is(idProducto).and("idServicio").is(idServicio));
        CatalogoProducto encontrado = null;

        for (String coleccion : COLECCIONES_CATALOGO) {
            List<Document> docs = mongoTemplate.find(query, Document.class, coleccion);
            for (Document doc : docs) {
                if (!esActivo(doc)) {
                    continue;
                }
                CatalogoProducto candidato = mapearDocumento(doc);
                if (candidato == null) {
                    continue;
                }
                if (encontrado == null) {
                    encontrado = candidato;
                } else {
                    fusionarCamposFaltantes(encontrado, candidato);
                }
                break;
            }
        }

        if (encontrado != null) {
            asegurarUrlLogo(encontrado);
        }
        return Optional.ofNullable(encontrado);
    }

    private Optional<CatalogoProducto> buscarEnColeccionesPorIdServicio(String idServicio) {
        Query query = Query.query(Criteria.where("idServicio").is(idServicio));
        CatalogoProducto encontrado = null;

        for (String coleccion : COLECCIONES_CATALOGO) {
            List<Document> docs = mongoTemplate.find(query, Document.class, coleccion);
            for (Document doc : docs) {
                if (!esActivo(doc)) {
                    continue;
                }
                CatalogoProducto candidato = mapearDocumento(doc);
                if (candidato == null) {
                    continue;
                }
                if (encontrado == null) {
                    encontrado = candidato;
                } else {
                    fusionarCamposFaltantes(encontrado, candidato);
                }
                break;
            }
        }

        if (encontrado != null) {
            asegurarUrlLogo(encontrado);
        }
        return Optional.ofNullable(encontrado);
    }

    private static CatalogoProducto mapearDocumento(Document doc) {
        if (doc == null) {
            return null;
        }
        CatalogoProducto producto = new CatalogoProducto();
        producto.setId(comoTexto(doc.get("_id")));
        producto.setServicio(comoTexto(doc.get("servicio")));

        String nombreProducto = comoTexto(doc.get("nombreProducto"));
        if (esVacio(nombreProducto)) {
            nombreProducto = comoTexto(doc.get("producto"));
        }
        producto.setNombreProducto(nombreProducto);

        producto.setIdServicio(comoTexto(doc.get("idServicio")));
        producto.setIdProducto(comoTexto(doc.get("idProducto")));
        producto.setIdCatTipoServicio(comoTexto(doc.get("idCatTipoServicio")));
        producto.setTipoFront(comoTexto(doc.get("tipoFront")));
        producto.setHasDigitoVerificador(comoTexto(doc.get("hasDigitoVerificador")));
        producto.setPrecio(comoTexto(doc.get("precio")));
        producto.setShowAyuda(comoTexto(doc.get("showAyuda")));
        producto.setTipoReferencia(comoTexto(doc.get("tipoReferencia")));
        producto.setLegend(comoTexto(doc.get("legend")));
        producto.setUrlLogo(comoTexto(doc.get("urlLogo")));
        return producto;
    }

    private static boolean esActivo(Document doc) {
        if (doc == null) {
            return false;
        }
        String status = comoTexto(doc.get("status"));
        return esVacio(status) || "ACTIVE".equalsIgnoreCase(status.trim());
    }

    private static void fusionarCamposFaltantes(CatalogoProducto destino, CatalogoProducto origen) {
        if (esVacio(destino.getUrlLogo()) && !esVacio(origen.getUrlLogo())) {
            destino.setUrlLogo(origen.getUrlLogo());
        }
        if (esVacio(destino.getNombreProducto()) && !esVacio(origen.getNombreProducto())) {
            destino.setNombreProducto(origen.getNombreProducto());
        }
        if (esVacio(destino.getServicio()) && !esVacio(origen.getServicio())) {
            destino.setServicio(origen.getServicio());
        }
        if (esVacio(destino.getPrecio()) && !esVacio(origen.getPrecio())) {
            destino.setPrecio(origen.getPrecio());
        }
        if (esVacio(destino.getLegend()) && !esVacio(origen.getLegend())) {
            destino.setLegend(origen.getLegend());
        }
        if (esVacio(destino.getIdCatTipoServicio()) && !esVacio(origen.getIdCatTipoServicio())) {
            destino.setIdCatTipoServicio(origen.getIdCatTipoServicio());
        }
        if (esVacio(destino.getTipoFront()) && !esVacio(origen.getTipoFront())) {
            destino.setTipoFront(origen.getTipoFront());
        }
        if (esVacio(destino.getTipoReferencia()) && !esVacio(origen.getTipoReferencia())) {
            destino.setTipoReferencia(origen.getTipoReferencia());
        }
    }

    private static String construirClaveUnica(CatalogoProducto producto) {
        String idProducto = normalizar(producto.getIdProducto());
        String idServicio = normalizar(producto.getIdServicio());
        if (!esVacio(idProducto) || !esVacio(idServicio)) {
            return (idProducto == null ? "" : idProducto) + ":" + (idServicio == null ? "" : idServicio);
        }
        return "_id:" + producto.getId();
    }

    private static void asegurarUrlLogo(CatalogoProducto producto) {
        if (producto != null && esVacio(producto.getUrlLogo())) {
            producto.setUrlLogo(LogoServicioResolver.resolverLogo(producto.getIdServicio()));
        }
    }

    private static String comoTexto(Object valor) {
        return valor == null ? null : String.valueOf(valor).trim();
    }

    private static boolean esVacio(String valor) {
        return valor == null || valor.isBlank();
    }

    private static String textoOrden(String valor) {
        return valor == null ? "" : valor.trim().toLowerCase();
    }

    private static List<CatalogoProducto> leerDesdeJson(ObjectMapper objectMapper, String ruta) {
        ClassPathResource resource = new ClassPathResource(ruta);
        try (InputStream is = resource.getInputStream()) {
            List<CatalogoProducto> lista = objectMapper.readValue(is, new TypeReference<>() {});
            for (CatalogoProducto prod : lista) {
                asegurarUrlLogo(prod);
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
