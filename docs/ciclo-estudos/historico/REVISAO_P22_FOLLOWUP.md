# P2.2 — investigação dos achados F-01, F-02 e F-03

Referência: `5520bfcd07008f1b83fd82c7ff82c258a8d5d86a`, `feature/study-cycle`, investigação autorizada em 2026-12-15. **APPROVAL_WITHHELD permanece vigente.** Este relatório é evidência preparada pelo implementador para o supervisor, não revisão independente nem aprovação da própria implementação. Não houve mudança produtiva, migration versionada, commit, push, merge ou avanço para P2.3.

## F-01 — janela confirmada; integridade referencial preservada

**Classificação:** defeito potencial de consistência da validação concorrente, prioridade média para decisão/correção antes de aprovar P2.2; nenhum bypass de ownership ou vínculo órfão reproduzido. A janela técnica é confirmada. Sua interpretação como violação exige distinguir a exigência de matéria ativa na configuração da hipótese mais forte, não ratificada, de manter todas as matérias vinculadas permanentemente ativas.

O contrato exige matéria existente, ativa e do próprio usuário em `api-contract.md:301` e prevê MATERIA_NAO_ENCONTRADA para inativa em `:315`. `CicloTransacionalService.java:29` valida por COUNT sem lock; criação chama a validação em `:39` e insere vínculos em `:41`; substituição valida em `:44` e substitui a lista em `:50`. Nenhuma revalidação acontece na inserção. A comparação de configuração pode também retornar sem escrita em caso de no-op; o caso mínimo investigado usa uma matéria nova e não depende desse caminho.

**Reprodução:** teste `src/test/java/com/eranitor/tcc/testinfra/CicloReviewPostgresIT.java:61`. A subclasse de JdbcTemplate exclusiva de teste pausa **depois** da consulta real de validação retornar 1 e **antes** de o método produtivo continuar. A transação B então executa a mutação e confirma; só depois o latch libera A para vincular. Os PIDs PostgreSQL e IDs de transação de A/B são assertivamente diferentes. Ambas usam READ COMMITTED e JpaTransactionManager; o método produtivo original é executado dentro da transação, sem modificar seu SQL. Duas repetições de cada combinação, total de 20 cenários:

| Mutação de B antes do vínculo de A | Criação | Substituição |
|---|---|---|
| Desativação pelo MateriaService real | Confirma vínculo à matéria já inativa | Confirma nova configuração com a matéria já inativa |
| Renomeação pelo MateriaService real | Snapshot novo recebe o nome confirmado por B | Snapshot aberto permanece com a matéria/configuração anterior |
| Dificuldade legada pelo MateriaService real | D/C do ciclo e peso gerado preservados (2×3=6) | D/C do ciclo e snapshot aberto preservados |
| Exclusão pelo MateriaService real | FK 23503, rollback completo, sem ciclo | FK 23503, rollback; configuração e versão anteriores preservadas |
| Troca de dono por SQL sintético, sem rota legada equivalente | FK composta 23503, rollback completo | FK composta 23503, rollback completo |

A troca de dono é prova defensiva da constraint, não alegação de que MateriaDTO permita trocar o usuário. Os outros quatro caminhos chamam o serviço legado com repositories JPA e MapperConfig reais. `MateriaService.java:51` permite atualizar atividade/nome/dificuldade, sem adquirir lock de ciclo; `:75` exclui após verificar dono. Não foi inventada uma proibição de desativar matérias já vinculadas.

**Por que V1–V4 não fecham toda a janela:**

