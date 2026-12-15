package com.eranitor.tcc.repository;
import com.eranitor.tcc.entity.ExecucaoCiclo;
import java.util.Optional;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
/** Ownership-scoped read repository; mutations belong to the transactional service. */
public interface ExecucaoCicloRepository extends Repository<ExecucaoCiclo,Long> {
    @Query("select e from ExecucaoCiclo e where e.id=:id and e.cicloId in (select c.id from Ciclo c where c.usuarioId=:uid)")
    Optional<ExecucaoCiclo> buscar(@Param("id") Long id,@Param("uid") Long uid);
}
