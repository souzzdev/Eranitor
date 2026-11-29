package com.eranitor.tcc.repository;

import com.eranitor.tcc.entity.Usuario;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UsuarioRepository extends JpaRepository<Usuario, Long> {

    Optional<Usuario> findByEmail(String email);
    boolean existsByEmail(String email);

    /**
     * Atômica: só rotaciona se a geração apresentada pelo cliente ainda for a
     * vigente. Retorna 0 quando o refresh token já foi usado (replay) ou quando
     * houve renovação concorrente.
     */
    @Modifying
    @Query("""
            update Usuario u set u.refreshGeneration = :novaGeracao
            where u.idUsuario = :id
              and coalesce(u.refreshGeneration, 0) = :geracaoAtual
            """)
    int rotacionarGeracao(@Param("id") Long id,
                          @Param("geracaoAtual") Long geracaoAtual,
                          @Param("novaGeracao") Long novaGeracao);

}
