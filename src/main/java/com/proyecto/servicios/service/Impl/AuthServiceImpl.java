package com.proyecto.servicios.service.Impl;

import com.proyecto.servicios.entity.onboarding.Usuario;
import com.proyecto.servicios.exception.ReglaNegocioException;
import com.proyecto.servicios.exception.UnauthorizedAccessException;
import com.proyecto.servicios.repository.onboarding.UsuarioRepository;
import com.proyecto.servicios.service.AuthService;
import com.proyecto.servicios.service.EmailService;
import com.proyecto.servicios.util.GoogleAuthenticatorUtil;
import com.proyecto.servicios.util.NipCryptoUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private static final ZoneId ZONA_MX = ZoneId.of("America/Mexico_City");
    private static final int OTP_EXPIRACION_MINUTOS = 3;
    private static final int OTP_ENFRIAMIENTO_SEGUNDOS = 60;
    private static final long TOTP_REPLAY_WINDOW_SECONDS = 90L;
    private static final String MSG_USUARIO_NO_ENCONTRADO = "Usuario no encontrado";

    private final UsuarioRepository usuarioRepository;
    private final EmailService emailService;
    private final SecureRandom secureRandom = new SecureRandom();
    private final ConcurrentHashMap<String, Instant> totpUsados = new ConcurrentHashMap<>();

    @Override
    @Transactional
    public String solicitarOtp(Usuario usuario) {
        if (usuario.getOtpExpiracion() != null) {
            OffsetDateTime emitido = usuario.getOtpExpiracion().minusMinutes(OTP_EXPIRACION_MINUTOS);
            if (OffsetDateTime.now(ZONA_MX).isBefore(emitido.plusSeconds(OTP_ENFRIAMIENTO_SEGUNDOS))) {
                throw new ReglaNegocioException(
                        "Espere un momento antes de solicitar un nuevo código.");
            }
        }

        int codigo = 100000 + secureRandom.nextInt(900000);
        String otp = String.valueOf(codigo);

        usuario.setOtpCode(otp);
        usuario.setOtpExpiracion(OffsetDateTime.now(ZONA_MX).plusMinutes(OTP_EXPIRACION_MINUTOS));
        usuarioRepository.save(usuario);

        log.info("[2FA OTP] Código de verificación generado para {}", usuario.getCorreo());

        try {
            emailService.enviarCodigoOtp(usuario.getCorreo(), otp);
        } catch (Exception e) {
            log.error("Error al disparar el envío de correo OTP: {}", e.getMessage());
        }

        return otp;
    }

    @Override
    @Transactional
    public boolean validarOtp(Usuario usuario, String otp) {
        if (usuario.getOtpCode() == null || usuario.getOtpExpiracion() == null) {
            return false;
        }

        if (OffsetDateTime.now(ZONA_MX).isAfter(usuario.getOtpExpiracion())) {
            limpiarOtp(usuario);
            return false;
        }

        boolean coincide = usuario.getOtpCode().equals(otp.trim());
        if (coincide) {
            limpiarOtp(usuario);
        }
        return coincide;
    }

    @Override
    public boolean validarTotpSinReutilizar(Usuario usuario, String otp) {
        if (usuario.getTotpSecret() == null || otp == null || otp.isBlank()) {
            return false;
        }
        String codigoLimpio = otp.trim();
        if (!GoogleAuthenticatorUtil.validarCodigo(usuario.getTotpSecret(), codigoLimpio)) {
            return false;
        }
        Instant ahora = Instant.now();
        totpUsados.entrySet().removeIf(entry -> ahora.isAfter(entry.getValue()));
        String llave = usuario.getCorreo().toLowerCase() + ":" + codigoLimpio;
        Instant previo = totpUsados.putIfAbsent(llave, ahora.plusSeconds(TOTP_REPLAY_WINDOW_SECONDS));
        if (previo != null) {
            log.warn("[2FA REPLAY] Intento de reutilizar código TOTP para {}", usuario.getCorreo());
            return false;
        }
        return true;
    }

    @Override
    public boolean tieneSesionActivaEnOtroDispositivo(Usuario usuario, String deviceId) {
        if (usuario.getSessionId() == null || usuario.getSessionId().isBlank()) {
            return false;
        }
        if (usuario.getSessionDeviceId() == null || usuario.getSessionDeviceId().isBlank()) {
            return true;
        }
        return deviceId == null || !usuario.getSessionDeviceId().equals(deviceId);
    }

    @Override
    @Transactional
    public void registrarNuevaSesion(Usuario usuario, String sessionId, String deviceId) {
        usuario.setSessionId(sessionId);
        usuario.setSessionDeviceId(deviceId);
        usuarioRepository.save(usuario);
        log.info("[SESION UNICA] Nueva sesión registrada para {} en dispositivo {}. SesionId: {}",
                usuario.getCorreo(), deviceId, sessionId);
    }

    @Override
    @Transactional(readOnly = true)
    public void validarSesionActiva(String correo, String sessionId, String deviceId) {
        Usuario usuario = usuarioRepository.findByCorreo(correo)
                .orElseThrow(() -> new UnauthorizedAccessException(MSG_USUARIO_NO_ENCONTRADO));

        if (!Boolean.TRUE.equals(usuario.getActivo())) {
            throw new UnauthorizedAccessException("El usuario se encuentra inactivo");
        }

        if (usuario.getSessionId() == null || usuario.getSessionId().isBlank()) {
            log.warn("[SESION CERRADA] Intento de acceso con token de sesión cerrada para {}", correo);
            throw new UnauthorizedAccessException("Tu sesión ha sido cerrada. Inicia sesión nuevamente.");
        }

        if (sessionId != null && !usuario.getSessionId().equals(sessionId)) {
            log.warn("[SESION EXPULSADA] Sesión {} revocada para {} porque se inició en otro dispositivo", sessionId, correo);
            throw new UnauthorizedAccessException("Tu sesión ha sido cerrada porque se inició sesión en otro dispositivo");
        }

        if (deviceId != null && usuario.getSessionDeviceId() != null && !usuario.getSessionDeviceId().equals(deviceId)) {
            log.warn("[DISPOSITIVO NO COINCIDE] Device {} difiere del activo {} para {}", deviceId, usuario.getSessionDeviceId(), correo);
            throw new UnauthorizedAccessException("Dispositivo no autorizado o sesión activa en otro dispositivo");
        }
    }

    @Override
    @Transactional
    public void cerrarSesion(String correo) {
        Usuario usuario = usuarioRepository.findByCorreo(correo)
                .orElseThrow(() -> new UnauthorizedAccessException(MSG_USUARIO_NO_ENCONTRADO));
        usuario.setSessionId(null);
        usuario.setSessionDeviceId(null);
        usuarioRepository.save(usuario);
        log.info("[SESION CERRADA] Sesión cerrada correctamente en servidor para {}", correo);
    }

    @Override
    @Transactional
    public void actualizarPinTransaccional(String correo, String nuevoPin) {
        Usuario usuario = usuarioRepository.findByCorreo(correo)
                .orElseThrow(() -> new UnauthorizedAccessException(MSG_USUARIO_NO_ENCONTRADO));
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        String pinLimpio = nuevoPin.trim();
        usuario.setPinTransaccional(encoder.encode(pinLimpio));
        usuario.setPinCifrado(NipCryptoUtil.cifrar(pinLimpio));
        usuarioRepository.save(usuario);
        log.info("[PIN BANCARIO] PIN transaccional actualizado exitosamente para {}", correo);
    }

    private void limpiarOtp(Usuario usuario) {
        usuario.setOtpCode(null);
        usuario.setOtpExpiracion(null);
        usuarioRepository.save(usuario);
    }
}
