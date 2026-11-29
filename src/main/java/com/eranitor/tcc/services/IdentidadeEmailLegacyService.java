package com.eranitor.tcc.services;

import com.eranitor.tcc.entity.JwtIdentidadeEmail;
import com.eranitor.tcc.repository.JwtIdentidadeEmailRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;

/**
 * Resolve o subject email de tokens emitidos antes da migração para id.
 *
 * <p>O vínculo é criado uma única vez e nunca é atualizado. Assim, um token
 * antigo não pode ser transferido para outra conta que passe a usar o mesmo
 * email. O uso desta ponte ainda exige configuração explícita e prazo no
 * {@code TokenService}.</p>
 */
@Service
public class IdentidadeEmailLegacyService {

    private final JwtIdentidadeEmailRepository repository;

    public IdentidadeEmailLegacyService(JwtIdentidadeEmailRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public void registrar(String email, Long usuarioId) {
        if (email == null || email.isBlank() || usuarioId == null) {
            return;
        }

        String normalizado = normalizar(email);
        if (repository.findByEmail(normalizado).isPresent()) {
            return;
        }

        repository.saveAndFlush(
                new JwtIdentidadeEmail(normalizado, usuarioId, LocalDateTime.now()));
    }

    public Optional<Long> resolver(String email) {
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }

        return repository.findByEmail(normalizar(email))
                .map(JwtIdentidadeEmail::getIdUsuario);
    }

    public static String normalizar(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
