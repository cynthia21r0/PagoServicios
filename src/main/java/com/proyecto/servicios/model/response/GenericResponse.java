package com.proyecto.servicios.model.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.time.ZoneId;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class GenericResponse<T> {
    private String mensaje;
    private Integer status;
    private Integer codigo;
    @Builder.Default
    private LocalDateTime timestamp = LocalDateTime.now(ZoneId.of("America/Mexico_City"));
    private T data;
    private Object errores;
}
