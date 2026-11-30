package com.proyecto.servicios.service;

import com.proyecto.servicios.entity.onboarding.Usuario;

public interface AuthService {
    String solicitarOtp(Usuario usuario);
    boolean validarOtp(Usuario usuario, String otp);
    boolean validarTotpSinReutilizar(Usuario usuario, String otp);
    boolean tieneSesionActivaEnOtroDispositivo(Usuario usuario, String deviceId);
    void registrarNuevaSesion(Usuario usuario, String sessionId, String deviceId);
    void validarSesionActiva(String correo, String sessionId, String deviceId);
    void cerrarSesion(String correo);
    void actualizarPinTransaccional(String correo, String nuevoPin);
}
