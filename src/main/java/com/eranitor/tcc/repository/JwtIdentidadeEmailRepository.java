package com.eranitor.tcc.repository;

import com.eranitor.tcc.entity.JwtIdentidadeEmail;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface JwtIdentidadeEmailRepository extends JpaRepository<JwtIdentidadeEmail, Long> {

    Optional<JwtIdentidadeEmail> findByEmail(String email);
}
