package com.proyecto.servicios.config.security;

import com.proyecto.servicios.security.jwt.JwtAuthoritiesConverter;
import com.proyecto.servicios.security.jwt.JwtValidator;
import com.proyecto.servicios.security.jwt.KeycloakJwtDecoder;
import com.proyecto.servicios.security.jwt.TokenValidationException;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collection;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final CustomUserDetailsService customUserDetailsService;
    private final JwtValidator jwtValidator;
    private final KeycloakJwtDecoder jwtDecoder;
    private final JwtAuthoritiesConverter authoritiesConverter;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        String jwt = extraerJwt(request);
        Claims claims = decodificarClaims(jwt);

        if (claims != null && SecurityContextHolder.getContext().getAuthentication() == null
                && !procesarAutenticacion(claims, jwt, request, response)) {
            return;
        }
        filterChain.doFilter(request, response);
    }

    private String extraerJwt(HttpServletRequest request) {
        String authorizationHeader = request.getHeader("Authorization");
        if (authorizationHeader != null && authorizationHeader.startsWith(BEARER_PREFIX)) {
            return authorizationHeader.substring(BEARER_PREFIX.length());
        }
        return null;
    }

    private Claims decodificarClaims(String jwt) {
        if (jwt == null) {
            return null;
        }
        try {
            return jwtDecoder.decodeClaims(jwt);
        } catch (TokenValidationException e) {
            log.debug("JWT rechazado: {}", e.getMessage());
            return null;
        }
    }

    private boolean procesarAutenticacion(Claims claims, String jwt, HttpServletRequest request,
                                          HttpServletResponse response) throws IOException {
        if (JwtUtil.TYPE_PRE_AUTH.equals(claims.get(JwtUtil.CLAIM_TYPE, String.class))) {
            return true;
        }
        if (claims.get(JwtUtil.CLAIM_CLIENT_ID, String.class) != null) {
            autenticarCliente(claims, request);
            return true;
        }
        return intentarAutenticarUsuario(claims, jwt, request.getHeader("X-Device-Id"), request, response);
    }

    private boolean intentarAutenticarUsuario(Claims claims, String jwt, String headerDeviceId,
                                              HttpServletRequest request, HttpServletResponse response) throws IOException {
        try {
            autenticarUsuario(claims, jwt, headerDeviceId, request);
        } catch (TokenValidationException e) {
            log.warn("[ACCESO DENEGADO JWT] Motivo: {}", e.getMessage());
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"mensaje\":\"" + e.getMessage() + "\",\"status\":401,\"codigo\":401}");
            return false;
        } catch (Exception e) {
            log.debug("No fue posible autenticar con el JWT: {}", e.getMessage());
        }
        return true;
    }

    private void autenticarCliente(Claims claims, HttpServletRequest request) {
        Collection<GrantedAuthority> authorities = authoritiesConverter.convert(claims);
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(claims.getSubject(), null, authorities);
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    private void autenticarUsuario(Claims claims, String jwt, String headerDeviceId, HttpServletRequest request) {
        UserDetails userDetails = customUserDetailsService.loadUserByUsername(claims.getSubject());
        if (jwtValidator.validate(jwt, userDetails, headerDeviceId)) {
            Collection<GrantedAuthority> authorities = authoritiesConverter.convert(claims);
            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    userDetails, null, authorities.isEmpty() ? userDetails.getAuthorities() : authorities);
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
        }
    }
}
