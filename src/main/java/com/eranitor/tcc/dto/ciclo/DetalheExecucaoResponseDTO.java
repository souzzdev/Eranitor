package com.eranitor.tcc.dto.ciclo;
import java.util.List;
import java.time.Instant;
import java.math.BigDecimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.fasterxml.jackson.annotation.JsonInclude;
@JsonInclude(JsonInclude.Include.ALWAYS)
public record DetalheExecucaoResponseDTO(
        Long execucaoId,
        Long cicloId,
        Integer numero,
        String status,
        Instant iniciadaEm,
        Instant encerradaEm,
        Integer disponibilidadeHoras,
        Integer versaoConfig,
        Instant epocaInicioEm,
        List<MateriaExecucaoResponseDTO> materias,
        List<SessaoResponseDTO> sessoes
) {}
