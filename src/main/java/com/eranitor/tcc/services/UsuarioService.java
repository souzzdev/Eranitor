package com.eranitor.tcc.services;

import com.eranitor.tcc.dto.*;
import com.eranitor.tcc.entity.Usuario;
import com.eranitor.tcc.infra.security.OwnershipService;
import com.eranitor.tcc.mapper.UsuarioMapper;
import com.eranitor.tcc.repository.UsuarioRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class UsuarioService {
    @Autowired
    UsuarioRepository repository;

    @Autowired
    private PasswordEncoder  passwordEncoder;

    @Autowired
    private UsuarioMapper usuarioMapper;

    @Autowired
    private OwnershipService ownership;


    public ResponseEntity<?> findByLogin(String login) {
        ownership.exigirLogin(login);

        Optional<Usuario> usuario = repository.findByEmail(login);

        if (usuario.isEmpty()) {
            return ResponseEntity
                    .status(HttpStatus.NOT_FOUND)
                    .body(new ErrorResponseDTO(
                            404,
                            "Usuário não encontrado!"
                    ));
        }

        return ResponseEntity.ok(usuarioMapper.toResponseDTO(usuario.get()));
    }

    public UsuarioResponseDTO getPerfil (String email) {
        ownership.exigirLogin(email);

        Usuario usuario = repository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("Usuário não encontrado"));

        return usuarioMapper.toResponseDTO(usuario);
    }

    public UsuarioResponseDTO updatePerfil (String email, AtualizarPerfilDTO dto) {
        ownership.exigirLogin(email);

        Usuario usuario = repository.findByEmail(email)
                .orElseThrow(() ->
                        new RuntimeException("Usuário não encontrado"));

        usuarioMapper.updateEntity(dto, usuario);
        Usuario usuarioAtualizado = repository.save(usuario);

        return usuarioMapper.toResponseDTO(usuarioAtualizado);
    }

    public void alterarEmail(String emailAtual, AlterarEmailDTO dto) {
        ownership.exigirLogin(emailAtual);

        Usuario usuario = repository.findByEmail(emailAtual)
                .orElseThrow(() -> new RuntimeException("Usuário não encontrado"));

        if (!passwordEncoder.matches(dto.senhaAtual(), usuario.getPassword())) {
            throw new IllegalArgumentException("Senha incorreta.");
        }

        if (repository.existsByEmail(dto.novoEmail())) {
            throw new IllegalArgumentException("O novo e-mail informado já está em uso.");
        }

        usuario.setEmail(dto.novoEmail());
        invalidarSessoes(usuario);
        repository.save(usuario);
    }

    public void alterarSenha (Long id, AlterarSenhaDTO dto) {
        ownership.exigirUsuario(id);

        Usuario usuario = repository.findById(id)
                .orElseThrow(() -> new RuntimeException("Usuário não encontrado"));

        boolean senhaOk = passwordEncoder.matches(dto.senhaAtual(), usuario.getPassword());
        if (!senhaOk) {
            throw new RuntimeException("Senha atual incorreta!");
        }

        if (passwordEncoder.matches(dto.novaSenha(), usuario.getPassword())) {
            throw new IllegalArgumentException("A nova senha deve ser difernte da senha atual!");
        }

        if(!dto.novaSenha().equals(dto.confirmarSenha())) {
            throw new IllegalArgumentException("As senhas não coincidem!");
        }

        usuario.setPassword(passwordEncoder.encode(dto.novaSenha()));
        invalidarSessoes(usuario);

        repository.save(usuario);
    }

    /**
     * Revoga todas as sessões de um usuário (perda/contenção de conta, ação
     * administrativa, logout ou reutilização de refresh). Transação própria:
     * a revogação precisa sobreviver ao rollback da operação que a disparou.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void revogarSessoes(Long id) {
        Usuario usuario = repository.findById(id)
                .orElseThrow(() -> new RuntimeException("Usuário não encontrado"));

        invalidarSessoes(usuario);
        repository.save(usuario);
    }

    private void invalidarSessoes(Usuario usuario) {
        usuario.setCredentialVersion(usuario.getCredentialVersion() + 1);
        usuario.setRefreshGeneration(usuario.getRefreshGeneration() + 1);
    }

}
