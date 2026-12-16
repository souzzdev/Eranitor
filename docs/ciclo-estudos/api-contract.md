# ERANITOR — Fase 1 — Ciclo de Estudos
## Contrato da API REST

**Data:** 2026-12-02
**Status:** contrato ratificado em P2.0; implementação REST P2.3 aprovada pelo supervisor; validação final P2.4 com E2E HTTP real e regressão registrada no plano. Evidências e limites no [plano de implementação](plano-implementacao.md). Ratificação específica de MATERIA_REPETIDA em 2026-12-16 registrada no histórico.

**Documento irmão:** [modelagem](modelagem.md), com as constraints e os fluxos transacionais.

**Proveniência:** [registro de decisões](historico/DECISOES_E_HISTORICO.md), [encerramento 0.6](historico/ERANITOR_FASE_0.6_ENCERRAMENTO.md) e [errata 0.6.2](historico/ERANITOR_FASE_0.6.2_REVISAO_CORRETIVA.md). As ratificações P2.0 estão registradas no histórico. As demais pendências permanecem identificadas em §8.

---

## 1. Escopo

O contrato cobre **somente** o módulo Ciclo de Estudos do MVP:

- configuração do ciclo (disponibilidade semanal e matérias);
- execução corrente e conclusão de sessões;
- arquivamento;
- histórico paginado.

Fora do escopo, por decisão da Fase 0.5/0.6:

- cronômetro e `TempoEstudo`;
- tela ou endpoint de “escolher sessões por matéria”;
- semana de calendário, fuso e agendamento por data;
- edição de execução histórica;
- reativação de ciclo arquivado;
- WebSocket, push ou offline.

O módulo **não introduce** `Idempotency-Key` obrigatório. A idempotência é estrutural (modelagem §9.3.1), conforme a Fase 0.6.1 §7.1.

---

## 2. Autenticação e autorização

### 2.1 Transporte

- `Authorization: Bearer <JWT>` em **todas** as rotas.
- `SecurityConfigurations` já aplica `.anyRequest().authenticated()`; `/ciclos/**` é coberto sem `permitAll`.
- Sem JWT, token inválido ou expirado → **401** com o envelope padrão.
- A API é stateless; CSRF permanece desabilitado como no restante do backend.

### 2.2 Identidade

- O `usuario_id` é obtido exclusivamente de `OwnershipService.usuarioAutenticado()`.
- **Nenhuma rota deste módulo recebe `usuarioId`**, nem no path, nem na query, nem no corpo.
- Se o cliente enviar um campo `usuarioId`, ele não existe no DTO e é ignorado pelo Jackson. O contrato proíbe o campo; a Fase 2 deve adicionar um teste que envie `usuarioId` de outro usuário e prove que ele não altera o resultado.

### 2.3 Escopo de recurso

- Toda consulta inclui `ciclo.usuario_id = :usuarioAutenticado`.
- Recurso inexistente, recurso de outro usuário e recurso arquivado quando se espera o ativo produzem **404 com resposta uniforme** (D-S4).
- O módulo **não** usa `OwnershipService.exigirDono` para responder 403. O `OwnershipService` é usado apenas para obter a identidade.

### 2.4 Papéis

- `ROLE_USER` e `ROLE_ADMIN` têm o mesmo comportamento neste módulo: cada um enxerga apenas o próprio ciclo. Não existe visão administrativa de ciclos no MVP.

---

## 3. Convenções

| Item | Regra |
|---|---|
| Base | `/api` no frontend, removido pelo proxy/rewrite; controllers usam `/ciclos` |
| Versionamento | sem prefixo `/v1`; proposto para o módulo |
| Formato | `application/json; charset=UTF-8`; respostas `204` sem corpo |
| IDs | inteiros positivos (`Long`), serializados como número JSON |
| Datas/horas | sucesso: `Instant` ISO-8601 UTC, ex. `2026-12-02T17:00:00Z`; erros mantêm `LocalDateTime` do handler atual (informativo) |
| Booleanos | `true`/`false`; não usar `0/1` |
| Enums | string maiúscula: `EM_ANDAMENTO`, `CONCLUIDA`, `INTERROMPIDA` |
| Nulos | política de serialização explícita: campos cuja semântica exige `null` aparecem no JSON com valor `null` e **não** são omitidos por `@JsonInclude(NON_NULL)`; campos que podem ser ausentes do JSON são identificados expressamente (§3.2). O envelope de erro tem política própria (§7) |
| Números decimais | `metaSessoes` é número JSON; o cliente apenas exibe, nunca recalcula a distribuição |
| Ordem de matérias | definida pela posição do array no `POST`/`PUT`; não existe campo `ordem` no request |
| Ordem de sessões | `ordem` global `0..N−1`, somente leitura |
| Paginação | `page` base 0; `size` 1–50, default 10 |
| Erros | envelope único (§7), com `code` estável para o cliente |

### 3.1 Compatibilidade de nomes com o código atual

O backend usa `record` para DTOs, `Long` para IDs e `Integer` para validações numéricas. Este contrato mantém esse estilo. Os nomes de classe sugeridos são:

| DTO | Papel |
|---|---|
| `ConfiguracaoCicloRequestDTO` | corpo de `POST /ciclos` e `PUT /ciclos/atual` |
| `MateriaConfiguracaoRequestDTO` | item da lista de configuração |
| `CicloAtualResponseDTO` | resposta de criação, atualização e consulta do ciclo ativo |
| `MateriaConfiguracaoResponseDTO` | configuração vigente por matéria |
| `ExecucaoAtualResponseDTO` | execução aberta com snapshot e sessões |
| `MateriaExecucaoResponseDTO` | snapshot por matéria |
| `SessaoResponseDTO` | sessão individual |
| `ConclusaoSessaoResponseDTO` | resposta da conclusão |
| `ResumoCicloResponseDTO` | item do histórico de ciclos, com `configArquivada` conforme A-8 ratificada |
| `ConfigArquivadaResponseDTO` | configuração final de ciclo arquivado, A-8 ratificada (§5.6) |
| `ResumoExecucaoResponseDTO` | item do histórico de execuções e sucessora |
| `DetalheExecucaoResponseDTO` | detalhe do histórico |
| `PaginaResponseDTO<T>` | envelope de paginação |
| `ErrorResponseDTO` | extensão aprovada para o envelope existente, ainda sem implementação (§7) |

`PaginaResponseDTO` é um DTO explícito; **não** serializar `org.springframework.data.domain.Page` diretamente, para não acoplar o contrato à biblioteca (Fase 0.6 §6.3).

### 3.2 Política de serialização de nulos

A política de quais campos aparecem como `null` e quais são omitidos difere entre DTOs de sucesso e DTOs de erro:

