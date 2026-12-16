# ERANITOR — Registro das decisões do Ciclo de Estudos

**Estado atual (2026-12-16): P2 COMPLETED; P2.4 APPROVED pelo supervisor. Produção BLOCKED.** As seções anteriores ao encerramento final preservam o estado histórico, substituído pela decisão final abaixo. P3 não autorizada.

Extrato de `DECISOES_E_HISTORICO.md`, §3.1–3.1.1, linhas 38–62, de 29/11/2026. Identidade operacional resumida. Consulte o [encerramento 0.6](ERANITOR_FASE_0.6_ENCERRAMENTO.md) para a proveniência e a [errata 0.6.2](ERANITOR_FASE_0.6.2_REVISAO_CORRETIVA.md) para o estado das propostas antigas.

| ID | Decisão | Status |
|---|---|---|
| D-S3 | Verificar a identidade efetiva do backend e as garantias de isolamento do ambiente. A avaliação histórica foi concluída. Os detalhes operacionais ficam na documentação privada e a validação da remediação no ambiente atual permanece pendente. | **Aceita** |
| D-M4 | Meta afim `p_i = min(1, q_i + g)`. É o ponto fixo do algoritmo atual (medido: erro 3×10⁻⁵); water-filling não é (erro 4–6%). | **Aceita** |
| D-M5 | Época reinicia em qualquer alteração de conjunto, pesos **ou N**. Altera D-M3. | **Aceita** |
| D-N4 | Histórico em 3 endpoints; nenhum array aninhado sem limite. | **Aceita** |
| D-N5 | Lista completa ordenada, substituição total sob `FOR UPDATE`; ordem de lock `ciclo` → `execucao_ciclo`. | **Aceita** |
| D-N6 | Arquivamento: preserva snapshots, salva `config_arquivada`, remove `ciclo_materia`, sem sucessora, terminal. | **Aceita** |
| D-N7 | `INTERROMPIDA` com guarda: 409 por padrão, `descartarPendentes=true` para confirmar. RN-15 revisada. | **Aceita** |
| D-F2 | `ddl-auto=validate` é verificação complementar; Flyway é a fonte de verdade. | **Aceita** |
| D-F3 | Migrations fora do boot, papel próprio, conexão direta, backup obrigatório. | **Aceita** |
| D-F4 | Unitário sem banco; web com MockMvc; integração com Testcontainers PostgreSQL 17. | **Aceita** |
| D-S4 | 404 uniforme no módulo de ciclos; dívida dos demais módulos registrada (DIV-10). | **Aceita** |

### 3.1.1 Decisões alteradas

| ID | Versão anterior | Versão nova | Motivo |
|---|---|---|---|
| **D-M3** | Reinício de época em mudança de conjunto/pesos | Inclui mudança de `N` | `q_i = N·w_i/W` e `Δ` mudam de escala; medição: transiente de até 3.950 execuções sem reinício |
| **RN-15** | Nova execução automática ao concluir a última sessão | Só se o ciclo estiver ativo; não após `INTERROMPIDA` | Compatibilidade com D-N6/D-N7 |
| **D-D11** | `RESTRICT` em matérias de ciclo | Esclarecida: vale enquanto houver vínculo; arquivamento remove o vínculo na mesma transação | Resolve DIV-16 |

## P1.1

A [modelagem](../modelagem.md) e o [contrato REST](../api-contract.md) deste repositório são a fonte canônica **proposta** para o desenvolvimento futuro. A adoção depende de aprovação humana. O código continua sendo a evidência do estado implementado. Os checklists desses documentos registram as pendências atuais. A [evidência da Fase 0.7](ERANITOR_FASE_0.7_ETAPA_1_RELATORIO_VALIDACAO.md) registra o escopo do baseline histórico.

## P2.0 — Ratificação humana e preparação (2026-12-08)

Fonte: diretiva humana `AGENT_TO_AGENT / PHASE_PREPARATION / P2.0`, recebida nesta sessão, branch `docs/study-cycle-p1.1`, HEAD de referência `2809a7ad5ebeb42ee51d5888605feafe94332b7b`. O estado de proposta em P1.1 acima é preservado como proveniência; a tabela abaixo registra a ratificação posterior nas fontes canônicas.

