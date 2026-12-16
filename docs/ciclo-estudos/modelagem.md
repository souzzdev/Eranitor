# ERANITOR — Fase 1 — Ciclo de Estudos

## Modelagem do banco de dados — especificação para implementação

**Data:** 2026-12-02

**Status:** especificação documental com M-1, M-2, M-4, M-5/A-6 e B-07 ratificadas pela diretiva humana P2.0 em 2026-12-08. Implementação backend P2.1–P2.3 registrada no [plano](plano-implementacao.md); P2.3 aprovada pelo supervisor e validação final P2.4 executada com evidências no plano, aguardando revisão independente. As descrições históricas de proposta abaixo preservam a proveniência; produção continua bloqueada.

M-1, M-2, M-4, M-5/A-6 e B-07 são regras ratificadas para implementação futura; a ratificação P2.0 isoladamente não autorizava implementar nem executar migrations; as autorizações posteriores de P2.1–P2.4 e seus limites estão registradas no plano.

**Proveniência:** [registro de decisões](historico/DECISOES_E_HISTORICO.md), [encerramento 0.6](historico/ERANITOR_FASE_0.6_ENCERRAMENTO.md), [errata 0.6.2](historico/ERANITOR_FASE_0.6.2_REVISAO_CORRETIVA.md) e [evidência de baseline 0.7](historico/ERANITOR_FASE_0.7_ETAPA_1_RELATORIO_VALIDACAO.md). As ratificações P2.0 estão registradas no histórico; outras pendências não são aprovadas por extensão.

---

## 1. Escopo e decisões aproveitadas

Esta modelagem cobre exclusivamente o **Ciclo de Estudos** do MVP: matérias, disponibilidade semanal, execuções, sessões e histórico. Cronômetro e `TempoEstudo` ficam fora, conforme a Fase 0.5/0.6.

Decisões já aprovadas que esta modelagem **não reabre**:

|ID|Decisão|Aplicação nesta modelagem|
|---|---|---|
|D-M4|Meta afim `p_i = min(1, q_i + g)`, com `q_i = N·w_i/W` e `Σp_i = N`|usada como referência de longo prazo quando `N < M`; para `N ≥ M`, a referência é `p_i = 1 + (N−M)·w_i/W` (piso de uma sessão + proporcional ao excedente)|
|D-M5|A época reinicia ao mudar conjunto de matérias, pesos (`D_i`/`C_i`) **ou** `N`|`ciclo.versao_config` + `ciclo.epoca_inicio_em`; execuções congelam ambos|
|D-N4|Histórico em 3 endpoints paginados, sem arrays aninhados ilimitados|contrato em `api-contract.md`|
|D-N5|Lista completa e ordenada de matérias, substituição total sob `FOR UPDATE`; lock `ciclo` → `execucao_ciclo`|`PUT /ciclos/atual`; ordem de lock em §6.1|
|D-N6|Arquivamento terminal, com `config_arquivada`, remoção de `ciclo_materia` e preservação do histórico|tabela `ciclo`, fluxo §9.4|
|D-N7|Execução `INTERROMPIDA` com guarda `descartarPendentes`|`execucao_ciclo.status`; fluxo §9.4|
|D-F2|`ddl-auto=validate` complementar; Flyway é a fonte de verdade|§10; `ddl-auto=update` atual deve ser substituído na Fase 2|
|D-F3|Migrations fora do boot, papel próprio, conexão direta, backup|§10|
|D-S4|404 uniforme no módulo de ciclos|consultas sempre escopadas por `usuario_id`; §9.6|
|D-D11|`RESTRICT` em matérias de ciclo|`ciclo_materia.materia_id`|

### 1.1 Interpretação de RN-09 em revisão

A regra textual “distribuição pelo método dos maiores restos” (`RN-09`) convive, na documentação, com o algoritmo de escore da Fase 0.6 (`D-M4`/`D-M5`) e com a divergência **DIV-09** (“RN-09 diz maiores restos, mas o algoritmo usa `score = N·w_i + Δ_i`”).

M-1 ratifica dois regimes de RN-09 (§7.3). Quando `N < M`, o escore acompanha déficits acumulados da cota nominal `q_i = N·w_i/W`, com teto de uma sessão por matéria em cada execução. Hamilton isolado sobre `N` vagas poderia repetir sempre o mesmo conjunto e deixar matérias sem sessão. Quando `N ≥ M`, a regra ratificada reserva uma sessão por matéria e aplica Hamilton somente ao excedente `K = N−M`, usando apenas a configuração da execução.

D-M4 preserva a meta afim de referência no primeiro regime. O valor `p_i` não é o escore de seleção, e o teto pode tornar a cota nominal inalcançável (§7.3.1). A interpretação de RN-09 foi ratificada em M-1 (P2.0).

---

## 2. Regras e fórmulas normativas

|Símbolo|Significado|Domínio|
|---|---|---|
|`M`|matérias vinculadas ao ciclo|`1 ≤ M`; teto ratificado de 40 (M-5/A-6, §11.2)|
|`N`|sessões da execução = disponibilidade semanal em horas|`1 ≤ N ≤ 40`|
|`D_i`|dificuldade da matéria no ciclo|inteiro `1..5`|
|`C_i`|quantidade de conteúdo da matéria no ciclo|inteiro `1..5`|
|`w_i`|prioridade = `D_i × C_i`|inteiro `1..25`|
|`W`|`Σ w_i`|inteiro|
|`q_i`|cota nominal `N·w_i/W`|racional `> 0`; `Σ q_i = N`|
|`p_i`|meta/referência de longo prazo|racional `> 0`; `Σ p_i = N`|
|`S_i`|sessões já concedidas na época antes da execução|inteiro `≥ 0`|
|`s_i`|sessões geradas nesta execução|inteiro `≥ 0`; `Σ s_i = N`|
|`n`|ordinal da execução dentro da época|inteiro `≥ 1`|
|`K`|excedente `N − M` (regime `N ≥ M`)|inteiro `≥ 0`|

1. Uma sessão dura exatamente **60 minutos**. `N` é a disponibilidade em horas porque cada hora gera uma sessão.
2. `P_i = D_i × C_i`; não existe “peso do vestibular” no MVP. O valor é sempre calculado, nunca informado pelo cliente.
3. A meta de referência é:
    - `N < M`: `p_i = min(1, q_i + g)`, com `g ≥ 0` único tal que `Σ p_i = N` (D-M4);
    - `N ≥ M`: `p_i = 1 + K·w_i/W`, com `K = N − M` (piso de uma sessão + proporcional ao excedente).
4. A quantidade de sessões por matéria **não é escolhida pelo usuário**. O cliente envia apenas `D_i`, `C_i` e a ordem. A regra ratificada usa déficits acumulados de `q_i` quando `N < M` e Hamilton sobre o excedente quando `N ≥ M` (§7.3). O valor persistido de `p_i` é apenas referência.
5. M-4 ratificada usa round-robin como ordem de apresentação, uma sessão por vez, pulando matérias sem saldo (§7.4).
6. `execucao_materia` congela nome, `D`, `C`, `w`, ordem, meta e quantidade de sessões. Nenhuma leitura de histórico depende de `materia` ou `ciclo_materia`.
7. Alterações de configuração afetam **somente execuções futuras**; a execução aberta e todo o histórico permanecem intactos.
8. Ciclo é contínuo: não existe vínculo com semana do calendário, data de início ou fuso. `timestamptz` serve apenas para auditoria.

---

## 3. Visão geral do modelo

```
erDiagram
    USUARIO ||--o{ CICLO : possui
    CICLO ||--o{ CICLO_MATERIA : configura
    MATERIA ||--o{ CICLO_MATERIA : vincula
    CICLO ||--o{ EXECUCAO_CICLO : executa
    EXECUCAO_CICLO ||--o{ EXECUCAO_MATERIA : congela
    EXECUCAO_MATERIA ||--o{ SESSAO_CICLO : origina
    MATERIA |o--o{ EXECUCAO_MATERIA : referencia

    CICLO {
      bigint id_ciclo PK
      bigint usuario_id FK
      smallint disponibilidade_horas
      integer versao_config
      timestamptz epoca_inicio_em
      boolean ativo
      timestamptz criado_em
      timestamptz arquivado_em
      jsonb config_arquivada
    }
    CICLO_MATERIA {
      bigint id_ciclo_materia PK
      bigint ciclo_id FK
      bigint usuario_id FK
      bigint materia_id FK
      smallint ordem
      smallint dificuldade
      smallint conteudo
      smallint peso
    }
    EXECUCAO_CICLO {
      bigint id_execucao PK
      bigint ciclo_id FK
      integer numero
      varchar status
      timestamptz iniciada_em
      timestamptz encerrada_em
      integer versao_config
      timestamptz epoca_inicio_em
      smallint disponibilidade_horas
    }
    EXECUCAO_MATERIA {
      bigint id_execucao_materia PK
      bigint execucao_id FK
      bigint materia_id FK
      smallint ordem
      varchar nome_snapshot
      smallint dificuldade_snapshot
      smallint conteudo_snapshot
      smallint peso_snapshot
      numeric meta_sessoes
      smallint sessoes_planejadas
    }
    SESSAO_CICLO {
      bigint id_sessao PK
      bigint execucao_id FK
      bigint execucao_materia_id FK
      smallint ordem
      smallint duracao_minutos
      timestamptz concluida_em
    }
```

### 3.1 As quatro entidades propostas são suficientes?

**Não.** São necessárias **cinco** tabelas: `ciclo`, `ciclo_materia`, `execucao_ciclo`, `execucao_materia` e `sessao_ciclo`.

`execucao_materia` é a estrutura adicional justificada:

- `sessao_ciclo` precisa apontar para uma matéria **daquela execução**, com a quantidade planejada e os dados congelados;
- colocar nome, dificuldade, conteúdo, peso e meta em cada sessão repetiria os mesmos valores até 40 vezes e não teria onde guardar matérias com **zero** sessões na execução;
- sem `execucao_materia`, não existe alvo para a FK composta que prova que a sessão pertence à execução correta;
- `execucao_materia` é o snapshot que permite excluir a matéria original sem quebrar o histórico.

`execucao_materia` **não referencia `ciclo_materia`**. Por isso o arquivamento pode remover `ciclo_materia` sem tocar em nenhuma execução (D-N6).

---

## 4. Especificação das tabelas

Convenções: `GENERATED ALWAYS AS IDENTITY` para PKs novas; `TIMESTAMPTZ` para instantes; nomes de colunas em `snake_case`; `"char"` não é usado — `status` é `VARCHAR` com `CHECK`.

### 4.1 `ciclo`

**Responsabilidade:** configuração vigente do usuário e estado do ciclo (ativo ou arquivado). É a raiz de concorrência: toda operação de escrita bloqueia esta linha primeiro.

|Coluna|Tipo|Nulo|Default|Regra|
|---|---|---|---|---|
|`id_ciclo`|`BIGINT`|não|identity|PK|
|`usuario_id`|`BIGINT`|não|—|FK → `usuario(idusuario)`; nunca vem do cliente|
|`disponibilidade_horas`|`SMALLINT`|não|—|`CHECK BETWEEN 1 AND 40`; `N`|
|`versao_config`|`INTEGER`|não|`1`|`CHECK >= 1`; incrementa em alteração de configuração|
|`epoca_inicio_em`|`TIMESTAMPTZ`|não|`now()`|início da época de distribuição (D-M5)|
|`ativo`|`BOOLEAN`|não|`true`|estado do ciclo|
|`criado_em`|`TIMESTAMPTZ`|não|`now()`|auditoria|
|`arquivado_em`|`TIMESTAMPTZ`|sim|`NULL`|preenchido no arquivamento|
|`config_arquivada`|`JSONB`|sim|`NULL`|snapshot final da configuração (D-N6)|

