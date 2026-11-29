package com.eranitor.tcc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AlterarSenhaDTO(
        @NotBlank(message = "A senha atual é obrigatória.")
        @Size(max = 72, message = "A senha atual deve ter no máximo 72 caracteres.")
        String senhaAtual,

        @NotBlank(message = "A nova senha é obrigatória.")
        @Size(min = 8, max = 72, message = "A nova senha deve ter entre 8 e 72 caracteres.")
        String novaSenha,

        @NotBlank(message = "A confirmação da nova senha é obrigatória.")
        @Size(max = 72, message = "A confirmação deve ter no máximo 72 caracteres.")
        String confirmarSenha
) {
}
