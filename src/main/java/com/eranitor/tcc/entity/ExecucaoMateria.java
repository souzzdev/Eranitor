package com.eranitor.tcc.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.math.BigDecimal;
import lombok.Getter;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Read model. Application transitions use explicit column-scoped SQL under root locks. */
@Entity
@Table(name="execucao_materia")
@Immutable
@Getter
public class ExecucaoMateria {
    protected ExecucaoMateria() {}
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="id_execucao_materia")
    private Long id;
    @Column(name="execucao_id", updatable=false)
    private Long execucaoId;
    @Column(name="materia_id", updatable=false)
    private Long materiaId;
    @Column(name="ordem", updatable=false)
    private Short ordem;
    @Column(name="nome_snapshot", updatable=false)
    private String nomeSnapshot;
    @Column(name="dificuldade_snapshot", updatable=false)
    private Short dificuldadeSnapshot;
    @Column(name="conteudo_snapshot", updatable=false)
    private Short conteudoSnapshot;
    @Column(name="peso_snapshot", updatable=false)
    private Short pesoSnapshot;
    @Column(name="meta_sessoes", updatable=false, precision=8, scale=6)
    private BigDecimal metaSessoes;
    @Column(name="sessoes_planejadas", updatable=false)
    private Short sessoesPlanejadas;
}
