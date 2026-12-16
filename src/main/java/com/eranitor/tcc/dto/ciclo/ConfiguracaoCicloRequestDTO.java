package com.eranitor.tcc.dto.ciclo;
import java.util.List;
import java.time.Instant;
import java.math.BigDecimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.fasterxml.jackson.annotation.JsonInclude;
@JsonInclude(JsonInclude.Include.ALWAYS)
@com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
public record ConfiguracaoCicloRequestDTO(
        @NotNull @Min(1) @Max(40)
        Integer disponibilidadeHoras,

        @NotEmpty @Size(max = 40)
        List<@NotNull @Valid MateriaConfiguracaoRequestDTO> materias
) {}
