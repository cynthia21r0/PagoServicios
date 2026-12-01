package com.proyecto.servicios.util;

import java.util.Locale;

public final class GestoPagoMessageTranslator {

    private GestoPagoMessageTranslator() {
    }

    public static String traducirExito(String texto) {
        try {
            String limpio = limpiar(texto);
            if (limpio.isEmpty() || pareceMensajeTecnico(limpio)) {
                return "Tu operación se realizó correctamente.";
            }
            String lower = limpio.toLowerCase(Locale.ROOT);
            if (lower.equals("ok") || lower.equals("approved") || lower.equals("success")
                    || lower.equals("transaccion exitosa") || lower.equals("transacción exitosa")
                    || lower.equals("operacion exitosa") || lower.equals("operación exitosa")) {
                return "Tu pago o recarga se realizó correctamente.";
            }
            return limpio;
        } catch (Exception ignored) {
            return "Tu pago o recarga se realizó correctamente.";
        }
    }

    public static String traducirRechazo(String codigo, String texto) {
        try {
            String cod = limpiar(codigo);
            String limpio = limpiar(texto);
            String lower = limpio.toLowerCase(Locale.ROOT);

            if ("55".equals(cod)
                    || lower.contains("validips")
                    || lower.contains("validationcompleted=false")
                    || lower.contains("isvalid=false")
                    || lower.contains("ip no autorizada")
                    || lower.contains("ip not allowed")) {
                return "La compra fue rechazada por el proveedor por restricción de origen (IP no autorizada). No se realizó ningún cargo a tu cuenta.";
            }

            if (lower.contains("saldo insuficiente") || lower.contains("insufficient")
                    || lower.contains("sin saldo") || lower.contains("sin fondos")
                    || lower.contains("fondos insuficientes") || lower.contains("low balance")) {
                return "El proveedor no cuenta con saldo disponible en este momento para completar la operación. No se realizó ningún cargo a tu cuenta.";
            }

            if (lower.contains("telefono") || lower.contains("teléfono")
                    || lower.contains("numero invalido") || lower.contains("número inválido")
                    || lower.contains("invalid phone") || lower.contains("msisdn")
                    || lower.contains("subscriber") || lower.contains("numero destino")) {
                return "El número de teléfono ingresado no es válido o no corresponde a la compañía seleccionada. Verifica los 10 dígitos e intenta de nuevo.";
            }

            if (lower.contains("referencia") || lower.contains("reference")
                    || lower.contains("cuenta invalida") || lower.contains("cuenta inválida")
                    || lower.contains("contrato") || lower.contains("contract")
                    || lower.contains("invalid account")) {
                return "La referencia o número de cuenta no fue reconocida por el servicio. Verifica los datos e intenta nuevamente.";
            }

            if (lower.contains("duplicad") || lower.contains("duplicate")
                    || lower.contains("repetid") || lower.contains("ya fue realizad")) {
                return "Ya existe una operación idéntica procesada hace unos momentos. Espera un minuto antes de intentarlo nuevamente.";
            }

            if (lower.contains("monto") || lower.contains("amount")
                    || lower.contains("importe") || lower.contains("denominacion")
                    || lower.contains("denominación")) {
                return "El monto indicado no es válido para este servicio. Verifica el importe permitido e intenta nuevamente.";
            }

            if (lower.contains("timeout") || lower.contains("timed out")
                    || lower.contains("tiempo de espera") || lower.contains("expired")
                    || lower.contains("expir")) {
                return "El proveedor tardó demasiado en responder y canceló la operación. No se realizó ningún cargo; intenta de nuevo en unos momentos.";
            }

            if (lower.contains("token") || lower.contains("unauthorized")
                    || lower.contains("forbidden") || lower.contains("api key")
                    || lower.contains("apikey") || lower.contains("credencial")
                    || lower.contains("autenticacion") || lower.contains("autenticación")) {
                return "No fue posible autenticar la operación con el proveedor de pagos. No se realizó ningún cargo; intenta más tarde.";
            }

            if (lower.contains("no disponible") || lower.contains("unavailable")
                    || lower.contains("mantenimiento") || lower.contains("maintenance")
                    || lower.contains("carrier") || lower.contains("operador")
                    || lower.contains("fuera de servicio") || lower.contains("out of service")
                    || lower.contains("producto inactivo") || lower.contains("servicio inactivo")) {
                return "Este servicio no está disponible temporalmente con el proveedor. No se realizó ningún cargo; intenta más tarde.";
            }

            if (limpio.isEmpty() || pareceMensajeTecnico(limpio)) {
                return "La operación fue rechazada por el proveedor de pagos. No se realizó ningún cargo a tu cuenta.";
            }

            return limpio;
        } catch (Exception ignored) {
            return "La operación fue rechazada por el proveedor de pagos. No se realizó ningún cargo a tu cuenta.";
        }
    }

