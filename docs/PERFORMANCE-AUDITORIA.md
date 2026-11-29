# Auditoria de performance — cadastro e login do Eranitor

**Data:** 2026-11-25
**Escopo:** backend Spring Boot (`/home/souza/Projetos/Eranitor`) e frontend Angular (`/home/souza/Projetos/Eranitor-WEB`)
**Status:** diagnóstico + instrumentação + otimizações implementadas e verificadas localmente

> **Limite de evidência:** não houve acesso aos logs do Render, ao painel do Supabase nem à instância de produção. Toda medição abaixo foi feita localmente. Onde a causa depende da infraestrutura de produção, ela está marcada como **hipótese com evidência**, não como fato medido.

---

## 1. Resumo executivo

1. O trabalho interno do backend **não explica 2 minutos**: com o contexto aquecido, `register` leva **~75 ms** e `login` **~74 ms** (H2, mesma máquina). BCrypt custa **~70–140 ms** com strength 10; JWT, **~0–18 ms**.
2. O fluxo de cadastro no Angular fazia **2 requisições sequenciais** (`POST /auth/register` → `POST /auth/login`), com até **4 tentativas por requisição** no interceptor e **nenhum timeout**. Uma resposta 503 de um Render acordando podia manter o usuário preso na tela indefinidamente.
3. A causa mais provável dos ~2 minutos é a combinação: **cold start do Render + conexão TCP/TLS/PostgreSQL com o Supabase (~1,1–1,7 s medidos daqui) + retries do interceptor sem timeout nem feedback ao usuário**. A ordem de grandeza do cold start em produção **não foi medida** — precisa ser confirmada com os logs agora instrumentados.
4. Não há envio de e-mail, N+1, consulta redundante em `/auth/**` quando o cliente não envia Bearer, nem índice faltante em `usuario.login` (a coluna já é `unique`).
5. Implementado: logs estruturados com `request_id` para cada etapa, cadastro que já devolve a sessão (1 requisição em vez de 2) e UX com timeout, bloqueio de envio duplicado e mensagens específicas.

---

## 2. Mapeamento dos fluxos

### 2.1 Cadastro — antes

| Etapa | Operação | Custo medido / observado |
|---|---|---|
| Angular | `POST /api/auth/register` (Vercel → rewrite → Render) | 1 requisição HTTP |
| SecurityFilter | Sem Bearer em `/auth/*`: **0 consultas** | 0 ms |
| Backend | `existsByEmail` → `SELECT ... FROM usuario WHERE login = ?` | ~0–1 ms aquecido; 318 ms no primeiro acesso (warm-up do Hibernate) |
| Backend | `BCryptPasswordEncoder.encode` (strength 10, inalterado) | 70–83 ms |
| Backend | `INSERT INTO usuario` (IDENTITY) | ~1–35 ms |
| Angular | `POST /api/auth/login` em sequência | +1 requisição HTTP |
| Backend | `SELECT` do usuário + `password.matches` + 2 JWTs | ~74 ms |
| Angular (opcional) | `GET /api/usuarios/me` se a resposta não trouxer `usuario` | +1 requisição HTTP |
| Interceptor | até 3 retries por requisição (writes só em 503; reads em 0/500/502/503/504) | +2,4 a 3,3 s de backoff por requisição |
| Dashboard | após o login: 4 GETs + 1 GET por matéria | fora da medição de cadastro |

**Total típico antes:** 2 requisições de autenticação, 3 consultas SQL, 1 hash + 1 verificação BCrypt, 2 JWTs. Nenhum e-mail e nenhuma chamada externa.

### 2.2 Cadastro — depois

`POST /auth/register` retorna `201` com `status`, `message`, `timestamp`, `token`, `refreshToken` e `usuario`. O Angular usa essa sessão diretamente: **1 requisição, 2 consultas SQL, 1 hash BCrypt, 2 JWTs**. Clientes antigos continuam funcionando: se o corpo não tiver `token`/`usuario`, o Angular faz o login antigo como fallback.

### 2.3 Login — antes e depois

`POST /api/auth/login` → `DaoAuthenticationProvider` → 1 `SELECT` em `usuario` → `password.matches` (BCrypt strength 10) → 2 JWTs → resposta com `usuario`. **1 requisição, 1 SQL** no caminho normal; +1 `GET /usuarios/me` apenas se a resposta vier sem `usuario`. A lógica de autenticação e as validações não foram alteradas.

---

## 3. Instrumentação implementada

