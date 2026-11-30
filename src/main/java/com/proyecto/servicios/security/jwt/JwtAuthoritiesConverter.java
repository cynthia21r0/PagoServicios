package com.proyecto.servicios.security.jwt;

import io.jsonwebtoken.Claims;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Component
public class JwtAuthoritiesConverter implements Converter<Claims, Collection<GrantedAuthority>> {

    private static final String ROLE_PREFIX = "ROLE_";
    private static final String SCOPE_PREFIX = "SCOPE_";
    private static final String REALM_ACCESS_CLAIM = "realm_access";
    private static final String ROLES_CLAIM = "roles";
    private static final String SCOPE_CLAIM = "scope";

    @Override
    @SuppressWarnings("unchecked")
    public Collection<GrantedAuthority> convert(Claims claims) {
        Set<GrantedAuthority> authorities = new HashSet<>();

        if (claims == null) {
            return authorities;
        }

        Object rolesObj = claims.get(ROLES_CLAIM);
        if (rolesObj instanceof List<?> list) {
            list.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .map(this::formatearRol)
                    .forEach(authorities::add);
        }

        Object scopeObj = claims.get(SCOPE_CLAIM);
        if (scopeObj instanceof List<?> list) {
            list.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .map(this::formatearScope)
                    .forEach(authorities::add);
        } else if (scopeObj instanceof String scopeStr) {
            Arrays.stream(scopeStr.split(" "))
                    .filter(s -> !s.isBlank())
                    .map(this::formatearScope)
                    .forEach(authorities::add);
        }

        Object realmAccessObj = claims.get(REALM_ACCESS_CLAIM);
        if (realmAccessObj instanceof Map<?, ?> realmAccess) {
            Object realmRoles = realmAccess.get(ROLES_CLAIM);
            if (realmRoles instanceof List<?> list) {
                list.stream()
                        .filter(String.class::isInstance)
                        .map(String.class::cast)
                        .map(this::formatearRol)
                        .forEach(authorities::add);
            }
        }

        return authorities;
    }

    private GrantedAuthority formatearScope(String scope) {
        String valor = scope.startsWith(SCOPE_PREFIX) ? scope : SCOPE_PREFIX + scope.toUpperCase();
        return new SimpleGrantedAuthority(valor);
    }

    private GrantedAuthority formatearRol(String rol) {
        String rolLimpio = rol.toUpperCase().trim();
        if (!rolLimpio.startsWith(ROLE_PREFIX)) {
            rolLimpio = ROLE_PREFIX + rolLimpio;
        }
        return new SimpleGrantedAuthority(rolLimpio);
    }
}
