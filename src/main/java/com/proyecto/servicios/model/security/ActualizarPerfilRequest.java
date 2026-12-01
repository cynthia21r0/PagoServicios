package com.proyecto.servicios.model.security;

import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ActualizarPerfilRequest {

    @NotBlank(message = "El primer nombre es obligatorio")
    @Size(min = 2, max = 30, message = "El nombre debe tener entre 2 y 30 caracteres")
    private String nombre;

    @Size(max = 30, message = "El segundo nombre no puede exceder 30 caracteres")
    private String segundoNombre;

    @NotBlank(message = "El apellido paterno es obligatorio")
    @Size(min = 2, max = 30, message = "El apellido paterno debe tener entre 2 y 30 caracteres")
    private String apellidoPaterno;

    @NotBlank(message = "El apellido materno es obligatorio")
    @Size(min = 2, max = 30, message = "El apellido materno debe tener entre 2 y 30 caracteres")
    private String apellidoMaterno;

    @NotBlank(message = "El teléfono móvil es obligatorio")
    @Pattern(regexp = "^[1-9]\\d{9}$", message = "El teléfono debe contener exactamente 10 dígitos y no iniciar con 0")
    private String telefono;

    @NotBlank(message = "El estado civil es obligatorio")
    private String estadoCivil;

    @NotBlank(message = "La ocupación es obligatoria")
    @Size(min = 2, max = 30, message = "La ocupación debe tener entre 2 y 30 caracteres")
    private String ocupacion;

    @NotNull(message = "El ingreso mensual es obligatorio")
    @DecimalMin(value = "0.01", message = "El ingreso mensual debe ser mayor a 0")
    private BigDecimal ingresoMensual;

    @NotBlank(message = "La calle es obligatoria")
    @Size(min = 2, max = 50, message = "La calle debe tener entre 2 y 50 caracteres")
    private String calle;

    @NotBlank(message = "El número exterior es obligatorio")
    @Size(max = 10, message = "El número exterior no puede exceder 10 caracteres")
    private String numeroExterior;

    @Size(max = 10, message = "El número interior no puede exceder 10 caracteres")
    private String numeroInterior;

    @NotBlank(message = "La colonia es obligatoria")
    @Size(min = 2, max = 50, message = "La colonia debe tener entre 2 y 50 caracteres")
    private String colonia;

    @Size(max = 50, message = "La localidad no puede exceder 50 caracteres")
    private String localidad;

    @NotBlank(message = "El municipio o alcaldía es obligatorio")
    @Size(min = 2, max = 50, message = "El municipio debe tener entre 2 y 50 caracteres")
    private String municipio;

    @Size(max = 50, message = "La ciudad no puede exceder 50 caracteres")
    private String ciudad;

    @NotBlank(message = "El estado es obligatorio")
    private String estado;

    @Size(max = 50, message = "El país no puede exceder 50 caracteres")
    private String pais;

    @NotNull(message = "El código postal es obligatorio")
    @Min(value = 1000, message = "El código postal debe ser válido")
    @Max(value = 99999, message = "El código postal no puede exceder 5 dígitos")
    private Integer codigoPostal;
}