- V1 define `ativa BOOLEAN NOT NULL DEFAULT true` e dificuldade legada, sem guarda de atividade em vínculos futuros. Sua FK de usuário garante a existência do dono.
- V2 `:3` e `:30` garantem `(idmateria, usuario_idusuario)` via unicidade/FK composta com RESTRICT. Atividade não pertence à FK. V2 `:54` preserva a referência histórica anulável, distinta do vínculo ativo restritivo.
- V3 `:58`/`:77`, apesar do nome `trg_ciclo_materia_ativa`, verifica a atividade **do ciclo**, a identidade do vínculo e o limite de 40, não `materia.ativa`.
- V4 restringe privilégios das cinco tabelas do ciclo; não concede nem proíbe UPDATE legado em `materia`. Por isso o teste concede somente no container a ACL sintética por coluna necessária ao serviço legado. Isso não descreve ACL efetiva de produção.

**Locks reproduzidos** no teste `:103`: FOR KEY SHARE permite que a desativação real confirme enquanto o lock permanece retido; FOR SHARE faz o writer aguardar. A espera foi observada em `pg_blocking_pids`, sem inferi-la apenas por atraso. Isso coincide com a [tabela de conflitos do PostgreSQL 17](https://www.postgresql.org/docs/17/explicit-locking.html#LOCKING-ROWS).

**Nuance de semântica:** as duas operações se sobrepõem no tempo. Se o contrato considerar a leitura inicial de atividade como ponto de validação suficiente, é possível ordenar logicamente a criação antes da desativação. Portanto, o resultado não prova sozinho uma violação de serializabilidade nem uma exigência de que todos os vínculos permaneçam ativos para sempre. Prova que a condição verificada pode deixar de valer **antes do INSERT do vínculo/commit**, e que as constraints não a protegem. Recomenda-se ao supervisor confirmar a exigência de estabilizar a validação até o vínculo/commit como critério de aceite.

**Proposta pendente, não implementada:** validar as linhas de matéria escopadas por usuário com `SELECT ... ORDER BY idmateria FOR SHARE`, verificar existência/atividade sob esses locks e mantê-los até o commit. Preservar a ordem do payload para a configuração e alocação; a ordenação por ID serve somente à aquisição de locks. Manter o lock da raiz antes das operações sobre filhos; na criação, organizar a raiz nova antes dessa etapa. Não usar apenas FOR KEY SHARE, não impor SERIALIZABLE (V3 rejeita), não implementar retry de constraint de negócio e não proibir desativação posterior ao commit. A alteração não requer mudar D/C, épocas, snapshots, FK ou regra de produto.

O teste de lock valida a primitiva proposta, **não uma correção completa**. A caracterização força o commit da mutação antes de liberar o serviço atual; um teste de aceite da futura correção deverá adaptar essa sincronização para observar o writer bloqueado e liberar o serviço, em vez de exigir um commit incompatível com o lock proposto. Antes de adotá-la, conferir as ACLs legadas necessárias ao locking SELECT (as concessões sintéticas do teste não comprovam privilégios do destino), provar os dois sentidos da disputa, ausência de matéria/atividade após espera → MATERIA_NAO_ENCONTRADA, ordem com múltiplas matérias/ciclos, concorrência com operações legadas e os gates de rollback/retry. É necessário aprovar essa proposta antes de modificar código produtivo.

**Risco adicional:** exclusão/troca de dono nesta janela não corrompe dados, mas a tentativa atual termina em DataIntegrityViolationException/23503, sem tradução para CicloException MATERIA_NAO_ENCONTRADA. A fachada só trata retries de 40001/40P01 e unicidade. Não foi atribuído status HTTP a uma rota de ciclos inexistente; a integração REST permanece fora do escopo.

## F-02 — cobertura adicional aprovada nos testes, sem mudança de regra

`src/test/java/com/eranitor/tcc/domain/ciclo/AlocadorReviewPropertiesTest.java` acrescenta cinco testes, todos passando:

- Pesos uniformes em M=2..40 e N=1, M/2, M−1: sequências de 3M execuções; diferença acumulada máxima entre matérias ≤1 e totais finais idênticos.
- Pesos extremos `[25,25,1,1,1]`, N=3: duas saturações simultâneas; metas exatas `[1,1,1/3,1/3,1/3]`; após 300 execuções, contagens `[300,300,100,100,100]`. Não se exige convergência para as cotas nominais impossíveis acima do teto.
- Sequências não uniformes com N=1 e pesos `[1,2,3]`, `[1,25,25]`, `[25,1,25,1]`: os totais coincidem com as cotas alcançáveis nos períodos completos examinados.
- N≥M, pesos `[1,1,1]`, N=4: contagens `[2,1,1]` a cada execução, acumulando `[200,100,100]` após 100. É o comportamento de M-1/D-D3; **não há garantia de compensação temporal dos restos de Hamilton**. Alterar isso exigiria mudar regra ratificada.
- 3.000 casos seed 5520, pesos mistos/extremos e históricos assimétricos com ordinal da ordem de 10^60. Verificações: soma racional exata, positividade, equações de g comuns nas não saturadas, desigualdade de saturação, piso/teto por regime, contagem das emissões, invariância à permutação da entrada e determinismo. Em N<M, enumeração independente de todos os subconjuntos de tamanho N (M≤8) comprova o escore máximo; em N≥M, verificação par a par dos restos e desempate por ordem.

Os históricos aleatórios são estresse aritmético e podem não corresponder a uma época alcançável; as sequências consecutivas usam histórico efetivamente produzido pelo motor. Esses ensaios finitos não provam convergência geral nem acrescentam um SLA de justiça. Nenhum defeito matemático novo foi encontrado. Os oito testes focados anteriores também passaram: **13 testes unitários no conjunto final**, sem falhas, erros ou skips.

## F-03 — oportunidade mensurada, sem otimização produtiva

`CicloTransacionalService.java:55` calcula n uma vez. Em `:57`–`:59`, o serviço executa uma agregação de S por matéria: **M consultas adicionais**. A consulta de nomes/configuração e as escritas não entram nessa contagem. Em M=40, são 40 agregações; agrupar por `em.materia_id` permite reduzi-las a uma.

Teste `CicloReviewPostgresIT.java:131`: M=40, N=1, históricos sintéticos de 1, 100 e 1.000 execuções, mesma época, V1–V4 e triggers ativos, commits reais, papel runtime e uma transação/conexão compartilhada por amostra, como no serviço. A fixture gera snapshots/sessões, sela, conclui sessões e encerra cada execução. ANALYZE precede a medição; duas amostras de aquecimento e sete medidas. A alternativa é somente SQL no teste: `sum(sessoes_planejadas::numeric)` agrupado por matéria, ciclo e época. As 40 somas foram comparadas exatamente em todas as amostras.

| Execuções na época | Linhas de snapshots | Mediana de 40 agregações | Mediana de 1 agrupada |
|---:|---:|---:|---:|
| 1 | 40 | 19,123 ms | 1,241 ms |
| 100 | 4.000 | 36,769 ms | 4,327 ms |
| 1.000 | 40.000 | 116,642 ms | 19,821 ms |

EXPLAIN (ANALYZE, BUFFERS) em JSON foi preservado em `/tmp/eranitor-review-plan-{1,100,1000}-{single,group}.json`. Com 1.000 execuções, uma consulta individual usa Bitmap Index Scan em `ix_em_materia`, ~1,296 ms de execução e 416 shared hits; a agrupada usa Hash Join/Seq Scan, ~24,130 ms e 414 shared hits, **retornando todas as 40 matérias**. Não comparar o custo de uma individual com o lote completo sem multiplicar a quantidade de chamadas.

**Classificação:** oportunidade de desempenho de baixa prioridade, não bloqueio demonstrado. A redução de viagens JDBC e scans repetidos é viável preservando NUMERIC→BigInteger e zeros para matérias ausentes no mapa. Não foi alterado gerar(). Valores locais, cache aquecido, ordem individual→agrupada, somente três tamanhos e uma distribuição sintética; não há intervalo de confiança, carga multiusuário, pool real, diversidade de ciclos/épocas ou medição ponta a ponta. Não são estimativa de produção nem justificativa para migration/índice novo. Recomenda-se primeiro resolver F-01; avaliar agregação única separadamente se latência/volume justificarem.

## Reprodução e resultados

Na raiz do repositório, com Java 21, Maven Wrapper e Docker local autorizado, sem configuração de datasource externo:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q -Ppg-it \
  -Dtest=AlocadorCicloTest,RacionalTest,CicloRetryTest,AlocadorReviewPropertiesTest \
  -Dit.test=CicloReviewPostgresIT verify
```

A caracterização PostgreSQL passou: **3 testes, 0 falhas, 0 erros, 0 skips**; F-01 executa 20 cenários e preserva o defeito como observação explícita. Os testes matemáticos adicionais passaram no mesmo incremento; após ampliar os checks de restos e sequências não uniformes, a seleção unitária final de 13 testes também passou. Não foi repetida a regressão completa do commit de referência: não houve alteração de código produtivo.

Após compilar pelo comando anterior, a guarda de regressão deliberadamente vermelha é:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q -Ppg-it \
  '-Dit.test=CicloReviewPostgresIT#deterministicValidationWindowAgainstLegacyMutations' \
  -Deranitor.review.require-active-at-link=true \
  failsafe:integration-test failsafe:verify
```

**Resultado executado: 1 teste, 1 falha esperada, 0 erros/skips**, em `CicloReviewPostgresIT.java:93`: `F-01: inactive subject linked after validation ==> expected: <0> but was: <1>`. Não é apresentado como suíte aprovada. A guarda atualmente é opt-in para não confundir a caracterização com aceite de uma regra ainda não corrigida. O resultado depende da proposta de estabilização ser o critério aceito; não é prova de violação de uma invariante permanente de atividade.

Artefatos locais sanitizados: `/tmp/eranitor-review-evidence/postgresql-characterization.txt`, `/tmp/eranitor-review-final.log`, `/tmp/eranitor-review-math.log` e `/tmp/eranitor-review-f01-red.log`. Os relatórios Failsafe atuais refletem a última execução **vermelha intencional**. Os arquivos de plano contêm somente metadados/dados sintéticos. Falhas preliminares do harness de investigação: import estático ambíguo e nomes sintéticos duplicados rejeitados pelo serviço legado; ambos corrigidos somente no teste, antes da caracterização aprovada.

## Recomendação ao supervisor

Manter APPROVAL_WITHHELD até decidir sobre a proposta F-01 e autorizar uma eventual correção; não há autorização presumida por este relatório. Não declarar falha de ownership/FK: as barreiras demonstraram rollback. Não converter justiça temporal de Hamilton ou latências locais em novas regras. Depois de aprovada/implementada a correção, exigir revisão independente e repetir os cenários de ambos os sentidos da disputa, erro de matéria, ordenação de locks e regressão apropriada. F-02 não apresentou novo bloqueio; F-03 fica como oportunidade medida. Adoção produtiva e P2.3 permanecem bloqueadas conforme as diretivas vigentes.

Cleanup verificado ao final: `docker ps -a --filter label=com.eranitor.smoke` não retornou containers. HEAD permaneceu no commit de referência e não houve diff em `src/main` ou no POM.

## Remediação autorizada — 2026-12-16

A decisão F01_REMEDIATION_AND_FULL_REGRESSION confirmou F-01 e autorizou a correção; F-02 CLOSED e F-03 DEFERRED. As conclusões/propostas anteriores são histórico da investigação, não o estado final. Commit/push continuam bloqueados para revisão do supervisor.

Implementado: raiz antes das matérias; validação escopada com SELECT FOR SHARE por ID crescente, retida até commit. A lista recebida não é reordenada. A validação após espera mantém MATERIA_NAO_ENCONTRADA/404. Nenhuma migration, política de retry ou agregação de gerar() foi alterada. O harness descartável ganhou UPDATE por coluna na tabela legada materia, necessário ao locking SELECT e ao serviço legado; não representa ACL de produção.

Antes da correção, o novo teste cycleWinsAndLegacyMutationWaitsUntilCommit falhou: “Writer completed before the required conflicting row lock was observed”. Depois, os testes exigem espera real via pg_blocking_pids, associação ainda ativa e ownership correto. Cobrem ambos os vencedores, exclusão/troca de dono, payload inverso, ordem da alocação, rollback parcial e retries completos.

Análise de locks: criação adquire a raiz antes de matérias; a substituição bloqueia a raiz existente antes de matérias. Matérias são bloqueadas em ID crescente; SHARE é compatível entre leitores e bloqueia UPDATE/DELETE legado até commit. Serviços legados de matéria não adquirem raízes do ciclo; triggers de vínculo reentram na raiz já detida. Isso evita a inversão introduzida por validar matérias antes de inserir a raiz concorrente. Não há garantia de ausência universal de deadlocks para SQL arbitrário; 40001/40P01 mantêm rollback/retry integral. Um proprietário não pode ter dois ciclos ativos (índice parcial preservado): os testes cobrem criação concorrente e duas raízes válidas, arquivada/ativa, com matérias compartilhadas historicamente.

Backlog F-03: avaliar separadamente agregação de S_i por matéria em uma consulta, preservando NUMERIC→BigInteger. Evidência histórica: 116,642 ms versus 19,821 ms em M=40/1.000 execuções locais. Sem SLA ou extrapolação produtiva; nenhuma otimização aplicada nesta entrega.

Falhas intermediárias da remediação: uma asserção esperava EM_ANDAMENTO no replay após arquivo (corrigida para INTERROMPIDA, preservando ID/timestamp); a observação de espera dependia de texto SQL ocultável em pg_stat_activity (substituída por pg_blocking_pids). Uma execução intermediária ainda usou a classe compilada com uma aspa SQL residual, produzindo erro de sintaxe no teste; corrigido na fonte e exigida nova execução clean verify. Nenhum desses ajustes mudou a regra produtiva.

Resultado final em 2026-12-16: JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q -Ppg-it clean verify aprovado, 287 Surefire e 59 Failsafe PostgreSQL 17, zero falhas, erros ou skips. F-01 não reproduziu nos testes de regressão; F-02 preservado. git diff --check passou; docker ps -a por label de teste retornou zero containers. Revisão própria do diff: SQL parametrizado, ownership/atividade preservados, nenhuma migration, segredo, frontend, controller, dependência ou configuração operacional adicionada. ACL adicional exclusivamente sintética no harness; adoção produtiva continua bloqueada.

Status local: REMEDIATED_TESTED_PENDING_INDEPENDENT_REVIEW. HEAD 5520bfcd07008f1b83fd82c7ff82c258a8d5d86a, alterações não staged, nenhum commit/push. Revisão do supervisor ainda necessária. Riscos remanescentes: contenção legítima por locks até commit; SQL externo pode adquirir locks em outra ordem e continua sujeito a deadlocks/retries; privilégios do destino devem ser conferidos antes de adoção. Duas raízes ativas graváveis por proprietário continuam proibidas pelo índice, sem desabilitação para testes.

## Publicação da remediação autorizada

A diretiva REMEDIATION_PUBLICATION autoriza commit e push exclusivamente da remediação revisada em feature/study-cycle. F-01 preliminarmente aceito; F-02 sem defeito confirmado; F-03 adiado. Os bloqueios anteriores de publicação ficam substituídos somente por esta autorização. P2.2 permanece APPROVAL_WITHHELD, produção e P2.3 bloqueadas. Revisão própria do diff e relatórios confirmou 287 Surefire/59 Failsafe, zero falhas, erros e skips; nenhuma alteração adicional de implementação ou migration.
