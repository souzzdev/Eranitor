package com.eranitor.tcc.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * Snapshot imutável de email -> id de usuário, usado somente para aceitar,
 * durante uma janela explícita, tokens antigos cujo subject ainda é o email.
 *
 * O registro nunca é reescrito: se o email for alterado ou reutilizado por
 * outra conta, o token antigo continua apontando para o id original.
 */
@Entity
@Table(name = "jwt_identidade_email")
public class JwtIdentidadeEmail {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "email", nullable = false, unique = true, length = 320)
    private String email;

    @Column(name = "id_usuario", nullable = false)
    private Long idUsuario;

    @Column(name = "criado_em", nullable = false)
    private LocalDateTime criadoEm;

    public JwtIdentidadeEmail() {
    }

    public JwtIdentidadeEmail(String email, Long idUsuario, LocalDateTime criadoEm) {
        this.email = email;
        this.idUsuario = idUsuario;
        this.criadoEm = criadoEm;
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public Long getIdUsuario() {
        return idUsuario;
    }

    public LocalDateTime getCriadoEm() {
        return criadoEm;
    }
}
