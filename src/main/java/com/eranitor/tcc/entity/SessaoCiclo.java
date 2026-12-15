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
@Table(name="sessao_ciclo")
@Immutable
@Getter
public class SessaoCiclo {
    protected SessaoCiclo() {}
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    @Column(name="id_sessao")
    private Long id;
    @Column(name="execucao_id", updatable=false)
    private Long execucaoId;
    @Column(name="execucao_materia_id", updatable=false)
    private Long execucaoMateriaId;
    @Column(name="ordem", updatable=false)
    private Short ordem;
    @Column(name="duracao_minutos", updatable=false)
    private Short duracaoMinutos;
    @Column(name="concluida_em", updatable=false)
    private Instant concluidaEm;
}
