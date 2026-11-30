package com.proyecto.servicios.util;

public final class LogoServicioResolver {

    private LogoServicioResolver() {
        throw new UnsupportedOperationException();
    }

    public static String resolverLogo(String idServicio) {
        if (idServicio == null || idServicio.isBlank()) {
            return "/gestopago/logo/79";
        }
        return "/gestopago/logo/" + idServicio.trim();
    }
}
