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
@Table(name="ciclo")
@Immutable
@Getter
public class Ciclo {
    protected Ciclo() {}
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="id_ciclo")
    private Long id;
    @Column(name="usuario_id", updatable=false)
    private Long usuarioId;
    @Column(name="disponibilidade_horas", updatable=false)
    private Short disponibilidadeHoras;
    @Column(name="versao_config", updatable=false)
    private Integer versaoConfig;
    @Column(name="epoca_inicio_em", updatable=false)
    private Instant epocaInicioEm;
    @Column(name="ativo", updatable=false)
    private Boolean ativo;
    @Column(name="criado_em", updatable=false)
    private Instant criadoEm;
    @Column(name="arquivado_em", updatable=false)
    private Instant arquivadoEm;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name="config_arquivada", updatable=false)
    private String configArquivada;
}
