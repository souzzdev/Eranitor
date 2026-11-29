package com.eranitor.tcc.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Limites curtos evitam trabalho desnecessário no BCrypt com entradas gigantes. */
public record AuthenticationDTO(
        @NotBlank(message = "Email não pode estar vazio")
        @Email(message = "Email deve ser válido")
        @Size(max = 254, message = "Email deve ter no máximo 254 caracteres")
        String email,

        @NotBlank(message = "Senha não pode estar vazia")
        @Size(max = 72, message = "Senha deve ter no máximo 72 caracteres")
        String password
) {
}
