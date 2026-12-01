package com.proyecto.servicios.controller;

import com.proyecto.servicios.config.security.JwtUtil;
import com.proyecto.servicios.entity.onboarding.Cliente;
import com.proyecto.servicios.entity.onboarding.Cuenta;
import com.proyecto.servicios.entity.onboarding.Domicilio;
import com.proyecto.servicios.entity.onboarding.Usuario;
import com.proyecto.servicios.entity.onboarding.catalogos.EstadoCivil;
import com.proyecto.servicios.entity.onboarding.catalogos.EstadoMexico;
import com.proyecto.servicios.entity.onboarding.catalogos.Pais;
import com.proyecto.servicios.entity.onboarding.catalogos.Sexo;
import com.proyecto.servicios.exception.DuplicateResourceException;
import com.proyecto.servicios.exception.ReglaNegocioException;
import com.proyecto.servicios.exception.ResourceNotFoundException;
import com.proyecto.servicios.exception.UnauthorizedAccessException;
import com.proyecto.servicios.model.security.ActualizarPerfilRequest;
import com.proyecto.servicios.model.security.ActualizarPinRequest;
import com.proyecto.servicios.model.security.AuthRequest;
import com.proyecto.servicios.model.security.AuthResponse;
import com.proyecto.servicios.model.security.OAuthTokenRequest;
import com.proyecto.servicios.model.security.OAuthTokenResponse;
import com.proyecto.servicios.model.security.ReenviarOtpRequest;
import com.proyecto.servicios.model.security.RegistroRapidoRequest;
import com.proyecto.servicios.model.security.ValidarOtpRequest;
import com.proyecto.servicios.repository.onboarding.ClienteRepository;
import com.proyecto.servicios.repository.onboarding.UsuarioRepository;
import com.proyecto.servicios.security.OtpAttemptLimiter;
import com.proyecto.servicios.service.AuthService;
import com.proyecto.servicios.service.CuentaService;
import com.proyecto.servicios.service.OAuthClientService;
import com.proyecto.servicios.util.GoogleAuthenticatorUtil;
import com.proyecto.servicios.util.NipCryptoUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.support.WebApplicationContextUtils;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private static final String HEADER_PRE_AUTH = "X-Pre-Auth-Token";
    private static final String HEADER_DEVICE_ID = "X-Device-Id";
    private static final String KEY_MENSAJE = "mensaje";
    private static final String KEY_STATUS = "status";
    private static final String KEY_CORREO = "correo";
    private static final String MASK_CORREO = "•••••";
    private static final String MSG_USUARIO_NO_ENCONTRADO = "Usuario no encontrado";
    private static final String MSG_SESION_NO_AUTENTICADA = "Sesión no autenticada";

    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;
    private final UsuarioRepository usuarioRepository;
    private final AuthService authService;
    private final OAuthClientService oAuthClientService;
    private final OtpAttemptLimiter otpAttemptLimiter;

    private void exigirPreAuth(String preAuthToken, String correo) {
        if (!jwtUtil.isValidPreAuthToken(preAuthToken, correo)) {
            throw new UnauthorizedAccessException("Sesión de verificación inválida. Inicie sesión nuevamente.");
        }
    }

    @PostMapping("/oauth/token")
    public ResponseEntity<OAuthTokenResponse> obtenerTokenOAuth(@Valid @RequestBody OAuthTokenRequest request) {
        return ResponseEntity.ok(oAuthClientService.emitirToken(request));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(
            @Valid @RequestBody AuthRequest authRequest,
            @RequestHeader(value = HEADER_DEVICE_ID, required = false) String deviceId) {

        String deviceIdFinal = (deviceId != null && !deviceId.isBlank()) ? deviceId.trim() : UUID.randomUUID().toString();
        String loginLimiterKey = "LOGIN:" + authRequest.getCorreo();
        otpAttemptLimiter.verificarPermitido(loginLimiterKey);
        autenticarCredenciales(authRequest, loginLimiterKey);
        otpAttemptLimiter.reiniciar(loginLimiterKey);

        Usuario usuario = usuarioRepository.findByCorreo(authRequest.getCorreo())
                .orElseThrow(() -> new UnauthorizedAccessException(MSG_USUARIO_NO_ENCONTRADO));

        boolean primerRegistro = prepararTotp(usuario);
        boolean sesionEnOtroDispositivo = authService.tieneSesionActivaEnOtroDispositivo(usuario, deviceIdFinal);
        String otpAuthUrl = primerRegistro
                ? GoogleAuthenticatorUtil.generarOtpAuthUrl(usuario.getCorreo(), usuario.getTotpSecret(), "GestoPago Bank")
                : null;
        String totpSecretVisible = primerRegistro ? usuario.getTotpSecret() : null;
        String preAuthToken = jwtUtil.generatePreAuthToken(usuario.getCorreo(), deviceIdFinal);

        AuthResponse response = AuthResponse.builder()
                .requiere2FA(true)
                .preAuthToken(preAuthToken)
                .mensaje("Verificación de Identidad requerida.")
                .otpAuthUrl(otpAuthUrl)
                .totpSecret(totpSecretVisible)
                .primerRegistro2FA(primerRegistro)
                .telefonoEnmascarado(enmascararTelefono(usuario))
                .correoEnmascarado(enmascararCorreo(usuario.getCorreo()))
                .sesionActivaEnOtroDispositivo(sesionEnOtroDispositivo)
                .build();

        return ResponseEntity.ok(response);
    }

    @PostMapping("/2fa/validar")
    public ResponseEntity<Object> validar2FA(
            @Valid @RequestBody ValidarOtpRequest request,
            @RequestHeader(value = HEADER_DEVICE_ID, required = false) String deviceId,
            @RequestHeader(value = HEADER_PRE_AUTH, required = false) String preAuthToken) {

        exigirPreAuth(preAuthToken, request.getCorreo());
        otpAttemptLimiter.verificarPermitido(request.getCorreo());

        String deviceIdFinal = (deviceId != null && !deviceId.isBlank()) ? deviceId.trim() : "DEFAULT_DEVICE";

        Usuario usuario = usuarioRepository.findByCorreo(request.getCorreo())
                .orElseThrow(() -> new UnauthorizedAccessException(MSG_USUARIO_NO_ENCONTRADO));

        if (authService.tieneSesionActivaEnOtroDispositivo(usuario, deviceIdFinal)
                && !Boolean.TRUE.equals(request.getForzarCierreSesion())) {
            return ResponseEntity.status(409).body(Map.of(
                    KEY_MENSAJE, "Ya existe una sesión activa en otro dispositivo. Confirma si deseas cerrarla para continuar aquí.",
                    KEY_STATUS, 409,
                    "codigo", 409,
                    "errores", Map.of("codigo", "SESION_ACTIVA")
            ));
        }

        boolean esValidoOtp = authService.validarOtp(usuario, request.getOtp());
        boolean esValidoTotp = !esValidoOtp && authService.validarTotpSinReutilizar(usuario, request.getOtp());

        if (!esValidoOtp && !esValidoTotp) {
            otpAttemptLimiter.registrarFallo(request.getCorreo());
            throw new UnauthorizedAccessException("Código de verificación incorrecto o expirado");
        }
        otpAttemptLimiter.reiniciar(request.getCorreo());

        if (esValidoTotp && !Boolean.TRUE.equals(usuario.getTotpActivado())) {
            usuario.setTotpActivado(true);
            usuarioRepository.save(usuario);
        }

        String nuevoSessionId = UUID.randomUUID().toString();
        authService.registrarNuevaSesion(usuario, nuevoSessionId, deviceIdFinal);

        String jwt = jwtUtil.generateToken(usuario.getCorreo(), nuevoSessionId, deviceIdFinal, usuario.getRol());

        AuthResponse response = AuthResponse.builder()
                .token(jwt)
                .requiere2FA(false)
                .mensaje("Autenticación exitosa")
                .build();

        return ResponseEntity.ok(response);
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> cerrarSesion(Authentication authentication) {
        if (authentication == null || authentication.getName() == null) {
            throw new UnauthorizedAccessException(MSG_SESION_NO_AUTENTICADA);
        }
        authService.cerrarSesion(authentication.getName());
        return ResponseEntity.ok(Map.of(
                KEY_MENSAJE, "Sesión cerrada correctamente",
                KEY_STATUS, 200
        ));
    }

    @PostMapping("/2fa/reenviar-otp")
    public ResponseEntity<Map<String, Object>> reenviarOtp(
            @Valid @RequestBody ReenviarOtpRequest request,
            @RequestHeader(value = HEADER_PRE_AUTH, required = false) String preAuthToken) {

        exigirPreAuth(preAuthToken, request.getCorreo());

        Usuario usuario = usuarioRepository.findByCorreo(request.getCorreo())
                .orElseThrow(() -> new UnauthorizedAccessException(MSG_USUARIO_NO_ENCONTRADO));

        authService.solicitarOtp(usuario);
        String correoEnmascarado = enmascararCorreo(usuario.getCorreo());

        return ResponseEntity.ok(Map.of(
                KEY_MENSAJE, "Código de seguridad enviado a " + correoEnmascarado,
                "correoEnmascarado", correoEnmascarado,
                KEY_STATUS, 200
        ));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/reset-2fa")
    public ResponseEntity<Map<String, Object>> resetear2FA(@Valid @RequestBody ReenviarOtpRequest request) {
        Usuario usuario = usuarioRepository.findByCorreo(request.getCorreo())
                .orElseThrow(() -> new UnauthorizedAccessException(MSG_USUARIO_NO_ENCONTRADO));

        usuario.setTotpSecret(GoogleAuthenticatorUtil.generarClaveSecreta());
        usuario.setTotpActivado(false);
        usuarioRepository.save(usuario);

        return ResponseEntity.ok(Map.of(
                KEY_MENSAJE, "Token 2FA restablecido. El usuario deberá vincular su nuevo dispositivo en el próximo acceso.",
                KEY_CORREO, usuario.getCorreo(),
                KEY_STATUS, 200
        ));
    }

    @PostMapping("/pin/solicitar-otp")
    public ResponseEntity<Map<String, Object>> solicitarOtpParaPin(Authentication authentication) {
        if (authentication == null || authentication.getName() == null) {
            throw new UnauthorizedAccessException(MSG_SESION_NO_AUTENTICADA);
        }
        Usuario usuario = usuarioRepository.findByCorreo(authentication.getName())
                .orElseThrow(() -> new UnauthorizedAccessException(MSG_USUARIO_NO_ENCONTRADO));

        authService.solicitarOtp(usuario);
        String correoEnmascarado = enmascararCorreo(usuario.getCorreo());

        return ResponseEntity.ok(Map.of(
                KEY_MENSAJE, "Código de seguridad 2FA enviado a su correo " + correoEnmascarado,
                "correoEnmascarado", correoEnmascarado,
                KEY_STATUS, 200
        ));
    }

    @PostMapping("/pin/cambiar-con-seguridad")
    public ResponseEntity<Map<String, Object>> cambiarPinConSeguridad(
            @RequestBody Map<String, String> body,
            Authentication authentication) {

        if (authentication == null || authentication.getName() == null) {
            throw new UnauthorizedAccessException(MSG_SESION_NO_AUTENTICADA);
        }

        String password = body.get("password");
        String otp = body.get("otp");
        String nuevoPin = body.get("nuevoPin");

        if (password == null || password.isBlank()) {
            throw new UnauthorizedAccessException("La contraseña de acceso es requerida");
        }
        if (otp == null || otp.isBlank()) {
            throw new UnauthorizedAccessException("El código 2FA es requerido");
        }
        if (nuevoPin == null || !nuevoPin.matches("^\\d{4}$")) {
            throw new UnauthorizedAccessException("El nuevo NIP debe tener exactamente 4 dígitos numéricos");
        }

        Usuario usuario = usuarioRepository.findByCorreo(authentication.getName())
                .orElseThrow(() -> new UnauthorizedAccessException(MSG_USUARIO_NO_ENCONTRADO));

        PasswordEncoder encoder = new BCryptPasswordEncoder();
        if (!encoder.matches(password.trim(), usuario.getPassword())) {
            throw new UnauthorizedAccessException("Contraseña de acceso incorrecta");
        }

        boolean esValidoOtp = authService.validarOtp(usuario, otp.trim());
        boolean esValidoTotp = usuario.getTotpSecret() != null &&
                GoogleAuthenticatorUtil.validarCodigo(usuario.getTotpSecret(), otp.trim());

        if (!esValidoOtp && !esValidoTotp) {
            throw new UnauthorizedAccessException("Código de seguridad 2FA incorrecto o expirado");
        }

        String pinLimpio = nuevoPin.trim();
        usuario.setPinTransaccional(encoder.encode(pinLimpio));
        usuario.setPinCifrado(NipCryptoUtil.cifrar(pinLimpio));
        usuarioRepository.save(usuario);

        return ResponseEntity.ok(Map.of(
                KEY_MENSAJE, "NIP de tarjeta actualizado exitosamente",
                KEY_STATUS, 200
        ));
    }

    @PostMapping("/pin/consultar")
    @Transactional
    public ResponseEntity<Map<String, Object>> consultarPin(
            @RequestBody Map<String, String> body,
            Authentication authentication) {

        if (authentication == null || authentication.getName() == null) {
            throw new UnauthorizedAccessException(MSG_SESION_NO_AUTENTICADA);
        }

        String password = body == null ? null : body.get("password");
        if (password == null || password.isBlank()) {
            throw new UnauthorizedAccessException("La contraseña de acceso es requerida");
        }

        Usuario usuario = usuarioRepository.findByCorreo(authentication.getName())
                .orElseThrow(() -> new UnauthorizedAccessException(MSG_USUARIO_NO_ENCONTRADO));

        PasswordEncoder encoder = new BCryptPasswordEncoder();
        if (!encoder.matches(password.trim(), usuario.getPassword())) {
            throw new UnauthorizedAccessException("Contraseña de acceso incorrecta");
        }

        if (usuario.getPinTransaccional() == null || usuario.getPinTransaccional().isBlank()) {
            throw new ReglaNegocioException("Tu cuenta aún no tiene un NIP transaccional configurado.");
        }

        String nip = resolverNipConsultable(usuario, encoder);
        if (nip == null) {
            throw new ReglaNegocioException(
                    "Tu NIP fue configurado antes de habilitar esta consulta. Actualízalo en esta sección para poder verlo cuando lo necesites.");
        }

        return ResponseEntity.ok(Map.of(
                "nip", nip,
                KEY_MENSAJE, "NIP consultado exitosamente",
                KEY_STATUS, 200
        ));
    }

    @PostMapping("/password/solicitar-recuperacion")
    public ResponseEntity<Map<String, Object>> solicitarRecuperacionPassword(
            @RequestBody Map<String, String> body) {

        String correo = body == null ? null : body.get(KEY_CORREO);
        if (correo == null || correo.isBlank()) {
            throw new ReglaNegocioException("El correo electrónico es obligatorio");
        }

        String correoNormalizado = correo.trim().toLowerCase();
        String limiterKey = "PWD_RESET_REQ:" + correoNormalizado;
        otpAttemptLimiter.verificarPermitido(limiterKey);

        Usuario usuario = usuarioRepository.findByCorreoIgnoreCase(correoNormalizado)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No existe una cuenta registrada con el correo proporcionado"));

        if (!Boolean.TRUE.equals(usuario.getActivo())) {
            throw new UnauthorizedAccessException("La cuenta se encuentra inactiva");
        }

        authService.solicitarOtp(usuario);
        String correoEnmascarado = enmascararCorreo(usuario.getCorreo());

        return ResponseEntity.ok(Map.of(
                KEY_MENSAJE, "Código de recuperación enviado a tu correo " + correoEnmascarado,
                "correoEnmascarado", correoEnmascarado,
                KEY_STATUS, 200
        ));
    }

    @PostMapping("/password/restablecer")
    @Transactional
    public ResponseEntity<Map<String, Object>> restablecerPassword(
            @RequestBody Map<String, String> body) {

        String correo = body == null ? null : body.get(KEY_CORREO);
        String otp = body == null ? null : body.get("otp");
        String nuevaPassword = body == null ? null : body.get("nuevaPassword");

        if (correo == null || correo.isBlank()) {
            throw new ReglaNegocioException("El correo electrónico es obligatorio");
        }
        if (otp == null || !otp.trim().matches("^\\d{6}$")) {
            throw new ReglaNegocioException("El código de verificación debe tener exactamente 6 dígitos");
        }
        if (nuevaPassword == null
                || !nuevaPassword.matches("^(?=.*[0-9])(?=.*[a-z])(?=.*[A-Z])(?=.*[@#$%^&+=!._\\-*])(?=\\S+$).{8,12}$")) {
            throw new ReglaNegocioException(
                    "La contraseña debe tener entre 8 y 12 caracteres, una mayúscula, una minúscula, un número, un símbolo (@#$%^&+=!._-*) y sin espacios");
        }

        String correoNormalizado = correo.trim().toLowerCase();
        String limiterKey = "PWD_RESET_VERIFY:" + correoNormalizado;
        otpAttemptLimiter.verificarPermitido(limiterKey);

        Usuario usuario = usuarioRepository.findByCorreoIgnoreCase(correoNormalizado)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No existe una cuenta registrada con el correo proporcionado"));

        if (!Boolean.TRUE.equals(usuario.getActivo())) {
            throw new UnauthorizedAccessException("La cuenta se encuentra inactiva");
        }

        boolean esValidoOtp = authService.validarOtp(usuario, otp.trim());
        boolean esValidoTotp = !esValidoOtp
                && usuario.getTotpSecret() != null
                && authService.validarTotpSinReutilizar(usuario, otp.trim());

        if (!esValidoOtp && !esValidoTotp) {
            otpAttemptLimiter.registrarFallo(limiterKey);
            throw new UnauthorizedAccessException("Código de verificación incorrecto o expirado");
        }

        otpAttemptLimiter.reiniciar(limiterKey);
        PasswordEncoder encoder = new BCryptPasswordEncoder();
        usuario.setPassword(encoder.encode(nuevaPassword));
        usuario.setSessionId(null);
        usuario.setSessionDeviceId(null);
        usuarioRepository.save(usuario);

        return ResponseEntity.ok(Map.of(
                KEY_MENSAJE, "Contraseña restablecida exitosamente. Ya puedes iniciar sesión.",
                KEY_STATUS, 200
        ));
    }

    @GetMapping("/perfil")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> obtenerPerfil(Authentication authentication) {
        if (authentication == null || authentication.getName() == null) {
            throw new UnauthorizedAccessException(MSG_SESION_NO_AUTENTICADA);
        }

        Usuario usuario = usuarioRepository.findByCorreo(authentication.getName())
                .orElseThrow(() -> new UnauthorizedAccessException(MSG_USUARIO_NO_ENCONTRADO));

        Cliente cliente = usuario.getCliente();
        if (cliente == null) {
            throw new ResourceNotFoundException("No se encontró el perfil de cliente asociado a esta cuenta");
        }

        return ResponseEntity.ok(construirMapaPerfil(usuario, cliente));
    }

    @PutMapping("/perfil")
    @Transactional
    public ResponseEntity<Map<String, Object>> actualizarPerfil(
            @Valid @RequestBody ActualizarPerfilRequest req,
            Authentication authentication) {

        if (authentication == null || authentication.getName() == null) {
            throw new UnauthorizedAccessException(MSG_SESION_NO_AUTENTICADA);
        }

        Usuario usuario = usuarioRepository.findByCorreo(authentication.getName())
                .orElseThrow(() -> new UnauthorizedAccessException(MSG_USUARIO_NO_ENCONTRADO));

        Cliente cliente = usuario.getCliente();
        if (cliente == null) {
            throw new ResourceNotFoundException("No se encontró el perfil de cliente asociado a esta cuenta");
        }

        String telLimpio = req.getTelefono().trim();
        if (telLimpio.matches("^(\\d)\\1{9}$")) {
            throw new ReglaNegocioException("Ingresa un teléfono móvil real");
        }

        cliente.setNombre(req.getNombre().trim());
        cliente.setSegundoNombre(valorOpcional(req.getSegundoNombre()));
        cliente.setApellidoPaterno(req.getApellidoPaterno().trim());
        cliente.setApellidoMaterno(req.getApellidoMaterno().trim());
        cliente.setTelefonoMovil(Long.parseLong(telLimpio));
        cliente.setEstadoCivil(parsearEstadoCivil(req.getEstadoCivil()));
        cliente.setOcupacion(valorConDefecto(req.getOcupacion(), "Empleado"));
        cliente.setIngresoMensual(obtenerIngresoMensual(req.getIngresoMensual()));

        Domicilio dom = cliente.getDomicilio();
        if (dom == null) {
            dom = new Domicilio();
            dom.setCliente(cliente);
            cliente.setDomicilio(dom);
        }
        dom.setCalle(req.getCalle().trim());
        dom.setNumeroExterior(req.getNumeroExterior().trim());
        dom.setNumeroInterior(valorOpcional(req.getNumeroInterior()));
        dom.setColonia(req.getColonia().trim());
        dom.setLocalidad(valorOpcional(req.getLocalidad()));
        dom.setMunicipio(req.getMunicipio().trim());
        dom.setCiudad(valorOpcional(req.getCiudad()));
        dom.setEstado(parsearEstadoMexico(req.getEstado()));
        dom.setCodigoPostal(req.getCodigoPostal());
        dom.setPais(parsearPais(req.getPais()));

        ClienteRepository clienteRepo = obtenerBean(ClienteRepository.class);
        Cliente clienteActualizado = clienteRepo.save(cliente);

        Map<String, Object> respuesta = construirMapaPerfil(usuario, clienteActualizado);
        respuesta.put(KEY_MENSAJE, "Perfil actualizado exitosamente");
        respuesta.put(KEY_STATUS, 200);
        return ResponseEntity.ok(respuesta);
    }

    @PostMapping("/pin")
    public ResponseEntity<Map<String, Object>> actualizarPin(
            @Valid @RequestBody ActualizarPinRequest request,
            Authentication authentication) {

        if (authentication == null || authentication.getName() == null) {
            throw new UnauthorizedAccessException(MSG_SESION_NO_AUTENTICADA);
        }

        authService.actualizarPinTransaccional(authentication.getName(), request.getPin());

        return ResponseEntity.ok(Map.of(
                KEY_MENSAJE, "PIN de seguridad configurado exitosamente",
                KEY_STATUS, 200
        ));
    }

    @GetMapping("/verificar-correo")
    public ResponseEntity<Map<String, Object>> verificarCorreoExiste(@RequestParam(KEY_CORREO) String correo) {
        if (correo == null || correo.trim().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("disponible", false, KEY_MENSAJE, "Correo inválido"));
        }
        String correoNormalizado = correo.trim().toLowerCase();
        ClienteRepository clienteRepo = obtenerBean(ClienteRepository.class);
        boolean existe = usuarioRepository.existsByCorreoIgnoreCase(correoNormalizado)
                || clienteRepo.existsByCorreoElectronicoIgnoreCase(correoNormalizado);
        return ResponseEntity.ok(Map.of(
                "disponible", !existe,
                "existe", existe,
                KEY_CORREO, correoNormalizado,
                KEY_MENSAJE, existe ? "El correo electrónico ya está registrado" : "Correo disponible"
        ));
    }

    @GetMapping("/verificar-curp")
    public ResponseEntity<Map<String, Object>> verificarCurpExiste(@RequestParam("curp") String curp) {
        if (curp == null || curp.trim().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("disponible", false, KEY_MENSAJE, "CURP inválida"));
        }
        String curpNormalizada = curp.trim().toUpperCase();
        ClienteRepository clienteRepo = obtenerBean(ClienteRepository.class);
        boolean existe = clienteRepo.existsByCurpIgnoreCase(curpNormalizada);
        return ResponseEntity.ok(Map.of(
                "disponible", !existe,
                "existe", existe,
                "curp", curpNormalizada,
                KEY_MENSAJE, existe ? "Ya existe una cuenta registrada con esta CURP" : "CURP disponible"
        ));
    }

    @GetMapping("/verificar-rfc")
    public ResponseEntity<Map<String, Object>> verificarRfcExiste(@RequestParam("rfc") String rfc) {
        if (rfc == null || rfc.trim().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("disponible", false, KEY_MENSAJE, "RFC inválido"));
        }
        String rfcNormalizado = rfc.trim().toUpperCase();
        ClienteRepository clienteRepo = obtenerBean(ClienteRepository.class);
        boolean existe = clienteRepo.existsByRfcIgnoreCase(rfcNormalizado);
        return ResponseEntity.ok(Map.of(
                "disponible", !existe,
                "existe", existe,
                "rfc", rfcNormalizado,
                KEY_MENSAJE, existe ? "Ya existe una cuenta registrada con este RFC" : "RFC disponible"
        ));
    }

    @PostMapping("/registro")
    public ResponseEntity<Map<String, Object>> registrarNuevoUsuario(@Valid @RequestBody RegistroRapidoRequest req) {
        String correoNormalizado = req.getCorreo().trim().toLowerCase();
        ClienteRepository clienteRepo = obtenerBean(ClienteRepository.class);
        if (usuarioRepository.existsByCorreoIgnoreCase(correoNormalizado)
                || clienteRepo.existsByCorreoElectronicoIgnoreCase(correoNormalizado)) {
            throw new DuplicateResourceException("El correo electrónico ya se encuentra registrado");
        }

        String curpUpper = req.getCurp().trim().toUpperCase();
        String rfcUpper = req.getRfc().trim().toUpperCase();
        validarUnicidadCliente(clienteRepo, curpUpper, rfcUpper);

        Cliente cliente = construirCliente(req, correoNormalizado, curpUpper, rfcUpper);
        Cliente clienteGuardado = clienteRepo.save(cliente);

        CuentaService cuentaService = obtenerBean(CuentaService.class);
        Cuenta cuenta = cuentaService.crearCuentaParaCliente(clienteGuardado.getId());

        PasswordEncoder encoder = new BCryptPasswordEncoder();
        String nipInicial = obtenerNipInicial(req.getTelefono());

        Usuario usuario = Usuario.builder()
                .correo(correoNormalizado)
                .password(encoder.encode(req.getPassword()))
                .cliente(clienteGuardado)
                .activo(true)
                .rol("CLIENTE")
                .pinTransaccional(encoder.encode(nipInicial))
                .pinCifrado(NipCryptoUtil.cifrar(nipInicial))
                .build();

        usuarioRepository.save(usuario);

        return ResponseEntity.ok(Map.of(
                KEY_MENSAJE, "Cuenta bancaria y usuario creados exitosamente",
                "numeroCuenta", cuenta.getNumeroCuenta(),
                "saldoInicial", cuenta.getSaldo(),
                "nipInicial", nipInicial,
                KEY_CORREO, usuario.getCorreo(),
                KEY_STATUS, 201
        ));
    }

    @GetMapping("/verificar-sesion")
    public ResponseEntity<Map<String, Object>> verificarSesion(
            Authentication authentication,
            @RequestHeader(value = HEADER_DEVICE_ID, required = false) String deviceId) {

        if (authentication == null || authentication.getName() == null) {
            throw new UnauthorizedAccessException(MSG_SESION_NO_AUTENTICADA);
        }

        Usuario usuario = usuarioRepository.findByCorreo(authentication.getName())
                .orElseThrow(() -> new UnauthorizedAccessException(MSG_USUARIO_NO_ENCONTRADO));

        boolean tienePin = usuario.getPinTransaccional() != null && !usuario.getPinTransaccional().isBlank();

        return ResponseEntity.ok(Map.of(
                KEY_CORREO, usuario.getCorreo(),
                "activo", usuario.getActivo(),
                "tienePin", tienePin,
                KEY_MENSAJE, "Sesión activa y válida"
        ));
    }

    private void autenticarCredenciales(AuthRequest authRequest, String loginLimiterKey) {
        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(authRequest.getCorreo(), authRequest.getPassword())
            );
        } catch (DisabledException e) {
            throw new UnauthorizedAccessException("El usuario está inactivo.");
        } catch (AuthenticationException e) {
            otpAttemptLimiter.registrarFallo(loginLimiterKey);
            throw new UnauthorizedAccessException("Credenciales inválidas");
        }
    }

    private boolean prepararTotp(Usuario usuario) {
        if (usuario.getTotpSecret() == null || usuario.getTotpSecret().isBlank()) {
            usuario.setTotpSecret(GoogleAuthenticatorUtil.generarClaveSecreta());
            usuario.setTotpActivado(false);
            usuarioRepository.save(usuario);
            return true;
        }
        return !Boolean.TRUE.equals(usuario.getTotpActivado());
    }

    private String enmascararTelefono(Usuario usuario) {
        try {
            if (usuario.getCliente() != null && usuario.getCliente().getTelefonoMovil() != null) {
                String tel = String.valueOf(usuario.getCliente().getTelefonoMovil());
                return tel.length() >= 4 ? "•••• •••• " + tel.substring(tel.length() - 4) : "•••• " + tel;
            }
        } catch (Exception ex) {
            log.warn("No se pudo obtener el teléfono del cliente: {}", ex.getMessage());
        }
        return "•••• 5678";
    }

    private String enmascararCorreo(String correo) {
        if (correo == null) {
            return MASK_CORREO;
        }
        int atIdx = correo.indexOf('@');
        if (atIdx > 2) {
            return correo.substring(0, 2) + MASK_CORREO + correo.substring(atIdx);
        }
        return MASK_CORREO + correo.substring(Math.max(0, atIdx));
    }

    private <T> T obtenerBean(Class<T> beanClass) {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
        return WebApplicationContextUtils.getRequiredWebApplicationContext(attrs.getRequest().getServletContext())
                .getBean(beanClass);
    }

    private void validarUnicidadCliente(ClienteRepository clienteRepo, String curpUpper, String rfcUpper) {
        if (clienteRepo.existsByCurpIgnoreCase(curpUpper)) {
            throw new DuplicateResourceException("Ya existe un cliente registrado con la CURP proporcionada");
        }
        if (clienteRepo.existsByRfcIgnoreCase(rfcUpper)) {
            throw new DuplicateResourceException("Ya existe un cliente registrado con el RFC proporcionado");
        }
    }

    private Cliente construirCliente(RegistroRapidoRequest req, String correoNormalizado, String curpUpper, String rfcUpper) {
        Cliente cliente = new Cliente();
        cliente.setNombre(req.getNombre().trim());
        cliente.setSegundoNombre(valorOpcional(req.getSegundoNombre()));
        cliente.setApellidoPaterno(req.getApellidoPaterno().trim());
        cliente.setApellidoMaterno(req.getApellidoMaterno().trim());
        cliente.setCorreoElectronico(correoNormalizado);
        cliente.setTelefonoMovil(Long.parseLong(req.getTelefono().trim()));
        cliente.setActivo(true);
        cliente.setCurp(curpUpper);
        cliente.setRfc(rfcUpper);
        cliente.setFechaNacimiento(req.getFechaNacimiento());
        cliente.setSexo(parsearSexo(req.getSexo()));
        cliente.setEstadoCivil(parsearEstadoCivil(req.getEstadoCivil()));
        cliente.setOcupacion(valorConDefecto(req.getOcupacion(), "Empleado"));
        cliente.setIngresoMensual(obtenerIngresoMensual(req.getIngresoMensual()));
        cliente.setDomicilio(construirDomicilio(req, cliente));
        return cliente;
    }

    private Domicilio construirDomicilio(RegistroRapidoRequest req, Cliente cliente) {
        Domicilio dom = new Domicilio();
        dom.setCliente(cliente);
        dom.setCalle(req.getCalle().trim());
        dom.setNumeroExterior(req.getNumeroExterior().trim());
        dom.setNumeroInterior(valorOpcional(req.getNumeroInterior()));
        dom.setColonia(req.getColonia().trim());
        dom.setLocalidad(valorOpcional(req.getLocalidad()));
        dom.setMunicipio(req.getMunicipio().trim());
        dom.setCiudad(valorOpcional(req.getCiudad()));
        dom.setEstado(parsearEstadoMexico(req.getEstado()));
        dom.setCodigoPostal(req.getCodigoPostal());
        dom.setPais(parsearPais(req.getPais()));
        return dom;
    }

    private Pais parsearPais(String pais) {
        if (pais == null || pais.isBlank()) {
            return Pais.MEXICO;
        }
        String norm = pais.trim().toUpperCase()
                .replace("É", "E")
                .replace("Á", "A")
                .replace("Í", "I")
                .replace("Ó", "O")
                .replace("Ú", "U")
                .replace(" ", "_");
        try {
            return Pais.valueOf(norm);
        } catch (IllegalArgumentException ex) {
            return Pais.MEXICO;
        }
    }

    private String valorOpcional(String valor) {
        return (valor != null && !valor.trim().isEmpty()) ? valor.trim() : null;
    }

    private String valorConDefecto(String valor, String defecto) {
        return (valor != null && !valor.isBlank()) ? valor.trim() : defecto;
    }

    private BigDecimal obtenerIngresoMensual(BigDecimal ingreso) {
        return (ingreso != null && ingreso.compareTo(BigDecimal.ZERO) > 0) ? ingreso : new BigDecimal("15000.00");
    }

    private Sexo parsearSexo(String sexo) {
        if (sexo == null || sexo.isBlank()) {
            return Sexo.MASCULINO;
        }
        try {
            return Sexo.valueOf(sexo.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            log.debug("Valor de sexo no reconocido '{}', usando valor por defecto", sexo);
            return Sexo.MASCULINO;
        }
    }

    private EstadoCivil parsearEstadoCivil(String estadoCivil) {
        if (estadoCivil == null || estadoCivil.isBlank()) {
            return EstadoCivil.SOLTERO;
        }
        try {
            return EstadoCivil.valueOf(estadoCivil.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            log.debug("Valor de estado civil no reconocido '{}', usando valor por defecto", estadoCivil);
            return EstadoCivil.SOLTERO;
        }
    }

    private EstadoMexico parsearEstadoMexico(String estado) {
        String limpio = estado.trim().replace(" ", "_");
        try {
            return EstadoMexico.valueOf(limpio.toUpperCase());
        } catch (IllegalArgumentException ex) {
            for (EstadoMexico em : EstadoMexico.values()) {
                if (em.name().equalsIgnoreCase(limpio)) {
                    return em;
                }
            }
            return EstadoMexico.CIUDAD_DE_MEXICO;
        }
    }

    private Map<String, Object> construirMapaPerfil(Usuario usuario, Cliente cliente) {
        Map<String, Object> perfil = new LinkedHashMap<>();
        perfil.put(KEY_CORREO, usuario.getCorreo());
        perfil.put("nombre", cliente.getNombre());
        perfil.put("segundoNombre", cliente.getSegundoNombre() != null ? cliente.getSegundoNombre() : "");
        perfil.put("apellidoPaterno", cliente.getApellidoPaterno());
        perfil.put("apellidoMaterno", cliente.getApellidoMaterno());
        perfil.put("fechaNacimiento", cliente.getFechaNacimiento() != null ? cliente.getFechaNacimiento().toString() : "");
        perfil.put("curp", cliente.getCurp() != null ? cliente.getCurp().trim() : "");
        perfil.put("rfc", cliente.getRfc() != null ? cliente.getRfc().trim() : "");
        perfil.put("sexo", cliente.getSexo() != null ? cliente.getSexo().name() : "MASCULINO");
        perfil.put("estadoCivil", cliente.getEstadoCivil() != null ? cliente.getEstadoCivil().name() : "SOLTERO");
        perfil.put("ocupacion", cliente.getOcupacion() != null ? cliente.getOcupacion() : "");
        perfil.put("ingresoMensual", cliente.getIngresoMensual());
        perfil.put("telefono", cliente.getTelefonoMovil() != null ? String.valueOf(cliente.getTelefonoMovil()) : "");

        Domicilio dom = cliente.getDomicilio();
        perfil.put("calle", dom != null && dom.getCalle() != null ? dom.getCalle() : "");
        perfil.put("numeroExterior", dom != null && dom.getNumeroExterior() != null ? dom.getNumeroExterior() : "");
        perfil.put("numeroInterior", dom != null && dom.getNumeroInterior() != null ? dom.getNumeroInterior() : "");
        perfil.put("colonia", dom != null && dom.getColonia() != null ? dom.getColonia() : "");
        perfil.put("localidad", dom != null && dom.getLocalidad() != null ? dom.getLocalidad() : "");
        perfil.put("municipio", dom != null && dom.getMunicipio() != null ? dom.getMunicipio() : "");
        perfil.put("ciudad", dom != null && dom.getCiudad() != null ? dom.getCiudad() : "");
        perfil.put("estado", dom != null && dom.getEstado() != null ? dom.getEstado().name() : "CIUDAD_DE_MEXICO");
        perfil.put("codigoPostal", dom != null && dom.getCodigoPostal() != null
                ? String.format("%05d", dom.getCodigoPostal())
                : "");
        perfil.put("pais", dom != null && dom.getPais() != null ? dom.getPais().name() : "MEXICO");
        return perfil;
    }

    private String resolverNipConsultable(Usuario usuario, PasswordEncoder encoder) {
        if (usuario.getPinCifrado() != null && !usuario.getPinCifrado().isBlank()) {
            String descifrado = NipCryptoUtil.descifrar(usuario.getPinCifrado());
            if (descifrado != null
                    && descifrado.matches("^\\d{4}$")
                    && encoder.matches(descifrado, usuario.getPinTransaccional())) {
                return descifrado;
            }
        }

        String telefonoCliente = null;
        try {
            if (usuario.getCliente() != null && usuario.getCliente().getTelefonoMovil() != null) {
                telefonoCliente = String.valueOf(usuario.getCliente().getTelefonoMovil());
            }
        } catch (Exception ignored) {
            telefonoCliente = null;
        }

        String candidatoInicial = obtenerNipInicial(telefonoCliente);
        if (encoder.matches(candidatoInicial, usuario.getPinTransaccional())) {
            usuario.setPinCifrado(NipCryptoUtil.cifrar(candidatoInicial));
            usuarioRepository.save(usuario);
            return candidatoInicial;
        }

        if (!"1234".equals(candidatoInicial) && encoder.matches("1234", usuario.getPinTransaccional())) {
            usuario.setPinCifrado(NipCryptoUtil.cifrar("1234"));
            usuarioRepository.save(usuario);
            return "1234";
        }

        return null;
    }

    private String obtenerNipInicial(String telefono) {
        if (telefono != null) {
            String tel = telefono.trim();
            if (tel.length() >= 4) {
                return tel.substring(tel.length() - 4);
            }
        }
        return "1234";
    }
}