| DTO | Campo | Quando é `null` | Serialização |
|---|---|---|---|
| **Sucesso** | `concluidaEm` | Quando a sessão **não foi concluída** (`concluida = false`) | Aparece como `null` (não omitido) |
| **Sucesso** | `arquivadoEm` | **Enquanto o ciclo permanecer ativo** (`ativo = true`) | Aparece como `null` (não omitido) |
| **Sucesso** | `encerradaEm` | **Enquanto a execução estiver em andamento** (`status = EM_ANDAMENTO`) | Aparece como `null` (não omitido) |
| **Sucesso** | `materiaId` | Quando matéria foi excluída (snapshot preserva nome) | Aparece como `null` (não omitido) |
| **Sucesso** | `proximaExecucao` | **Enquanto a execução atual possuir sessões pendentes** (`sessoesConcluidas < totalSessoes`) | Aparece como `null` (não omitido) |
| **Sucesso (A-8 ratificada)** | `configArquivada` | **Enquanto o ciclo estiver ativo** (`ativo = true`) | Aparece como `null` (não omitido) |
| **Erro** | `status`, `code`, `message`, `timestamp` | nunca são nulos | **Sempre presentes** no envelope |
| **Erro** | `details`, `errors` | quando não há payload de detalhe nem lista de erros | **Omitidos** do JSON (`@JsonInclude(NON_NULL)`); o contrato não os promete como sempre presentes |

O envelope de erro usa `@JsonInclude(NON_NULL)` na classe inteira (§7.1): como `status`, `code`, `message` e `timestamp` nunca recebem `null`, eles sempre aparecem no JSON; `details` e `errors` desaparecem quando nulos. DTOs de sucesso **não** usam `NON_NULL`: os campos nulos de semântica própria são serializados como `null`, conforme a tabela acima.

### 3.3 Consistência de leitura em GET /ciclos/atual

A resposta de `GET /ciclos/atual` reúne dados de cinco tabelas: `ciclo`, `ciclo_materia`, `execucao_ciclo`, `execucao_materia` e `sessao_ciclo`.

No PostgreSQL, o isolamento `READ COMMITTED` (padrão) faz **cada declaração** enxergar um snapshot próprio. Várias consultas independentes na mesma transação podem, portanto, combinar estados de momentos diferentes (ex.: execução `CONCLUIDA` com sessões ainda `PENDENTE`). É preciso definir uma estratégia de consistência.

**Armadilhas a evitar na alternativa "uma única query JOIN":**

