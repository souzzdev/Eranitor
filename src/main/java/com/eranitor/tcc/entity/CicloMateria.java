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
@Table(name="ciclo_materia")
@Immutable
@Getter
public class CicloMateria {
    protected CicloMateria() {}
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="id_ciclo_materia")
    private Long id;
    @Column(name="ciclo_id", updatable=false)
    private Long cicloId;
    @Column(name="usuario_id", updatable=false)
    private Long usuarioId;
    @Column(name="materia_id", updatable=false)
    private Long materiaId;
    @Column(name="ordem", updatable=false)
    private Short ordem;
    @Column(name="dificuldade", updatable=false)
    private Short dificuldade;
    @Column(name="conteudo", updatable=false)
    private Short conteudo;
    @Column(name="peso", insertable=false, updatable=false)
    private Short peso;
}
