package com.eranitor.tcc.dto.ciclo;
import java.util.List;
import java.time.Instant;
import java.math.BigDecimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.fasterxml.jackson.annotation.JsonInclude;
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ResumoCicloResponseDTO(
        Long cicloId,
        Integer disponibilidadeHoras,
        boolean ativo,
        Instant criadoEm,
        Instant arquivadoEm,
        ConfigArquivadaResponseDTO configArquivada,
        Integer totalExecucoes,
        Instant ultimaExecucaoEm,
        Integer ultimaExecucaoNumero
) {}
