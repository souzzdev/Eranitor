package com.eranitor.tcc.repository;
import com.eranitor.tcc.entity.Ciclo;
import java.util.Optional;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
/** Ownership-scoped read repository; mutations belong to the transactional service. */
public interface CicloRepository extends Repository<Ciclo,Long> {
    @Query("select e from Ciclo e where e.id=:id and e.usuarioId=:uid")
    Optional<Ciclo> buscar(@Param("id") Long id,@Param("uid") Long uid);
}
