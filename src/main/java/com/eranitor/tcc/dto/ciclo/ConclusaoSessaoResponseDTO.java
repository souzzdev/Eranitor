package com.eranitor.tcc.dto.ciclo;
import java.util.List;
import java.time.Instant;
import java.math.BigDecimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.fasterxml.jackson.annotation.JsonInclude;
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ConclusaoSessaoResponseDTO(
        SessaoResponseDTO sessao,
        ResumoExecucaoResponseDTO execucao,
        ResumoExecucaoResponseDTO proximaExecucao
) {}