**Constraints:**

- `PRIMARY KEY (id_ciclo)`
- `UNIQUE (id_ciclo, usuario_id)` — alvo da FK composta de `ciclo_materia`; redundante com a PK, mas necessária para a garantia de mesmo dono.
- `CHECK (disponibilidade_horas BETWEEN 1 AND 40)`
- `CHECK (versao_config >= 1)`
- `CHECK ((ativo) = (arquivado_em IS NULL))` — ativo ⇔ sem data de arquivamento.
- `CHECK (ativo OR config_arquivada IS NOT NULL)` — ciclo arquivado sempre tem configuração preservada.
- **Proteção de terminalidade:** `trg_ciclo_imutavel_arquivado` rejeita `UPDATE` (inclusive sem mudança de valores) e `DELETE` quando `OLD.ativo = false`. Isso impede reativação, alterações de propriedade, da configuração ou das datas e exclusão física pelo DML normal. Um INSERT comum exige ciclo ativo. A transição ativo → arquivado parte de `OLD.ativo = true` e é atômica (§9.4). O runtime opera sobre ciclos por criação, atualização e arquivamento, sem privilégio de `DELETE` físico.
- **Conta e retenção:** a FK para `usuario` usa `ON DELETE RESTRICT`. A exclusão definitiva de matéria continua protegida por D-D11 e RN-19 e preserva snapshots de execução. Uma conta com ciclos fica protegida contra exclusão em cascata por este módulo. A revisão do [controlador](../../src/main/java/com/eranitor/tcc/controller/UsuarioController.java) e do [serviço de usuários](../../src/main/java/com/eranitor/tcc/services/UsuarioService.java) e das regras de retenção consultadas não identificou um fluxo aprovado para expurgo ou anonimização de ciclos por exclusão de conta. Essa política permanece pendente de decisão humana se esse fluxo for requerido. Até lá, o módulo preserva o histórico e rejeita a exclusão do usuário que ainda o referencia. Isso não define um prazo de retenção nem estende a proteção a outros módulos.
- **Arquivamento consistente**: o trigger diferido `trg_ciclo_arquivado_sem_vinculos` (§4.2) rejeita no `COMMIT` qualquer ciclo com `ativo = false` que ainda possua linhas em `ciclo_materia` — mesmo que a transação nunca tenha tocado nos vínculos.
- **Índice único parcial** `UNIQUE (usuario_id) WHERE ativo` — garante **no máximo um ciclo ativo por usuário** no banco.

**Índices:**

- `uq_ciclo_ativo_usuario (usuario_id) WHERE ativo`
- `ix_ciclo_historico (usuario_id, arquivado_em DESC NULLS FIRST, id_ciclo DESC)` — paginação do histórico.

**Formato de `config_arquivada`:**

```
{
  "schema": 1,
  "versaoConfig": 3,
  "disponibilidadeHoras": 7,
  "materias": [
    {"materiaId": 12, "nome": "Matemática", "dificuldade": 5, "conteudo": 4, "ordem": 0, "peso": 20}
  ]
}
```

### 4.2 `ciclo_materia`

**Responsabilidade:** vínculo ordenado entre ciclo e matéria, com a configuração de dificuldade e conteúdo **por ciclo**. A matéria original fornece identidade e nome ao snapshot (campos legados como `ativa` e `dificuldade` permanecem na entidade original); `D_i` e `C_i` são propriedades do ciclo, para que alterá-las não reescreva o histórico.

|Coluna|Tipo|Nulo|Default|Regra|
|---|---|---|---|---|
|`id_ciclo_materia`|`BIGINT`|não|identity|PK|
|`ciclo_id`|`BIGINT`|não|—|FK composta com `usuario_id`|
|`usuario_id`|`BIGINT`|não|—|denormalizado para a FK composta de dono|
|`materia_id`|`BIGINT`|não|—|FK composta com `usuario_id`|
|`ordem`|`SMALLINT`|não|—|`CHECK >= 0`; posição na lista|
|`dificuldade`|`SMALLINT`|não|—|`CHECK BETWEEN 1 AND 5`|
|`conteudo`|`SMALLINT`|não|—|`CHECK BETWEEN 1 AND 5`|
|`peso`|`SMALLINT`|não|gerado|`GENERATED ALWAYS AS (dificuldade * conteudo) STORED`; `CHECK BETWEEN 1 AND 25`|

**Constraints:**

- `PRIMARY KEY (id_ciclo_materia)`
- `FOREIGN KEY (ciclo_id, usuario_id) REFERENCES ciclo (id_ciclo, usuario_id) ON DELETE RESTRICT`
- `FOREIGN KEY (materia_id, usuario_id) REFERENCES materia (idmateria, usuario_idusuario) ON DELETE RESTRICT`
- `UNIQUE (ciclo_id, materia_id)` — impede matéria duplicada no ciclo.
- `UNIQUE (ciclo_id, ordem)` — impede posição duplicada.
- `CHECK (ordem >= 0)`, `CHECK (dificuldade BETWEEN 1 AND 5)`, `CHECK (conteudo BETWEEN 1 AND 5)`, `CHECK (peso BETWEEN 1 AND 25)`.

As duas FKs compostas são a garantia de banco contra **vínculo entre usuários diferentes**: o ciclo e a matéria precisam pertencer ao mesmo `usuario_id`. Para isso, a migração cria `UNIQUE (idmateria, usuario_idusuario)` em `materia`. **Nota**: a estrutura da tabela `materia` deve ser verificada contra o schema do banco existente. A documentação referencia:
- PK: `idmateria`
- Coluna de proprietário: `usuario_idusuario`
- Constraint única: `UNIQUE (idmateria, usuario_idusuario)` - a migração V2 adiciona esta constraint aditiva
- FK para `execucao_materia`: `REFERENCES materia (idmateria) ON DELETE SET NULL` - preserva o snapshot após exclusão da matéria
- FK composta de `ciclo_materia`: `REFERENCES materia (idmateria, usuario_idusuario)` - vincula matéria ao ciclo do usuário

Se os nomes reais das colunas divergirem da documentação, a migração de baseline deve ser ajustada na Fase 2, não nesta fase.

**Índices:**

- `ix_cm_materia (materia_id)` — verificação de FK e exclusão de matéria.
- `ix_cm_ciclo_ordem (ciclo_id, ordem)` — coberto pelo unique; explicitado para leitura ordenada.

**Contiguidade `0..M−1`:** não é expressável como constraint declarativa. Fica no serviço, conforme D-N5. O banco garante ausência de duplicatas, não-negatividade **e a cardinalidade máxima** (`trg_ciclo_materia_limite`, §4.2); o serviço valida `MIN=0`, `MAX=M−1` e `M ≤ 40` antes do `COMMIT` (→ 400 `VALIDACAO`).

**Guarda e cardinalidade (B-01, M-5/A-6):**

|Evento em `ciclo_materia`|Guarda proposta|
|---|---|
|INSERT|Bloquear `NEW.ciclo_id` com `FOR UPDATE`; reler atividade após obter o lock; rejeitar ciclo arquivado. Conforme M-5/A-6 ratificada, contar vínculos numa consulta separada após obter o lock e rejeitar quando já houver 40.|
|UPDATE no mesmo ciclo|Bloquear a raiz e verificar atividade. A cardinalidade permanece igual. FKs e uniques ainda se aplicam.|
|UPDATE que troca `ciclo_id`|Rejeitar a reatribuição. Cada vínculo pertence à lista de um ciclo e nenhum fluxo aprovado precisa movê-lo. Uma operação que altere duas listas usa DELETE e INSERT explícitos, com ambas as raízes bloqueadas na ordem de §6.1.|
|DELETE|Bloquear `OLD.ciclo_id` e exigir ciclo ativo. A contagem só diminui. O arquivamento remove os vínculos antes de marcar o ciclo inativo.|
|Substituição total|O serviço bloqueia a raiz antes do DELETE, remove a lista e reinsere na mesma transação. A contagem inclui as escritas próprias e exclui as exclusões próprias.|

As guardas de atividade e cardinalidade executam em função de trigger `VOLATILE`. O lock e a contagem são comandos separados para que a contagem em `READ COMMITTED` use um snapshot adquirido após a espera. Com 39 vínculos e duas inserções concorrentes, a segunda execução da contagem deve ver o vínculo confirmado pela primeira. Se o arquivamento confirmar primeiro, a inserção em espera deve ver o ciclo inativo. Se a inserção confirmar primeiro, o arquivamento obtém o lock e lê a lista atualizada antes de capturar o snapshot. São resultados esperados a validar em PostgreSQL (§12).

**Verificação diferida de arquivamento consistente:** `trg_ciclo_arquivado_sem_vinculos` usa `CREATE CONSTRAINT TRIGGER … DEFERRABLE INITIALLY DEFERRED`, com instâncias em `ciclo` (`AFTER UPDATE`) e `ciclo_materia` (`AFTER INSERT OR UPDATE OR DELETE`). Reconsulta o estado final do ciclo afetado pelo evento e rejeita o commit se o ciclo estiver inativo e ainda tiver vínculos. O evento no pai cobre arquivamento que nem tentou tocar a lista. No DML normal, um ciclo novo nasce ativo. Qualquer importação histórica requer procedimento próprio e validação independente. A guarda de DELETE exige a ordem de §9.4 mesmo quando o estado final satisfaria o diferido.

**Limitação de conteúdo:** o check assegura a *ausência* de vínculos; o conteúdo de `config_arquivada` continua sendo responsabilidade da aplicação (passos 5–7 de §9.4), que monta o JSON antes de remover as linhas — o banco não pode comparar o JSON com linhas que já não existem. Cobrir com teste na Fase 2 (§12).

As garantias se repartem em camadas:

- **banco:** rejeita vínculo em ciclo arquivado (`trg_ciclo_materia_ativa`, com lock `FOR UPDATE`), rejeita o 41º vínculo conforme M-5/A-6 ratificada (`trg_ciclo_materia_limite`) e rejeita no `COMMIT` um arquivamento com vínculos remanescentes (`trg_ciclo_arquivado_sem_vinculos`);
- **aplicação:** monta `config_arquivada` **antes** de remover os vínculos e os remove na mesma transação (§9.4, passos 5–7), de modo que o JSON reflita a configuração final; valida a lista (`M ≤ 40`) antes de persistir → 400 `VALIDACAO`;
- **aplicação:** nenhum endpoint aceita escrita em ciclo arquivado (§9.5, §9.6).

### 4.3 `execucao_ciclo`

**Responsabilidade:** uma execução do ciclo, com o snapshot da configuração que a gerou e o estado do seu ciclo de vida.

