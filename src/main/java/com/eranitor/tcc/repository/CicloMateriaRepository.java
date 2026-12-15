package com.eranitor.tcc.repository;
import com.eranitor.tcc.entity.CicloMateria;
import java.util.Optional;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
/** Ownership-scoped read repository; mutations belong to the transactional service. */
public interface CicloMateriaRepository extends Repository<CicloMateria,Long> {
    @Query("select e from CicloMateria e where e.id=:id and e.usuarioId=:uid")
    Optional<CicloMateria> buscar(@Param("id") Long id,@Param("uid") Long uid);
}
