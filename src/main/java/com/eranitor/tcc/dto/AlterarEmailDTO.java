package com.eranitor.tcc.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AlterarEmailDTO(
        @NotBlank(message = "O novo e-mail é obrigatório.")
        @Email(message = "Informe um e-mail válido.")
        @Size(max = 254, message = "O e-mail deve ter no máximo 254 caracteres.")
        String novoEmail,

        @NotBlank(message = "A senha atual é obrigatória para confirmar a alteração.")
        @Size(max = 72, message = "A senha atual deve ter no máximo 72 caracteres.")
        String senhaAtual
) {}