|Coluna|Tipo|Nulo|Default|Regra|
|---|---|---|---|---|
|`id_execucao`|`BIGINT`|não|identity|PK|
|`ciclo_id`|`BIGINT`|não|—|FK → `ciclo(id_ciclo)` `ON DELETE RESTRICT`|
|`numero`|`INTEGER`|não|—|`CHECK >= 1`; sequencial por ciclo|
|`status`|`VARCHAR(20)`|não|`'EM_ANDAMENTO'`|`CHECK IN ('EM_ANDAMENTO','CONCLUIDA','INTERROMPIDA')`|
|`iniciada_em`|`TIMESTAMPTZ`|não|`now()`|auditoria|
|`encerrada_em`|`TIMESTAMPTZ`|sim|`NULL`|preenchido ao concluir ou interromper|
|`versao_config`|`INTEGER`|não|—|cópia de `ciclo.versao_config` no início|
|`epoca_inicio_em`|`TIMESTAMPTZ`|não|—|cópia de `ciclo.epoca_inicio_em` no início|
|`disponibilidade_horas`|`SMALLINT`|não|—|`N` congelado; `CHECK BETWEEN 1 AND 40`|
|`composicao_selada`|`BOOLEAN`|não|`false`|marcador interno B-07; somente transição isolada `false → true`|

**Constraints:**

- `PRIMARY KEY (id_execucao)`
- `UNIQUE (id_execucao, ciclo_id)` — chave composta preservada no desenho. `execucao_materia` referencia `id_execucao` pela FK simples de §4.4; não possui `ciclo_id`. A sessão referencia o par snapshot/execução de §4.5. A antiga atribuição desta chave à FK de `execucao_materia` era uma referência documental incorreta.
- `UNIQUE (ciclo_id, numero)` — numeração única.
- `CHECK (numero >= 1)`
- `CHECK (status IN ('EM_ANDAMENTO','CONCLUIDA','INTERROMPIDA'))`
- `CHECK ((status = 'EM_ANDAMENTO') = (encerrada_em IS NULL))` — só execução aberta não tem encerramento.
- `CHECK (disponibilidade_horas BETWEEN 1 AND 40)`
- **Índice único parcial** `UNIQUE (ciclo_id) WHERE status = 'EM_ANDAMENTO'` — garante **no máximo uma execução aberta por ciclo**.

**Selagem estrutural explícita e irreversível (B-07, ratificada em P2.0).** O estado `EM_ANDAMENTO` indica o ciclo de vida. A autorização para montar a composição existe somente na transação inicial. Uma guarda pelo status terminal é necessária e insuficiente sozinha: uma execução aberta e já gerada também deve rejeitar novas linhas filhas.

|Alternativa|Garantia e custo|
|---|---|
|Guarda por status terminal|Protege execuções concluídas ou interrompidas. Deixa aberta a inserção de um snapshot com zero sessões em execução aberta já gerada.|
|Selagem explícita na execução|Registra a transição de montagem para composição congelada no pai. Exige campo interno, guarda de transição e verificação diferida de que a montagem não foi publicada incompleta.|
|Geração encapsulada com privilégio exclusivo de inserção|A entrada controlada cria pai e filhos juntos e o runtime perde o INSERT direto. Evita campo de selagem, mas exige deslocar a fronteira de persistência e demonstrar que nenhuma entrada de escrita autorizada consegue anexar filhos a pais existentes.|

**Alternativa ratificada em P2.0:** selagem explícita, separada do status de negócio. O pai nasce `EM_ANDAMENTO` e não selado. A única alteração do marcador é de não selado para selado, sem alteração simultânea de outro campo, sob os locks de §6.1. A decisão concede ao runtime apenas a escrita desse campo adicional e o trigger protege a transição unidirecional. Transições para estado terminal e conclusão de sessão exigem a composição selada. Uma verificação diferida enfileirada na criação do pai relê o estado final e rejeita commit sem selagem, inclusive em transação com contagens corretas. O marcador é interno e não altera as respostas da API. Após a selagem, atualizações de status e encerramento e a conclusão de sessões continuam permitidas pelas transições existentes, preservando o marcador selado. A guarda de transição deve distinguir a alteração isolada do marcador dessas atualizações de ciclo de vida. O diferido da criação exige o marcador selado e as três invariantes numéricas no mesmo commit. O runtime recebe INSERT do pai com marcador inicialmente não selado e UPDATE por coluna do marcador, além das permissões de conclusão e encerramento já previstas em §10.4. A selagem não concede UPDATE direto em execucao_materia.

**Índices:**

- `uq_execucao_em_andamento (ciclo_id) WHERE status = 'EM_ANDAMENTO'`
- `ix_execucao_historico (ciclo_id, numero DESC, id_execucao DESC)`
- `ix_execucao_epoca (ciclo_id, epoca_inicio_em)` — agregação de `S_i` e derivação de `n`.

### 4.4 `execucao_materia`

**Responsabilidade:** snapshot imutável de cada matéria participante da execução, incluindo a quantidade de sessões gerada. Existe mesmo quando `sessoes_planejadas = 0`, para que o histórico mostre a configuração completa.

|Coluna|Tipo|Nulo|Default|Regra|
|---|---|---|---|---|
|`id_execucao_materia`|`BIGINT`|não|identity|PK|
|`execucao_id`|`BIGINT`|não|—|FK → `execucao_ciclo(id_execucao)` `ON DELETE RESTRICT`|
|`materia_id`|`BIGINT`|**sim**|—|referência histórica; `ON DELETE SET NULL`|
|`ordem`|`SMALLINT`|não|—|`CHECK >= 0`|
|`nome_snapshot`|`VARCHAR(255)`|não|—|cópia de `materia.nome`|
|`dificuldade_snapshot`|`SMALLINT`|não|—|`CHECK BETWEEN 1 AND 5`|
|`conteudo_snapshot`|`SMALLINT`|não|—|`CHECK BETWEEN 1 AND 5`|
|`peso_snapshot`|`SMALLINT`|não|—|`CHECK (peso_snapshot = dificuldade_snapshot * conteudo_snapshot)`|
|`meta_sessoes`|`NUMERIC(8,6)`|não|—|`p_i` congelado; `CHECK (> 0 AND <= 40)`|
|`sessoes_planejadas`|`SMALLINT`|não|—|`CHECK BETWEEN 0 AND 40`; `Σ = N` verificado no commit|

**Constraints:**

- `PRIMARY KEY (id_execucao_materia)`
- `UNIQUE (id_execucao_materia, execucao_id)` — alvo da FK composta de `sessao_ciclo`.
- `FOREIGN KEY (execucao_id) REFERENCES execucao_ciclo (id_execucao) ON DELETE RESTRICT`
- `FOREIGN KEY (materia_id) REFERENCES materia (idmateria) ON DELETE SET NULL` — preserva o histórico após exclusão definitiva da matéria.
- `UNIQUE (execucao_id, materia_id)` — uma linha por matéria (múltiplos `NULL` são permitidos, o que é correto após exclusões).
- `UNIQUE (execucao_id, ordem)`
- `CHECK (ordem >= 0)`
- `CHECK (dificuldade_snapshot BETWEEN 1 AND 5)`
- `CHECK (conteudo_snapshot BETWEEN 1 AND 5)`
- `CHECK (peso_snapshot = dificuldade_snapshot * conteudo_snapshot)`
- `CHECK (meta_sessoes > 0 AND meta_sessoes <= 40)`
- `CHECK (sessoes_planejadas BETWEEN 0 AND 40)`

**Precisão de `meta_sessoes`:** o fluxo tem **um único ponto de arredondamento**. O cálculo de `p_i` (§7.2) usa razões inteiras exatas com `BigInteger` **em memória**, e a verificação `Σ p_i = N` é feita sobre o valor exato — nada é recalculado a partir de valores previamente arredondados. Na **persistência**, o valor exato é convertido para `NUMERIC(8,6)` com regra **`HALF_UP`**: é aqui, e somente aqui, que ocorre arredondamento. O valor gravado pode diferir da razão exata, e a soma dos valores gravados pode diferir de `N` em até `M × 5 × 10⁻⁷` (meio passo de `10⁻⁶` por valor, com `HALF_UP`). Esse resíduo é aceito porque **nada** recalcula distribuição a partir desta coluna: a alocação usa `q_i` recalculado a cada execução (§7.3); a API lê o valor **já persistido** e o serializa sem novo arredondamento; o frontend apenas exibe (`api-contract.md` §4.2 e §6.3). A invariante `Σ p_i = N` vale no **cálculo**, não na coluna.

**Índices:**

- `ix_em_materia (materia_id)` — verificação da FK `SET NULL`.
- `ix_em_execucao_ordem (execucao_id, ordem)` — coberto pelo unique; usado na leitura.

**Imutabilidade:** o INSERT fica restrito à montagem inicial (§4.3–§4.5). Um trigger `BEFORE UPDATE OR DELETE` rejeita alteração ou remoção posterior, com uma única exceção: a FK `ON DELETE SET NULL` pode transformar `materia_id` de valor para `NULL`, mantendo todas as demais colunas idênticas. Isso preserva a integridade referencial sem impedir a exclusão definitiva da matéria.

### 4.5 `sessao_ciclo`

**Responsabilidade:** sessão individual de uma execução, com a matéria, a ordem global, a duração fixa e o instante de conclusão. O estado é derivado: `PENDENTE` quando `concluida_em IS NULL`, `CONCLUIDA` caso contrário.

|Coluna|Tipo|Nulo|Default|Regra|
|---|---|---|---|---|
|`id_sessao`|`BIGINT`|não|identity|PK|
|`execucao_id`|`BIGINT`|não|—|parte da FK composta|
|`execucao_materia_id`|`BIGINT`|não|—|FK composta com `execucao_id`|
|`ordem`|`SMALLINT`|não|—|`CHECK >= 0`; `0..N−1`|
|`duracao_minutos`|`SMALLINT`|não|`60`|`CHECK (duracao_minutos = 60)`|
|`concluida_em`|`TIMESTAMPTZ`|sim|`NULL`|instante da conclusão|

**Constraints:**

- `PRIMARY KEY (id_sessao)`
- `FOREIGN KEY (execucao_materia_id, execucao_id) REFERENCES execucao_materia (id_execucao_materia, execucao_id) ON DELETE RESTRICT` — prova que a matéria da sessão pertence à execução.
- `UNIQUE (execucao_id, ordem)` — impede sessão duplicada na execução.
- `UNIQUE (execucao_materia_id, ordem)` — ordena as sessões dentro da matéria.
- `CHECK (ordem >= 0)`
- `CHECK (duracao_minutos = 60)`

Não existe `usuario_id` na sessão: o dono é obtido por `sessao → execucao → ciclo → usuario`. Isso elimina a possibilidade de a sessão apontar para um usuário diferente do dono da execução. A consulta sempre junta com `ciclo.usuario_id = :usuarioAutenticado`.

**Índices:**

- `ix_sessao_pendentes (execucao_id) WHERE concluida_em IS NULL` — contagem de pendentes e progresso.
- `ix_sessao_em_ordem (execucao_materia_id, ordem)` — coberto pelo unique.

**Garantias adicionais (triggers):**