- Um encadeamento de `LEFT JOIN`s entre as cinco tabelas **multiplica as linhas intermediárias**: a lista de configuração (`ciclo_materia`, `M` linhas) cruzada com as sessões (`sessao_ciclo`, `N` linhas) produz até `M_config × N_exec` linhas desse cruzamento (1.600 com ambos iguais a 40) para um resultado final de poucas centenas de campos. A contagem `M_config + M_exec + N_exec` descreve o **payload lógico** (matérias da configuração + matérias do snapshot + sessões), não as linhas produzidas pelo JOIN.
- O critério de 64 KB está preservado no [encerramento 0.6](historico/ERANITOR_FASE_0.6_ENCERRAMENTO.md#aplicação-na-p11). A proposta atual define cardinalidade lógica de `M_config + M_exec + N_exec` itens, até 120 conforme M-5/A-6 ratificada. A configuração vigente pode ter tamanho diferente do snapshot. Nomes e codificação podem variar, e o contrato carece de orçamento de bytes aprovado.

**Estratégia recomendada: uma única instrução com CTEs/subconsultas e agregação.**

Compor a resposta em um único statement que:

1. seleciona o `ciclo` ativo do usuário (no máximo uma linha, garantido pelo índice único parcial);
2. agrega as `M_config` linhas de `ciclo_materia` em um array ordenado por `ordem`;
3. agrega as `M_exec` linhas de `execucao_materia` em um segundo array;
4. agrega as `N_exec` linhas de `sessao_ciclo` em um terceiro array, ordenado por `ordem`;
5. combina apenas as linhas de cabeçalho (ciclo × execução aberta), no máximo 1 × 1.

Isso entrega duas garantias: (a) todas as partes vêm do **mesmo snapshot** de uma única declaração, comprometido antes da leitura; (b) as linhas intermediárias ficam em `O(M_config + M_exec + N_exec)` — cada lista é agregada antes de se encontrar com as demais, sem produto cartesiano entre elas.

Implementação proposta: `@Query(nativeQuery = true)` com CTEs e `json_agg`, ou Criteria API com projeções; o mapper monta o `CicloAtualResponseDTO` a partir das agregações (§6.3).

**Alternativas avaliadas:**

1. **Várias queries na mesma transação `@Transactional(readOnly = true)`** — funciona, mas sob `READ COMMITTED` cada statement tem snapshot próprio; a coerência entre as consultas só é garantida elevando a transação para `REPEATABLE READ`, o que amplia a janela de visão e pode aumentar a contenção. Aceitável como segunda opção, desde que a escolha de isolamento fique explícita no código e registrada neste contrato.
2. **`REPEATABLE READ` com várias queries** — consistente, porém mais pesado que a instrução única; usar somente se a composição em uma única query se mostrar inviável.
3. **Reconciliação no cliente** — não satisfaz: a UI receberia estados mistos e a correção ficaria fora do contrato.

**Responsabilidade:** a garantia de resposta coerente é da **aplicação** (opção 1 ou 2 acima). O cliente não deve precisar reconciliar dados. Se ainda assim detectar estado incoerente na tela (ex.: "sessão pendente" com execução `CONCLUIDA`), deve recarregar a página — comportamento de contingência, não parte do contrato.

---

## 4. Modelo de resposta do ciclo ativo

### 4.1 Estrutura

`GET /ciclos/atual`, `POST /ciclos` e `PUT /ciclos/atual` devolvem o mesmo `CicloAtualResponseDTO`. O exemplo abrevia a lista de sessões. A resposta inclui todas as sessões da execução:

```json
{
  "cicloId": 3,
  "ativo": true,
  "disponibilidadeHoras": 7,
  "versaoConfig": 2,
  "criadoEm": "2026-12-02T17:00:00Z",
  "epocaInicioEm": "2026-12-02T17:00:00Z",
  "materias": [
    {
      "materiaId": 12,
      "nome": "Matemática",
      "dificuldade": 5,
      "conteudo": 4,
      "peso": 20,
      "ordem": 0
    },
    {
      "materiaId": 15,
      "nome": "História",
      "dificuldade": 3,
      "conteudo": 2,
      "peso": 6,
      "ordem": 1
    }
  ],
  "execucaoAtual": {
    "execucaoId": 10,
    "numero": 4,
    "status": "EM_ANDAMENTO",
    "iniciadaEm": "2026-12-02T18:00:00Z",
    "disponibilidadeHoras": 7,
    "versaoConfig": 2,
    "epocaInicioEm": "2026-12-02T17:00:00Z",
    "totalSessoes": 7,
    "sessoesConcluidas": 2,
    "materias": [
      {
        "materiaId": 12,
        "nome": "Matemática",
        "dificuldade": 5,
        "conteudo": 4,
        "peso": 20,
        "ordem": 0,
        "metaSessoes": 4.846154,
        "sessoesPlanejadas": 5,
        "sessoesConcluidas": 1
      },
      {
        "materiaId": 15,
        "nome": "História",
        "dificuldade": 3,
        "conteudo": 2,
        "peso": 6,
        "ordem": 1,
        "metaSessoes": 2.153846,
        "sessoesPlanejadas": 2,
        "sessoesConcluidas": 1
      }
    ],
    "sessoes": [
      {
        "sessaoId": 100,
        "ordem": 0,
        "materiaId": 12,
        "nomeMateria": "Matemática",
        "duracaoMinutos": 60,
        "concluida": true,
        "concluidaEm": "2026-12-02T18:50:00Z"
      },
      {
        "sessaoId": 101,
        "ordem": 1,
        "materiaId": 15,
        "nomeMateria": "História",
        "duracaoMinutos": 60,
        "concluida": true,
        "concluidaEm": "2026-12-02T19:55:00Z"
      },
      {
        "sessaoId": 102,
        "ordem": 2,
        "materiaId": 12,
        "nomeMateria": "Matemática",
        "duracaoMinutos": 60,
        "concluida": false,
        "concluidaEm": null
      }
    ]
  }
}
```

### 4.1.1 Resultado da operação e commit (F-04)

POST e PUT constroem o resultado da própria mutação dentro da tentativa transacional, sob os locks existentes. Uma alteração posterior não substitui essa resposta pelo estado de outro ciclo ou de outra configuração. A conclusão de sessão constrói sessão, resumo da execução e sucessora na mesma tentativa, com as duas execuções lidas em uma instrução SQL. O resultado só é devolvido depois do commit bem-sucedido; falhas de commit descartam o resultado construído, e retries repetem toda a unidade. Isso preserva as regras dos §§5.1, 5.3 e 5.5; não promete que o estado continue inalterado após o commit.

### 4.2 Regras de leitura

1. `materias` (topo) vem de `ciclo_materia`: é a **configuração vigente**, usada pela tela de edição.
2. `execucaoAtual.materias` e `execucaoAtual.sessoes` vêm de `execucao_materia`/`sessao_ciclo`: constituem a composição congelada ao publicar a execução aberta. A [selagem explícita no banco](modelagem.md#43-execucao_ciclo) é uma decisão B-07 ratificada, sem alteração do payload.
3. Se o usuário alterou `D`, `C`, `N` ou a lista durante a execução, as duas listas podem divergir. Isso é intencional; a UI deve indicar “as alterações valem a partir da próxima execução”.
4. `execucaoAtual` é sempre `EM_ANDAMENTO`. Execução `CONCLUIDA` ou `INTERROMPIDA` só aparece no histórico.
5. `sessoes` é ordenada por `ordem`; matérias por `ordem`.
6. `sessoesConcluidas` é contagem derivada (`concluida_em IS NOT NULL`), não coluna.
7. `metaSessoes` é o valor de `p_i` **já persistido** em `NUMERIC(8,6)` — convertido na gravação com `HALF_UP`, o **único** arredondamento do fluxo (modelagem §4.4). O DTO recebe esse valor do banco e a serialização **preserva as 6 casas, sem re-arredondar**; o cliente apenas exibe (2 casas na UI) e **nunca** recalcula nem reenvia esse número. A soma dos valores exibidos pode diferir de `disponibilidadeHoras` por arredondamento residual; isso não é erro (modelagem §4.4).
8. M-2 ratificada usa em `sessoesPlanejadas` a quantidade **real** gerada na execução (`Σ = N`). Os exemplos seguem a decisão ratificada, ainda não implementada. A anotação histórica `⌈p_i⌉` consta no [encerramento 0.6](historico/ERANITOR_FASE_0.6_ENCERRAMENTO.md#aplicação-na-p11).

### 4.3 Ausência de ciclo

| Operação | Situação | Resposta |
|---|---|---|
| `GET /ciclos/atual` | Não existe ciclo ativo (nem arquivado) | 204 |
| `GET /ciclos/atual` | Existem apenas ciclos arquivados pertencentes ao usuário | 204 |
| `PUT /ciclos/atual` | Não existe ciclo ativo | 404 |
| `DELETE /ciclos/atual` | Não existe ciclo ativo | 404 |
| Conclusão de sessão | Sessão inexistente ou de outro usuário (inclusive quando não há ciclo ativo) | 404 `SESSAO_NAO_ENCONTRADA` |

A exceção é o retry de uma sessão já concluída, conforme §5.5.1. Nesse caso, a operação deve conseguir reconhecer a conclusão anterior sem permitir que uma sessão pendente de execução encerrada seja concluída. Uma sessão pendente **localizada** em ciclo arquivado não é 404: a busca considera todos os ciclos do usuário e a resposta é 409 — `EXECUCAO_ENCERRADA` se a execução estiver `CONCLUIDA`/`INTERROMPIDA`, ou `CICLO_ARQUIVADO` se ainda estiver `EM_ANDAMENTO`, conforme §5.5.

---

## 5. Endpoints

### 5.1 `POST /ciclos`

Cria o ciclo ativo do usuário e a **primeira execução**, na mesma transação.

**Request:**

```json
{
  "disponibilidadeHoras": 7,
  "materias": [
    { "materiaId": 12, "dificuldade": 5, "conteudo": 4 },
    { "materiaId": 15, "dificuldade": 3, "conteudo": 2 }
  ]
}
```

| Campo | Tipo | Obrigatório | Regra |
|---|---|---|---|
| `disponibilidadeHoras` | inteiro | sim | 1–40; é `N` e também o número de sessões |
| `materias` | array | sim | 1–40 itens; a posição define `ordem = 0..M−1` |
| `materias[].materiaId` | inteiro | sim | matéria existente, ativa e do usuário autenticado |
| `materias[].dificuldade` | inteiro | sim | 1–5 (`D_i`) |
| `materias[].conteudo` | inteiro | sim | 1–5 (`C_i`) |

Não existe `peso`, `prioridade`, `sessoes`, `ordem`, `usuarioId` nem `nome` no request. O peso é calculado (`D × C`), a ordem é o índice e o nome vem de `materia`.

**Resposta `201 Created`:** `CicloAtualResponseDTO` (§4), com `Location: /ciclos/atual` (opcional).

**Erros:**

| HTTP | `code` | Quando |
|---|---|---|
| 400 | `VALIDACAO` | campo ausente/fora da faixa, lista vazia |
| 400 | `MATERIA_REPETIDA` | ID duplicado; `details: {"materiaId": ID_DUPLICADO}` (§7.2 prevalece) |
| 401 | — | sem autenticação |
| 404 | `MATERIA_NAO_ENCONTRADA` | matéria inexistente, inativa ou de outro usuário |
| 409 | `CICLO_JA_ATIVO` | já existe ciclo ativo para o usuário |
| 500 | `ERRO_INTERNO` | falha inesperada |
| 503 | `SERVICO_INDISPONIVEL` | banco indisponível (handler existente) |

O `409 CICLO_JA_ATIVO` é a tradução da violação `23505` no índice `uq_ciclo_ativo_usuario`; a checagem prévia no serviço é apenas para mensagem melhor, não para correção.

---

### 5.2 `GET /ciclos/atual`

**Resposta `200`:** `CicloAtualResponseDTO`.
**Resposta `204`:** sem ciclo ativo.
**Erros:** 401, 500, 503.

Sem paginação. O payload é limitado por `N ≤ 40` e `M ≤ 40`; a leitura segue a estratégia de consistência definida em §3.3.

---

### 5.3 `PUT /ciclos/atual`

Substitui **toda** a configuração vigente. Recebe o mesmo corpo de `POST /ciclos` (lista completa e ordenada), sem operações parciais de movimento (D-N5).

**Resposta `200`:** `CicloAtualResponseDTO` já com a nova configuração e a **mesma** execução aberta (snapshot antigo).

**Regras:**

1. Lista ausente, vazia, com ID repetido ou fora dos limites → 400, nada é alterado.
2. Se a configuração normalizada for idêntica à atual → 200 sem incrementar `versaoConfig` nem reiniciar a época.
3. Mudança apenas de **ordem** → incrementa `versaoConfig`, **não** reinicia a época.
4. Mudança de `disponibilidadeHoras`, do conjunto de matérias, de `dificuldade` ou de `conteudo` → incrementa `versaoConfig` e reinicia `epocaInicioEm` (D-M5).
5. A execução aberta **não** é alterada; a próxima execução nasce com a nova configuração.
6. O `PUT` é idempotente por substituição total: repetir o mesmo corpo produz o mesmo estado final.

**Erros:** 400 `VALIDACAO`, 401, 404 `CICLO_NAO_ENCONTRADO` / `MATERIA_NAO_ENCONTRADA`, 500, 503.

Não há `409` previsto para `PUT`: o lock do ciclo serializa `PUT` e `DELETE`, e o perdedor encontra o recurso no estado deixado pelo vencedor (404 se arquivado).

---

### 5.4 `DELETE /ciclos/atual?descartarPendentes={bool}`

Arquiva o ciclo ativo. `descartarPendentes` é opcional e assume `false` por padrão.

| Query | Tipo | Default | Regra |
|---|---|---|---|
| `descartarPendentes` | booleano | `false` | se `true`, interrompe a execução aberta e mantém as pendentes no histórico |

**Comportamento:**

- Sem execução aberta: arquiva, preserva `configArquivada`, remove `ciclo_materia`, responde **204**.
- Com execução aberta e `descartarPendentes=false`: **409 `EXECUCAO_EM_ANDAMENTO`**, nada é alterado. `details.sessoesPendentes` informa quantas faltam.
- Com execução aberta e `descartarPendentes=true`: marca a execução como `INTERROMPIDA`, arquiva o ciclo, responde **204**. Sessões concluídas permanecem concluídas; pendentes permanecem pendentes no histórico.
- Segundo `DELETE` no mesmo ciclo → **404 `CICLO_NAO_ENCONTRADO`**.
- Nunca cria execução sucessora.
- Arquivamento é terminal (D-N6). O endpoint preserva a linha e o histórico. Exclusão de conta com ciclos exige política própria, pendente conforme a [modelagem](modelagem.md#41-ciclo).

**Resposta `204`:** sem corpo.

**Erro 409 (exemplo):**

```json
{
  "status": 409,
  "code": "EXECUCAO_EM_ANDAMENTO",
  "message": "Existe uma execução em andamento. Conclua as sessões pendentes ou descarte-as para arquivar o ciclo.",
  "timestamp": "2026-12-02T19:10:00",
  "details": { "sessoesPendentes": 5 }
}
```

---

### 5.5 Conclusão de sessão

`POST /ciclos/sessoes/{sessaoId}/concluir`

A operação utiliza o usuário autenticado pelo JWT e não recebe `usuarioId` no corpo ou na URL.

#### Ordem de processamento

1. Obter o usuário autenticado.

2. Localizar a sessão por `sessaoId`, por meio de consulta de descoberta sem lock, restringindo o resultado por `ciclo.usuario_id = :uid`.

    - A consulta considera todos os ciclos do usuário, inclusive arquivados.

    - Se não encontrar a sessão, retornar `404 SESSAO_NAO_ENCONTRADA`.

3. Identificar `cicloId` e `execucaoId` da sessão encontrada.

4. Bloquear o ciclo proprietário com `FOR UPDATE`, independentemente de seu estado ativo ou arquivado.

5. Bloquear a execução correspondente com `FOR UPDATE`.

6. Bloquear a sessão correspondente com `FOR UPDATE`.

7. Revalidar a propriedade e os relacionamentos entre sessão, execução e ciclo.

8. Aplicar as regras:

    - Sessão já concluída: retornar `200`, sem alteração, mesmo que a execução esteja `CONCLUIDA` ou o ciclo esteja arquivado.

    - Sessão pendente com execução `CONCLUIDA` ou `INTERROMPIDA`: retornar `409 EXECUCAO_ENCERRADA`.

    - Sessão pendente com execução `EM_ANDAMENTO` e ciclo arquivado: retornar `409 CICLO_ARQUIVADO`.

    - Sessão pendente com execução `EM_ANDAMENTO` e ciclo ativo: prosseguir.

9. Executar `UPDATE sessao_ciclo SET concluida_em = now() WHERE id_sessao = :sessaoId AND concluida_em IS NULL`.

10. Contar as sessões pendentes depois da atualização.

11. Se houver pendentes, manter a execução aberta e retornar `proximaExecucao = null`.

12. Se não houver pendentes, encerrar a execução atual e criar a sucessora com a configuração vigente do ciclo, na mesma transação (`numero` da nova execução = atual + 1; critério de localização da sucessora na modelagem §9.3.2).

13. Fazer commit e retornar o estado persistido.

#### Idempotência

Uma sessão já concluída retorna `200` com seu estado persistido. O resultado não depende da existência de um ciclo ativo.

Uma sessão pendente de execução encerrada retorna `409 EXECUCAO_ENCERRADA`.

#### Concorrência

A ordem obrigatória de locks é:

`ciclo → execucao_ciclo → sessao_ciclo`

A consulta inicial de descoberta não utiliza lock e não substitui a revalidação após os bloqueios.

O índice único parcial de execução aberta é uma proteção adicional. Se ocorrer `23505`, a transação deve sofrer rollback antes de qualquer releitura. Não é permitido consultar novamente dentro da transação abortada.

#### 5.5.1 Idempotência — decisão

**Conclusão de sessão já concluída retorna 200 com o mesmo estado**, não 409. Justificativa:

- é o comportamento já aprovado em D-D9;
- retry de rede, duplo clique e reenvio do Angular não devem produzir erro para uma operação cujo efeito já ocorreu;
- a resposta é recalculada a partir do estado persistido, portanto é estável;
- 409 fica reservado para conflito **real**: execução interrompida (`EXECUCAO_ENCERRADA`) ou conflito de concorrência não resolvido.

O cliente pode enviar `Idempotency-Key` por operação. Na implementação P2.3, o [filtro existente](../../src/main/java/com/eranitor/tcc/infra/security/IdempotencyFilter.java) não armazena respostas de `/ciclos`: a chave opcional é ignorada e a resposta é relida do estado persistido. Isso evita colisões entre rotas e corpos no cache legado, preservando a idempotência estrutural. A garantia transacional de efeito único vem dos locks e do `UPDATE … WHERE concluida_em IS NULL`. Testar também sem cabeçalho, para exercitar a releitura persistida (§12.1 da modelagem).

A `proximaExecucao` da resposta é localizada pelo critério da modelagem §9.3.2: a execução do mesmo ciclo com `numero = atual + 1`, independentemente do estado (`EM_ANDAMENTO`, `CONCLUIDA` ou `INTERROMPIDA`); se não existir, é `null`. A leitura nunca cria execução.

#### 5.5.2 Corrida de duas sucessoras

- O lock da execução serializa as conclusões.
- Só a requisição que encontra zero pendentes tenta inserir a sucessora.
- O índice único parcial `(ciclo_id) WHERE status='EM_ANDAMENTO'` é a barreira final: se ocorrer `23505`, o serviço sofre rollback e relê o estado em nova transação. Retorna 200 apenas se a sessão já estiver concluída no estado persistido, incluindo a sucessora quando existir (`numero = atual + 1`, modelagem §9.3.2). Caso a conclusão ainda não esteja persistida, aplica a regra de conflito de §7.2.
- Nunca existem duas execuções abertas, mesmo com retries concorrentes ou múltiplas instâncias da API.
- A repetição da conclusão da última sessão deve retornar a sucessora já existente, nunca criar uma duplicata.

---

### 5.6 `GET /ciclos/historico?page=0&size=10`

Lista paginada de **resumos de ciclos** do usuário, ativos e arquivados. O exemplo e as regras de `configArquivada` nesta seção ilustram A-8, ratificada em P2.0. A persistência do snapshot interno segue D-N6.

| Query | Tipo | Default | Regra |
|---|---|---|---|
| `page` | inteiro | 0 | `>= 0`; negativo → 400 |
| `size` | inteiro | 10 | 1–50; fora → 400 |

**Ordenação:** `arquivadoEm DESC NULLS FIRST`, `cicloId DESC` — ciclos ativos primeiro.

**Resposta `200`:**

```json
{
  "content": [
    {
      "cicloId": 2,
      "disponibilidadeHoras": 5,
      "ativo": false,
      "criadoEm": "2026-11-01T10:00:00Z",
      "arquivadoEm": "2026-11-30T22:00:00Z",
      "configArquivada": {
        "schema": 1,
        "versaoConfig": 3,
        "disponibilidadeHoras": 5,
        "materias": [
          { "materiaId": 12, "nome": "Matemática", "dificuldade": 5, "conteudo": 4, "ordem": 0, "peso": 20 },
          { "materiaId": 15, "nome": "História", "dificuldade": 3, "conteudo": 2, "ordem": 1, "peso": 6 }
        ]
      },
      "totalExecucoes": 12,
      "ultimaExecucaoEm": "2026-11-30T21:00:00Z",
      "ultimaExecucaoNumero": 12
    },
    {
      "cicloId": 3,
      "disponibilidadeHoras": 7,
      "ativo": true,
      "criadoEm": "2026-12-02T17:00:00Z",
      "arquivadoEm": null,
      "configArquivada": null,
      "totalExecucoes": 4,
      "ultimaExecucaoEm": "2026-12-02T18:00:00Z",
      "ultimaExecucaoNumero": 4
    }
  ],
  "page": 0,
  "size": 10,
  "totalElements": 2,
  "totalPages": 1
}
```

**Regras:**

- Nunca embute `execucoes[]`.
- Histórico vazio (usuário sem ciclos) → `200` com `content: []`, `totalElements: 0`, `totalPages: 0`.
- `ultimaExecucaoEm`/`ultimaExecucaoNumero` são `null` quando o ciclo não tem execução (não deve ocorrer em ciclo ativo, mas é possível em dados legados/arquivados).
- Conforme A-8 ratificada, `configArquivada` será `null` enquanto o ciclo estiver ativo; para ciclo arquivado, é o JSON gravado em `config_arquivada` no momento do arquivamento (modelagem §9.4) e é a **única** forma de ler a configuração final do ciclo — o detalhe de execução (§5.8) mostra o snapshot daquela execução, que pode divergir se a configuração mudou depois dela (ex.: `PUT /ciclos/atual` durante a execução aberta).
- A-8 ratificada inclui `configArquivada` mesmo quando o ciclo não tem execuções (dado legado): o campo pertence ao `ciclo`, não às execuções; nesse caso `totalExecucoes = 0` e `ultimaExecucao*` permanecem nulos.
- Todo o endpoint é escopado por `usuario_id` (§2.3): ciclo inexistente ou de outro usuário → **404**, nunca 403 (D-S4) — vale também para a leitura de `configArquivada`.
- Não há `204` para lista vazia.

---

### 5.7 `GET /ciclos/historico/{cicloId}/execucoes?page=0&size=10`

Lista paginada de **resumos de execução** de um ciclo do usuário.

**Ordenação:** `numero DESC`, `execucaoId DESC`.

**Resposta `200`:**

```json
{
  "content": [
    {
      "execucaoId": 11,
      "numero": 5,
      "status": "EM_ANDAMENTO",
      "iniciadaEm": "2026-12-02T21:00:00Z",
      "encerradaEm": null,
      "disponibilidadeHoras": 7,
      "totalSessoes": 7,
      "sessoesConcluidas": 0
    },
    {
      "execucaoId": 10,
      "numero": 4,
      "status": "CONCLUIDA",
      "iniciadaEm": "2026-12-02T18:00:00Z",
      "encerradaEm": "2026-12-02T21:00:00Z",
      "disponibilidadeHoras": 7,
      "totalSessoes": 7,
      "sessoesConcluidas": 7
    }
  ],
  "page": 0,
  "size": 2,
  "totalElements": 5,
  "totalPages": 3
}
```

**Regras:**

- Ciclo inexistente ou de outro usuário → 404 `CICLO_NAO_ENCONTRADO` (não distinguir).
- Ciclo sem execuções → `200` com `content: []` (nunca 404 se o ciclo existe e é do usuário).
- `totalSessoes` e `sessoesConcluidas` são contagens; não há array de sessões.

---

### 5.8 `GET /ciclos/historico/execucoes/{execucaoId}`

Detalhe imutável de uma execução, lido **exclusivamente** de `execucao_ciclo`, `execucao_materia` e `sessao_ciclo`.

**Resposta `200`:** O exemplo abrevia a lista de sessões. A resposta inclui todas as sessões da execução.

```json
{
  "execucaoId": 10,
  "cicloId": 3,
  "numero": 4,
  "status": "CONCLUIDA",
  "iniciadaEm": "2026-12-02T18:00:00Z",
  "encerradaEm": "2026-12-02T21:00:00Z",
  "disponibilidadeHoras": 7,
  "versaoConfig": 2,
  "epocaInicioEm": "2026-12-02T17:00:00Z",
  "materias": [
    {
      "materiaId": 12,
      "nome": "Matemática",
      "dificuldade": 5,
      "conteudo": 4,
      "peso": 20,
      "ordem": 0,
      "metaSessoes": 4.846154,
      "sessoesPlanejadas": 5,
      "sessoesConcluidas": 5
    },
    {
      "materiaId": null,
      "nome": "História",
      "dificuldade": 3,
      "conteudo": 2,
      "peso": 6,
      "ordem": 1,
      "metaSessoes": 2.153846,
      "sessoesPlanejadas": 2,
      "sessoesConcluidas": 2
    }
  ],
  "sessoes": [
    {
      "sessaoId": 100,
      "ordem": 0,
      "materiaId": 12,
      "nomeMateria": "Matemática",
      "duracaoMinutos": 60,
      "concluida": true,
      "concluidaEm": "2026-12-02T18:50:00Z"
    }
  ]
}
```

**Regras:**

- Execução de outro usuário ou inexistente → **404 `EXECUCAO_NAO_ENCONTRADA`**, resposta idêntica nos dois casos.
- Execução `INTERROMPIDA` → `200`, somente leitura, com pendentes marcadas como `concluida: false`.
- `materiaId` pode ser `null` quando a matéria original foi excluída; `nome` e demais campos do snapshot permanecem.
- O detalhe **não** consulta `materia` nem `ciclo_materia`.
- Leitura sem paginação ou filtro. O detalhe tem `M_exec + N_exec` itens nas listas, até 80 conforme M-5/A-6 ratificada. O total `M_config + M_exec + N_exec` é do ciclo atual (§3.3).

---

## 6. DTOs

### 6.1 Requests

As validações de teto seguem M-5/A-6 ratificada, ainda sem implementação.

```java
public record ConfiguracaoCicloRequestDTO(
        @NotNull @Min(1) @Max(40)
        Integer disponibilidadeHoras,

        @NotEmpty @Size(max = 40)
        List<@Valid MateriaConfiguracaoRequestDTO> materias
) {}

public record MateriaConfiguracaoRequestDTO(
        @NotNull @Positive
        Long materiaId,

        @NotNull @Min(1) @Max(5)
        Integer dificuldade,

        @NotNull @Min(1) @Max(5)
        Integer conteudo
) {}
```

- `@Size(max=40)` é o limite operacional M-5 (consolidado com A-6, §8.1); se o produto elevar o limite, alterar contrato, UI, banco e testes juntos.
- A validação de IDs repetidos é de serviço, não de Bean Validation.
- `@Valid` no elemento da lista é obrigatório para que as validações internas disparem.

### 6.2 Responses

A inclusão de `configArquivada` no resumo e o DTO correspondente exemplificam A-8 ratificada.

```java
public record CicloAtualResponseDTO(
        Long cicloId,
        boolean ativo,
        Integer disponibilidadeHoras,
        Integer versaoConfig,
        Instant criadoEm,
        Instant epocaInicioEm,
        List<MateriaConfiguracaoResponseDTO> materias,
        ExecucaoAtualResponseDTO execucaoAtual
) {}

public record MateriaConfiguracaoResponseDTO(
        Long materiaId,
        String nome,
        Integer dificuldade,
        Integer conteudo,
        Integer peso,
        Integer ordem
) {}

public record ExecucaoAtualResponseDTO(
        Long execucaoId,
        Integer numero,
        String status,
        Instant iniciadaEm,
        Integer disponibilidadeHoras,
        Integer versaoConfig,
        Instant epocaInicioEm,
        Integer totalSessoes,
        Integer sessoesConcluidas,
        List<MateriaExecucaoResponseDTO> materias,
        List<SessaoResponseDTO> sessoes
) {}

public record MateriaExecucaoResponseDTO(
        Long materiaId,
        String nome,
        Integer dificuldade,
        Integer conteudo,
        Integer peso,
        Integer ordem,
        BigDecimal metaSessoes,
        Integer sessoesPlanejadas,
        Integer sessoesConcluidas
) {}

public record SessaoResponseDTO(
        Long sessaoId,
        Integer ordem,
        Long materiaId,
        String nomeMateria,
        Integer duracaoMinutos,
        boolean concluida,
        Instant concluidaEm
) {}

public record ConclusaoSessaoResponseDTO(
        SessaoResponseDTO sessao,
        ResumoExecucaoResponseDTO execucao,
        ResumoExecucaoResponseDTO proximaExecucao
) {}

public record ResumoCicloResponseDTO(
        Long cicloId,
        Integer disponibilidadeHoras,
        boolean ativo,
        Instant criadoEm,
        Instant arquivadoEm,
        ConfigArquivadaResponseDTO configArquivada,
        Integer totalExecucoes,
        Instant ultimaExecucaoEm,
        Integer ultimaExecucaoNumero
) {}

public record ConfigArquivadaResponseDTO(
        Integer schema,
        Integer versaoConfig,
        Integer disponibilidadeHoras,
        List<MateriaConfiguracaoResponseDTO> materias
) {}

public record ResumoExecucaoResponseDTO(
        Long execucaoId,
        Integer numero,
        String status,
        Instant iniciadaEm,
        Instant encerradaEm,
        Integer disponibilidadeHoras,
        Integer totalSessoes,
        Integer sessoesConcluidas
) {}

public record DetalheExecucaoResponseDTO(
        Long execucaoId,
        Long cicloId,
        Integer numero,
        String status,
        Instant iniciadaEm,
        Instant encerradaEm,
        Integer disponibilidadeHoras,
        Integer versaoConfig,
        Instant epocaInicioEm,
        List<MateriaExecucaoResponseDTO> materias,
        List<SessaoResponseDTO> sessoes
) {}

public record PaginaResponseDTO<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {}
```

### 6.3 Padrões de mapeamento

- `status` é `String` no DTO (não enum Java serializado), para manter o contrato estável se o enum interno mudar. A conversão `enum.name()` ocorre no mapper.
- `concluida` é derivado de `concluidaEm != null`; não existe coluna booleana.
- `sessoesConcluidas` é derivado por contagem; não existe coluna.
- `metaSessoes` no DTO é o valor **persistido** (`NUMERIC(8,6)`, escala 6): o único arredondamento do fluxo é o da gravação, `HALF_UP` para 6 casas (modelagem §4.4). A serialização preserva a precisão armazenada — não aplica novo arredondamento nem regra diferente; o `BigDecimal` já chega do banco com escala 6. O cálculo interno é racional (modelagem §7.2) e nada recalcula a partir do valor persistido.
- `nome`/`nomeMateria` vêm do snapshot; nunca de `materia.nome` em respostas históricas.
- O mapper deste módulo deve ser explícito (métodos estáticos ou componente dedicado). Evitar `ModelMapper` para estruturas aninhadas com `null` semântico.

---

## 7. Erros

### 7.1 `ErrorResponseDTO`

O [DTO atual](../../src/main/java/com/eranitor/tcc/dto/ErrorResponseDTO.java) contém `status`, `message`, `timestamp` e `errors`. A-4 aprova acrescentar `code` e `details` preservando os campos existentes. O trecho abaixo especifica a extensão, ainda sem implementação. O formato proposto usa `@JsonInclude(JsonInclude.Include.NON_NULL)`: como `status`, `code`, `message` e `timestamp` nunca recebem `null`, eles **sempre aparecem** no JSON; `details` e `errors` são **omitidos** quando nulos — o contrato não os promete como sempre presentes (§3.2).

```java
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponseDTO(
        int status,
        String code,
        String message,
        LocalDateTime timestamp,
        Map<String, Object> details,
        List<String> errors
) {
    // Construtor mínimo: fallback para erro sem código de negócio (code = GERAL)
    public ErrorResponseDTO(int status, String message) {
        this(status, "GERAL", message, LocalDateTime.now(), null, null);
    }

    // Construtor completo com code e details: erros de negócio conhecidos do catálogo (§7.2)
    public ErrorResponseDTO(int status, String code, String message, Map<String, Object> details) {
        this(status, code, message, LocalDateTime.now(), details, null);
    }

    // Construtor com errors: erros de Bean Validation (code = VALIDACAO)
    public ErrorResponseDTO(int status, String message, List<String> errors) {
        this(status, "VALIDACAO", message, LocalDateTime.now(), null, errors);
    }
}
```

Justificativa:

- `code` permite ao Angular distinguir `EXECUCAO_EM_ANDAMENTO` de outros 409 sem comparar texto.
- Os construtores fixam o `code`: mínimo → `GERAL` (fallback do catálogo §7.2), completo → o código de negócio informado pelo controlador, validação → `VALIDACAO`. Todo `code` emitido por este módulo consta do catálogo §7.2.
- `details` carrega os campos indicados no catálogo (§7.2), ex.: `sessoesPendentes`; erros de validação usam `errors`, **não** `details`.
- `errors` é uma `List<String>` preenchida **apenas** em `VALIDACAO`: cada elemento no formato `"campo: mensagem"` (ex.: `"disponibilidadeHoras: deve estar entre 1 e 40"`), um por erro reportado pelo Bean Validation, na ordem do `MethodArgumentNotValidException`. Nos demais construtores é nula e, portanto, omitida do JSON.
- `message` e `errors` permanecem, e o frontend atual continua funcionando (`dashboard.service.ts` lê exatamente esses dois campos).
- `timestamp` continua `LocalDateTime` para não alterar as ~40 chamadas existentes; é informativo, não é usado para decisão.
- `@JsonInclude(NON_NULL)` afeta apenas `details` e `errors` (e quaisquer campos futuros explicitamente nulos); `status`, `code`, `message` e `timestamp` nunca são nulos e, portanto, nunca são omitidos do envelope (§3.2).
- Os três construtores permitem ao controlador escolher o nível de detalhe adequado sem quebrar chamadas existentes.

### 7.2 Catálogo de códigos

Todo `code` emitido pelos endpoints deste módulo consta desta tabela; o construtor mínimo (§7.1) usa `GERAL` apenas como fallback quando não há código de negócio aplicável.

| `code` | HTTP | Significado | `details` |
|---|---|---|---|
| `VALIDACAO` | 400 | corpo/query inválido; erros de Bean Validation — a lista detalhada vai em `errors` (§7.1), não em `details` | — |
| `GERAL` | conforme o caso | fallback do construtor mínimo (§7.1) para erro sem código de negócio; prefira sempre um código específico desta tabela | — |
| `MATERIA_REPETIDA` | 400 | `materiaId` duplicado no payload | `materiaId` |
| `ORDEM_INVALIDA` | 400 | ordem não contígua (falha interna de montagem) | — |
| `PAGINA_INVALIDA` | 400 | `page < 0` ou `size` fora de 1–50 | `page`, `size` |
| `CICLO_NAO_ENCONTRADO` | 404 | não há ciclo ativo do usuário | — |
| `MATERIA_NAO_ENCONTRADA` | 404 | matéria inexistente/inativa/de outro usuário | `materiaId` |
| `EXECUCAO_NAO_ENCONTRADA` | 404 | execução inexistente/de outro usuário | — |
| `SESSAO_NAO_ENCONTRADA` | 404 | sessão inexistente/de outra execução/usuário | — |
| `CICLO_JA_ATIVO` | 409 | já existe ciclo ativo | `cicloId` |
| `EXECUCAO_EM_ANDAMENTO` | 409 | arquivamento sem descartar pendentes | `sessoesPendentes` |
| `EXECUCAO_ENCERRADA` | 409 | conclusão em execução `CONCLUIDA` ou `INTERROMPIDA` | `status` |
| `CICLO_ARQUIVADO` | 409 | sessão pendente em execução `EM_ANDAMENTO` de ciclo arquivado — estado inconsistente que não deve ser ignorado (§5.5; modelagem §9.3) | — |
| `MATERIA_EM_CICLO_ATIVO` | 409 | exclusão de matéria bloqueada por `RESTRICT` (fora deste módulo, mas afeta `materia`) | — |
| `CONFLITO_CONCORRENCIA` | 409 | violação de unicidade concorrente sem resolução ou tentativas de transação esgotadas após `40001`/`40P01` | `constraint` quando aplicável |
| `ERRO_INTERNO` | 500 | falha inesperada; log com correlation id | — |
| `SERVICO_INDISPONIVEL` | 503 | banco indisponível; `Retry-After` | — |

A [modelagem](modelagem.md#61-ordem-de-lock-obrigatória) define READ COMMITTED para escritas e retry completo após rollback em `40001` e `40P01`. A regra a seguir trata separadamente a unicidade: o serviço deve resolver `23505` conhecido por releitura idempotente. **Importante**: no PostgreSQL, uma violação de constraint (`23505`) deixa a transação em estado abortado, impedindo declarações posteriores na mesma transação sem uso de savepoint. O mecanismo recomendado é:

1. O lock do ciclo ser o mecanismo primário de serialização — evita a maioria das corridas.
2. O índice único parcial `(ciclo_id) WHERE status='EM_ANDAMENTO'` ser uma proteção adicional de integridade.
3. Se uma violação `23505` ocorrer, o serviço deve fazer *rollback* total da transação e iniciar uma nova transação com retry, em vez de tentar uma releitura na mesma transação abortada.
4. A aplicação nunca deve assumir que pode continuar a transação após um `23505` sem fazer rollback.

## 8. Riscos e decisões pendentes

Legenda de status: **ratificada** = decidida e marcada no checklist; **pendente** = aguarda aprovação humana; **tecnicamente resolvida** = resolução de engenharia documentada, sem impacto de produto; **não** = não depende de decisão.

| # | Tema | Situação | Status |
|---|---|---|---|
| A-1 | Conclusão fora de ordem | o contrato permite conclusão de qualquer sessão pendente sem exigir ordem sequencial, desde que a sessão pertença ao ciclo do usuário autenticado. Consequências: (1) flexibilidade para o usuário; (2) a validação de negócio garante que a distribuição ao longo da época não seja comprometida (modelagem §7.3); (3) interface mais fluida. Risco: pode confundir usuários acostumados com ordem visual. Modelo compatível: conclusão livre nas regras da modelagem §9.3. | **ratificada** (§8.2) |
| A-2 | `metaSessoes` com 6 casas | **tecnicamente resolvida.** Camadas: (1) **cálculo** — `p_i` é resolvido em razões exatas de `BigInteger` e verificado com `Σ p_i = N` sobre o valor exato (modelagem §7.2); (2) **persistência** — conversão para `NUMERIC(8,6)` com `HALF_UP`, o **único** arredondamento do fluxo; a soma armazenada pode diferir de `N` em até `M × 5 × 10⁻⁷` (modelagem §4.4); (3) **API** — o DTO recebe o valor persistido e a serialização preserva as 6 casas, sem re-arredondar; (4) **frontend** — exibe com 2 casas (formatação, não cálculo) e nunca recalcula nem reenvia. Nenhuma camada depende da soma armazenada. | **não** — mantida: 6 casas é precisão de armazenamento/exibição, não de algoritmo (§8.2) |
| A-3 | `Instant` UTC nas respostas de sucesso vs `LocalDateTime` nos erros | mantém compatibilidade com o handler existente; documentado em §3 | **não** |
| A-4 | `code`/`details` no `ErrorResponseDTO` | extensão aditiva; frontend atual continua lendo `message`/`errors`; envelope construído em §7.1 | **ratificada** (§8.2) |
| A-5 | Controle otimista de versão no PUT | confirmado: **não** implementar no MVP. A modelagem usa lock pessimista `FOR UPDATE` no ciclo, que serializa as escritas suficientemente para a Fase 1; `versaoExpected` foi avaliado e adiado para a Fase 2. | **ratificada** (§8.2) |
| A-6 | Limite `M ≤ 40` | **consolidada em M-5** (§8.1): decisão única sobre o limite, com as quatro camadas de aplicação (backend, banco, frontend, testes). | ver M-5 |
| A-7 | Arquivar com `descartarPendentes=true` mantém pendentes no histórico | D-N7; a UI precisa explicar o comportamento | **não** |
| A-8 | Acesso à configuração arquivada sem `GET /ciclos/historico/{cicloId}` | **ratificada em P2.0.** A versão anterior desta documentação afirmava que a configuração final era acessível pelos endpoints existentes, mas nenhum endpoint expunha `config_arquivada`: o detalhe de execução (§5.8) só mostra o snapshot daquela execução, que pode divergir da configuração final quando houve `PUT` durante a execução aberta. Solução técnica: campo aditivo `configArquivada` em `ResumoCicloResponseDTO` (§5.6, §6.2), `null` enquanto o ciclo estiver ativo, escopado por `usuario_id` (404, D-S4) e presente mesmo em ciclo sem execuções — sem novo endpoint. | **ratificada em P2.0** — diretiva humana de 2026-12-08; não implementada |
| A-9 | Sem `Idempotency-Key` obrigatório | decisão da Fase 0.6.1; a idempotência é estrutural (§5.5.1) | **não** |
| A-10 | `DELETE` responde 404 no segundo clique | semântica terminal; UI deve tratar | **não** |

### 8.1 Decisões técnicas (Modelagem)

| # | Decisão | Motivo | Status |
|---|---|---|---|
| M-1 | RN-09: em `N < M`, déficits nominais acumulados com teto de uma sessão por matéria; em `N ≥ M`, piso de uma sessão e Hamilton somente sobre o excedente da execução, independente do histórico | A [modelagem](modelagem.md#73-alocação-inteira-por-regime) explica por que `q_i > 1` não pode ser acompanhado sob o teto. Ambos os regimes ratificados calculam a alocação sem usar o valor arredondado de `metaSessoes`. | **ratificada em P2.0** — diretiva humana de 2026-12-08; não implementada |
| M-2| `execucao_materia.sessoes_planejadas` = quantidade **real** gerada (não `⌈p_i⌉`)|`Σ⌈p_i⌉` pode ser diferente de `N`; o snapshot deve refletir a execução; a decisão ratificada a mantém como inteiro exato que soma N| **ratificada em P2.0** — diretiva humana de 2026-12-08; não implementada |
| M-3| A primeira execução é criada dentro do `POST /ciclos`|não existe ciclo ativo sem execução; evita estado intermediário|**não** (decorrência do fluxo)|
| M-4| Ordem das sessões em round-robin|ordem de apresentação determinística, com contagens preservadas e sem garantia de minimizar repetições (modelagem §7.4)| **ratificada em P2.0** — diretiva humana de 2026-12-08; não implementada |
| M-5| Limite operacional `M ≤ 40`, aplicado de forma única em todas as camadas: backend (`@Size(max=40)` + validação de serviço → 400 `VALIDACAO`, nada persistido), banco (trigger `trg_ciclo_materia_limite`: bloqueia a linha do `ciclo` com `FOR UPDATE`, conta os vínculos após o lock e rejeita o 41º em `INSERT`, inclusive em concorrência — modelagem §4.2; além dos `CHECK`s de `disponibilidade_horas` 1–40, `sessoes_planejadas` 0–40 e `meta_sessoes ≤ 40`), frontend (lista limitada a 40 itens) e testes (40 aceito, 41 rejeitado, inclusive por inserção concorrente); **consolidada com A-6** (§8)|D-N4 usa `M=40` como pior caso de payload; sem limite não há teto de UI; o cenário histórico carecia de ratificação como teto de domínio| **ratificada em P2.0** — diretiva humana de 2026-12-08; não implementada |
| M-6| `execucao_materia` como quinta tabela|ver §3.1|**não** (necessidade técnica)|

### 8.2 Checklist de ratificação

- [x] Ratificar A-1 — conclusão livre de sessões pendentes, compatível com modelo.
- [x] Ratificar A-2 — `metaSessoes`: 6 casas é precisão de armazenamento/exibição; cálculo e API preservam a precisão necessária.
- [x] Ratificar A-4 — `code`/`details` no `ErrorResponseDTO`, alteração do DTO global.
- [x] Confirmar A-5 — controle otimista não no MVP; lock pessimista serializa escritas.
- [x] Ratificar A-8 — expor `configArquivada` em `GET /ciclos/historico` (campo aditivo em `ResumoCicloResponseDTO`, `null` quando ativo, escopo por `usuario_id`). (P2.0, 2026-12-08.)
- [x] Ratificar M-1 — leitura de RN-09 por regime (modelagem §7.3). (P2.0, 2026-12-08.)
- [x] Ratificar M-2 — `sessoes_planejadas` = quantidade real gerada. (P2.0, 2026-12-08.)
- [x] Ratificar M-4 — ordem das sessões em round-robin (apenas apresentação). (P2.0, 2026-12-08.)
- [x] Ratificar M-5 (consolidada com A-6) — limite `M ≤ 40` em backend, banco, frontend e testes; acima do limite → 400 `VALIDACAO`, nada persistido. (P2.0, 2026-12-08.)
- [ ] Confirmar que `materia` não possui `conteudo`/`peso` e que `D`/`C` ficam em `ciclo_materia`.
