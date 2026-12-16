package com.eranitor.tcc.dto.ciclo;
import java.util.List;
import java.time.Instant;
import java.math.BigDecimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.fasterxml.jackson.annotation.JsonInclude;
@JsonInclude(JsonInclude.Include.ALWAYS)
@com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
public record MateriaConfiguracaoRequestDTO(
        @NotNull @Positive
        Long materiaId,

        @NotNull @Min(1) @Max(5)
        Integer dificuldade,

        @NotNull @Min(1) @Max(5)
        Integer conteudo
) {}