|Trigger|Evento|Regra|
|---|---|---|
|`trg_sessao_transicao`|`BEFORE UPDATE OR DELETE`|proíbe `DELETE`; `concluida_em` só pode passar de `NULL` para um instante; uma vez preenchido, não pode mudar; `execucao_id`, `execucao_materia_id`, `ordem` e `duracao_minutos` nunca mudam; conclusão só é aceita se a execução estiver `EM_ANDAMENTO`|
|`trg_execucao_transicao`|`BEFORE UPDATE OR DELETE`|proíbe `DELETE`; só permite `EM_ANDAMENTO → CONCLUIDA` ou `EM_ANDAMENTO → INTERROMPIDA`; `encerrada_em` só é preenchido nessa transição; `numero`, `ciclo_id`, `iniciada_em`, `versao_config`, `epoca_inicio_em` e `disponibilidade_horas` são imutáveis|
|`trg_execucao_materia_append_only`|`BEFORE UPDATE OR DELETE`|proíbe `DELETE` e qualquer `UPDATE`, exceto `materia_id → NULL` com as demais colunas inalteradas|
|`trg_execucao_total_sessoes`|`AFTER INSERT OR UPDATE OR DELETE` em `sessao_ciclo`; `CREATE CONSTRAINT TRIGGER … DEFERRABLE INITIALLY DEFERRED`|no `COMMIT`, executa a **validação completa** da execução afetada (`NEW.execucao_id` ou `OLD.execucao_id`): (1) `COUNT(sessao_ciclo) = execucao_ciclo.disponibilidade_horas`; (2) `SUM(execucao_materia.sessoes_planejadas) = disponibilidade_horas`; (3) para cada `execucao_materia`, `COUNT(sessao_ciclo) = sessoes_planejadas`.|
|`trg_execucao_materia_sessoes_check`|idem em `execucao_materia`; `CREATE CONSTRAINT TRIGGER … DEFERRABLE INITIALLY DEFERRED`|mesma validação completa, com a execução identificada por `NEW.execucao_id`/`OLD.execucao_id`.|
|`trg_execucao_criada`|`AFTER INSERT` em `execucao_ciclo`; `CREATE CONSTRAINT TRIGGER … DEFERRABLE INITIALLY DEFERRED`|mesma validação completa para `NEW.id_execucao`. É a instância que cobre a **criação** da execução: sem ela, inserir só o pai não enfileiraria nenhum evento nas tabelas filhas. Se houver snapshot sem sessões, o evento em `execucao_materia` já enfileira a checagem.|

**Guarda de INSERT nas duas tabelas filhas (B-07).** Antes de inserir, sob READ COMMITTED, bloquear `ciclo` e depois `execucao_ciclo`, revalidar o vínculo com a raiz e reler atividade, status e o marcador de selagem sob lock. O serviço segue essa ordem também para selar, concluir ou interromper. Rejeitar a inserção se o ciclo estiver arquivado ou se o pai estiver `CONCLUIDA` ou `INTERROMPIDA`, mesmo para snapshot de zero sessões. Conforme B-07 ratificada, também rejeitar quando o pai já estiver selado. Essa condição permite os INSERTs de §7.5 na mesma transação em que o pai nasce, sem permitir anexos após a publicação da execução aberta. FKs e checagens numéricas continuam independentes dessa guarda. A exceção da FK `ON DELETE SET NULL` é um UPDATE restrito e continua válida em execução selada ou terminal (§4.4).

As três instâncias chamam a **mesma função de validação**, que reavalia as três invariantes da execução no `COMMIT`. Assim a cobertura não depende de qual tabela recebeu a última escrita da transação.

**Avaliação de eventos (quais precisam acionar):**

|Tabela|Eventos declarados|Necessidade|Justificativa|
|---|---|---|---|
|`execucao_ciclo`|`INSERT`|**obrigatório**|cria a execução e define `N`; é o evento em que a execução pode existir sem nenhum filho (cenário “execução criada sem sessões”). `UPDATE` **não** é declarado: `disponibilidade_horas` e as demais entradas das invariantes são imutáveis (`trg_execucao_transicao`). `DELETE` **não** é declarado: é rejeitado por `trg_execucao_transicao` (BEFORE) antes de qualquer fila `AFTER`.|
|`execucao_materia`|`INSERT OR UPDATE OR DELETE`|`INSERT` **obrigatório**; `UPDATE`/`DELETE` por autossuficiência|`INSERT` altera (2) e (3). No desenho, `UPDATE` só permite `materia_id → NULL` (`trg_execucao_materia_append_only`) e `DELETE` é rejeitado — nenhum dos dois altera as entradas das invariantes, mas declará-los mantém a validação independente do comportamento dos triggers de imutabilidade, ao custo de uma revalidação indexada por commit, e apenas quando o evento ocorre de fato.|
|`sessao_ciclo`|`INSERT OR UPDATE OR DELETE`|`INSERT` **obrigatório**; `UPDATE`/`DELETE` por autossuficiência|`INSERT` altera (1) e (3). No desenho, `UPDATE` só toca `concluida_em` e `DELETE` é rejeitado (`trg_sessao_transicao`); mesmos motivos da linha anterior.|

Os triggers diferidos são o mecanismo escolhido para validar “a soma das linhas filhas é igual ao valor do pai”. Cada instância é `CREATE CONSTRAINT TRIGGER` (sempre `AFTER` e por linha no PostgreSQL) e roda no `COMMIT`, **depois** de todas as escritas da transação — estados intermediários (execução inserida antes das sessões) são esperados e não disparam erro. Repetições para a mesma execução são inofensivas: a consulta é idempotente e indexada por `(execucao_id, ordem)`.

**Limitação:** a cobertura vale para qualquer transação que consiga escrever nessas tabelas; transações com `session_replication_role = replica` ou executadas por superusuário (que ignoram triggers) estão fora do escopo, como em qualquer outra constraint deste módulo. As condições (4) — toda sessão pertencer a uma `execucao_materia` da mesma execução — e (5) — ausência de referências inconsistentes entre execução, matéria da execução e sessão — são garantidas pelas FKs e uniques **imediatas** de §4.3–§4.5, não pelos diferidos.

---

## 5. Relacionamentos e cardinalidades

|Relação|Cardinalidade|Regra|
|---|---|---|
|`usuario` → `ciclo`|1 : 0..N|no máximo **um ativo**, garantido por índice parcial; arquivados ilimitados|
|`ciclo` → `ciclo_materia`|1 : 1..40|lista completa e ordenada; `M ≥ 1` enquanto ativo; teto de 40 garantido por `trg_ciclo_materia_limite` (§4.2)|
|`materia` → `ciclo_materia`|1 : 0..N|`RESTRICT`; a matéria só pode ser excluída se não houver vínculo|
|`ciclo` → `execucao_ciclo`|1 : 0..N|no máximo uma `EM_ANDAMENTO`; histórico preservado|
|`execucao_ciclo` → `execucao_materia`|1 : M|uma linha por matéria da configuração congelada|
|`execucao_materia` → `sessao_ciclo`|1 : s_i|`s_i ≥ 0`; `Σ s_i = N`|
|`materia` → `execucao_materia`|1 : 0..N|`SET NULL` na exclusão; `nome_snapshot` permanece|

---

## 6. Matriz de integridade e concorrência

|Exigência|Mecanismo de banco|Mecanismo de aplicação|
|---|---|---|
|Dois ciclos ativos para o mesmo usuário|índice único parcial `(usuario_id) WHERE ativo`|`POST /ciclos` traduz violação `23505` em 409|
|Sessões duplicadas na mesma execução|`UNIQUE (execucao_id, ordem)` e `UNIQUE (execucao_materia_id, ordem)`|geração em uma única transação|
|Matérias duplicadas no mesmo ciclo|`UNIQUE (ciclo_id, materia_id)`|validação de lista sem repetição|
|Vínculo entre usuários diferentes|FKs compostas `(ciclo_id, usuario_id)` e `(materia_id, usuario_id)`|`usuario_id` sempre do JWT|
|Alteração indevida na composição de execução já gerada|Guardas de INSERT no pai terminal ou selado, triggers de imutabilidade e FKs `RESTRICT` (§4.3–§4.5). A selagem explícita é ratificada (B-07); `composicao_selada` é sua representação interna (§4.3).|Montagem apenas durante a geração inicial. O contrato carece de endpoint para edição da execução.|
|Duas novas execuções simultâneas|lock `execucao_ciclo` + `UNIQUE (ciclo_id) WHERE status='EM_ANDAMENTO'`|retry/read idempotente; §9.3|
|Sessões em quantidade diferente de `N`, `Σ sessoes_planejadas ≠ N` ou execução criada sem sessões|triggers diferidos `trg_execucao_total_sessoes` (`sessao_ciclo`), `trg_execucao_materia_sessoes_check` (`execucao_materia`) e `trg_execucao_criada` (`execucao_ciclo`), todos `DEFERRABLE INITIALLY DEFERRED` com a mesma validação completa (§4.5)|M + N linhas inseridas em um único `COMMIT` (§7.5); transação que crie a execução sem os filhos corretos é abortada no `COMMIT`, seja qual for a última tabela escrita|
|Execução `CONCLUIDA` com sessões pendentes|**não há constraint de banco** — `trg_execucao_transicao` valida só a máquina de estados (§6.2)|contagem de pendentes na mesma transação do encerramento (§9.3, etapas 9–11); teste obrigatório na Fase 2|
|`ciclo_materia` inserida/atualizada em ciclo arquivado|`trg_ciclo_materia_ativa` (`BEFORE INSERT OR UPDATE OR DELETE`) bloqueia a linha do `ciclo` com `FOR UPDATE`, reavalia `ativo` sobre a versão comprometida e rejeita (§4.2)|arquivamento monta `config_arquivada` e remove os vínculos na mesma transação (§9.4)|
|Arquivamento confirmado com vínculos remanescentes|`trg_ciclo_arquivado_sem_vinculos` (`DEFERRABLE INITIALLY DEFERRED`, instâncias em `ciclo` e `ciclo_materia`) rejeita no `COMMIT` qualquer ciclo com `ativo = false` e linhas em `ciclo_materia` (§4.2)|captura do snapshot, `DELETE ciclo_materia`, depois `UPDATE ciclo` (§9.4)|
|Mais de 40 matérias em um ciclo, conforme M-5/A-6 ratificada|`trg_ciclo_materia_limite` (`BEFORE INSERT`) bloqueia a linha do `ciclo` (`FOR UPDATE`), conta os vínculos e rejeita o 41º (§4.2)|validação de lista no backend → 400 `VALIDACAO`; frontend limita a 40; testes 40/41 (M-5)|
|`config_arquivada` diferente da configuração final|`CHECK (ativo OR config_arquivada IS NOT NULL)` garante a presença, não o conteúdo|passos 5–7 de §9.4 montam o JSON a partir da configuração vigente **antes** de remover `ciclo_materia`; o conteúdo não é verificável por constraint porque as linhas são removidas na mesma transação — cobrir com teste de Fase 2|
|Sessão de matéria de outra execução|FK composta `(execucao_materia_id, execucao_id)`|seleção sempre pela execução|
|Ordem de matérias duplicada|`UNIQUE (ciclo_id, ordem)`|contiguidade `0..M−1` no serviço|
|Execução aberta após arquivamento|O `CHECK` de estado é local à execução. O INSERT de histórico em ciclo já arquivado é vedado.|O arquivamento pelo serviço interrompe a execução aberta na mesma transação.|
|Duas conclusões da mesma sessão|`concluida_em` imutável após preenchimento|`COALESCE` + retorno idempotente|

### 6.1 Ordem de lock (obrigatória)

O nível suportado para escritas do módulo é **READ COMMITTED**. A transação externa do serviço deve iniciá-lo explicitamente ou validar que o nível efetivo é esse. As guardas de escrita do módulo devem rejeitar no banco outros níveis antes de alterar dados, inclusive em SQL direto. A leitura composta em uma instrução funciona em READ COMMITTED. O contrato admite REPEATABLE READ somente como alternativa de leitura com várias consultas (§3.3 do contrato).

