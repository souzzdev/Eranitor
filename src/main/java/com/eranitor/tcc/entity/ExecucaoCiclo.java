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
@Table(name="execucao_ciclo")
@Immutable
@Getter
public class ExecucaoCiclo {
    protected ExecucaoCiclo() {}
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="id_execucao")
    private Long id;
    @Column(name="ciclo_id", updatable=false)
    private Long cicloId;
    @Column(name="numero", updatable=false)
    private Integer numero;
    @Column(name="status", updatable=false, length=20)
    private String status;
    @Column(name="iniciada_em", updatable=false)
    private Instant iniciadaEm;
    @Column(name="encerrada_em", updatable=false)
    private Instant encerradaEm;
    @Column(name="versao_config", updatable=false)
    private Integer versaoConfig;
    @Column(name="epoca_inicio_em", updatable=false)
    private Instant epocaInicioEm;
    @Column(name="disponibilidade_horas", updatable=false)
    private Short disponibilidadeHoras;
    @Column(name="composicao_selada", updatable=false)
    private Boolean composicaoSelada;
}
