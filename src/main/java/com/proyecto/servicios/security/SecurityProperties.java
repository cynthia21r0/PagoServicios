package com.proyecto.servicios.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

@Configuration
@ConfigurationProperties(prefix = "app.security")
public class SecurityProperties {

    private List<String> publicPaths = new ArrayList<>(List.of(
            "/",
            "/auth/login",
            "/auth/registro",
            "/auth/verificar-correo",
            "/auth/verificar-curp",
            "/auth/verificar-rfc",
            "/auth/password/solicitar-recuperacion",
            "/auth/password/restablecer",
            "/auth/2fa/validar",
            "/auth/login-biometrico",
            "/swagger-ui/**",
            "/v3/api-docs/**",
            "/error"
    ));

    private boolean enableSingleSession = true;
    private long sessionTimeoutMinutes = 120;

    public List<String> getPublicPaths() {
        return publicPaths;
    }

    public void setPublicPaths(List<String> publicPaths) {
        this.publicPaths = publicPaths;
    }

    public boolean isEnableSingleSession() {
        return enableSingleSession;
    }

    public void setEnableSingleSession(boolean enableSingleSession) {
        this.enableSingleSession = enableSingleSession;
    }

    public long getSessionTimeoutMinutes() {
        return sessionTimeoutMinutes;
    }

    public void setSessionTimeoutMinutes(long sessionTimeoutMinutes) {
        this.sessionTimeoutMinutes = sessionTimeoutMinutes;
    }
}
