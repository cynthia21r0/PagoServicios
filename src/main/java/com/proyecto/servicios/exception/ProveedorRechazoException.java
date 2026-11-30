package com.proyecto.servicios.exception;

public class ProveedorRechazoException extends OperacionNoProcesableException {

    private final String codigoProveedor;
    private final String mensajeProveedor;

    public ProveedorRechazoException(String codigoProveedor) {
        this(codigoProveedor, null);
    }

    public ProveedorRechazoException(String codigoProveedor, String mensajeProveedor) {
        super(resolverMensaje(mensajeProveedor));
        this.codigoProveedor = codigoProveedor;
        this.mensajeProveedor = (mensajeProveedor != null && !mensajeProveedor.isBlank())
                ? mensajeProveedor.trim()
                : null;
    }

    private static String resolverMensaje(String mensajeProveedor) {
        if (mensajeProveedor != null && !mensajeProveedor.isBlank()) {
            return mensajeProveedor.trim();
        }
        return "La operación fue rechazada por el proveedor.";
    }

    public String getCodigoProveedor() {
        return codigoProveedor;
    }

    public String getMensajeProveedor() {
        return mensajeProveedor;
    }
}
