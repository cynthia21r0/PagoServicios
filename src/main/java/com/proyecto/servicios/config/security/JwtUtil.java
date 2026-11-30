package com.proyecto.servicios.config.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import java.security.Key;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@Component
public class JwtUtil {

    public static final String CLAIM_TYPE = "type";
    public static final String TYPE_PRE_AUTH = "PRE_AUTH";
    public static final String CLAIM_CLIENT_ID = "client_id";
    public static final long CLIENT_TOKEN_TTL_SECONDS = 7200L;

    private static final String CLAIM_DEVICE_ID = "deviceId";
    private static final String CLAIM_SESSION_ID = "sessionId";
    private static final long PRE_AUTH_TTL_SECONDS = 5 * 60L;
    private static final long USER_TOKEN_TTL_SECONDS = 10 * 60 * 60L;

    private final Key key;

    public JwtUtil(@Value("${app.jwt.secret}") String secretBase64) {
        this.key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secretBase64));
    }

    public String extractUsername(String token) {
        return extractClaim(token, Claims::getSubject);
    }

    public Instant extractExpiration(String token) {
        return extractClaim(token, claims -> Instant.ofEpochSecond(claims.get(Claims.EXPIRATION, Number.class).longValue()));
    }

    public <T> T extractClaim(String token, Function<Claims, T> claimsResolver) {
        final Claims claims = extractAllClaims(token);
        return claimsResolver.apply(claims);
    }

    private Claims extractAllClaims(String token) {
        return Jwts.parserBuilder().setSigningKey(key).build().parseClaimsJws(token).getBody();
    }

    private Boolean isTokenExpired(String token) {
        return extractExpiration(token).isBefore(Instant.now());
    }

    public String generateToken(String username) {
        Map<String, Object> claims = new HashMap<>();
        return createToken(claims, username);
    }

    public String generateToken(String username, String sessionId, String deviceId) {
        return generateToken(username, sessionId, deviceId, "CLIENTE");
    }

    public String generateToken(String username, String sessionId, String deviceId, String rol) {
        Map<String, Object> claims = new HashMap<>();
        claims.put(CLAIM_SESSION_ID, sessionId);
        claims.put(CLAIM_DEVICE_ID, deviceId);
        List<String> roles = "ADMIN".equalsIgnoreCase(rol)
                ? List.of("ROLE_ADMIN", "ROLE_USER", "ROLE_CLIENTE")
                : List.of("ROLE_USER", "ROLE_CLIENTE");
        claims.put("roles", roles);
        claims.put("scope", List.of("SCOPE_READ", "SCOPE_WRITE"));
        claims.put("cognito:groups", List.of("ClientesFintech"));
        return createToken(claims, username);
    }

    public String generateClientToken(String clientId, List<String> scopes) {
        Map<String, Object> claims = new HashMap<>();
        claims.put(CLAIM_CLIENT_ID, clientId);
        claims.put("scope", scopes.stream().map(s -> "SCOPE_" + s).toList());
        return firmarToken(claims, "client:" + clientId, CLIENT_TOKEN_TTL_SECONDS);
    }

    public String generatePreAuthToken(String username, String deviceId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put(CLAIM_TYPE, TYPE_PRE_AUTH);
        claims.put(CLAIM_DEVICE_ID, deviceId);
        return firmarToken(claims, username, PRE_AUTH_TTL_SECONDS);
    }

    public boolean isValidPreAuthToken(String token, String username) {
        if (token == null || token.isBlank()) {
            return false;
        }
        try {
            Claims claims = extractAllClaims(token);
            return TYPE_PRE_AUTH.equals(claims.get(CLAIM_TYPE, String.class))
                    && username != null && username.equalsIgnoreCase(claims.getSubject());
        } catch (Exception e) {
            return false;
        }
    }

    public String extractSessionId(String token) {
        return extractClaim(token, claims -> claims.get(CLAIM_SESSION_ID, String.class));
    }

    public String extractDeviceId(String token) {
        return extractClaim(token, claims -> claims.get(CLAIM_DEVICE_ID, String.class));
    }

    private String createToken(Map<String, Object> claims, String subject) {
        return firmarToken(claims, subject, USER_TOKEN_TTL_SECONDS);
    }

    private String firmarToken(Map<String, Object> claims, String subject, long ttlSeconds) {
        Instant now = Instant.now();
        claims.put(Claims.ISSUED_AT, now.getEpochSecond());
        claims.put(Claims.EXPIRATION, now.plusSeconds(ttlSeconds).getEpochSecond());
        return Jwts.builder().setClaims(claims).setSubject(subject).signWith(key).compact();
    }

    public Boolean validateToken(String token, UserDetails userDetails) {
        final String username = extractUsername(token);
        return (username.equals(userDetails.getUsername()) && !isTokenExpired(token));
    }
}
