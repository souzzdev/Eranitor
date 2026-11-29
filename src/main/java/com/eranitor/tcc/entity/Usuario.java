package com.eranitor.tcc.entity;

import com.eranitor.tcc.enums.UsuarioRole;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Entity
@Table (name = "usuario")
@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
public class Usuario implements UserDetails {

    @Id
    @GeneratedValue (strategy = GenerationType.IDENTITY)
    @Column (name = "idusuario")
    private Long idUsuario;

    @Column (name = "nome")
    private String nome;

    @Column(name = "login", nullable = false, unique = true)
    private String email;

    @JsonIgnore
    @Column (name = "senhahash")
    private String password;

    @Column (name = "serie")
    private String serie;

    @Column (name = "instituicao")
    private String instituicao;

    @Column (name = "criadoem")
    private LocalDateTime criadoEm;

    private UsuarioRole role;

    public Usuario (String email, String password, UsuarioRole role) {
        this.email = email;
        this.password = password;
        this.role = role;

    }

    @JsonIgnore
    @OneToMany (mappedBy = "usuario", fetch = FetchType.LAZY)
    private List<Desempenho> desempenhos;

    @JsonIgnore
    @OneToMany (mappedBy = "usuario", fetch = FetchType.LAZY)
    private List<Materia> materias;

    @JsonIgnore
    @OneToMany (mappedBy = "usuario", fetch = FetchType.LAZY)
    private List<Agenda> agenda;

    @Column(name = "meta_semanal_horas")
    private Integer metaSemanalHoras;

    /** Incrementada em troca de senha/e-mail, logout e revogação administrativa. */
    @Column(name = "credential_version")
    private Long credentialVersion = 0L;

    /** Geração do refresh token vigente; incrementada a cada renovação. */
    @Column(name = "refresh_generation")
    private Long refreshGeneration = 0L;

    /** Linhas criadas antes destas colunas são tratadas como versão/geração zero. */
    public Long getCredentialVersion() {
        return credentialVersion == null ? 0L : credentialVersion;
    }

    public Long getRefreshGeneration() {
        return refreshGeneration == null ? 0L : refreshGeneration;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        if(this.role == UsuarioRole.ADMIN) return List.of(new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("ROLE_USER"));
        else return List.of(new SimpleGrantedAuthority("ROLE_USER"));
    }

    @Override
    public @Nullable String getPassword() {
        return password;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return UserDetails.super.isAccountNonExpired();
    }

    @Override
    public boolean isAccountNonLocked() {
        return UserDetails.super.isAccountNonLocked();
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return UserDetails.super.isCredentialsNonExpired();
    }

    @Override
    public boolean isEnabled() {
        return UserDetails.super.isEnabled();
    }
}
