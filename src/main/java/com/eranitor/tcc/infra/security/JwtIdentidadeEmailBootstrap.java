package com.eranitor.tcc.infra.security;

import com.eranitor.tcc.services.IdentidadeEmailLegacyService;
import com.eranitor.tcc.repository.UsuarioRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Cria o snapshot email -> id no startup, antes de qualquer token ser validado. */
@Component
public class JwtIdentidadeEmailBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(JwtIdentidadeEmailBootstrap.class);

    private final UsuarioRepository usuarios;
    private final IdentidadeEmailLegacyService identidades;
    private final boolean habilitado;

    public JwtIdentidadeEmailBootstrap(
            UsuarioRepository usuarios,
            IdentidadeEmailLegacyService identidades,
            @Value("${api.security.token.legacy-email.enabled:false}") boolean habilitado) {
        this.usuarios = usuarios;
        this.identidades = identidades;
        this.habilitado = habilitado;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!habilitado) {
            log.info("jwt_identity event=snapshot_ignorado motivo=ponte_desligada");
            return;
        }

        long quantidade = usuarios.findAll().stream()
                .filter(usuario -> usuario.getIdUsuario() != null && usuario.getEmail() != null)
                .peek(usuario -> identidades.registrar(usuario.getEmail(), usuario.getIdUsuario()))
                .count();

        log.info("jwt_identity event=snapshot_usuarios_total={}", quantidade);
    }
}