| Arquivo | O que mede |
|---|---|
| `src/main/java/com/eranitor/tcc/infra/observability/AuthMetrics.java` | `timed`/`run` com duração em ms e `request_id` do MDC; logs `key=value` |
| `src/main/java/com/eranitor/tcc/infra/observability/AuthRequestIdFilter.java` | Gera/aceita `X-Request-ID` (validado), coloca no MDC e devolve no header da resposta para `/auth/**` |
| `src/main/java/com/eranitor/tcc/infra/observability/TimedPasswordEncoder.java` | Mede `password.encode` e `password.matches` **sem mudar o BCrypt** |
| `AuthorizationService` | `register.total`, `register.existsByEmail`, `register.mapEntity`, `register.insert`, `register.mapResponse`, `login.total`, `login.authenticate`, `login.mapResponse` |
| `TokenService` | `jwt.generate.access`, `jwt.generate.refresh` |
| `UsuarioDetailsService` | `db.findByEmail.login` (inclui espera no pool + SQL) |

Exemplo real de log (sem dados pessoais):

```
auth_perf operation=register.existsByEmail request_id=a2905a8a-... duration_ms=318
auth_perf operation=password.encode          request_id=a2905a8a-... duration_ms=83
auth_perf operation=register.insert          request_id=a2905a8a-... duration_ms=35
auth_perf operation=jwt.generate.access      request_id=a2905a8a-... duration_ms=18
auth_perf operation=register.total           request_id=a2905a8a-... duration_ms=463
```

A versão aquecida da mesma requisição termina em **75 ms** (`existsByEmail` ~0 ms, BCrypt 70 ms, insert 1 ms, JWTs ~0 ms).

---

## 4. Evidências e medições

### 4.1 Testes e benchmark reproduzível

`AuthPerformanceTest` (`src/test/java/com/eranitor/tcc/integration/AuthPerformanceTest.java`) executa 5 cadastros e 5 logins com contexto real, filtros reais, JWT real e H2, contando statements JDBC via estatísticas do Hibernate.

| Medição | Antes | Depois |
|---|---:|---:|
| Suíte backend | 185 testes, 0 falhas | 186 testes, 0 falhas |
| `register` p50 (warm) | 74 ms | 75 ms |
| `register` primeira chamada | 658 ms | 640 ms |
| `login` p50 (warm) | 73 ms | 74 ms |
| `login` primeira chamada | 186 ms | 169 ms |
| SQL por cadastro | 2 | 2 |
| SQL por login | 1 | 1 |
| **Fluxo completo de cadastro no cliente** | **2 HTTP / 3 SQL / ~147 ms p50** | **1 HTTP / 2 SQL / ~75 ms p50** |
| Build Angular | 417,42 kB initial | 417,42 kB initial (sucesso) |

Redução de **~49% no tempo de backend do fluxo de cadastro** e de 1 ida e volta HTTP. O número absoluto é pequeno porque o teste roda com H2 na mesma máquina; no Render ele é dominado pela rede e pelo estado da instância.

### 4.2 BCrypt (jbcrypt, strength 10, máquina local)

| Operação | Medições |
|---|---:|
| `hashpw` | 137 ms, 99 ms |
| `checkpw` | 96 ms, 96 ms |

O custo foi **preservado**. Não houve mudança de strength, algoritmo ou validação de senha.

### 4.3 Render → Supabase (medido da máquina de desenvolvimento)

| Etapa | Medição |
|---|---:|
| DNS do pooler | 13,2 ms |
| TCP (3 amostras) | 153,9 / 153,8 / 157,0 ms (mediana 154 ms) |
| TLS após `SSLRequest` PostgreSQL | 153 / 146 ms |
| Conexão JDBC completa (3 tentativas) | 1706 / 1077 / 1100 ms |
| `spring.datasource.hikari.connection-timeout` | 10.000 ms |
| Pool | `maximum-pool-size=3`, `minimum-idle=1` |
| Porta do pooler | 5432 (session pooler) |

A latência **do Render** não foi medida; a aqui é apenas um piso plausível. A verificacao de certificado do TLS falhou neste ambiente por chain self-signed (provável interceptação local); por isso o tempo de TLS foi medido com contexto não validante. O JDBC, por outro lado, conectou normalmente.

### 4.4 Startup

- Perfil de teste (H2): contexto Spring Boot iniciado em **0,462–0,491 s** nos logs locais.
- Produção usa `spring.jpa.hibernate.ddl-auto=update`, `show-sql=true` e SpringDoc habilitado — todos adicionam trabalho de startup — mas **não foi iniciado contra o Supabase** para não emitir DDL no banco de produção.
- `run.log` contém apenas 4 warnings do Lombok; **não há evidência de duração de startup do Render** nele.

