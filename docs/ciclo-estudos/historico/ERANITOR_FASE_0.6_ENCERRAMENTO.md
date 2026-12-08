# ERANITOR — Encerramento da Fase 0.6

Extratos de `ERANITOR_FASE_0.6_ENCERRAMENTO.md` com as linhas de origem. O [registro de decisões](DECISOES_E_HISTORICO.md) conserva o quadro consolidado, inclusive D-S3. Evidências operacionais, consultas e scripts ficam na fonte original.

**Origem 253–253**

> **D-M4 — APROVADA: alternativa A, meta afim.**

**Origem 326–326**

> **D-M5 — APROVADA: a época reinicia em qualquer alteração que afete a distribuição — inclusão ou remoção de matéria, alteração de peso (dificuldade ou conteúdo) **ou** alteração de `N` (disponibilidade).**

**Origem 386–386**

> **D-N4 — APROVADA: três endpoints; nenhum array aninhado sem limite.**

**Origem 426–426**

2. Nenhuma resposta excede 64 KB no cenário máximo (`M=40`, nomes de 255 caracteres).

**Origem 437–437**

> **D-N5 — APROVADA: lista completa ordenada, substituição total sob `FOR UPDATE`, com ordem de lock fixa.**

**Origem 491–499**

> **D-N6 — APROVADA.**

1. Arquivar marca `ativo = false` e preenche `arquivado_em`.
2. **Não** gera nova execução, nunca.
3. A configuração final é preservada em `ciclo.config_arquivada` (JSONB) **antes** de remover as associações.
4. `ciclo_materia` é removida na **mesma transação** — é o que libera `ON DELETE RESTRICT` sobre `materia` (DIV-16).
5. `execucao_ciclo`, `execucao_materia` e `sessao_ciclo` **não** são tocadas: são o histórico.
6. Arquivamento é **terminal**. Não há reativação. Para voltar a estudar, cria-se novo ciclo.
7. A remoção de `ciclo_materia` **não** afeta execuções: elas leem apenas `execucao_materia`.

**Origem 537–537**

> **D-N7 — APROVADA: `INTERROMPIDA`, com guarda obrigatória de confirmação explícita.**

**Origem 601–601**

> **D-F2 — APROVADA: `validate` é verificação complementar. Flyway é a fonte de verdade.**

**Origem 640–640**

> **D-F3 — APROVADA: migrations são etapa operacional separada do boot, executadas por papel próprio, após backup.**

**Origem 684–684**

> **D-F4 — APROVADA: três níveis; H2 apenas onde o banco é irrelevante.**

**Origem 725–725**

> **D-S4 — APROVADA: 404 uniforme no módulo de ciclos, com exceção de domínio própria. Sem refatoração global.**

**Origem 810–818**

| Regra | Situação | Alteração |
|---|---|---|
| **RN-15** | **alterada** | Exceção para arquivamento e interrupção (§9.4) |
| **RN-19** | inalterada | Redação da Fase 0.6 mantida: exclusão definitiva de matéria, exceto quando vinculada a ciclo ativo |
| **D-D11** | **esclarecida** | `RESTRICT` vale enquanto houver vínculo; o arquivamento remove o vínculo na mesma transação (§8.1) |
| **D-D3** | inalterada | Desempate: ordem do usuário asc → peso desc → id asc |
| **D-D7** | inalterada, agora **necessária** | Alterações valem para a próxima execução — é o que limita a degenerescência de §5.3 |
| **D-M3** | **alterada por D-M5** | Reinício de época inclui `N` |
| **D-M1, D-M2** | inalteradas | Déficit no critério de seleção; disponibilidade em `Ciclo.disponibilidade_horas` |

**Origem 872–872**

```text
  sessoes_planejadas  SMALLINT NOT NULL      -- ⌈p_i⌉ congelado
```

## Aplicação na P1.1

- A anotação histórica `⌈p_i⌉` permanece acima. A contagem efetivamente gerada é a proposta M-2 no [modelo](../modelagem.md#111-decisões-tomadas-nesta-modelagem) e depende de ratificação.
- O critério histórico de 64 KB permanece acima. A [proposta de payload](../api-contract.md#33-consistência-de-leitura-em-get-ciclosatual) usa cardinalidade lógica condicionada a M-5/A-6. Um orçamento de bytes exigiria critério independente.
- O desempate preserva D-D3. A [modelagem](../modelagem.md#73-alocação-inteira-por-maiores-restos-acumulados) explicita a prioridade após o escore principal.
- O [contrato proposto de arquivamento](../api-contract.md#54-delete-ciclosatualdescartarpendentesbool) usa 204 no sucesso. A tabela histórica de D-N7 (§9.1, linhas 544–551) exemplificava 200. A guarda e os efeitos de domínio permanecem.
