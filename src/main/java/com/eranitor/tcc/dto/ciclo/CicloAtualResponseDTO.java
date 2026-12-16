package com.eranitor.tcc.dto.ciclo;
import java.util.List;
import java.time.Instant;
import java.math.BigDecimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.fasterxml.jackson.annotation.JsonInclude;
@JsonInclude(JsonInclude.Include.ALWAYS)
public record CicloAtualResponseDTO(
        Long cicloId,
        boolean ativo,
        Integer disponibilidadeHoras,
        Integer versaoConfig,
        Instant criadoEm,
        Instant epocaInicioEm,
        List<MateriaConfiguracaoResponseDTO> materias,
        ExecucaoAtualResponseDTO execucaoAtual
) {}