    public static String traducirNoEnviado(String motivo) {
        try {
            String limpio = limpiar(motivo);
            String upper = limpio.toUpperCase(Locale.ROOT);
            if (upper.equals("SIN_TOKEN") || upper.contains("TOKEN")) {
                return "El servicio de pagos se está sincronizando con el proveedor. No se realizó ningún cargo; intenta nuevamente en unos momentos.";
            }
            if (upper.equals("ERROR_CIFRADO") || upper.contains("CIFRA") || upper.contains("CRYPTO")) {
                return "No pudimos preparar la solicitud de pago de forma segura. No se realizó ningún cargo; intenta más tarde.";
            }
            if (upper.equals("SIN_CONEXION") || upper.contains("CONEX") || upper.contains("CONNECT")) {
                return "No pudimos conectarnos con el proveedor de pagos en este momento. No se realizó ningún cargo; intenta más tarde.";
            }
            if (upper.startsWith("HTTP_401") || upper.startsWith("HTTP_403")) {
                return "El proveedor de pagos no autorizó la solicitud en este momento. No se realizó ningún cargo; intenta más tarde.";
            }
            if (upper.startsWith("HTTP_404")) {
                return "El servicio solicitado no está disponible en este momento con el proveedor. No se realizó ningún cargo.";
            }
            if (upper.startsWith("HTTP_4")) {
                return "El proveedor no pudo aceptar los datos de la operación. Verifica la información e intenta nuevamente; no se realizó ningún cargo.";
            }
            if (upper.startsWith("HTTP_5")) {
                return "El proveedor de pagos presenta una falla temporal. No se realizó ningún cargo; intenta nuevamente más tarde.";
            }
            if (limpio.isEmpty() || pareceMensajeTecnico(limpio)) {
                return "No fue posible completar la comunicación con el proveedor de pagos. No se realizó ningún cargo a tu cuenta.";
            }
            return limpio;
        } catch (Exception ignored) {
            return "No fue posible completar la comunicación con el proveedor de pagos. No se realizó ningún cargo a tu cuenta.";
        }
    }

    public static String traducirIncierto(String codigo, String motivo) {
        try {
            String cod = limpiar(codigo).toUpperCase(Locale.ROOT);
            String limpio = limpiar(motivo);
            if (cod.equals("TIMEOUT") || cod.equals("RESPUESTA_VACIA")
                    || cod.equals("RESPUESTA_ILEGIBLE") || cod.equals("SIN_CODIGO")
                    || cod.startsWith("HTTP_5") || cod.equals("ERROR_DESCONOCIDO")
                    || limpio.isEmpty() || pareceMensajeTecnico(limpio)) {
                return "El proveedor tardó en confirmar la operación. Tu pago está en proceso de validación; revisa tu historial en unos minutos antes de intentarlo nuevamente.";
            }
            return limpio;
        } catch (Exception ignored) {
            return "Tu pago está en proceso de validación con el proveedor. Revisa tu historial en unos minutos.";
        }
    }

    public static String traducirErrorTecnico(Throwable ex, String fallback) {
        try {
            String baseFallback = (fallback != null && !fallback.isBlank())
                    ? fallback.trim()
                    : "Ocurrió un inconveniente temporal al procesar tu solicitud. Intenta nuevamente en unos momentos.";
            if (ex == null || ex.getMessage() == null || ex.getMessage().isBlank()) {
                return baseFallback;
            }
            String msg = ex.getMessage().trim();
            if (pareceMensajeTecnico(msg)) {
                return baseFallback;
            }
            return msg;
        } catch (Exception ignored) {
            return "Ocurrió un inconveniente temporal al procesar tu solicitud. Intenta nuevamente en unos momentos.";
        }
    }

    public static boolean pareceMensajeTecnico(String texto) {
        if (texto == null || texto.isBlank()) {
            return true;
        }
        String t = texto.trim();
        String lower = t.toLowerCase(Locale.ROOT);

        if ((t.startsWith("{") && (t.contains("=") || t.contains("\":")))
                || (t.startsWith("<") && t.endsWith(">"))
                || t.startsWith("[")) {
            return true;
        }

        return lower.contains("exception")
                || lower.contains("error_")
                || lower.contains("http_")
                || lower.contains("sin_token")
                || lower.contains("sin_conexion")
                || lower.contains("sin_codigo")
                || lower.contains("respuesta_vacia")
                || lower.contains("respuesta_ilegible")
                || lower.contains("validips")
                || lower.contains("validationcompleted")
                || lower.contains("isvalid=")
                || lower.contains("feign")
                || lower.contains("java.")
                || lower.contains("javax.")
                || lower.contains("jakarta.")
                || lower.contains("org.springframework")
                || lower.contains("hibernate")
                || lower.contains("sqlstate")
                || lower.contains("nullpointer")
                || lower.contains("bad gateway")
                || lower.contains("internal server error")
                || lower.contains("service unavailable")
                || lower.contains("gateway timeout")
                || lower.contains("connection refused")
                || lower.contains("read timed out")
                || lower.contains("connect timed out")
                || lower.contains("unknownhost")
                || lower.contains("stacktrace");
    }

    private static String limpiar(String valor) {
        return valor == null ? "" : valor.trim();
    }
}