|Isolamento|Visibilidade e escopo|
|---|---|
|READ COMMITTED|Após a espera pelo lock do pai, um comando separado na função `VOLATILE` obtém snapshot atualizado para contar as filhas. Suportado para escrita.|
|REPEATABLE READ|O snapshot da transação não avança ao adquirir o lock. Se a outra transação mudou só os filhos, bloquear o mesmo pai pode não resultar em erro e a contagem pode continuar em 39. Rejeitado para escrita.|
|SERIALIZABLE|Usa snapshot fixo. O SSI pode abortar uma transação com `40001` ao detectar uma anomalia entre transações serializáveis. O lock do pai não atualiza a contagem, e a estratégia do módulo não depende de todo escritor participar de SSI. Rejeitado para escrita.|
|READ UNCOMMITTED|O PostgreSQL o trata como READ COMMITTED. A política de escrita exige READ COMMITTED explicitamente.|

Referências: [isolamento de transações](https://www.postgresql.org/docs/17/transaction-iso.html) e [volatilidade e snapshots](https://www.postgresql.org/docs/17/xfunc-volatility.html) no PostgreSQL 17.

Adquirir todas as raízes `ciclo` pelo `id_ciclo` crescente antes de bloquear execuções ou filhos. Depois usar `execucao_ciclo` e `sessao_ciclo` em ordem crescente de chave dentro de cada classe, quando houver mais de uma. Bloquear raízes antes de emitir DML nos filhos. A consulta de descoberta é sem lock e os vínculos e estados relevantes são revalidados após os locks.

|Operação|Locks|
|---|---|
|`POST /ciclos`|Raiz nova antes da validação de matérias; depois SELECT FOR SHARE por materia_id crescente até commit. Índice único parcial protege criação concorrente.|
|`PUT /ciclos/atual`|Raiz, depois matérias por ID crescente com SELECT FOR SHARE, antes de DELETE e INSERT da lista.|
|`DELETE /ciclos/atual`|Raiz antes de execução aberta e remoção de vínculos.|
|Conclusão de sessão|Descoberta inicial sem lock → raiz → execução → sessão.|
|Operação interna multiciclo|Pré-bloquear todas as raízes por ID crescente antes de qualquer filho. Reatribuição de vínculo por UPDATE é vedada.|

SQL direto comum com triggers ativos recebe as guardas de atividade, cardinalidade e integridade estrutural previstas no schema. Operadores devem pré-bloquear raízes na ordem acima. Em DML de filhos sem lock prévio o motor pode bloquear uma linha filha antes do trigger, ou disparar linhas de um lote em ordem diferente, e um deadlock continua possível. Fluxos de serviço continuam responsáveis pela lista mínima e contígua, pelo snapshot final fiel, pela regra de conclusão e pela interrupção no arquivamento. Escritas privilegiadas que contornem triggers, DDL e TRUNCATE ficam fora da garantia. A proposta exclui esses privilégios do runtime.

`40001` e `40P01` exigem rollback e repetição da **transação inteira** desde a descoberta, com nova transação e novo snapshot. O serviço pode repetir até duas vezes após a tentativa inicial, com pequeno atraso e sem repetir efeitos externos. Se o limite se esgotar, retornar 409 `CONFLITO_CONCORRENCIA`. Rejeição de nível de isolamento, constraint de negócio ou estado terminal exige corrigir a operação, sem retry automático. A resposta de sucesso só pode sair após commit. A releitura idempotente de uma conclusão já confirmada mantém a sessão e a sucessora existentes (§9.3.1–2).

#### Conclusão de sessão

A consulta inicial deve localizar a sessão pelo ID, sempre restringindo o resultado ao usuário autenticado por meio de `ciclo.usuario_id`.

Ela deve retornar, no mínimo, `sessao_id`, `execucao_id` e `ciclo_id`.

Após identificar a hierarquia:

1. Bloquear a linha do ciclo proprietário, independentemente de estar ativo ou arquivado.

2. Bloquear a execução correspondente.

3. Bloquear a sessão correspondente.

4. Revalidar a associação entre sessão, execução, ciclo e usuário autenticado.

5. Executar a transição de estado conforme as regras de conclusão.

**Não se deve exigir a existência de um ciclo ativo antes de procurar a sessão.** Uma sessão já concluída deve continuar aceitando retries idempotentes mesmo que seu ciclo tenha sido arquivado ou que o usuário não possua outro ciclo ativo.

Para uma sessão pendente, a execução precisa estar `EM_ANDAMENTO`. Se estiver `CONCLUIDA` ou `INTERROMPIDA`, a operação retorna `409 EXECUCAO_ENCERRADA`.

Isolamento: `READ COMMITTED`. Os locks explícitos serializam as operações do mesmo ciclo. A consulta inicial de descoberta não substitui os locks nem autoriza qualquer alteração antes da revalidação.

### 6.2 Camadas de garantia de integridade das sessões

As garantias propostas para as sessões têm quatro responsabilidades.

1. **Integridade estrutural — banco (FKs imediatas e triggers diferidos).** Ao `COMMIT`, para toda execução tocada pela transação, valem as cinco condições:
    1. total de sessões da execução = `disponibilidade_horas` (N) — validação das três instâncias de §4.5 (`trg_execucao_total_sessoes`, `trg_execucao_materia_sessoes_check`, `trg_execucao_criada`);
    2. soma de `sessoes_planejadas` das matérias da execução = N — mesma função de validação, nas três instâncias;
    3. contagem de sessões de cada `execucao_materia` = o respectivo `sessoes_planejadas` — idem;
    4. toda sessão aponta para uma `execucao_materia` da própria execução — FK composta `(execucao_materia_id, execucao_id)` (§4.5), **imediata**;
    5. sem referências inconsistentes entre execução, matéria da execução e sessão — FKs de §4.3–§4.5 e uniques `(execucao_id, ordem)` / `(execucao_materia_id, ordem)`, **imediatas**.
    Como qualquer escrita nessas três tabelas aciona a validação completa da execução afetada no `COMMIT` (§4.5), uma transação estruturalmente incompleta **não** é confirmada — independentemente de qual tabela recebeu a última escrita.
2. **Regra de conclusão — aplicação:** uma execução só pode virar `CONCLUIDA` quando não resta nenhuma sessão pendente. Essa contagem é feita pelo serviço, na mesma transação do encerramento (§9.3, etapas 9–11). **O banco não a impede**: `trg_execucao_transicao` valida apenas a máquina de estados (`EM_ANDAMENTO → CONCLUIDA | INTERROMPIDA`) e `trg_sessao_transicao` impede conclusão fora de execução `EM_ANDAMENTO` — nenhum dos dois verifica “`CONCLUIDA` com pendentes”. Por isso a Fase 2 deve cobrir com teste o encerramento somente com zero pendentes (§12).
3. **Composição congelada — banco e aplicação:** contagens válidas não provam identidade da composição. Na especificação, o banco deve rejeitar INSERT em pai terminal e em pai selado (B-07 ratificada). O serviço monta todos os filhos, fecha a montagem antes do commit e mantém conclusão e arquivamento separados da montagem (§4.3–§4.5). Os locks permanecem na ordem de §6.1.
4. **Responsabilidade transacional — aplicação:** a geração insere as `M` linhas de `execucao_materia` e as `N` sessões em um único `COMMIT` (§7.5); a conclusão atualiza a sessão, conta pendentes, encerra e cria a sucessora no mesmo `COMMIT` (§9.3); qualquer falha provoca rollback integral. Os triggers diferidos validam somente no `COMMIT`, depois de toda a geração.

---

## 7. Geração de uma execução

### 7.1 Entradas

Sob o lock do ciclo, ler:

- `N = ciclo.disponibilidade_horas`;
- `versao_config`, `epoca_inicio_em`;
- matérias de `ciclo_materia` ordenadas por `ordem`: `materia_id`, `nome`, `D_i`, `C_i`, `w_i`.

### 7.2 Meta de referência `p_i`

Use pares `(numerador, denominador)` com `BigInteger` de ponta a ponta no cálculo e no acumulador de histórico. O denominador é positivo. Simplificar por MDC é opcional. Compare por produto cruzado exato ou pelo numerador quando o denominador for comum. Nenhum produto ou soma intermediária deve ocorrer em tipo primitivo antes da conversão. Isso protege também `n` e `S_i` em épocas longas.

1. Defina `W = Σw_i > 0` e `q_i = (N·w_i)/W`.
2. Se `N ≥ M`, use `K = N−M` e `p_i = (W + K·w_i)/W`. Os numeradores somam `M·W + K·W = N·W`.
3. Se `N < M`, ordene as cotas em ordem decrescente. Para cada `c = 0..M−1`, suponha as `c` maiores saturadas. Defina `D = W·(M−c)` e `G = (N−c)·W − N·Σ_{i>c}w_i`. Então `g = G/D` e `q_i+g = [N·w_i·(M−c)+G]/D`. Use o primeiro `c` em que os numeradores das saturadas sejam pelo menos `D` e os demais sejam no máximo `D`. Para as saturadas, grave a meta racional `D/D` em memória. A soma dos numeradores das demais é `(N−c)·D`, logo a soma completa é `N·D`. A solução existe porque `Σ min(1, q_i+g)` é contínua, vale no máximo `N` em `g=0` e chega a `M>N` à medida que `g` cresce. Enquanto algum termo está abaixo do teto a soma é estritamente crescente.
4. Verifique a igualdade exata por numeradores antes de persistir. Converta a razão para `BigDecimal` em uma única divisão com escala 6 e `HALF_UP`. Persista em `NUMERIC(8,6)` e leia o valor persistido como `BigDecimal`. Alocação e desempates usam apenas inteiros ou razões exatas.

Exemplo periódico: `M=3`, `N=1`, três pesos iguais a 1. As metas são `1/3` cada, somando exatamente 1. A persistência produz `0.333333` para cada meta, soma `0.999999`. No primeiro ordinal os escores empatam e D-D3 resolve pela ordem do usuário. Há exatamente uma sessão, e o resíduo decimal não participa da alocação seguinte.

`p_i` é a meta de referência congelada. As contagens da execução vêm do algoritmo de §7.3. A interpretação de RN-09 segue M-1 ratificada.

### 7.3 Alocação inteira por regime

M-1 ratificada define dois regimes determinísticos com `Σ s_i = N`. M-1 cobre a interpretação de RN-09. Nos empates do critério principal, a sequência preserva D-D3 do [encerramento 0.6](historico/ERANITOR_FASE_0.6_ENCERRAMENTO.md): ordem do usuário crescente, peso decrescente, ID crescente. A redação anterior da modelagem colocava o peso antes da ordem.

#### 7.3.1 Regime `N < M` — déficits nominais acumulados

No início da época, `S_i = 0`. Para a execução de ordinal `n` (1-based):

1. Calcular o déficit `d_i = n·q_i − S_i` (racional).
2. Repetir `N` vezes:
    - escolher a matéria com maior `d_i` **entre as que ainda não receberam sessão nesta execução** (teto de uma por matéria);
    - `s_i += 1`; `d_i −= 1`.
3. Desempate determinístico: maior `score_i` exato → menor `ordem` → maior `w_i` → menor `materia_id`.
4. Verificar `Σ s_i = N` e `s_i ∈ {0,1}`.

O déficit é exatamente o escore aprovado dividido por `W`:

```
d_i = (n·N·w_i − W·S_i) / W
score_i = n·N·w_i − W·S_i          (equivalente a N·w_i + Δ_i, com n = t+1)
```

A cada sessão concedida, `score_i` cai `W`, como no algoritmo original. Não há método novo: é o mesmo escore, com a cota acumulada em vez de reiniciada.

`S_i` é a soma de `execucao_materia.sessoes_planejadas` das execuções anteriores do ciclo com o mesmo `epoca_inicio_em`; `n` é a contagem dessas execuções **mais um** (a atual).

**Limite do acompanhamento nominal.** Se `q_i > 1`, após `t` execuções a matéria terá recebido no máximo `t` sessões e seu atraso nominal será pelo menos `t·(q_i−1)`. Portanto a frequência entregue não pode convergir para essa cota nominal e o déficit cresce mesmo se a matéria for atendida em todas as execuções. Por exemplo, para `N=2`, `M=3` e pesos `[4,1,1]`, as cotas são `[4/3,1/3,1/3]`; a primeira matéria acumula pelo menos `t/3` de atraso nominal. A meta afim de D-M4 nesse exemplo é `[1,1/2,1/2]`. A impossibilidade de seguir `q_i` para a matéria saturada é uma consequência do teto. Ela não demonstra, por si só, convergência para `p_i` nos demais casos. A proposta conserva os escores nominais exatos e o teto, sem truncar o déficit nem usar a meta arredondada.

#### 7.3.2 Regime `N ≥ M` — piso de um e Hamilton sobre o excedente

Como `N ≥ M`, todas as matérias recebem pelo menos uma sessão por execução. A alocação é o piso de uma sessão mais Hamilton sobre o excedente da própria execução. Ela independe de `n`, `S_i` e da alocação anterior. Com `N = M`, cada matéria recebe exatamente uma sessão:

1. `K = N − M`.
2. Para cada matéria: `base_i = 1 + floor(K·w_i / W)` e `resto_i = (K·w_i) mod W`.
3. `R = K − Σ floor(K·w_i / W)`; distribuir `+1` às `R` matérias com maior `resto_i`.
4. Desempate: maior `resto_i` exato → menor `ordem` → maior `w_i` → menor `materia_id`.
5. `s_i = base_i + (1 se recebeu resto, senão 0)`.
6. Verificar `Σ s_i = N` e `s_i ≥ 1`.

Esse é o método dos maiores restos aplicado ao **excedente** `K`, precedido do piso de uma sessão. Sem o piso, uma matéria de peso baixo poderia ficar sem sessão mesmo com `N ≥ M`, contrariando P2 da Fase 0.6.1.

### 7.4 Ordem das sessões

Conforme M-4 ratificada, com os saldos `s_i`, emitir as sessões em **round-robin** na ordem das matérias:

```
enquanto faltar sessão:
  para i = 0..M−1 (ordem do ciclo):
    se s_i > 0: emitir uma sessão de i; s_i -= 1
```

Cada rodada percorre a mesma ordem e emite uma sessão por matéria com saldo. O resultado é determinístico para a mesma ordem e os mesmos saldos iniciais. A sequência contém exatamente `N` sessões, preserva a contagem de cada matéria e usa posições globais contíguas de `0` até `N−1`. A ordem serve à apresentação.

Dentro de uma rodada cada matéria aparece no máximo uma vez. Se a última matéria emitida em uma rodada reaparece como primeira emissão da rodada seguinte, todas as anteriores a ela já esgotaram seu saldo e todas as posteriores já tinham saldo zero na rodada anterior. Portanto, nessa fronteira apenas a matéria repetida ainda tem saldo. Isso não implica minimizar repetições no arranjo completo: com contagens `[1,3,1]` na ordem A, B, C, o resultado é `A B C B B`. A sequência `B A B C B` mostra que seria possível evitar essa repetição com outra ordenação. M-4 ratificada preserva o round-robin descrito acima.

### 7.5 Persistência

Na mesma transação:

1. inserir `execucao_ciclo` (`numero = anterior + 1`, status `EM_ANDAMENTO`, snapshots de versão/época/`N`);
2. inserir **todas** as `M` linhas de `execucao_materia`, inclusive as com `sessoes_planejadas = 0`;
3. inserir as `N` linhas de `sessao_ciclo`;
4. efetuar a selagem estrutural antes de expor a execução a leituras ou avançar seu estado (§4.3). Conforme B-07 ratificada, marcar a composição como selada depois de persistir os filhos;
5. os triggers diferidos validam as três invariantes no `COMMIT` (§4.5). Conforme B-07 ratificada, o evento no pai também exige a selagem antes do commit.

---

## 8. Estados e transições

### 8.1 Ciclo

```
(criação) ──► ATIVO ──► ARQUIVADO (terminal)
```

- `ATIVO`: `ativo=true`, `arquivado_em=NULL`.
- `ARQUIVADO`: `ativo=false`, `arquivado_em` preenchido, `config_arquivada` preenchido, `ciclo_materia` vazia.
- Não há reativação. Para voltar a estudar, cria-se um novo ciclo (D-N6).

### 8.2 Execução

```
(criação) ──► EM_ANDAMENTO ──► CONCLUIDA
                    │
                    └────────► INTERROMPIDA
```

- `EM_ANDAMENTO`: `encerrada_em IS NULL`; aceita conclusão de sessões.
- `CONCLUIDA`: todas as sessões concluídas; `encerrada_em` preenchido; a sucessora é criada na mesma transação do encerramento (§9.3).
- `INTERROMPIDA`: encerrada administrativamente no arquivamento com `descartarPendentes=true`; sessões pendentes permanecem pendentes no histórico; não aceita conclusão (409) e não gera sucessora.

### 8.3 Sessão

```
PENDENTE ──► CONCLUIDA
```

- `PENDENTE`: `concluida_em IS NULL`.
- `CONCLUIDA`: `concluida_em` preenchido; imutável.
- Não existe “desconcluir” no MVP.

---

## 9. Fluxos transacionais

### 9.1 Criação (`POST /ciclos`)

1. `usuario_id` ← JWT; nunca do corpo.
2. Validar `N`, lista não vazia, sem `materiaId` repetido, `D`/`C` em `1..5`.
3. Inserir `ciclo` (`ativo=true`, `versao_config=1`, `epoca_inicio_em=now()`), na mesma transação.
4. Confirmar existência, ownership e atividade das matérias com SELECT FOR SHARE em ID crescente, mantendo os locks até commit; ausente/inativa/de outro dono → 404 MATERIA_NAO_ENCONTRADA e rollback da raiz. A ordem original do payload é preservada nos vínculos e na alocação (remediação F-01 autorizada).
5. Inserir `ciclo_materia` com `ordem` = índice da lista.
6. Gerar a **primeira execução** (§7), com `n=1`, `S_i=0`.
7. `COMMIT`. Violação de `uq_ciclo_ativo_usuario` → 409 `CICLO_JA_ATIVO`.

A criação da primeira execução é parte do mesmo `COMMIT`; não existe ciclo ativo sem execução.

### 9.2 Atualização de configuração (`PUT /ciclos/atual`)

1. `SELECT ciclo … WHERE usuario_id=:uid AND ativo FOR UPDATE`; ausente → 404.
2. Validar o corpo inteiro (disponibilidade + lista completa).
3. Comparar a configuração normalizada com a atual:
    - se idêntica, retornar 200 sem alterar nada (nem versão, nem época);
    - se mudou apenas a **ordem**, atualizar `ordem` e incrementar `versao_config`, **sem** reiniciar a época;
    - se mudou `N`, o conjunto de matérias, `D` ou `C`, incrementar `versao_config` **e** `epoca_inicio_em = now()` (D-M5).
4. `DELETE FROM ciclo_materia WHERE ciclo_id=?` e inserir a nova lista na mesma transação (D-N5). Nenhuma tabela referencia `ciclo_materia.id`, então a substituição total é segura.
5. **Não** tocar em `execucao_ciclo`, `execucao_materia` ou `sessao_ciclo` da execução aberta. Ela continua com o snapshot antigo.
6. `COMMIT`. A próxima execução usa a configuração vigente.

Concorrência: o lock do ciclo serializa duas atualizações; a última vence por inteiro, nunca há mistura de listas. Atualização concorrente com conclusão da última sessão: se a atualização vencer, a sucessora já nasce com a nova configuração; se a conclusão vencer, a sucessora nasce com a antiga e a atualização afeta a seguinte. Ambos os resultados são consistentes.

### 9.3 Conclusão de sessão (`POST …/sessoes/{sessaoId}/concluir`)

Conclui uma sessão pertencente ao usuário autenticado. Não exige ordem: qualquer sessão pendente de uma execução atualmente aberta pode ser concluída. A ordem das sessões é apenas de apresentação.

**Path:** `sessaoId` (Long).

**Request:** sem corpo.

#### Etapas transacionais

1. Obter `usuario_id` a partir do JWT.

2. Executar uma consulta inicial, sem lock, localizando a sessão pelo ID e restringindo a consulta a `ciclo.usuario_id = :uid`. A consulta deve retornar `sessao_id`, `execucao_id` e `ciclo_id`.

    - Se não encontrar a sessão, retornar `404 SESSAO_NAO_ENCONTRADA`.

    - A busca considera todos os ciclos do usuário, inclusive arquivados.

3. Bloquear o ciclo proprietário com `SELECT ... FOR UPDATE`, sem exigir `ativo = true`.

4. Bloquear a execução correspondente com `SELECT ... FOR UPDATE`.

5. Bloquear a sessão correspondente com `SELECT ... FOR UPDATE`.

6. Revalidar a associação entre sessão, execução, ciclo e usuário autenticado.

7. Verificar o estado persistido da sessão:

    - Se `concluida_em IS NOT NULL`, retornar `200` idempotente, sem alterar o registro. Essa resposta é válida mesmo que o ciclo esteja arquivado, a execução esteja encerrada ou não exista ciclo ativo para o usuário.

    - Se `concluida_em IS NULL` e a execução não estiver `EM_ANDAMENTO`, retornar `409 EXECUCAO_ENCERRADA`.

    - Se a sessão estiver pendente e a execução estiver aberta, verificar se o ciclo permanece ativo. Caso contrário, retornar `409 CICLO_ARQUIVADO`, pois uma execução aberta em ciclo arquivado representa uma inconsistência de estado que não deve ser ignorada.

8. Concluir a sessão explicitamente:

    `UPDATE sessao_ciclo SET concluida_em = now() WHERE id_sessao = :sessaoId AND concluida_em IS NULL`

    A operação deve confirmar que exatamente uma linha foi atualizada. O trigger `trg_sessao_transicao` valida que a execução permanece `EM_ANDAMENTO`.

9. Contar as sessões pendentes da execução após o `UPDATE`.

10. Se ainda houver sessões pendentes:

    - manter a execução como `EM_ANDAMENTO`;

    - retornar `proximaExecucao = null`.

11. Se não houver sessões pendentes:

    - atualizar `execucao_ciclo` para `CONCLUIDA`, preenchendo `encerrada_em`;

    - gerar e selar a execução sucessora conforme §7.5 com a configuração vigente do ciclo;

    - retornar a sucessora em `proximaExecucao`.

12. Fazer `COMMIT` e montar a resposta com a sessão, a execução concluída ou ainda aberta e a sucessora, quando existir.

A atualização da sessão, o encerramento da execução e a criação da sucessora devem ocorrer na mesma transação. Qualquer falha deve provocar rollback integral.

#### 9.3.1 Idempotência

A conclusão de uma sessão já concluída retorna `200`, sem alterar `concluida_em`.

A regra vale para sessões de execuções concluídas e de ciclos arquivados. A resposta deve refletir o estado persistido e incluir a sucessora correspondente, quando existir.

Uma sessão pendente de execução encerrada não pode ser concluída e retorna `409 EXECUCAO_ENCERRADA`.

A garantia de efeito único não depende do `IdempotencyFilter`: decorre dos locks, da transição condicional `concluida_em IS NULL` e da imutabilidade da conclusão.

#### 9.3.2 Concorrência e criação da sucessora

O lock do ciclo serializa as operações de escrita do mesmo ciclo. O lock da execução e o lock da sessão seguem a mesma ordem e impedem que duas requisições concluam simultaneamente a mesma sessão ou criem sucessoras concorrentes.

O índice único parcial `(ciclo_id) WHERE status = 'EM_ANDAMENTO'` permanece como última barreira de integridade.

Uma violação `23505` deixa a transação PostgreSQL em estado abortado. Portanto, o serviço **não pode tentar reler a execução aberta na mesma transação após capturar essa exceção**.

Se uma violação inesperada ocorrer, a transação deve sofrer rollback. Qualquer releitura defensiva deve acontecer em uma nova transação, depois do rollback. Com todos os escritores respeitando a ordem de locks, essa violação não deve ocorrer no fluxo normal.

**Critério de localização da sucessora:** a sucessora da execução `e` é a execução do **mesmo ciclo** cujo `numero` vale `e.numero + 1`. O critério é autoritativo porque `UNIQUE (ciclo_id, numero)` (§4.3) torna a numeração única por ciclo e a sucessora é sempre criada com `numero = anterior + 1` na mesma transação do encerramento de `e` (§7.5, §9.3). Três consequências:

- **Época:** a sucessora **pode** ter `epoca_inicio_em` diferente de `e`, quando a configuração mudou enquanto `e` estava aberta — o `PUT /ciclos/atual` reinicia a época e a próxima execução nasce com a nova configuração (§9.2). Por isso `epoca_inicio_em` **não** entra no critério de identificação.
- **Estado:** a sucessora pode estar `EM_ANDAMENTO` (situação normal), `CONCLUIDA` (já concluída posteriormente) ou `INTERROMPIDA` (ciclo arquivado com `descartarPendentes=true` enquanto ela estava aberta). A resposta relata o estado atual dela; a leitura **nunca** cria nem recria execução.
- **Ausência:** se não houver execução com `numero = e.numero + 1`, `proximaExecucao = null`. É o caso normal quando `e` ainda está `EM_ANDAMENTO` (sucessora ainda não criada) ou foi `INTERROMPIDA` (o arquivamento nunca cria sucessora, §9.4); em dado legado pode faltar até para `e` `CONCLUIDA`.

Não depende de haver execução aberta: se o ciclo foi arquivado, a sucessora (se existir) permanece persistida no histórico com os metadados intactos, e o retorno indica o estado atual dela.

A repetição da conclusão da última sessão deve retornar a execução sucessora já persistida, sem criar uma duplicata.

### 9.4 Arquivamento (`DELETE /ciclos/atual?descartarPendentes=`)

1. `SELECT ciclo … WHERE usuario_id=:uid AND ativo FOR UPDATE`; ausente → 404. Este lock é a serialização primária do arquivamento: inserções ou alterações concorrentes de `ciclo_materia` ficam bloqueadas nele e reavaliam `ativo` somente depois deste `COMMIT` (§4.2).
2. `SELECT execucao_ciclo … WHERE ciclo_id=:id AND status='EM_ANDAMENTO' FOR UPDATE`.
3. Se existir execução aberta e `descartarPendentes=false` (default):
    - 409 `EXECUCAO_EM_ANDAMENTO`, com `details.sessoesPendentes = n`;
    - nada é alterado.
4. Se `descartarPendentes=true` e existir execução aberta:
    - `UPDATE execucao_ciclo SET status='INTERROMPIDA', encerrada_em=now()`;
    - sessões já concluídas mantêm `concluida_em`; pendentes permanecem pendentes no histórico.
5. Montar `config_arquivada` sob o lock da raiz, enquanto a lista existe.
6. Remover os vínculos, com o ciclo ainda ativo.
7. Marcar o ciclo inativo, preencher a data e persistir o snapshot capturado.
8. Confirmar. O diferido exige ausência de vínculos se o ciclo terminou inativo. Uma falha reverte também a interrupção. O arquivamento nunca cria sucessora.

O banco deve adquirir os locks de §6.1 para os guardas de escrita, vedar nova execução em ciclo arquivado e impedir INSERT em snapshots ou sessões de pai terminal ou de ciclo arquivado. Com B-07 ratificada, a composição já está congelada antes de entrar neste fluxo. As guardas de UPDATE na execução e na sessão rejeitam alterações num ciclo inativo, inclusive se existir execução aberta inconsistente. A FK pode anular somente `materia_id` no snapshot após exclusão da matéria (§4.4). O serviço é responsável por montar o JSON fiel e interromper a execução aberta sob D-N7.

9. Segundo `DELETE` → 404 (não há mais ciclo ativo).

### 9.5 Leitura

- `GET /ciclos/atual`: consulta escopada por `usuario_id` e `ativo=true`; sem locks. Retorna 204 se não houver. A composição da resposta segue a estratégia de consistência definida em `api-contract.md` §3.3 (uma única instrução de leitura).
- Expor `config_arquivada` no histórico segue A-8 ratificada no [contrato](api-contract.md#8-riscos-e-decisões-pendentes). A persistência do snapshot decorre de D-N6.
- Histórico: sempre junta `ciclo`/`execucao` com `usuario_id`; execução de outro usuário → 404 (D-S4), nunca 403.
- Nenhuma leitura usa `ciclo_materia` para montar execução histórica; usa o snapshot `execucao_materia`.

### 9.6 Tratamento de “não encontrado” e “outro usuário”

O módulo **não** carrega a entidade para depois chamar `OwnershipService.exigirDono` (que responderia 403). As consultas já incluem `ciclo.usuario_id = :uid`; resultado vazio → 404 com o código do recurso. Isso evita enumeração de IDs e cumpre D-S4. O `OwnershipService` continua sendo a fonte da identidade (`idUsuarioAutenticado()`), não um mecanismo de 403 para este módulo.

---

## 10. Estratégia de migrations

### 10.1 Estado atual

- `pom.xml` **não contém Flyway**; `application.properties` usa `spring.jpa.hibernate.ddl-auto=${JPA_DDL_AUTO:update}`.
- Não existe `src/main/resources/db/migration`.
- As decisões D-F2/D-F3 (Flyway é a fonte de verdade; `validate` complementar; migrations fora do boot, com papel próprio, conexão direta e backup) continuam válidas. A introdução do Flyway é pré-requisito da Fase 2, não desta fase.

### 10.2 Ordem lógica

|Ordem|Conteúdo|Depende de|
|---|---|---|
|V1|Baseline do schema atual: `usuario`, `materia`, `topico`, `tarefa`, `tempoestudo`, `agenda`, `desempenho`, `jwt_identidade_email`|banco vazio/teste; comparar schema com o baseline histórico da Fase 0.7|
|V2|`UNIQUE (idmateria, usuario_idusuario)` em `materia`|V1|
|V2|`ciclo` + índice único parcial|V1 (`usuario`)|
|V2|`ciclo_materia` + FKs compostas + uniques|`ciclo`, `materia`|
|V2|`execucao_ciclo` + uniques parciais|`ciclo`|
|V2|`execucao_materia` + FKs + uniques|`execucao_ciclo`, `materia`|
|V2|`sessao_ciclo` + FK composta + uniques|`execucao_materia`|
|V2|índices de histórico, pendentes e época|tabelas acima|
|V3|triggers de imutabilidade, guardas de isolamento, atividade e cardinalidade e triggers diferidos (contagem de sessões e arquivamento consistente)|V2|
|V4|privilégios do papel de runtime e revogação explícita para papéis de acesso público|confirmar papéis e ACLs efetivos em etapa autorizada|

A criação da `UNIQUE` em `materia` é **aditiva** e não altera dados. As FKs compostas exigem essa unicidade.

### 10.3 Baseline Flyway

A [evidência histórica da Fase 0.7](historico/ERANITOR_FASE_0.7_ETAPA_1_RELATORIO_VALIDACAO.md) registra o ensaio de ACLs e rollback. A Fase 2 deve confirmar a equivalência do schema V1 e das permissões efetivas, além de validar uma restauração íntegra, antes de aplicar o baseline em ambiente existente. Os detalhes operacionais e de recuperação ficam na documentação privada (D-F2 e D-F3).

A escolha técnica segue em aberto: validar V1 contra o baseline histórico e registrar o baseline inicial do Flyway, ou derivar V1 do schema verificado e registrar sua aplicação antes das versões seguintes. Em ambos os caminhos, concluir as validações acima antes da execução em ambiente existente.

`baselineOnMigrate=true` não deve ser usado às cegas: ele pode mascarar divergência entre o schema real e V1. A verificação `ddl-auto=validate` continua sendo complementar (D-F2), nunca a fonte de verdade.

### 10.4 Privilégios

- As novas tabelas devem ficar inacessíveis aos papéis de acesso público. V4 deve conter revogação explícita como defesa em profundidade. Confirmar ACLs efetivas no ambiente autorizado. O ensaio histórico da Fase 0.7 não confirma aplicação em produção.
- Papel de runtime: `SELECT` e `INSERT` nas cinco tabelas, `USAGE` nas sequences, `UPDATE` somente para campos de configuração e arquivamento de `ciclo`, `execucao_ciclo.status/encerrada_em` e do marcador de selagem (somente transição isolada e irreversível de §4.3) e `sessao_ciclo.concluida_em`. Conceder `DELETE` apenas em `ciclo_materia` para substituição e arquivamento. O ajuste referencial no snapshot decorre da FK. Os triggers complementam as permissões.
- O papel das migrations possui as tabelas ou tem privilégio equivalente e é distinto do papel de runtime.
- Os privilégios dos papéis administrativos existentes ficam fora do escopo do módulo.

---

## 11. Riscos e decisões que precisam de aprovação

### 11.1 Decisões tomadas nesta modelagem

|#|Decisão|Motivo|Status de ratificação|
|---|---|---|---|
|M-1|RN-09: em `N < M`, déficits acumulados de `q_i` com teto de 1; em `N ≥ M`, piso de 1 e Hamilton sobre o excedente da execução (§7.3)|Preserva o escore nominal apenas no primeiro regime e especifica o tratamento independente do excedente no segundo| **ratificada em P2.0** — diretiva humana de 2026-12-08; não implementada |
|M-2|`execucao_materia.sessoes_planejadas` = quantidade **real** gerada (não `⌈p_i⌉`)|`Σ⌈p_i⌉` pode ser diferente de `N`; o snapshot deve refletir a execução; a decisão ratificada a mantém como inteiro exato que soma N| **ratificada em P2.0** — diretiva humana de 2026-12-08; não implementada |
|M-3|A primeira execução é criada dentro do `POST /ciclos`|não existe ciclo ativo sem execução; evita estado intermediário|não (decorrência do fluxo)|
|M-4|Ordem das sessões em round-robin|determinismo e distribuição visual; não altera cotas; a decisão ratificada mantém round-robin apenas como ordem de apresentação (§7.4)| **ratificada em P2.0** — diretiva humana de 2026-12-08; não implementada |
|M-5|Limite operacional `M ≤ 40`, aplicado de forma única em todas as camadas (§11.2); **consolidado com a decisão A-6** do `api-contract.md` (§8.1)|sem limite não há teto de payload nem de UI; D-N4 usa `M=40` como pior caso| **ratificada em P2.0** — diretiva humana de 2026-12-08; não implementada |
|M-6|`execucao_materia` como quinta tabela|ver §3.1|não (necessidade técnica)|

### 11.2 Limite de matérias

O [encerramento 0.6](historico/ERANITOR_FASE_0.6_ENCERRAMENTO.md#aplicação-na-p11) usa `M=40` no cenário de payload. Esse cenário não aprova um teto de domínio. M-5/A-6 foi ratificada em P2.0: limite único `M ≤ 40` nas quatro camadas, ainda sem implementação:

- **backend:** `@Size(max = 40)` no request e validação de serviço; acima do limite → 400 `VALIDACAO`, nada é persistido;
- **banco:** trigger `trg_ciclo_materia_limite` (`BEFORE INSERT` em `ciclo_materia`) bloqueia a linha do `ciclo` (`FOR UPDATE`), conta os vínculos **depois** do lock e rejeita o 41º — inclusive por SQL direto e em concorrência (§4.2); além dele, os `CHECK`s cobrem `disponibilidade_horas` 1–40, `sessoes_planejadas` 0–40 e `meta_sessoes ≤ 40`;
- **frontend:** lista de matérias limitada a 40 itens;
- **testes:** casos de limite (40 aceito, 41 rejeitado) em backend, banco (inserção concorrente) e UI.

Se o produto quiser permitir mais, todas as camadas devem ser revistas em conjunto, junto com o tamanho máximo de payload e a usabilidade da tela — não basta remover uma validação.

### 11.3 Outros riscos

|Risco|Impacto|Mitigação|
|---|---|---|
|Flyway ausente e `ddl-auto=update` ativo|schema divergente entre ambientes|V1 validado + `validate` + migrations fora do boot (D-F2/F3)|
|Arquivamento e conclusão concorrentes|deadlock ou sucessora indevida|ordem de lock única + índice parcial + testes de concorrência|
|Exclusão definitiva de matéria|perda do vínculo histórico|`execucao_materia.materia_id` `SET NULL` + snapshots de nome/peso|
|`config_arquivada` sem versionamento|evolução futura do JSON|campo `schema` no JSON|
|Trigger de imutabilidade × `ON DELETE SET NULL`|exclusão de matéria bloqueada|exceção estreita permitida no trigger (§4.4)|
|`NUMERIC(8,6)` para `meta_sessoes`|valor gravado difere da razão exata; soma armazenada pode diferir de `N` em fração residual|cálculo em razões de `BigInteger` com verificação no valor exato (§7.2); arredondamento único na gravação, `HALF_UP` para 6 casas (§4.4); leitura e serialização preservam o valor persistido; nada recalcula a partir dele|
|Muito histórico no ciclo|consultas de agregação de `S_i`|índice `(ciclo_id, epoca_inicio_em)`|
|Receita de “uma sessão por matéria” quando `N < M`|matérias sem sessão na execução|esperado; o escore carrega o déficit entre execuções, sujeito ao limite nominal de §7.3.1|

---

## 12. Checklist para iniciar a Fase 2

- [x] Ratificar M-1 — leitura de RN-09 por regime (§7.3). (P2.0, 2026-12-08.)
- [x] Ratificar B-07 — selagem estrutural explícita e irreversível (§4.3), P2.0 em 2026-12-08; validação de runtime pendente.
- [x] Ratificar M-2 — `sessoes_planejadas` = quantidade real gerada (não `⌈p_i⌉`). (P2.0, 2026-12-08.)
- [x] Ratificar M-4 — ordem das sessões em round-robin, apenas como apresentação (§7.4). (P2.0, 2026-12-08.)
- [x] Ratificar M-5 — limite `M ≤ 40` em backend, banco, frontend e testes (consolidado com A-6 do contrato). (P2.0, 2026-12-08.)
- [ ] Confirmar que `materia` não possui `conteudo`/`peso` e que `D`/`C` ficam em `ciclo_materia`.
- [ ] Introduzir Flyway e validar V1 conforme os requisitos de baseline de §10.3.
- [ ] Configurar `ddl-auto=validate` em todos os ambientes.
- [ ] Criar V2 (tabelas/índices), V3 (triggers) e V4 (privilégios) — sem executar em produção nesta fase.
- [ ] Implementar as cinco entidades JPA com os nomes de coluna desta especificação.
- [ ] Implementar a calculadora de distribuição como componente puro, sem reutilizar `MetaService.sugerirDistribuicao` (DIV-04).
- [ ] Implementar os fluxos §9 com transações de escrita READ COMMITTED e locks na ordem completa de §6.1.
- [ ] Executar a matriz de integração de §12.1 com Testcontainers PostgreSQL 17 após autorização de implementação.
- [ ] Validar que nenhum endpoint aceita `usuarioId` e que todo acesso é escopado pelo JWT.
- [ ] Revisar o contrato de `api-contract.md` junto com o frontend antes de codificar.

### 12.1 Matriz futura de integração PostgreSQL 17 (B-04)

Usar transações reais e verificar o resultado após commit ou rollback em uma nova conexão. Nos cenários concorrentes, usar duas conexões e barreiras observáveis de lock, com timeout. Para os diferidos, verificar o erro na tentativa de commit. Esta revisão especifica os casos e as expectativas.

|Caso|Estímulo e resultado esperado|
|---|---|
|Execução sem filhos|Inserir apenas a execução com N positivo. O commit falha pelo evento no pai e nenhuma linha fica persistida.|
|Contagens divergentes|Em casos separados, gravar total de sessões diferente de N, soma planejada diferente de N e totais globais corretos com contagem por matéria incorreta. Incluir pai com snapshot sem sessões e variar a última tabela escrita. O commit falha em cada caso.|
|Associação incorreta|Apontar sessão para snapshot de outra execução e vínculo para matéria de outro usuário. A FK composta imediata rejeita cada escrita.|
|Cardinalidade|Conforme M-5/A-6 ratificada. Com 39 vínculos, T1 e T2 inserem matérias distintas sob READ COMMITTED. Observar T2 bloqueada, confirmar T1 e verificar que T2 falha e ficam 40. Cobrir lote que tente chegar a 41, substituição integral por 40, remoção seguida de inserção, UPDATE no mesmo ciclo e rejeição de reatribuição. Verificar rejeição de escrita em REPEATABLE READ e SERIALIZABLE.|
|Arquivamento versus vínculo|Forçar ambas as ordens de aquisição da raiz. Arquivamento primeiro rejeita o INSERT em espera. INSERT primeiro entra no snapshot final capturado pelo arquivamento. Em ambos os casos o ciclo arquivado termina sem vínculos. Cobrir rollback do arquivamento, que libera o INSERT, e UPDATE direto que arquive deixando vínculos, que falha no commit.|
|Arquivo imutável|Tentar reativar, mudar JSON, data ou dono, fazer UPDATE sem mudança, apagar a linha arquivada e inserir vínculo, execução, snapshot ou sessão. Verificar rejeição e preservação das linhas. Tentar apagar usuário com ciclos e verificar RESTRICT. Excluir matéria desvinculada e conferir que apenas a referência histórica fica nula.|
|Conclusão com pendentes|Concluir uma sessão quando restam outras. Verificar execução aberta e ausência de sucessora. Na última conclusão verificar exatamente uma sucessora e zero pendentes na anterior. A regra de encerramento é de serviço.|
|Rollback da sucessora|Provocar falha ao persistir a sucessora após concluir a última sessão, incluindo falha diferida no commit. Confirmar sessão ainda pendente, execução anterior aberta e ausência de sucessora.|
|Retry e idempotência|Forçar `40001` e `40P01` na fronteira transacional e verificar rollback, nova transação e revalidação. Esgotar tentativas e verificar 409. Sem `Idempotency-Key`, concluir em paralelo a mesma última sessão e repetir após commit, verificando timestamp estável, uma sucessora e uma resposta coerente com o estado persistido.|
|Cálculo e escala|Verificar razões periódicas, empate de critério principal resolvido por D-D3 mesmo com pesos diferentes, ordinal exato acima do alcance de long nos testes de cálculo, soma racional N e alocação inteira N nos dois regimes. Persistir `1/3` e um empate decimal em meio passo (por exemplo `1/128 → 0.007813`), reler com escala 6 e verificar JSON sem novo arredondamento. Validar meta e alocação separadamente com o resíduo esperado.|
|Regimes de alocação (M-1)|Para `N < M`, usar cotas `[4/3,1/3,1/3]` e verificar o teto e a evolução do déficit nominal. Para `N ≥ M`, variar `n` e os totais prévios com entradas atuais iguais e verificar saída idêntica, inclusive `N=M` com uma sessão por matéria.|
|Privilégios e transições após selagem|Usar o papel de runtime para gerar, validar e selar atomicamente. Concluir sessões e encerrar a execução mantendo o marcador selado. Rejeitar tentativa de desselar e UPDATE direto do snapshot. Verificar a exceção referencial com exclusão autorizada da matéria. Falha na validação diferida deve reverter pai, filhos e marcador juntos.|
|Montagem e selagem|Inserir pai aberto, snapshots (incluindo um com zero sessões) e sessões em uma transação, selar e confirmar. Conforme B-07 ratificada, repetir com totais válidos sem selar e esperar rejeição no commit. Tentar reabrir a montagem ou concluir sessão antes da selagem e esperar rejeição.|
|Anexo posterior ao snapshot ou às sessões|Tentar INSERT nas duas tabelas filhas após commit da geração ainda em `EM_ANDAMENTO`, depois em `CONCLUIDA` e `INTERROMPIDA`, com ciclo ativo. Para o snapshot usar matéria nova com zero sessões, preservando os totais. Esperar rejeição imediata pela guarda, com a composição anterior intacta. Verificar que a FK ainda pode anular apenas `materia_id`.|
|Anexo concorrente à montagem e ao encerramento|Manter o lock da raiz durante a montagem e selagem. Após a confirmação, a segunda transação tenta anexar e vê o pai selado. Se a montagem abortar, não há pai ao qual anexar. Repetir durante conclusão e interrupção e esperar rejeição ao revalidar o pai terminal. Registrar a ordem raiz → execução e o estado final em conexão independente.|

### 12.2 Casos de ordenação (B-06, M-4 ratificada)

Testes futuros da função de ordenação. Usar ordem fixa A, B, C e comparar a sequência completa.

|Saldos iniciais|Saída esperada|Propriedade|
|---|---|---|
|`[3,2,1]`|`A B C A B A`|Contagens desiguais. Preservar as seis sessões e as contagens `[3,2,1]`.|
|`[1,3,1]`|`A B C B B`|O B repete entre a segunda e a terceira rodada. A e C estão sem saldo após a primeira. A ordem não é globalmente ótima.|
|`[0,3,0]`|`B B B`|Com uma única matéria elegível, cada rodada emite uma sessão dela.|
|`[2,2,0]`|`A B A B`|Com duas matérias elegíveis na fronteira, a última da primeira rodada difere da primeira da segunda.|
|`[3,2,1]`, duas chamadas independentes|`A B C A B A` em ambas|Mesma ordem e saldos iniciais produzem a mesma sequência e posições `0..5`.|
