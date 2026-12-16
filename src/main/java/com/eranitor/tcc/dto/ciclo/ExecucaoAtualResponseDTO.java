package com.eranitor.tcc.dto.ciclo;
import java.util.List;
import java.time.Instant;
import java.math.BigDecimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.fasterxml.jackson.annotation.JsonInclude;
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ExecucaoAtualResponseDTO(
        Long execucaoId,
        Integer numero,
        String status,
        Instant iniciadaEm,
        Integer disponibilidadeHoras,
        Integer versaoConfig,
        Instant epocaInicioEm,
        Integer totalSessoes,
        Integer sessoesConcluidas,
        List<MateriaExecucaoResponseDTO> materias,
        List<SessaoResponseDTO> sessoes
) {}