| ID | Decisão ratificada | Estado |
|---|---|---|
| M-1 | RN-09 por regime: déficit nominal com teto em N<M; piso de um e Hamilton no excedente em N≥M | Ratificada; não implementada/testada |
| M-2 | `sessoes_planejadas` é a quantidade real gerada, com soma N | Ratificada; não implementada/testada |
| M-4 | Round-robin determinístico como apresentação, sem promessa de minimizar repetições | Ratificada; não implementada/testada |
| M-5/A-6 | Limite único M≤40; 41 rejeitado com 400 VALIDACAO sem persistência; quatro camadas | Ratificada; não implementada/testada |
| A-8 | `configArquivada` aditivo no resumo histórico, nulo no ativo, inclusive legado sem execuções | Ratificada; não implementada/testada |
| B-07 | Selagem estrutural explícita e irreversível, separada do status; commit exige selagem e invariantes; sem anexos posteriores | Ratificada; não implementada/testada |

Não há autorização para implementação, migrations executáveis, mutação de produção, commit, push, merge ou deploy. Nenhuma outra decisão de produto foi aprovada. Retenção/expurgo de conta e requisitos operacionais de baseline continuam pendentes. O [plano P2](../plano-implementacao.md) registra pré-requisitos e critérios; P2.0 depende de validação independente antes de ser declarada concluída.

### Publicação documental P2.0

A diretiva humana posterior `DOCUMENTATION_FINALIZATION / P2.0` autorizou commit e push dos quatro arquivos Markdown listados na diretiva (três documentos existentes e um plano novo), para revisão do supervisor no GitHub. Essa autorização substitui apenas a vedação inicial de commit/push acima; implementação, produção, merge e deploy continuam proibidos. A revisão independente permanece pendente.

## P2.3 — ratificação de duplicatas (2026-12-16)

Diretiva humana CONTRACT_RATIFICATION_AND_RESUME: §7.2 prevalece para IDs duplicados: HTTP 400, code MATERIA_REPETIDA, details.materiaId com o ID duplicado. §5.1 reconciliado; ConfiguracaoCiclo preservado. P2.2 APPROVED, F-01 RESOLVED, F-02 CLOSED, F-03 DEFERRED. P2.3 autorizada integralmente; produção BLOCKED, sem avanço automático à P2.4.

## P2.4 — autorização de validação final (2026-12-16)

Diretiva FINAL_BACKEND_VALIDATION: P2.3 APPROVED e F-04 RESOLVED sobre `63b72fb3b47a1365d49d2832f51814071b2ef5ce`; P2.2 APPROVED, P2.1 APPROVED_FOR_DEVELOPMENT, F-01 RESOLVED e F-02 CLOSED preservados. F-03 continua DEFERRED. Autorizadas validação E2E real e publicação da evidência/documentação; não há aprovação de adoção produtiva, merge ou deploy. O [plano existente](../plano-implementacao.md) contém inventário, evidências e checklist operacional não executado.

## P2 — encerramento final aprovado (2026-12-16)

Diretiva humana FINAL_PHASE_CLOSURE / CLOSE_P2 sobre [fd1b91ebb2e7682f547f7cffe39de032c03d757b](https://github.com/souzzdev/Eranitor/commit/fd1b91ebb2e7682f547f7cffe39de032c03d757b), branch feature/study-cycle. Decisão independente final: **P2 COMPLETED**; P2.1 APPROVED_FOR_DEVELOPMENT; P2.2 APPROVED; P2.3 APPROVED; P2.4 APPROVED. Achados: F-01 RESOLVED, F-02 CLOSED, F-03 DEFERRED, F-04 RESOLVED. Os estados pendentes anteriores são preservados como proveniência e substituídos por esta aprovação.

Evidência final aceita: **296 Surefire + 67 PostgreSQL Failsafe**, zero falhas, erros ou skips; **18 Python aprovados sem dupla contagem** dos testes executados pela infraestrutura Java. Oito endpoints REST e quatro migrations V1–V4. Não houve nova execução de testes neste encerramento exclusivamente documental. O [plano de implementação](../plano-implementacao.md) preserva o inventário, comandos, evidências, requisitos de integração, limitações e checklist operacional.

**Adoção produtiva BLOCKED**: nenhum gate operacional é aberto pelo encerramento da P2. Autorização específica, backup/restore real, equivalência de catálogo/baseline e ACLs/configuração do destino continuam pendentes; checklist não executado. F-03 permanece adiado e a política de expurgo/anonimização de conta continua pendente. Sem autorização automática de P3, produção, frontend, main, merge ou deploy.