### 4.5 Configuração relevante

| Arquivo | Evidência |
|---|---|
| `Eranitor-WEB/src/app/core/api/auth.interceptor.ts:19-29` | Comentário literal: “o Render pode estar acordando”; retry 3x com backoff |
| `Eranitor-WEB/src/app/core/auth/auth.service.ts` (antes) | Cadastro chamava `login()` logo após o `register()` |
| `Eranitor-WEB/src/app/features/auth/{login,register}/*.ts` (antes) | `loading` sem timeout e sem guarda contra submit duplicado |
| `Eranitor/src/main/resources/application.properties:5,11,12,24-30` | Supabase session pooler, `ddl-auto=update`, SQL logging, pool 3, timeout 10 s |
| `Eranitor/src/main/java/com/eranitor/tcc/entity/Usuario.java:35` | `login` é `unique` → índice único já existe |
| `Eranitor/Dockerfile` | Build multi-stage; sem limites de memória/CPU, sem healthcheck, sem flags JVM |

---

## 5. Causas prováveis dos gargalos

| # | Problema | Causa provável | Confiança |
|---|---|---|---|
| 1 | Usuário fica ~2 min na tela | Render em cold start + nenhum timeout no Angular + retries em 503. O interceptor repete até 4 vezes por chamada; cada tentativa pode esperar dezenas de segundos em uma instância acordando. | **Alta no mecanismo**, média na duração exata do cold start (não medida em produção) |
| 2 | Cadastro faz trabalho desnecessário | Segundo `POST /auth/login` apenas para obter tokens que o próprio cadastro já poderia emitir. | **Alta** (medido: 2 HTTP / 3 SQL → 1 HTTP / 2 SQL) |
| 3 | Picos de lentidão no banco | Nova conexão ao pooler do Supabase custa ~1,1–1,7 s daqui; `minimum-idle=1` com pool 3 pode exigir conexões novas em rajada. | **Média** (medido localmente; não medido no Render) |
| 4 | Primeira requisição após deploy mais lenta | Contexto Spring + Hibernate `ddl-auto=update` + OpenAPI + aquecimento de proxy/JIT: 318 ms só no primeiro `existsByEmail`, 463 ms no total do primeiro cadastro. | **Alta** (medido localmente) |
| 5 | Erro enganoso após cadastro | Se o login encadeado falhasse, a conta já existia mas a UI mostrava erro e limpava a sessão. | **Alta** (código) |

### Explicitamente descartado como causa dos 2 minutos

- **BCrypt:** 70–140 ms; não foi reduzido.
- **JWT:** geração em ~0–18 ms; validação é HMAC simétrico, sem chamada externa.
- **E-mail:** inexistente no fluxo (nenhum `JavaMailSender` ou cliente SMTP no projeto).
- **N+1 / consultas duplicadas:** `/auth/login` e `/auth/register` não recebem Bearer do Angular; `SecurityFilter` não consulta o banco nesses casos. Login = 1 SQL; cadastro = 2 SQL.
- **Índice ausente:** `usuario.login` já tem constraint `unique` (índice).
- **Pool pequeno como causa isolada:** 3 conexões é coerente com o limite do pooler; aumentar sem medição é especulativo.

---

## 6. Otimizações implementadas e riscos

| Mudança | Benefício medido | Risco | Mitigação |
|---|---|---|---|
| `/auth/register` agora devolve `token`, `refreshToken` e `usuario` (`RegisterResponseDTO`) | Fluxo de cadastro: 2 → 1 requisição; 3 → 2 SQL; ~147 ms → ~75 ms p50 (H2) | Cliente antigo pode esperar só `status`/`message` | Campos antigos preservados; Angular usa fallback para `login()` se não houver token |
| `AuthService` usa a sessão do cadastro e aplica `timeout(30_000)` por chamada | Usuário nunca fica preso indefinidamente | Cold start real pode exceder 30 s e gerar erro antes da resposta | Aviso aos 8 s + mensagem específica de timeout (±30 s é escolha conservadora) |
| Guarda `if (this.loading) return` + `finalize` nos dois formulários | Impede envio duplicado e libera o botão mesmo se a navegação falhar | Submit programático durante carregamento é ignorado (intencional) | Nenhum |
| Mensagens `serverBusy` (503), `timeout`, `slow` + i18n pt/en/es | Erro compreensível; feedback de demora | Novas chaves de i18n precisam estar em todos os idiomas | Adicionadas nos 3 arquivos |
| Instrumentação com `request_id` e header `X-Request-ID` | Permite correlacionar navegador ↔ logs do Render | Volume extra de logs INFO | Sem PII/credencial/token nos logs; escopo limitado a `/auth/**` para o header |
| `TimedPasswordEncoder` | Mede BCrypt sem alterar algoritmo/custo | Nenhuma mudança de segurança | `BCryptPasswordEncoder` padrão (strength 10) continua delegado |

