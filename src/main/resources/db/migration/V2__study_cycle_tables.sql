-- Requires authoritative V1 (currently unavailable). Tests use provisional prerequisites only.
-- ciclo_schema must be an explicitly reviewed identifier; no application startup runner.
ALTER TABLE "${ciclo_schema}".materia ADD CONSTRAINT uq_materia_id_dono UNIQUE (idmateria, usuario_idusuario);
CREATE TABLE "${ciclo_schema}".ciclo (
 id_ciclo BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 usuario_id BIGINT NOT NULL REFERENCES "${ciclo_schema}".usuario(idusuario) ON DELETE RESTRICT,
 disponibilidade_horas SMALLINT NOT NULL CHECK (disponibilidade_horas BETWEEN 1 AND 40),
 versao_config INTEGER NOT NULL DEFAULT 1 CHECK (versao_config >= 1),
 epoca_inicio_em TIMESTAMPTZ NOT NULL DEFAULT now(),
 ativo BOOLEAN NOT NULL DEFAULT true,
 criado_em TIMESTAMPTZ NOT NULL DEFAULT now(),
 arquivado_em TIMESTAMPTZ,
 config_arquivada JSONB,
 UNIQUE (id_ciclo, usuario_id),
 CHECK (ativo = (arquivado_em IS NULL)),
 CHECK (ativo OR config_arquivada IS NOT NULL)
);
CREATE UNIQUE INDEX uq_ciclo_ativo_usuario ON "${ciclo_schema}".ciclo(usuario_id) WHERE ativo;
CREATE INDEX ix_ciclo_historico ON "${ciclo_schema}".ciclo(usuario_id, arquivado_em DESC NULLS FIRST, id_ciclo DESC);
CREATE TABLE "${ciclo_schema}".ciclo_materia (
 id_ciclo_materia BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 ciclo_id BIGINT NOT NULL,
 usuario_id BIGINT NOT NULL,
 materia_id BIGINT NOT NULL,
 ordem SMALLINT NOT NULL CHECK (ordem >= 0),
 dificuldade SMALLINT NOT NULL CHECK (dificuldade BETWEEN 1 AND 5),
 conteudo SMALLINT NOT NULL CHECK (conteudo BETWEEN 1 AND 5),
 peso SMALLINT GENERATED ALWAYS AS (dificuldade * conteudo) STORED NOT NULL CHECK (peso BETWEEN 1 AND 25),
 FOREIGN KEY (ciclo_id, usuario_id) REFERENCES "${ciclo_schema}".ciclo(id_ciclo, usuario_id) ON DELETE RESTRICT,
 FOREIGN KEY (materia_id, usuario_id) REFERENCES "${ciclo_schema}".materia(idmateria, usuario_idusuario) ON DELETE RESTRICT,
 UNIQUE (ciclo_id, materia_id), UNIQUE (ciclo_id, ordem)
);
CREATE INDEX ix_cm_materia ON "${ciclo_schema}".ciclo_materia(materia_id);
CREATE TABLE "${ciclo_schema}".execucao_ciclo (
 id_execucao BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 ciclo_id BIGINT NOT NULL REFERENCES "${ciclo_schema}".ciclo(id_ciclo) ON DELETE RESTRICT,
 numero INTEGER NOT NULL CHECK (numero >= 1),
 status VARCHAR(20) NOT NULL DEFAULT 'EM_ANDAMENTO' CHECK (status IN ('EM_ANDAMENTO','CONCLUIDA','INTERROMPIDA')),
 iniciada_em TIMESTAMPTZ NOT NULL DEFAULT now(),
 encerrada_em TIMESTAMPTZ,
 versao_config INTEGER NOT NULL,
 epoca_inicio_em TIMESTAMPTZ NOT NULL,
 disponibilidade_horas SMALLINT NOT NULL CHECK (disponibilidade_horas BETWEEN 1 AND 40),
 composicao_selada BOOLEAN NOT NULL DEFAULT false,
 UNIQUE (id_execucao, ciclo_id), UNIQUE (ciclo_id, numero),
 CHECK ((status = 'EM_ANDAMENTO') = (encerrada_em IS NULL))
);
CREATE UNIQUE INDEX uq_execucao_em_andamento ON "${ciclo_schema}".execucao_ciclo(ciclo_id) WHERE status='EM_ANDAMENTO';
CREATE INDEX ix_execucao_historico ON "${ciclo_schema}".execucao_ciclo(ciclo_id, numero DESC, id_execucao DESC);
CREATE INDEX ix_execucao_epoca ON "${ciclo_schema}".execucao_ciclo(ciclo_id, epoca_inicio_em);
CREATE TABLE "${ciclo_schema}".execucao_materia (
 id_execucao_materia BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 execucao_id BIGINT NOT NULL REFERENCES "${ciclo_schema}".execucao_ciclo(id_execucao) ON DELETE RESTRICT,
 materia_id BIGINT REFERENCES "${ciclo_schema}".materia(idmateria) ON DELETE SET NULL,
 ordem SMALLINT NOT NULL CHECK (ordem >= 0),
 nome_snapshot VARCHAR(255) NOT NULL,
 dificuldade_snapshot SMALLINT NOT NULL CHECK (dificuldade_snapshot BETWEEN 1 AND 5),
 conteudo_snapshot SMALLINT NOT NULL CHECK (conteudo_snapshot BETWEEN 1 AND 5),
 peso_snapshot SMALLINT NOT NULL CHECK (peso_snapshot = dificuldade_snapshot * conteudo_snapshot),
 meta_sessoes NUMERIC(8,6) NOT NULL CHECK (meta_sessoes > 0 AND meta_sessoes <= 40),
 sessoes_planejadas SMALLINT NOT NULL CHECK (sessoes_planejadas BETWEEN 0 AND 40),
 UNIQUE (id_execucao_materia, execucao_id), UNIQUE (execucao_id, materia_id), UNIQUE (execucao_id, ordem)
);
CREATE INDEX ix_em_materia ON "${ciclo_schema}".execucao_materia(materia_id);
CREATE TABLE "${ciclo_schema}".sessao_ciclo (
 id_sessao BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 execucao_id BIGINT NOT NULL,
 execucao_materia_id BIGINT NOT NULL,
 ordem SMALLINT NOT NULL CHECK (ordem >= 0),
 duracao_minutos SMALLINT NOT NULL DEFAULT 60 CHECK (duracao_minutos=60),
 concluida_em TIMESTAMPTZ,
 FOREIGN KEY (execucao_materia_id, execucao_id) REFERENCES "${ciclo_schema}".execucao_materia(id_execucao_materia, execucao_id) ON DELETE RESTRICT,
 UNIQUE (execucao_id, ordem), UNIQUE (execucao_materia_id, ordem)
);
CREATE INDEX ix_sessao_pendentes ON "${ciclo_schema}".sessao_ciclo(execucao_id) WHERE concluida_em IS NULL;
