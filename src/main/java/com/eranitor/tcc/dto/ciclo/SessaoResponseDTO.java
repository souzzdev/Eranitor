package com.eranitor.tcc.dto.ciclo;
import java.util.List;
import java.time.Instant;
import java.math.BigDecimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.fasterxml.jackson.annotation.JsonInclude;
@JsonInclude(JsonInclude.Include.ALWAYS)
public record SessaoResponseDTO(
        Long sessaoId,
        Integer ordem,
        Long materiaId,
        String nomeMateria,
        Integer duracaoMinutos,
        boolean concluida,
        Instant concluidaEm
) {}
