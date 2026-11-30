package com.proyecto.servicios.service.Impl;

import com.proyecto.servicios.service.EmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailServiceImpl implements EmailService {

    private static final DateTimeFormatter FECHA_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    private final JavaMailSender mailSender;
    private final RestTemplate restTemplate = new RestTemplate();

    @Value("${spring.mail.username:}")
    private String remitente;

    @Value("${app.email.resend-api-key:${RESEND_API_KEY:}}")
    private String resendApiKey;

    @Value("${app.email.brevo-api-key:${BREVO_API_KEY:}}")
    private String brevoApiKey;

    @Async
    @Override
    public void enviarCodigoOtp(String destinatario, String codigoOtp) {
        String asunto = "GestoPago Banco Digital - Código de Seguridad 2FA";
        String contenidoPlano =
                "Estimado cliente,\n\n" +
                "Su código de verificación para acceso seguro a GestoPago Banco Digital es:\n\n" +
                "   >>>  " + codigoOtp + "  <<<\n\n" +
                "Este código tiene una vigencia de 3 minutos y es de un solo uso.\n" +
                "Por motivos de seguridad, nunca comparta este código con nadie.\n\n" +
                "Atentamente,\n" +
                "Equipo de Seguridad Transaccional\n" +
                "GestoPago Banco Digital";

        String contenidoHtml = construirHtmlOtp(codigoOtp);
        despacharCorreo(destinatario, asunto, contenidoPlano, contenidoHtml, "EMAIL 2FA");
    }

    @Async
    @Override
    public void enviarCorreoTransaccionFallida(
            String destinatario,
            String numeroCuenta,
            String producto,
            String referencia,
            BigDecimal monto,
            Long folio,
            String upc,
            String estatus,
            String motivo,
            String codigoProveedor,
            LocalDateTime fecha) {
        if (destinatario == null || destinatario.trim().isEmpty()) {
            return;
        }

        String estatusLimpio = (estatus != null && !estatus.isBlank()) ? estatus.trim() : "RECHAZADA";
        String productoLimpio = (producto != null && !producto.isBlank()) ? producto.trim() : "Servicio GestoPago";
        String cuentaLimpia = (numeroCuenta != null && !numeroCuenta.isBlank()) ? numeroCuenta.trim() : "N/A";
        String refLimpia = (referencia != null && !referencia.isBlank()) ? referencia.trim() : "N/A";
        String montoTexto = monto != null
                ? "$" + monto.setScale(2, RoundingMode.HALF_UP).toPlainString() + " MXN"
                : "N/A";
        String folioTexto = folio != null ? "#" + folio : "Sin folio asignado";
        String upcTexto = (upc != null && !upc.isBlank()) ? upc.trim() : "N/A";
        String motivoTexto = (motivo != null && !motivo.isBlank())
                ? motivo.trim()
                : "La operación no pudo completarse.";
        String codigoTexto = (codigoProveedor != null && !codigoProveedor.isBlank())
                ? codigoProveedor.trim()
                : "N/A";
        String fechaTexto = (fecha != null ? fecha : LocalDateTime.now()).format(FECHA_FMT);

        String asunto = "GestoPago Banco Digital - Notificación de transacción " + estatusLimpio.toLowerCase();
        String contenidoPlano =
                "Estimado cliente,\n\n" +
                "Le informamos que su intento de compra no se completó (" + estatusLimpio + ") y no se aplicó ningún cargo definitivo a su cuenta.\n\n" +
                "Detalle de la operación:\n" +
                "- Estatus: " + estatusLimpio + "\n" +
                "- Folio: " + folioTexto + "\n" +
                "- Cuenta: " + cuentaLimpia + "\n" +
                "- Producto: " + productoLimpio + "\n" +
                "- Teléfono / Referencia: " + refLimpia + "\n" +
                "- Importe: " + montoTexto + "\n" +
                "- UPC: " + upcTexto + "\n" +
                "- Fecha y hora: " + fechaTexto + "\n" +
                "- Motivo: " + motivoTexto + "\n" +
                "- Código de proveedor: " + codigoTexto + "\n\n" +
                "Si no reconoce este intento, le recomendamos revisar su sección de Seguridad y cambiar su contraseña o NIP.\n\n" +
                "Atentamente,\n" +
                "GestoPago Banco Digital";

        String contenidoHtml = construirHtmlTransaccionFallida(
                estatusLimpio,
                folioTexto,
                cuentaLimpia,
                productoLimpio,
                refLimpia,
                montoTexto,
                upcTexto,
                fechaTexto,
                motivoTexto,
                codigoTexto
        );

        despacharCorreo(destinatario.trim(), asunto, contenidoPlano, contenidoHtml, "EMAIL TX FALLIDA");
    }

    private void despacharCorreo(
            String destinatario,
            String asunto,
            String contenidoPlano,
            String contenidoHtml,
            String etiquetaLog) {
        if (resendApiKey != null && !resendApiKey.trim().isEmpty()
                && enviarConResend(destinatario, asunto, contenidoPlano, contenidoHtml, etiquetaLog)) {
            return;
        }

        if (brevoApiKey != null && !brevoApiKey.trim().isEmpty()
                && enviarConBrevo(destinatario, asunto, contenidoPlano, contenidoHtml, etiquetaLog)) {
            return;
        }

        enviarConSmtp(destinatario, asunto, contenidoPlano, contenidoHtml, etiquetaLog);
    }

    private String construirHtmlOtp(String codigoOtp) {
        String plantilla = """
            <!DOCTYPE html>
            <html lang="es">
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <title>Código de Verificación - GestoPago Banco Digital</title>
            </head>
            <body style="margin:0; padding:0; background-color:#F3F0FA; font-family:'Segoe UI', Roboto, Helvetica, Arial, sans-serif; color:#1F2937;">
              <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="background-color:#F3F0FA; padding:40px 0;">
                <tr>
                  <td align="center">
                    <table role="presentation" width="520" cellpadding="0" cellspacing="0" border="0" style="max-width:520px; width:100%; background-color:#FFFFFF; border-radius:12px; border:1px solid #DDD6FE; overflow:hidden;">

                      <!-- Encabezado -->
                      <tr>
                        <td align="center" style="background-color:#5B21B6; padding:32px 32px 24px;">
                          <h1 style="margin:0; font-size:20px; font-weight:700; letter-spacing:2px; color:#FFFFFF; text-transform:uppercase;">GestoPago Banco Digital</h1>
                          <div style="margin-top:6px; font-size:11px; letter-spacing:1px; color:#DDD6FE; text-transform:uppercase;">Portal Transaccional Corporativo</div>
                        </td>
                      </tr>
                      <tr><td style="height:4px; background-color:#A78BFA; font-size:0; line-height:0;">&nbsp;</td></tr>

                      <!-- Contenido -->
                      <tr>
                        <td align="center" style="padding:36px 32px 12px;">
                          <h2 style="margin:0 0 12px; font-size:18px; font-weight:700; color:#4C1D95;">Código de Seguridad 2FA</h2>
                          <p style="margin:0 0 28px; font-size:14px; line-height:1.6; color:#4B5563;">Estimado cliente, utilice el siguiente código único de verificación para autenticar su acceso al portal:</p>

                          <table role="presentation" cellpadding="0" cellspacing="0" border="0" align="center" style="margin:0 auto 28px;">
                            <tr>
                              <td align="center" style="background-color:#F5F3FF; border:2px solid #7C3AED; border-radius:10px; padding:18px 28px;">
                                <span style="font-family:'SF Mono', Consolas, Monaco, monospace; font-size:34px; font-weight:700; letter-spacing:10px; color:#5B21B6; padding-left:10px;">{{CODIGO_OTP}}</span>
                              </td>
                            </tr>
                          </table>
                        </td>
                      </tr>

                      <!-- Aviso -->
                      <tr>
                        <td style="padding:0 32px 32px;">
                          <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
                            <tr>
                              <td style="background-color:#FAF5FF; border-left:4px solid #7C3AED; border-radius:6px; padding:14px 16px;">
                                <p style="margin:0; font-size:12.5px; line-height:1.6; color:#4C1D95;"><strong>Seguridad bancaria:</strong> este código expira en <strong>3 minutos</strong> y es de un solo uso. Nuestro personal jamás le solicitará este código por teléfono o mensaje.</p>
                              </td>
                            </tr>
                          </table>
                        </td>
                      </tr>

                      <!-- Pie -->
                      <tr>
                        <td align="center" style="background-color:#F5F3FF; border-top:1px solid #DDD6FE; padding:22px 32px;">
                          <p style="margin:0; font-size:11px; line-height:1.6; color:#6B7280;">Este es un mensaje automático de seguridad. Si no intentó iniciar sesión, cambie su contraseña de inmediato.<br>&copy; 2026 GestoPago Banco Digital Inc. Todos los derechos reservados.</p>
                        </td>
                      </tr>

                    </table>
                  </td>
                </tr>
              </table>
            </body>
            </html>
            """;
        return plantilla.replace("{{CODIGO_OTP}}", escaparHtml(codigoOtp));
    }

    private String construirHtmlTransaccionFallida(
            String estatus,
            String folio,
            String cuenta,
            String producto,
            String referencia,
            String monto,
            String upc,
            String fecha,
            String motivo,
            String codigoProveedor) {
        String plantilla = """
            <!DOCTYPE html>
            <html lang="es">
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <title>Transacción no completada - GestoPago Banco Digital</title>
            </head>
            <body style="margin:0; padding:0; background-color:#F3F0FA; font-family:'Segoe UI', Roboto, Helvetica, Arial, sans-serif; color:#1F2937;">
              <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="background-color:#F3F0FA; padding:36px 0;">
                <tr>
                  <td align="center">
                    <table role="presentation" width="560" cellpadding="0" cellspacing="0" border="0" style="max-width:560px; width:100%; background-color:#FFFFFF; border-radius:12px; border:1px solid #DDD6FE; overflow:hidden;">

                      <!-- Encabezado -->
                      <tr>
                        <td align="center" style="background-color:#5B21B6; padding:28px 32px 22px;">
                          <h1 style="margin:0; font-size:20px; font-weight:700; letter-spacing:1.5px; color:#FFFFFF; text-transform:uppercase;">GestoPago Banco Digital</h1>
                          <div style="margin-top:6px; font-size:11px; letter-spacing:1px; color:#DDD6FE; text-transform:uppercase;">Aviso de operación transaccional</div>
                        </td>
                      </tr>
                      <tr><td style="height:4px; background-color:#E11D48; font-size:0; line-height:0;">&nbsp;</td></tr>

                      <!-- Título y estatus -->
                      <tr>
                        <td style="padding:30px 32px 16px;">
                          <div style="display:inline-block; background-color:#FFE4E6; color:#9F1239; font-size:12px; font-weight:700; padding:5px 12px; border-radius:999px; letter-spacing:0.5px;">{{ESTATUS}}</div>
                          <h2 style="margin:12px 0 8px; font-size:19px; font-weight:700; color:#18181B;">Tu transacción no pudo completarse</h2>
                          <p style="margin:0; font-size:14px; line-height:1.6; color:#52525B;">Te compartimos el detalle de la operación registrada en tu historial. <strong>No se aplicó ningún cargo definitivo a tu cuenta.</strong></p>
                        </td>
                      </tr>

                      <!-- Tabla de detalle -->
                      <tr>
                        <td style="padding:8px 32px 24px;">
                          <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="border:1px solid #E4DFEE; border-radius:10px; overflow:hidden; font-size:13.5px;">
                            <tr style="background-color:#FAF9FC;">
                              <td style="padding:11px 14px; color:#52525B; border-bottom:1px solid #E4DFEE;">Producto</td>
                              <td align="right" style="padding:11px 14px; font-weight:700; color:#18181B; border-bottom:1px solid #E4DFEE;">{{PRODUCTO}}</td>
                            </tr>
                            <tr>
                              <td style="padding:11px 14px; color:#52525B; border-bottom:1px solid #E4DFEE;">Importe</td>
                              <td align="right" style="padding:11px 14px; font-weight:700; color:#BE123C; border-bottom:1px solid #E4DFEE;">{{MONTO}}</td>
                            </tr>
                            <tr style="background-color:#FAF9FC;">
                              <td style="padding:11px 14px; color:#52525B; border-bottom:1px solid #E4DFEE;">Cuenta</td>
                              <td align="right" style="padding:11px 14px; font-family:Consolas, monospace; color:#18181B; border-bottom:1px solid #E4DFEE;">{{CUENTA}}</td>
                            </tr>
                            <tr>
                              <td style="padding:11px 14px; color:#52525B; border-bottom:1px solid #E4DFEE;">Teléfono / Referencia</td>
                              <td align="right" style="padding:11px 14px; font-family:Consolas, monospace; color:#18181B; border-bottom:1px solid #E4DFEE;">{{REFERENCIA}}</td>
                            </tr>
                            <tr style="background-color:#FAF9FC;">
                              <td style="padding:11px 14px; color:#52525B; border-bottom:1px solid #E4DFEE;">Folio / UPC</td>
                              <td align="right" style="padding:11px 14px; font-family:Consolas, monospace; color:#18181B; border-bottom:1px solid #E4DFEE;">{{FOLIO}} · {{UPC}}</td>
                            </tr>
                            <tr>
                              <td style="padding:11px 14px; color:#52525B; border-bottom:1px solid #E4DFEE;">Fecha y hora</td>
                              <td align="right" style="padding:11px 14px; color:#18181B; border-bottom:1px solid #E4DFEE;">{{FECHA}}</td>
                            </tr>
                            <tr style="background-color:#FAF9FC;">
                              <td style="padding:11px 14px; color:#52525B; border-bottom:1px solid #E4DFEE;">Código proveedor</td>
                              <td align="right" style="padding:11px 14px; font-family:Consolas, monospace; color:#18181B; border-bottom:1px solid #E4DFEE;">{{CODIGO_PROVEEDOR}}</td>
                            </tr>
                            <tr>
                              <td style="padding:11px 14px; color:#52525B;">Motivo</td>
                              <td align="right" style="padding:11px 14px; font-weight:600; color:#9F1239;">{{MOTIVO}}</td>
                            </tr>
                          </table>
                        </td>
                      </tr>

                      <!-- Aviso -->
                      <tr>
                        <td style="padding:0 32px 28px;">
                          <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
                            <tr>
                              <td style="background-color:#FAF5FF; border-left:4px solid #7C3AED; border-radius:6px; padding:14px 16px;">
                                <p style="margin:0; font-size:12.5px; line-height:1.6; color:#4C1D95;"><strong>¿No reconoces este intento?</strong> Revisa tu historial de operaciones y actualiza tu NIP o contraseña desde la sección de <strong>Seguridad</strong>.</p>
                              </td>
                            </tr>
                          </table>
                        </td>
                      </tr>

                      <!-- Pie -->
                      <tr>
                        <td align="center" style="background-color:#F5F3FF; border-top:1px solid #DDD6FE; padding:20px 32px;">
                          <p style="margin:0; font-size:11px; line-height:1.6; color:#6B7280;">Este es un mensaje automático de GestoPago Banco Digital.<br>&copy; 2026 GestoPago Banco Digital. Todos los derechos reservados.</p>
                        </td>
                      </tr>

                    </table>
                  </td>
                </tr>
              </table>
            </body>
            </html>
            """;

        return plantilla
                .replace("{{ESTATUS}}", escaparHtml(estatus))
                .replace("{{PRODUCTO}}", escaparHtml(producto))
                .replace("{{MONTO}}", escaparHtml(monto))
                .replace("{{CUENTA}}", escaparHtml(cuenta))
                .replace("{{REFERENCIA}}", escaparHtml(referencia))
                .replace("{{FOLIO}}", escaparHtml(folio))
                .replace("{{UPC}}", escaparHtml(upc))
                .replace("{{FECHA}}", escaparHtml(fecha))
                .replace("{{CODIGO_PROVEEDOR}}", escaparHtml(codigoProveedor))
                .replace("{{MOTIVO}}", escaparHtml(motivo));
    }

    private static String escaparHtml(String texto) {
        if (texto == null) {
            return "";
        }
        return texto
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private boolean enviarConResend(
            String destinatario,
            String asunto,
            String contenidoPlano,
            String contenidoHtml,
            String etiquetaLog) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(resendApiKey.trim());

            String sender = (remitente != null && remitente.contains("@") && !remitente.endsWith("@gmail.com"))
                    ? remitente
                    : "GestoPago Banco Digital <onboarding@resend.dev>";

            Map<String, Object> body = new HashMap<>();
            body.put("from", sender);
            body.put("to", Collections.singletonList(destinatario));
            body.put("subject", asunto);
            body.put("text", contenidoPlano);
            body.put("html", contenidoHtml);

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);
            restTemplate.postForEntity("https://api.resend.com/emails", request, String.class);
            log.info("[{}] Correo enviado exitosamente a {} vía Resend HTTPS API", etiquetaLog, destinatario);
            return true;
        } catch (Exception e) {
            log.warn("[{} RESEND ERROR] No se pudo enviar vía Resend: {}. Intentando siguiente método...", etiquetaLog, e.getMessage());
            return false;
        }
    }

    private boolean enviarConBrevo(
            String destinatario,
            String asunto,
            String contenidoPlano,
            String contenidoHtml,
            String etiquetaLog) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("api-key", brevoApiKey.trim());

            if (remitente == null || remitente.trim().isEmpty()) {
                log.warn("[{} BREVO ERROR] MAIL_USERNAME no configurado. Intentando fallback...", etiquetaLog);
                return false;
            }
            String senderEmail = remitente.trim();

            Map<String, Object> body = new HashMap<>();
            body.put("sender", Map.of("name", "GestoPago Banco Digital", "email", senderEmail));
            body.put("to", List.of(Map.of("email", destinatario)));
            body.put("subject", asunto);
            body.put("textContent", contenidoPlano);
            body.put("htmlContent", contenidoHtml);

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);
            restTemplate.postForEntity("https://api.brevo.com/v3/smtp/email", request, String.class);
            log.info("[{}] Correo enviado exitosamente a {} vía Brevo HTTPS API", etiquetaLog, destinatario);
            return true;
        } catch (org.springframework.web.client.HttpStatusCodeException e) {
            log.warn("[{} BREVO ERROR] Rechazado por Brevo HTTP {}: {}. Intentando fallback...", etiquetaLog, e.getStatusCode(), e.getResponseBodyAsString());
            return false;
        } catch (Exception e) {
            log.warn("[{} BREVO ERROR] Error inesperado vía Brevo: {}. Intentando fallback...", etiquetaLog, e.getMessage());
            return false;
        }
    }

    private void enviarConSmtp(
            String destinatario,
            String asunto,
            String contenidoPlano,
            String contenidoHtml,
            String etiquetaLog) {
        try {
            jakarta.mail.internet.MimeMessage mimeMessage = mailSender.createMimeMessage();
            org.springframework.mail.javamail.MimeMessageHelper helper =
                    new org.springframework.mail.javamail.MimeMessageHelper(mimeMessage, true, "UTF-8");

            if (remitente != null && !remitente.trim().isEmpty()) {
                helper.setFrom(remitente, "GestoPago Banco Digital");
            }
            helper.setTo(destinatario);
            helper.setSubject(asunto);
            helper.setText(contenidoPlano, contenidoHtml);

            mailSender.send(mimeMessage);
            log.info("[{}] Correo enviado exitosamente a {} vía SMTP convencional", etiquetaLog, destinatario);
        } catch (Exception e) {
            log.error("[{} SMTP ERROR] Error enviando a {} vía SMTP: {}", etiquetaLog, destinatario, e.getMessage());
        }
    }
}
