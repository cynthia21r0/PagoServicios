package com.proyecto.servicios.service.Impl;

import com.proyecto.servicios.service.EmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailServiceImpl implements EmailService {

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

        if (resendApiKey != null && !resendApiKey.trim().isEmpty()
                && enviarConResend(destinatario, asunto, contenidoPlano, contenidoHtml)) {
            return;
        }

        if (brevoApiKey != null && !brevoApiKey.trim().isEmpty()
                && enviarConBrevo(destinatario, asunto, contenidoPlano, contenidoHtml)) {
            return;
        }

        enviarConSmtp(destinatario, asunto, contenidoPlano, contenidoHtml);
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
        return plantilla.replace("{{CODIGO_OTP}}", codigoOtp);
    }

    private boolean enviarConResend(String destinatario, String asunto, String contenidoPlano, String contenidoHtml) {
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
            log.info("[EMAIL 2FA] Código OTP enviado exitosamente a {} vía Resend HTTPS API", destinatario);
            return true;
        } catch (Exception e) {
            log.warn("[EMAIL 2FA RESEND ERROR] No se pudo enviar vía Resend: {}. Intentando siguiente método...", e.getMessage());
            return false;
        }
    }

    private boolean enviarConBrevo(String destinatario, String asunto, String contenidoPlano, String contenidoHtml) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("api-key", brevoApiKey.trim());

            if (remitente == null || remitente.trim().isEmpty()) {
                log.warn("[EMAIL 2FA BREVO ERROR] MAIL_USERNAME no configurado. Intentando fallback...");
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
            log.info("[EMAIL 2FA] Código OTP enviado exitosamente a {} vía Brevo HTTPS API", destinatario);
            return true;
        } catch (org.springframework.web.client.HttpStatusCodeException e) {
            log.warn("[EMAIL 2FA BREVO ERROR] Rechazado por Brevo HTTP {}: {}. Intentando fallback...", e.getStatusCode(), e.getResponseBodyAsString());
            return false;
        } catch (Exception e) {
            log.warn("[EMAIL 2FA BREVO ERROR] Error inesperado vía Brevo: {}. Intentando fallback...", e.getMessage());
            return false;
        }
    }

    private void enviarConSmtp(String destinatario, String asunto, String contenidoPlano, String contenidoHtml) {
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
            log.info("[EMAIL 2FA] Código OTP enviado exitosamente a {} vía SMTP convencional", destinatario);
        } catch (Exception e) {
            log.error("[EMAIL 2FA SMTP ERROR] Error enviando a {} vía SMTP: {}", destinatario, e.getMessage());
        }
    }
}
