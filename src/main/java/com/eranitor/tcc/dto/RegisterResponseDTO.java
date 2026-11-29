package com.eranitor.tcc.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;

/**
 * Mantém o corpo antigo de /auth/register (status/message/timestamp) e acrescenta
 * a sessão já autenticada, evitando um segundo POST /auth/login no cliente.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RegisterResponseDTO(
        int status,
        String message,
        LocalDateTime timestamp,
        String token,
        String refreshToken,
        UsuarioResponseDTO usuario
) {
    public static RegisterResponseDTO sucesso(LoginResponseDTO autenticacao) {
        return new RegisterResponseDTO(
                201,
                "Usuário registrado com sucesso",
                LocalDateTime.now(),
                autenticacao.token(),
                autenticacao.refreshToken(),
                autenticacao.usuario()
        );
    }
}