Validações, transações, autorização, JWT HS256 e a constraint de unicidade **não foram alterados**.

---

## 7. Otimizações recomendadas, não implementadas

1. **Infraestrutura (maior impacto restante):** confirmar cold start no Render com os logs agora instrumentados e considerar plano always-on ou ping de aquecimento. Não criei endpoint `/health` nem `render.yaml` porque isso ampliaria a superfície pública/sem evidência de configuração atual.
2. **Configuração de produção via variáveis de ambiente:** mover credenciais do banco e o segredo JWT para `SPRING_DATASOURCE_*` e `API_SECURITY_TOKEN_SECRET`, com **rotação** das chaves que existem em claro no arquivo local `application.properties` (ele é ignorado pelo Git, mas a senha aparece também em `target/classes`). Segredo JWT atual é curto e previsível — **não foi alterado aqui para não invalidar sessões em produção sem coordenação**.
3. **Reduzir ruído de startup:** `SPRING_JPA_SHOW_SQL=false`, `SPRING_JPA_PROPERTIES_HIBERNATE_FORMAT_SQL=false`, `SPRING_JPA_OPEN_IN_VIEW=false` e desabilitar Swagger/OpenAPI em produção se não for usado. Ganho de I/O e de processamento, não de lógica.
4. **Pool:** manter `maximum-pool-size=3` até Hikari JMX/métricas mostrarem espera por conexão. Se `db.findByEmail.login` consistentemente incluir centenas de ms de espera, avaliar pool 4–5 **ou** migrar para transaction pooler (porta 6543, com `prepareThreshold=0`).
5. **Integridade do cadastro:** `existsByEmail` e `save` estão em transações separadas; um `INSERT` simultâneo pode virar 500 pela constraint. Envolver em `@Transactional` e traduzir violação de unicidade para 409 melhora a robustez — não é ganho de performance e por isso ficou de fora.
6. **Testes Angular:** o projeto não tem nenhum `*.spec.ts` e este ambiente não tem Chrome/Chromium, então `ng test` não pôde ser executado. Recomendo testes de `AuthService` (1 requisição no cadastro, timeout) e dos componentes (submit duplicado, mensagens).
7. **Latência Render → Supabase:** medir de dentro da instância (ex.: `auth_perf` + `db.findByEmail.login`) antes de culpar a região ou o pooler.

---

## 8. Validação antes/depois

| Comando | Antes | Depois |
|---|---|---|
| `./mvnw test` | 185 testes, 0 falhas, 0 erros | 186 testes, 0 falhas, 0 erros |
| `./mvnw -Dtest=AuthPerformanceTest test` | `register p50=74 ms`, `login p50=73 ms`, fluxo = 2 chamadas | `register p50=75 ms`, `login p50=74 ms`, `cadastro_com_sessao` = 1 chamada |
| `npm run build` (Angular) | compilava | compila; initial 417,42 kB (dentro do orçamento de 500 kB) |
| `npm test` | sem specs e sem Chrome no ambiente | sem specs e sem Chrome no ambiente |

Os números de p50 são estáveis; a primeira amostra de cada série é mais lenta por aquecimento e está registrada separadamente.

---

## 9. Como confirmar em produção

1. No navegador, abrir DevTools → Network e enviar um cadastro. Copiar o header `X-Request-ID` da resposta.
2. Nos logs do Render, filtrar `auth_perf` por esse `request_id` e somar/ler:
   - `register.existsByEmail` (pool + SELECT),
   - `password.encode` (deve ficar ~70–150 ms, nunca reduzido artificialmente),
   - `register.insert`,
   - `jwt.generate.*`,
   - `register.total`.
3. Comparar `register.total` com o `time_total` do navegador. Se a diferença for grande, ela está em cold start / rede / retry, não no backend.
4. Se `register.total` estiver acima de ~2 s de forma recorrente, investigar `db.findByEmail.login` e Hikari (espera por conexão) antes de mexer no pool.
5. Verifique que o cadastro gera **uma** linha de tempo por `request_id` e uma única requisição `POST /auth/register` no Network.
