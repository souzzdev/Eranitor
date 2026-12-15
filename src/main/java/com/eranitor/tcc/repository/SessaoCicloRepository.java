package com.eranitor.tcc.repository;
import com.eranitor.tcc.entity.SessaoCiclo;
import java.util.Optional;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
/** Ownership-scoped read repository; mutations belong to the transactional service. */
public interface SessaoCicloRepository extends Repository<SessaoCiclo,Long> {
    @Query("select e from SessaoCiclo e where e.id=:id and e.execucaoId in (select x.id from ExecucaoCiclo x where x.cicloId in (select c.id from Ciclo c where c.usuarioId=:uid))")
    Optional<SessaoCiclo> buscar(@Param("id") Long id,@Param("uid") Long uid);
}
