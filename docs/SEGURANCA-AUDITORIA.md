# Hardening de segurança P1 + P2 — JWT, revogação, identidade estável e rate limiting

**Data:** 2026-11-25 (P1), 2026-11-26 (P2)
**Escopo:** backend Spring Boot (`/home/souza/Projetos/Eranitor`). P1 cobriu SUSP-01 e SUSP-02; P2 cobriu SUSP-03 e SUSP-04. P3 não foi iniciado.
**Status:** investigação concluída, correções implementadas e validadas localmente com testes automatizados.

> **Limite de evidência:** não houve acesso ao painel do Render, ao banco de produção nem a logs de produção. Nenhuma credencial real foi lida, usada, rotacionada ou reproduzida. Nenhuma alteração foi feita diretamente no Supabase, no Render ou em qualquer ambiente deployado. Todas as chaves usadas nos testes são fictícias e geradas localmente.

---

## 1. Resumo

| Item | Antes | Depois |
|---|---|---|
| Chave HMAC | `@Value` sem validação, bytes UTF-8 crus, sem `kid`, sem rotação | Validação obrigatória na inicialização (mínimo 32 bytes, padrões fracos rejeitados), `kid`, verificação com chave atual + anterior, sem registro da chave em log |
| Versão de credencial | Inexistente | `credential_version` no banco + claim `ver` no JWT, comparada no filtro |
| Troca de senha/e-mail | Tokens antigos continuavam válidos | Tokens antigos rejeitados na mesma transação da troca |
| Refresh token | Reemissão sem estado; token antigo continuava válido | Geração `gen` persistida, rotação atômica e detecção de reutilização |
| Logout | Inexistente | `POST /auth/logout` revoga todas as sessões do usuário |
| Revogação administrativa | Inexistente | `POST /admin/usuarios/{id}/revogar-sessoes` (exige `ROLE_ADMIN`) |
| Invalidação global | Inexistente | `API_SECURITY_TOKEN_EPOCH`; aumentar o valor rejeita todos os tokens sem tocar no banco |

Resultado dos testes após P1: **206 testes, 0 falhas, 0 erros, 0 pulados — BUILD SUCCESS**. Após P2: **219 testes, 0 falhas, 0 erros, 0 pulados — BUILD SUCCESS**.

---

## 2. SUSP-01 — chave HMAC: investigação e correção

### 2.1 Como a chave era carregada

`TokenService` lia `@Value("${api.security.token.secret}")` e passava a string diretamente a `Algorithm.HMAC256(secret)` na emissão e na verificação. Não havia valor padrão no código, portanto uma propriedade ausente já impedia o startup; não existia, porém, nenhuma validação de comprimento ou entropia. A orientação “pelo menos 32 caracteres” existia apenas em documentação, sem aplicação em runtime.

### 2.2 Chave padrão ou fallback inseguro

Não havia chave hardcoded nem fallback no código. O risco era operacional: qualquer valor curto ou previsível configurado no ambiente era aceito silenciosamente. A chave local anterior, encontrada na auditoria, era curta e previsível; seu valor não é reproduzido neste documento.

### 2.3 Entropia

Antes: nenhuma medição. Agora, `JwtKeyProvider` exige no mínimo **32 bytes** e rejeita:

- valor ausente, vazio ou em branco;
- texto curto, com caractere único repetido, apenas dígitos ou com menos de 8 caracteres distintos;
- texto que contenha marca claramente placeholder (por exemplo, palavras como “senha”, “teste”, “exemplo” ou o nome do projeto);
- Base64 inválido ou que decodifique para bytes repetidos/texto trivial.

A forma recomendada é `base64:`, com o conteúdo gerado por comando aleatório pelo responsável pelo ambiente. A verificação é uma **barreira de chaves fracas conhecidas**, não uma prova matemática de 256 bits de entropia: a qualidade real depende de o operador gerar a chave aleatoriamente.

### 2.4 Metadados de produção no Render

**Não foi possível confirmar.** Sem acesso autorizado ao painel, não há como verificar o valor efetivo, o comprimento ou o histórico de rotação da chave em produção. Isso permanece como limitação e como ação do dono do ambiente; nenhuma chave real foi consultada ou modificada.

### 2.5 Rotação

Antes: inexistente — trocar a chave invalidava todas as sessões de uma vez. Agora:

- novos tokens levam `kid=k1`;
- `API_SECURITY_TOKEN_PREVIOUS_SECRET` permite verificar também tokens assinados pela chave anterior (`kid=k0`), sem aceitar uma chave igual à atual;
- `API_SECURITY_TOKEN_EPOCH` permite invalidação global imediata;
- os logs registram apenas `current_id`/`previous_id` e se a rotação está ativa — **nenhum valor de chave, hash ou trecho é gravado**.

Nenhuma rotação de credencial real foi executada.

---

## 3. SUSP-02 — revogação de tokens: investigação e correção

### 3.1 Estado encontrado

`Usuario` não tinha campo de versão; os JWTs não carregavam identificador de credencial; `SecurityFilter` autenticava somente com `sub` + assinatura + expiração. `alterarSenha` e `alterarEmail` alteravam o banco, mas não afetavam tokens já emitidos. `refreshToken` apenas reemitia o par de tokens e não guardava estado — logo não havia rotação, nem detecção de reutilização. Não existia logout nem endpoint administrativo de revogação.

### 3.2 Estratégia implementada

Três eixos independentes:

1. **`credential_version` (claim `ver`)** — incrementada em troca de senha, troca de e-mail, logout e revogação administrativa. O filtro compara a claim com o valor do banco; divergência resulta em não autenticação (401).
2. **`refresh_generation` (claim `gen`)** — apenas em refresh tokens. A renovação usa `UPDATE ... WHERE geração = atual`; se a linha não é atualizada, o token apresentado é antigo ou houve corrida: a conta é revogada e a requisição rejeitada.
3. **`epoch` (claim `epoch`)** — valor configurado no ambiente; divergência rejeita o token sem consulta ao banco. Serve para contenção global.

Tokens sem `ver`, `epoch` (e `gen`, quando refresh) são rejeitados. Não há mais aceitação de access token expirado como refresh, nem de token legado sem as claims novas.

### 3.3 Política de sessão adotada

- **Logout:** revoga **todas** as sessões daquele usuário. É uma escolha deliberada — em JWT stateless não existe sessão individual do lado do servidor sem estado adicional.
- **Renovação:** uma geração ativa por usuário. Usar um refresh token antigo é tratado como reutilização e revoga todas as sessões do usuário.
- **Comprometimento / revogação administrativa:** aumentam `credential_version` e `refresh_generation` do usuário; outros usuários não são afetados.
- **Emergência global:** aumentar `API_SECURITY_TOKEN_EPOCH` invalida todos os tokens existentes.

A revogação disparada por reutilização roda em transação própria (`REQUIRES_NEW`) para não ser desfeita pelo rollback da requisição rejeitada.

### 3.4 Compatibilidade

Sessões emitidas antes desta mudança deixam de ser aceitas: seus tokens não contêm `ver`/`epoch`. Clientes precisam fazer login novamente após o deploy. Nenhuma alteração foi feita no frontend nesta etapa.

---

## 4. Arquivos modificados e justificativa

| Arquivo | Alteração | Justificativa |
|---|---|---|
| `infra/security/JwtKeyProvider.java` (novo) | Carrega e valida chaves; verificação com chave atual e anterior; `kid`; logs sem segredo | SUSP-01: fail-fast, entropia verificável e rotação sem downtime |
| `infra/security/TokenService.java` | Claims `ver`, `gen`, `epoch`, `kid`; verificação com todas as chaves; novos métodos `validateAccessToken`/`validateRefreshToken`; remoção da janela legada | SUSP-01/SUSP-02: validação e metadados necessários à revogação |
| `infra/security/SecurityFilter.java` | Usa claims tipadas e compara `ver` com o usuário carregado | Impede que token revogado autentique |
| `entity/Usuario.java` | Campos `credential_version` e `refresh_generation`, com getters que tratam nulo como zero | Estado de revogação; compatibilidade com linhas existentes |
| `repository/UsuarioRepository.java` | `UPDATE` condicional da geração de refresh | Rotação atômica e detecção de reutilização/corrida |
| `services/UsuarioService.java` | Incremento de versão em senha/e-mail; `revogarSessoes(Long)` com `REQUIRES_NEW` | Revogação em todas as mudanças de credencial e ação administrativa |
| `services/AuthorizationService.java` | Refresh com checagem de versão/geração, rotação atômica, revogação em replay, `logout()` | SUSP-02 e política de sessão |
| `controller/AuthenticationController.java` | `POST /auth/logout` (autenticado) | Encerramento de sessão no servidor |
| `controller/AdminController.java` (novo) | `POST /admin/usuarios/{id}/revogar-sessoes` | Revogação administrativa sob `ROLE_ADMIN` |
| `src/main/resources/application.properties` | Placeholders para `previous-secret` e `epoch` | Expor as novas opções via ambiente, sem valores |
| `src/main/resources/application.properties.example` | Chave fictícia em Base64 e instruções de rotação/época | Modelo seguro para configurar o ambiente |
| `src/test/resources/application-test.properties` | Chave fictícia forte; janela legada marcada como removida | Perfil de teste compatível com a validação |
| `services/AuthorizationServiceTest.java` | Mock atualizado para as novas claims de refresh | Manter testes unitários existentes |
| `infra/security/JwtKeyProviderTest.java` (novo) | 8 testes de validação de chave e rotação | SUSP-01 |
| `infra/security/TokenServiceSegurancaTest.java` (novo) | 8 testes de JWT com chaves fictícias | SUSP-01/SUSP-02 |
| `integration/RevogacaoSessoesIntegrationTest.java` (novo) | 4 testes de ponta a ponta com H2 e filtros reais | SUSP-02 |

As demais alterações já presentes no working tree (instrumentação de performance, `RegisterResponseDTO`, observabilidade, etc.) foram preservadas e não foram modificadas por esta etapa, exceto onde a correção exigiu ajuste direto, conforme a tabela.

---

## 5. Testes executados

Comando: `mvn -o -ntp test` (Maven 3.9.14 em cache, perfil `test`, H2 em memória).

**206 testes — 0 falhas, 0 erros, 0 pulados — BUILD SUCCESS** nesta etapa. O total após P2 é **219 testes — 0 falhas, 0 erros, 0 pulados — BUILD SUCCESS** (seção 11).

| Validação solicitada | Teste |
|---|---|
| Token válido aceito | `TokenServiceSegurancaTest.tokenValido_deveSerAceito` |
| Token expirado rejeitado | `TokenServiceSegurancaTest.tokenExpirado_deveSerRejeitado` |
| Token assinado com outra chave rejeitado | `TokenServiceSegurancaTest.tokenAssinadoComOutraChave_deveSerRejeitado` |
| Token antigo rejeitado após troca de senha | `RevogacaoSessoesIntegrationTest.alteracaoDeSenha_deveRejeitarTokenAntigoEPreservarOutrosUsuarios` |
| Refresh reutilizado rejeitado | `RevogacaoSessoesIntegrationTest.refreshReutilizado_deveSerRejeitadoERevogarAsSessoesDoUsuario` |
| Outras sessões preservadas | Mesmo teste acima e `revogacaoAdministrativa_devePreservarOsDemaisUsuarios` |
| Logout e revogação administrativa | `logout_deveRevogarTodasAsSessoesDoUsuario`, `revogacaoAdministrativa_devePreservarOsDemaisUsuarios` |
| Chave fraca/ausente/rotação | `JwtKeyProviderTest` (8 testes) e `tokenAssinadoPelaChaveAnterior_deveSerAceitoDuranteRotacao` |
| Separação de tipos de token | `refreshToken_naoDeveServirComoTokenDeAcesso`, `tokenDeAcesso_naoDeveServirParaRenovacao` |

Nenhum teste usou credencial real, contatou endpoint deployado ou alterou o ambiente de produção.

---

## 6. Variáveis de ambiente

Apenas os **nomes** são listados; nenhum valor é reproduzido.

| Variável | Obrigatória | Função |
|---|---|---|
| `API_SECURITY_TOKEN_SECRET` | Sim | Chave HMAC de assinatura (mínimo 32 bytes; gere com `openssl rand -base64 32` e use o prefixo `base64:` no valor da propriedade Spring) |
| `API_SECURITY_TOKEN_PREVIOUS_SECRET` | Não | Chave anterior, somente durante a janela de rotação |
| `API_SECURITY_TOKEN_EPOCH` | Não | Inteiro; aumentar invalida todos os tokens existentes (padrão `0`) |

Atenção: o `README.md` mencionava `JWT_SECRET` em um bloco de configuração; o código e o arquivo de exemplo usam `API_SECURITY_TOKEN_SECRET`. Essa divergência foi corrigida no P4-FINAL (item 16.3).

---

## 7. Procedimento de rotação (a executar pelo dono do ambiente, quando autorizado)

1. Gerar nova chave aleatória localmente, sem registrá-la em chat, logs ou repositório.
2. No Render, definir `API_SECURITY_TOKEN_PREVIOUS_SECRET` com o valor da chave **atual** e `API_SECURITY_TOKEN_SECRET` com o valor da **nova**; publicar.
3. Confirmar pelo log estruturado que `rotation=true` e que novos logins usam `kid=k1`. Tokens antigos continuam válidos durante a janela.
4. Após a janela, remover `API_SECURITY_TOKEN_PREVIOUS_SECRET` e publicar novamente; tokens assinados pela chave antiga passam a ser rejeitados.
5. Para contenção imediata e global, aumentar `API_SECURITY_TOKEN_EPOCH` e publicar — todos os tokens existentes deixam de ser aceitos e os usuários precisam entrar novamente.

Nenhuma dessas etapas foi executada nesta auditoria.

---

## 8. Limitações restantes

1. **Metadados de produção não confirmados:** sem acesso ao Render, não é possível afirmar o tamanho, a origem ou a rotação da chave efetivamente usada em produção.
2. **Nenhuma rotação real:** apenas o mecanismo foi preparado; nenhuma credencial foi alterada.
3. **Schema sem migrações:** o projeto usa `spring.jpa.hibernate.ddl-auto=update` e não tem Flyway/Liquibase. As duas colunas novas são anuláveis e o código trata `null` como zero, mas uma revisão/migração explícita pelo dono é recomendada antes de depender delas em produção.
4. **Frontend:** o logout da aplicação Angular ainda é apenas local; ele não chama `POST /auth/logout`. Isso fica fora do escopo de P1 (relacionado a SUSP-05).
5. **Heurística de chave fraca:** rejeita padrões óbvios, mas não prova entropia criptográfica; a aleatoriedade depende de como o operador gera o valor.
6. **Geração de refresh compartilhada:** dois logins do mesmo usuário compartilham a geração vigente; a primeira renovação invalida os refresh tokens anteriores. Política documentada na seção 3.3.
7. **Validação em runtime de produção:** não executada; todas as evidências são de testes locais com dados fictícios.
8. **SCA/dependências:** não executado nesta etapa; nenhuma dependência foi instalada, atualizada ou removida.

---

## 9. P2 — SUSP-03: identidade estável no JWT

### 9.1 Estado encontrado e risco

Antes do P2, o subject (`sub`) do JWT era o e-mail. Isso tornava o e-mail a identidade da sessão: se uma conta trocasse de e-mail e o endereço antigo fosse reutilizado por outra conta, um token emitido para a conta original poderia passar a resolver o novo dono daquele e-mail. A correção do P1 já revogava tokens na troca de e-mail, mas a identidade continuava acoplada a um dado mutável.

### 9.2 Estratégia implementada

- Novos access/refresh tokens usam `sub = idUsuario` (numérico). O e-mail nunca é mais resolvido a partir do token para identidade nova.
- `TokenService` passou a devolver `TokenClaims(usuarioId, tipo, versao, geracao, emailLegado)`. `SecurityFilter` e `AuthorizationService.refreshToken` carregam o usuário com `findById`.
- Não foi adicionada consulta extra no caminho do login: `AuthPerformanceTest` continua validando no máximo 1 SQL.
- A ponte legada é **opt-in e temporária**: só aceita tokens com subject email quando `API_SECURITY_TOKEN_LEGACY_EMAIL_ENABLED=true` **e** `API_SECURITY_TOKEN_LEGACY_EMAIL_ALLOWED_UNTIL` é um instante ISO-8601 no futuro. Sem prazo, a ponte fica desligada mesmo com o flag `true`.
- O e-mail do token legado é apenas uma chave de consulta a um snapshot imutável `email normalizado -> idUsuario`, criado no startup quando a ponte está habilitada. O snapshot nunca é reescrito: troca de e-mail ou reutilização do endereço não transfere a identidade.
- Qualquer token com `sub` não numérico é rejeitado quando a ponte está desligada. Claims `ver`/`epoch` (e `gen` em refresh) continuam obrigatórias.

### 9.3 Compatibilidade controlada

A ponte existe apenas para não obrigar todos os usuários a refazer login no deploy. Após o prazo configurado, tokens antigos com subject email deixam de ser aceitos e o cliente deve autenticar novamente. Não há aceitação irrestrita de token legado e nenhum token antigo pode autenticar conta diferente.

---

## 10. P2 — SUSP-04: rate limiting em login e cadastro

### 10.1 Camadas

| Camada | Chave | Onde atua | Finalidade |
|---|---|---|---|
| Filtro de IP | `ip:<ip>:login` / `ip:<ip>:register` | Antes do filtro JWT e do controller, logo antes de qualquer BCrypt | Limitar automação e força bruta por origem |
| Serviço de conta | `conta-login:<email normalizado>` | No `AuthorizationService.login`, antes do `authenticationManager` | Limitar tentativas contra a mesma conta mesmo quando o atacante troca de IP |
| Serviço de cadastro | `cadastro:<email normalizado>` | No `AuthorizationService.register`, antes de `existsByEmail` e do BCrypt | Limitar abuso de cadastro por identificador |

Normalização: `trim` + `lowercase(Locale.ROOT)`. Assim `Usuario@Exemplo.com` e `usuario@exemplo.com` compartilham o contador.

### 10.2 Comportamento

- Login: falhas incrementam o contador da conta; sucesso zera as falhas anteriores. Depois que o limite é atingido, nem a senha correta bypassa a janela.
- Cadastro: toda tentativa conta, inclusive as que falham por e-mail duplicado ou senhas divergentes.
- Resposta: `429 Too Many Requests`, corpo `ErrorResponseDTO` e cabeçalho `Retry-After` com os segundos restantes.
- Janela fixa e expirável: ao fim dela o contador é descartado. **Não há bloqueio permanente.**
- Implementação em memória (`ConcurrentHashMap`), adequada ao Web Service único do Render.

### 10.3 Proxy e `X-Forwarded-For`

`X-Forwarded-For` é **ignorado por padrão** (`trusted-proxy-count=0`): a chave usa `getRemoteAddr()`. Quando o número de proxies confiáveis é configurado explicitamente, o filtro:

1. escolhe o valor à direita que corresponde ao cliente levando em conta apenas os proxies declarados;
2. remove zona de escopo IPv6 (`%...`);
3. valida o formato (IPv4 com octetos 0–255 ou IPv6 numérico);
4. cai para `getRemoteAddr()` se o cabeçalho estiver ausente, curto ou inválido.

Isso evita confiar cegamente em um cabeçalho controlável pelo cliente. No Render, **confirmar a topologia de proxy antes de alterar** `API_SECURITY_RATE_LIMIT_TRUSTED_PROXY_COUNT`; se houver dúvida, manter `0`.

---

## 11. Arquivos alterados no P2 e testes executados

### 11.1 Arquivos

| Arquivo | Alteração | Justificativa |
|---|---|---|
| `infra/security/TokenService.java` | `sub = id`; `TokenClaims` com `usuarioId`/`emailLegado`; ponte legada opt-in com prazo | SUSP-03: identidade estável e compatibilidade controlada |
| `infra/security/SecurityFilter.java` | Carrega usuário por `findById`; resolve legado via snapshot; registrar apenas na cadeia de segurança | Evita que e-mail seja identidade; mantém 503 em falha de banco |
| `services/AuthorizationService.java` | Refresh por id; limites por conta antes do BCrypt; sucesso reseta falhas | SUSP-03/SUSP-04 |
| `entity/JwtIdentidadeEmail.java` (novo), `repository/JwtIdentidadeEmailRepository.java` (novo), `services/IdentidadeEmailLegacyService.java` (novo), `infra/security/JwtIdentidadeEmailBootstrap.java` (novo) | Snapshot imutável email -> id, normalizado e criado no startup | Ponte legada sem transferência de identidade |
| `infra/security/RateLimiter.java` (novo) | Contadores em memória com janela fixa, expiração, `verificar`/`consumir`/`incrementar`/`resetar`/`limpar` | Base das duas camadas de limite |
| `infra/security/RateLimitExceededException.java` (novo) | Exceção com `retryAfterSeconds` | Resposta 429 consistente |
| `infra/security/AuthRateLimitFilter.java` (novo) | Limite por IP com proxy configurável e validação de IP | Limite antes do controller/BCrypt |
| `infra/security/SecurityConfigurations.java` | Registra os dois filtros apenas na cadeia do Spring Security | Ordem correta: JWT depois de `SecurityContextHolderFilter`; rate limit antes do JWT |
| `infra/exception/GlobalExceptionHandler.java` | Handler para `RateLimitExceededException` → 429 + `Retry-After` | Padronização da resposta da camada de serviço |
| `src/main/resources/application.properties`, `application.properties.example`, `src/test/resources/application-test.properties` | Novas propriedades, modelo e valores fictícios de teste | Configuração via ambiente sem valores reais |
| `infra/security/TokenServiceSegurancaTest.java`, `services/AuthorizationServiceTest.java`, `integration/IndisponibilidadeBancoIntegrationTest.java` | Assertivas atualizadas para id/claims novas | Manter regressions do P1 |
| `integration/IdentidadeEstavelIntegrationTest.java` (novo) | Subject numérico, troca de e-mail e reutilização do e-mail antigo | SUSP-03 |
| `integration/IdentidadeLegacyIntegrationTest.java` (novo) | Ponte ativa com prazo fictício; snapshot não transferido | Compatibilidade controlada |
| `integration/RateLimitContaIntegrationTest.java` (novo) | Excesso de login/cadastro, 429, `Retry-After`, expiração, reset após sucesso, case-insensitive | SUSP-04 por conta |
| `integration/RateLimitIpIntegrationTest.java` (novo) | Isolamento por IP, proxy confiável, cadastro limitado por IP | SUSP-04 por origem |

As alterações pré-existentes de performance/observabilidade (`RegisterResponseDTO`, `AuthMetrics`, `AuthRequestIdFilter`, `TimedPasswordEncoder`, `docs/PERFORMANCE-AUDITORIA.md`) foram preservadas.

### 11.2 Comando e resultado

`mvn -o -ntp test` (Maven 3.9.14 em cache, perfil `test`, H2 em memória): **219 testes, 0 falhas, 0 erros, 0 pulados — BUILD SUCCESS**. `mvn -o -ntp -DskipTests package` também concluiu com BUILD SUCCESS.

| Validação | Teste |
|---|---|
| Subject do JWT é o id | `IdentidadeEstavelIntegrationTest.subjectDoTokenDeveSerOIDoUsuario`, `TokenServiceSegurancaTest.tokenValido_deveTerIdComoSubject` |
| Alteração de e-mail revoga token antigo | `IdentidadeEstavelIntegrationTest.alteracaoDeEmailDeveRevogarTokenAntigoSemAlterarIdentidade` |
| E-mail antigo reutilizado não transfere identidade | `IdentidadeEstavelIntegrationTest.emailAntigoReutilizadoNaoDeveTransferirIdentidade`, `IdentidadeLegacyIntegrationTest.emailReutilizadoNaoDeveTransferirTokenLegado` |
| Token legado só autentica dentro da ponte | `TokenServiceSegurancaTest.tokenComSubjectEmail_deveSerRejeitadoQuandoPonteDesligada`, `tokenComSubjectEmail_deveSerAceitoSomenteDentroDaPonte`, `IdentidadeLegacyIntegrationTest` |
| Excesso de login → 429 com `Retry-After` | `RateLimitContaIntegrationTest.excessoDeLoginsDaMesmaConta_deveRetornar429ComRetryAfter` |
| Excesso de cadastro → 429 | `RateLimitContaIntegrationTest.excessoDeCadastrosDaMesmaConta_deveRetornar429MesmoComEmailEmCasesDiferentes` |
| Expiração dos contadores | `RateLimitContaIntegrationTest.contadorDeLogins_deveExpirarAposAJanela` |
| Usuário legítimo não é bloqueado | `RateLimitContaIntegrationTest.loginBemSucedido_deveZerarAsFalhasAnteriores`, `AuthPerformanceTest` |
| IP confiável e bypass de cabeçalho | `RateLimitIpIntegrationTest` |

Nenhum teste usou credencial real, contatou ambiente deployado ou alterou Render/Supabase/produção.

---

## 12. Variáveis do P2 e configuração no Render

Além das variáveis do P1, listadas na seção 6, o P2 adiciona:

| Variável | Padrão | Função |
|---|---|---|
| `API_SECURITY_TOKEN_LEGACY_EMAIL_ENABLED` | `false` | Habilita a avaliação da ponte para tokens antigos com subject email |
| `API_SECURITY_TOKEN_LEGACY_EMAIL_ALLOWED_UNTIL` | vazio | Instante ISO-8601 limite da ponte; sem valor, ela permanece desligada |
| `API_SECURITY_RATE_LIMIT_ENABLED` | `true` | Liga/desliga as duas camadas de limite |
| `API_SECURITY_RATE_LIMIT_WINDOW_SECONDS` | `300` | Janela fixa dos contadores |
| `API_SECURITY_RATE_LIMIT_IP_LOGIN` | `20` | Tentativas de login por IP por janela |
| `API_SECURITY_RATE_LIMIT_IP_REGISTER` | `5` | Cadastros por IP por janela |
| `API_SECURITY_RATE_LIMIT_CONTA_LOGIN_FALHAS` | `5` | Falhas de login por conta normalizada por janela |
| `API_SECURITY_RATE_LIMIT_CONTA_CADASTRO` | `3` | Cadastros por conta normalizada por janela |
| `API_SECURITY_RATE_LIMIT_TRUSTED_PROXY_COUNT` | `0` | Número de proxies à frente da aplicação; `0` ignora `X-Forwarded-For` |

Orientação para o Render:

1. Manter `API_SECURITY_TOKEN_LEGACY_EMAIL_ENABLED=false` em condições normais. Se for necessário não deslogar usuários no deploy, definir um prazo curto em `API_SECURITY_TOKEN_LEGACY_EMAIL_ALLOWED_UNTIL` (por exemplo, alguns dias) e remover/encerrar a ponte depois dele.
2. Confirmar quantos proxies a plataforma coloca entre o cliente e o Web Service antes de mudar `API_SECURITY_RATE_LIMIT_TRUSTED_PROXY_COUNT`; configurar `1` apenas se houver exatamente um proxy confiável cujo `X-Forwarded-For` seja confiável. Na dúvida, manter `0`.
3. Ajustar os limites ao tráfego legítimo. O limite por IP conta também logins bem-sucedidos; uma NAT/shared IP pode exigir valor maior. O limite por conta reseta com login bem-sucedido.
4. Não reproduzir valores de chave ou segredos reais no repositório, em logs ou neste documento. Nenhuma alteração foi aplicada ao ambiente deployado.

---

## 13. Limitações restantes do P2

1. **Store em memória:** os contadores vivem no processo. Em múltiplas réplicas ou após restart/deploy, cada instância tem seu próprio estado; nesse cenário seria necessário Redis ou store compartilhado.
2. **Janela fixa:** não é sliding window; um atacante pode distribuir tentativas entre janelas. Isso é intencional para simplicidade e expiração previsível.
3. **Dependência da topologia de proxy:** se `trusted-proxy-count` estiver errado, o limite por IP pode agrupar usuários diferentes ou aceitar um `X-Forwarded-For` falsificado. A validação de formato reduce, mas não elimina, esse risco operacional.
4. **Ponte legada:** só resolve emails presentes no snapshot criado no startup com a ponte habilitada. Contas criadas depois não precisam dela, pois já recebem tokens com `sub = id`. Após o prazo, é obrigatório re-login.
5. **Sem bloqueio permanente:** por decisão de projeto, contadores expiram; para contenção prolongada é necessário bloqueio externo (WAF/plataforma), fora deste escopo.
6. **Validação em produção não executada:** todas as evidências vêm de testes locais com chaves e IPs fictícios. Nenhum ambiente deployado foi contatado.
7. **P3:** itens fora de SUSP-03/SUSP-04 foram tratados na seção 14; as limitações registradas nesta seção permanecem válidas para o P2.

---

## 14. P3 — isolamento da conta no frontend e hardening do backend (SUSP-05)

### 14.1 Diagnóstico confirmado

**Frontend (SUSP-05).** `CronometroService` era um singleton que restaurava `localStorage` antes de conhecer o usuário e só descartava o estado quando `usuarioSalvo` era um id diferente. No logout, `currentUser$` emite `null`: a guarda não disparava e o estado da conta A era regravado com `usuarioId: null`. No login da conta B, `usuarioSalvo === null` também não disparava o descarte, então B herdava tempo, fase, matéria e `pendenteMin` de A. `confirmar()` podia então registrar os minutos de A na conta B se os ids de matéria coincidissem.

**Backend.** Quatro fragilidades confirmadas por leitura e teste:

1. `RelatorioController` usava `LocalDate.parse` em `@RequestParam`; datas inválidas viravam 500 no handler genérico. O mesmo valia para `LocalDate` em `@RequestBody` (`HttpMessageNotReadableException`).
2. `sessaoValida()` usava `shareReplay(1)` sem timeout: uma requisição pendurada travava a decisão de logout.
3. `catch (RuntimeException)` nos controllers capturava `DataAccessException`, devolvendo 400/404 com mensagem interna — o 503 nunca chegava ao `GlobalExceptionHandler`, então o retry do frontend nunca disparava em escritas.
4. O interceptor repetia escritas em 503 sem `Idempotency-Key`; `POST /tempos-estudo/{usuarioId}` sempre inseria uma linha nova. DTOs de senha não tinham limite superior e `AuthenticationDTO`/`AlterarSenhaDTO` não eram validados.

### 14.2 Correções no frontend (Eranitor-WEB)

| Arquivo | Alteração |
|---|---|
| `src/app/core/auth/dados-conta.ts` (novo) | Helpers puros: chave por conta (`eranitor_cronometro_v1:<id>`), leitura só quando `usuarioId` é íntegro, positivo e igual ao dono do registro, remoção centralizada de todas as chaves de cronômetro (inclusive a chave legada) no logout |
| `src/app/core/api/retry.ts` (novo) | Política pura: leituras repetem em `0/500/502/503/504`; escritas **somente** em 503; `mesmaSessao()` compara usuário, token e versão da sessão; chave de idempotência única por operação |
| `src/app/core/auth/auth.service.ts` | `versaoSessao` incrementada em login/logout; `getSessao()` devolve retrato imutável; `logout()` revoga no servidor (`POST /auth/logout` via cliente sem interceptores) e limpa dados da conta; `sessaoValida()` com timeout de 10 s |
| `src/app/features/dashboard/services/cronometro.service.ts` | Toda mudança de usuário — **inclusive para `null`** — remove a chave anterior, zera o estado em memória e só restaura o estado da nova conta; `salvar()` e `confirmar()` exigem conta atual válida |
| `src/app/features/dashboard/services/dashboard.service.ts` | `idSeguro()` valida o usuário autenticado antes de cada escrita e antes de aplicar respostas; troca de conta cancela gravações em voo e recarrega os dados da nova conta |
| `src/app/core/api/auth.interceptor.ts` | `Idempotency-Key` estável em todas as escritas; retry abortado se a sessão mudou; bearer não aplicado a `/auth/` |
| `package.json`, `tsconfig.node-test.json`, `tests/node/isolamento.test.cjs` (novos) | Script `test:isolamento`: compila os helpers puros com `tsc` e executa `node --test` sem navegador |

### 14.3 Correções no backend (Eranitor)

| Arquivo | Alteração |
|---|---|
| `infra/exception/GlobalExceptionHandler.java` | Handlers para `HttpMessageNotReadableException`, `DateTimeParseException` e `MethodArgumentTypeMismatchException` → **400** com mensagem genérica; mensagem de `IllegalArgumentException` pelo advice também genérica |
| `controller/RelatorioController.java` | `parseData()` converte `DateTimeParseException` em `ValidacaoException` → 400 (`Data inválida. Use o formato AAAA-MM-DD.`) |
| `controller/{TempoEstudo,Tarefa,Topico,Materia,Meta,Desempenho}Controller.java` | `DataAccessException` é relançada em vez de virar 400/404 com mensagem interna; 503 com `Retry-After: 5` volta a ser alcançado |
| `dto/{Register,Authentication,AlterarSenha,AlterarEmail}DTO.java`, `controller/UsuarioController.java` | Senha limitada a 72 caracteres (BCrypt); e-mail a 254; `@Valid` aplicado em login, cadastro, alteração de senha e de e-mail |
| `infra/security/IdempotencyStore.java` (novo) | Coordenação concorrente por chave com `putIfAbsent`; `Resultado.primeiro()` distingue quem executa de quem aguarda; respostas `< 500` ficam em cache até o TTL; 503 e exceções liberam a chave para nova tentativa |
| `infra/security/IdempotencyFilter.java` (novo) | Executa uma vez cada escrita autenticada com `Idempotency-Key`; chave escopada por `usuarioId`; duplicata recebe a resposta original; instanciado apenas dentro da cadeia do Spring Security (não como `@Bean` servlet, para não perder o principal) |
| `infra/security/SecurityConfigurations.java` | Registra o filtro depois do JWT e permite `Idempotency-Key` e `Retry-After` no CORS |
| `application.properties`, `application.properties.example` | `api.security.idempotencia.ttl-seconds` e `server.error.include-{message,stacktrace,binding-errors}=never` |

### 14.4 Evidências e resultados

Comandos executados localmente (Maven 3.9.14 em cache, perfil `test`/H2; Node v26; Angular CLI):

| Comando | Resultado |
|---|---|
| `mvn -o -ntp test` | **236 testes, 0 falhas, 0 erros, 0 pulados — BUILD SUCCESS** (eram 219 antes do P3) |
| `mvn -o -ntp -DskipTests package` | BUILD SUCCESS |
| `npm run test:isolamento` | **6 testes, 0 falhas** |
| `npm run build` | Application bundle generation complete |

| Requisito P3 | Evidência |
|---|---|
| Conta A → logout → Conta B sem herança | `tests/node/isolamento.test.cjs` (`conta A -> logout -> conta B...`, `estado sem dono...`, `logout remove chaves...`) |
| Logout não permite sync com dados antigos | `DashboardService.idSeguro()` + `IdempotenciaEscritaIntegrationTest.contaNaoDonaDaMateria_deveReceber403ENaoGravar` |
| Usuário não modifica registro de outra conta | `IdempotenciaEscritaIntegrationTest.mesmaChaveEmContasDiferentes_naoDeveCompartilharRespostaEmCache`, `FluxoAutenticadoIntegrationTest` (P2) |
| Operações concorrentes/duplicadas não duplicam registro | `IdempotencyStoreTest.requisicoesConcorrentesComMesmaChaveTemApenasUmDono`, `IdempotenciaEscritaIntegrationTest.mesmaChaveRepetida_deveResponderIgualSemGravarDuasVezes` |
| 503 é transitório, não idempotente | `IdempotencyStoreTest.erro503NaoEhCacheado`, `IdempotenciaEscritaIntegrationTest.escritaCom503_naoDeveFicarEmCacheEPodeSerRepetida` |
| Datas inválidas → 400 | `RelatorioControllerTest.gerarRelatorioPeriodo_dataInvalida_deveRetornar400SemDetalhesInternos`, `TarefaControllerTest.criarTarefa_dataInvalidaNoCorpo_deveRetornar400SemDetalhesInternos` |
| Retry só na mesma sessão | `tests/node/isolamento.test.cjs` (`retry so continua na mesma sessao`, `politica de retry...`) |
| Timeout da checagem de sessão | `AuthService.sessaoValida()` — `timeout(SESSION_CHECK_TIMEOUT_MS)` (10 s) |
| Limites de senha | `AuthenticationControllerTest.login_senhaAcimaDoLimite_deveRetornar400SemChamarBCrypt`, `register_senhaAcimaDoLimite_deveRetornar400`, `UsuarioControllerTest.alterarSenha_novaSenhaCurta_deveRetornar400` |

### 14.5 Variáveis adicionadas

| Variável | Padrão | Função |
|---|---|---|
| `API_SECURITY_IDEMPOTENCIA_TTL_SECONDS` | `300` | Tempo de vida da resposta em cache por `Idempotency-Key` |

### 14.6 Limitações do P3

1. **Karma não executado:** não há `*.spec.ts` no projeto e nenhum Chrome/Chromium instalado neste ambiente. Os helpers puros foram testados com `node --test`; a integração Angular real (serviços + HTTP) não foi executada em navegador.
2. **Idempotência em memória:** o store vive no processo, com o mesmo escopo do rate limiter. Em múltiplas réplicas é necessário store compartilhado (Redis) para que a chave seja global.
3. **Cache de headers:** a resposta repetida replica status, `Content-Type` e corpo; headers customizados da primeira resposta não são replicados. As rotas de escrita atuais não dependem deles.
4. **Duplo clique:** a chave é gerada pelo interceptor por operação HTTP. Um duplo clique gera duas chaves diferentes; a deduplicação cobre repetição da **mesma** requisição (retry após 503), não dois eventos de UI independentes.
5. **Fila offline:** não existe persistência de escritas pendentes quando o navegador está sem rede — o "offline" atual é apenas otimista em memória.
6. **Mensagens de domínio nos controllers:** `catch` de `IllegalArgumentException`/`AcessoNegadoException` continua devolvendo a mensagem de domínio (ex.: "Senha incorreta."). Exceções internas de banco e erros 500 não são devolvidas — vão para o log com `Retry-After`/corpo genérico.
7. **Validação em produção não executada:** nenhum ambiente Render/Supabase/produção foi contatado; nenhuma credencial real foi lida, usada, logada, rotacionada ou reproduzida.

## 15. P4 — SCA de dependências, CORS, headers, configuração de produção e revisão final de segurança

Escopo: **somente P4**. Nenhuma etapa anterior foi refeita e nenhuma funcionalidade/contrato de API foi alterado. Nenhum ambiente Render/Supabase/produção foi contatado; nenhuma credencial real foi lida, usada, logada, rotacionada ou reproduzida.

### 15.1 SCA (Software Composition Analysis)

**Metodologia (fato):** não havia plugin OWASP Dependency-Check em cache e nenhum plugin foi instalado. A análise usou (a) `mvn dependency:tree` para a árvore efetiva e (b) a API pública do OSV (`POST https://api.osv.dev/v1/querybatch` e `GET /v1/vulns/...`), complementada pelas advisories GHSA e pelos POMs oficiais no Maven Central. Consulta final em 28/11/2026. Resultados de "sem advisory" valem para a cobertura do OSV na data — não são prova absoluta de ausência.

**Estado encontrado (fato):** Spring Boot 4.0.5 com Tomcat 11.0.20, Spring Security 7.0.4, PostgreSQL 42.7.10, Hibernate 7.2.7.Final e Jackson 2.x 2.21.2. Advisories confirmadas por ID/faixa:

| Componente | Advisory | Faixa afetada → corrigida em |
|---|---|---|
| Tomcat 11.0.20 | CVE-2026-43515 / GHSA-5m62-pw8w-7w9f (constraints de segurança não aplicadas) + outras advisories da linha 11.0.x | 11.0.0-M1 → 11.0.22 (ou 11.0.25/11.0.27 conforme a advisory) |
| PostgreSQL 42.7.10 | CVE-2026-42198 / GHSA-98qh-xjc8-98pq (PBKDF2 ilimitado no SCRAM, 7.5 High) | 42.2.0 → 42.7.11 |
| PostgreSQL 42.7.10 | CVE-2026-54291 / GHSA-j92g-9f8w-j867 (downgrade silencioso de channel binding, 8.2 High) | 42.7.4 → 42.7.12 |
| Spring Security 7.0.4 | CVE-2026-22746 / GHSA-vxf7-qj7q-83fh (enumeração de atributos) | → 7.0.5 |
| Jackson 2.x | GHSA-cxp5-3px4-pw24, -7hhh-6rmp-j9qf, -p6pp-m3f8-5c89, -r7wm-3cxj-wff9, -j3rv-43j4-c7qm | linha 2.21 → 2.21.7/2.21.4 (linha 3.x → 3.1.7) |

**Correções aplicadas (fato):** atualização **cirúrgica** — `spring-boot-starter-parent` 4.0.5 → **4.0.10** (mesma linha 4.0.x; o BOM passa a gerenciar Tomcat 11.0.27, Spring Security 7.0.9, PostgreSQL 42.7.14, Hibernate 7.2.25.Final e Jackson 3.1.8/2.21.8) e `com.auth0:java-jwt` 4.5.2 → **4.6.2**. Removidos `io.jsonwebtoken:jjwt-{api,impl,jackson}` 0.12.3 e `org.mindrot:jbcrypt` 0.4 (zero imports no `src`, confirmado por varredura) e a declaração duplicada de `org.postgresql:postgresql`. Java 25 e Spring Boot 4 preservados; `<java.version>` segue 21 (contrato de bytecode inalterado).

**Resultado pós-mudança (fato):** `mvn dependency:tree` → Tomcat 11.0.27, Spring Security 7.0.9, PostgreSQL 42.7.14, java-jwt 4.6.2, Jackson 2.21.8, Hibernate 7.2.25.Final. Consulta OSV para todas as versões efetivas (incluindo springdoc 3.0.3, ModelMapper 3.2.4 e H2 2.4.240/test): **zero vulnerabilidades**. A versão 2.21.8 do Jackson 2.x já está acima das correções 2.21.7/2.21.4 das advisories encontradas — por isso **não** foi necessário override adicional de BOM.

**Inferência (não verificada em produção):** a exploração das CVEs do PostgreSQL exigia SCRAM com endpoint malicioso/MITM ou `channelBinding=require`; não há JDBC URL fornecida por usuário nem essa opção no repositório. Ainda assim, a correção de versão foi aplicada porque o custo foi baixo e a versão é gerenciada pelo BOM.

### 15.2 CORS

**Diagnóstico (fato):** `SecurityConfigurations` permitia `http://localhost:4200/4300/4301` e o padrão curinga `https://*.vercel.app`, com `allowCredentials(true)` e `Authorization` exposto. No repositório backend não havia hostname Vercel real — apenas o wildcard. O único host de deploy real localizado foi o backend `https://eranitor-backend.onrender.com` no repositório irmão `Eranitor-WEB`; o frontend usa Bearer token e não `withCredentials`/cookies (evidência em `auth.interceptor.ts`). O domínio oficial foi confirmado pelo dono do projeto: **`https://eranitor-web.vercel.app`**.

**Correção (fato):**

- Origens passaram a ser uma lista exata configurável (`CORS_ALLOWED_ORIGINS`), com parsing que descarta entradas vazias. Produção, por padrão: somente `https://eranitor-web.vercel.app`. Nenhum wildcard permanece em `src`.
- `allowedOriginPatterns` ficou vazio por padrão (o campo continua configurável para casos excepcionais, mas sem valor inicial).
- `allowCredentials` → **false** (autenticação é Bearer; não há cookie/sessão no browser). `Authorization` deixou de ser exposto ao browser; `Retry-After` continua exposto.
- Ambientes de teste/desenvolvimento usam apenas `http://localhost:4200`. A separação dev/prod está em `application.properties` (prod) e `application.properties.example` (modelo local).

**Evidência:** `SegurancaHttpIntegrationTest.cors_*` (origem autorizada, origem não autorizada → 403 sem `Access-Control-Allow-Origin`, preflight sem credenciais, configuração sem `*`), `ConfiguracaoProducaoIntegrationTest.corsSemOrigensConfiguradas_deveNegarQualquerOrigem`.

### 15.3 Headers HTTP

**Diagnóstico (fato):** não havia configuração explícita de headers no repositório; os headers vinham dos defaults do Spring Security. Diagnóstico em MockMvc confirmou presentes `Cache-Control=no-cache, no-store, max-age=0, must-revalidate`, `X-Content-Type-Options=nosniff`, `X-Frame-Options=DENY`, `X-XSS-Protection=0` (default moderno que desativa o header legado) e ausentes `Referrer-Policy` e HSTS. O arquivo temporário de diagnóstico foi removido antes da entrega.

**Correção (fato):** explicitados `contentTypeOptions`, `cacheControl` e `frameOptions(deny)` para tornar a política auditável; adicionado `Referrer-Policy: strict-origin-when-cross-origin`. HSTS passou a existir, mas **desligado por padrão** (`api.security.headers.hsts.enabled=${API_SECURITY_HSTS_ENABLED:false}`); quando ligado, emite `max-age=31536000` somente em requisições HTTPS. A configuração original da P4 incluía `includeSubDomains`; ela foi removida no fechamento P4-FINAL (item 16.1) por falta de evidência de subdomínios. **Não foi habilitado em produção** porque HTTPS de ponta a ponta no Render não foi confirmado nesta etapa — ativar HSTS sem essa confirmação pode travar o domínio em HTTPS. CSP **não** foi adicionada: uma política genérica quebraria Swagger/SPA e não foi solicitada com requisitos concretos.

**Evidência:** `SegurancaHttpIntegrationTest.headers_devePublicarPoliticaDeSeguranca`, `hstsDesligado_naoDeveAparecerMesmoEmHttps`; `HstsHabilitadoIntegrationTest` (liga a propriedade e valida emissão somente com `secure(true)`); `ConfiguracaoProducaoIntegrationTest.hstsDesligado_naoDeveAparecerMesmoEmHttps`.

### 15.4 Configuração de produção

| Item | Antes | Depois |
|---|---|---|
| Segredos | `application.properties` local com placeholders `${...}` | inalterado: URL/usuário/senha do banco e chave JWT continuam **somente** por variável de ambiente; nenhum literal real foi introduzido |
| `spring.jpa.show-sql` / `format_sql` | `true` / `true` (risco de SQL com dados em log) | `false` / `false` por padrão; overridable por `JPA_SHOW_SQL` / `JPA_FORMAT_SQL` apenas em diagnóstico |
| `spring.jpa.open-in-view` | ausente (default do Boot) | `false` explícito |
| `spring.jpa.hibernate.ddl-auto` | `update` fixo | `${JPA_DDL_AUTO:update}` — continua `update` por compatibilidade, mas agora configurável por ambiente (ver limitação 15.8) |
| Swagger/OpenAPI | `permitAll` e habilitado | `springdoc.api-docs.enabled` e `springdoc.swagger-ui.enabled` = `false` por padrão; `api.security.docs.public=false` → `denyAll()` na cadeia de segurança. O perfil `test` reabilita a documentação para preservar o teste P1–P3 |
| Actuator | não existe dependência nem config `management.*` | sem alteração: nada a proteger |
| Erros | `server.error.include-{message,stacktrace,binding-errors}=never` | inalterado; complementado por teste que falha se corpo de erro contiver `com.eranitor`, `java.`, `Exception` ou `SELECT` |
| Logs | `AuthMetrics` não registra email/senha/token; `JwtKeyProvider` loga só ids `k1`/`k0` | nenhuma mensagem de log foi alterada; nenhum segredo passou a ser logado |

**Evidência:** `ConfiguracaoProducaoIntegrationTest` (CORS vazio, documentação negada, HSTS desligado, `show-sql=false`) e `SegurancaHttpIntegrationTest.errosDeFormato_naoDevemExporDetalhesInternos`.

### 15.5 Revisão final de rotas e JWT

**Mapa confirmado por leitura + teste (fato):**

- Públicas: `POST /auth/login`, `POST /auth/register`, `POST /auth/refresh`, `/error` (necessário para não transformar 500 em 401).
- Privadas (qualquer usuário autenticado): `GET /auth/validate`, `POST /auth/logout`, todas as rotas de domínio (`/usuarios`, `/materias`, `/tarefas`, `/meta`, `/progresso`, `/tempos-estudo`, `/relatorios`, `/agenda`, `/notificacoes`, `/topicos`, `/desempenho`).
- Admin: `POST /admin/usuarios/{id}/revogar-sessoes` exige `ROLE_ADMIN`; usuário comum recebe 403, anônimo recebe 401.
- Documentação: `denyAll` quando `api.security.docs.public=false` (padrão de produção); `permitAll` somente no perfil `test`.

**JWT (fato):** apenas HMAC-SHA256 é aceito (`JwtKeyProvider.algoritmosVerificacao()`); `alg=none` não passa na verificação. Chave atual + opcional anterior (rotação) com mínimo de 32 bytes e rejeição de padrões fracos. Claims obrigatórias `iss`, `tipo`, `ver`, `epoch`, subject numérico (ponte legada de email desligada por padrão). Refresh token não serve como access token e vice-versa; `gen` é verificada na renovação. O `kid` presente no token **não é confiado** — a verificação tenta todas as chaves configuradas, então um `kid` forjado não altera o resultado (teste `TokenServiceSegurancaTest`). Rate limit cobre login/cadastro; CSRF continua desligado porque a API é stateless com Bearer.

**Evidência HTTP:** `SegurancaHttpIntegrationTest.tokensInvalidos_devemRetornar401SemExporConteudo` cobre token aleatório, expirado, assinado com chave errada e sem assinatura (`alg:none`), sempre 401 com corpo JSON sem o token nem detalhes de verificação. `rotasPrivadas_devemExigirAutenticacao`, `rotaAdmin_comTokenComum_deveRetornar403`, `authPublicas_devemResponderSemToken`.

**Regressão documental (corrigida no P4-FINAL):** `README.md` afirmava que todas as rotas `/auth/**` são públicas e citava uma janela `api.security.refresh.window-days` para renovação com token antigo. Ambas as afirmações estavam desatualizadas desde P1 (validate/logout exigem Bearer; somente refresh tokens são aceitos; a propriedade não existe). O README foi corrigido no fechamento P4-FINAL (item 16.3).

### 15.6 Arquivos alterados na P4

| Arquivo | Alteração |
|---|---|
| `pom.xml` | Boot 4.0.10, java-jwt 4.6.2, remoção de jjwt×3, jbcrypt e PostgreSQL duplicado |
| `infra/security/SecurityConfigurations.java` | CORS exato/fail-closed sem credenciais; headers explícitos + Referrer-Policy; HSTS por propriedade; documentação `denyAll` por padrão |
| `src/main/resources/application.properties` | CORS de produção exato, `show-sql`/`format_sql`/`ddl-auto` por env, `open-in-view=false`, flags springdoc/HSTS/docs |
| `src/main/resources/application.properties.example` | modelo seguro com a origem oficial, sem wildcard e sem SQL logado |
| `src/test/resources/application-test.properties` | CORS somente localhost; documentação e HSTS explicitados para preservar testes anteriores |
| `integration/SegurancaHttpIntegrationTest.java` (novo) | 11 testes de CORS, headers, rotas, JWT e erros |
| `integration/ConfiguracaoProducaoIntegrationTest.java` (novo) | 4 testes dos padrões de produção |
| `integration/HstsHabilitadoIntegrationTest.java` (novo) | 2 testes do opt-in de HSTS |
| `docs/SEGURANCA-AUDITORIA.md` | esta seção |

Teste temporário `integration/DiagnosticoHeadersTest.java` (usado apenas para inspecionar headers em tempo de execução) foi **removido**.

### 15.7 Comandos e resultados

| Comando | Resultado |
|---|---|
| `mvn -o -ntp test` | **253 testes, 0 falhas, 0 erros, 0 pulados — BUILD SUCCESS** (236 antes da P4 + 17 novos) |
| `mvn -o -ntp -DskipTests package` | BUILD SUCCESS (jar repackaged) |
| `mvn -o -ntp dependency:tree` | versões efetivas listadas em 15.1 |
| Consulta OSV `querybatch`/`vulns` nas versões efetivas | 0 vulnerabilidades |
| `curl` em OSV/GHSA e Maven Central | advisories e BOM confirmados em fontes primárias |

Nota: as dependências 4.0.10/4.6.2 e os artefatos de plugin do Boot precisaram ser buscados uma vez no Maven Central (acessível, HTTP 200) para popular o cache; as execuções finais de teste/pacote rodaram em modo offline (`-o`). Nenhum plugin foi instalado no projeto.

### 15.8 Limitações e pendências

1. **HSTS não habilitado em produção:** é um opt-in (`API_SECURITY_HSTS_ENABLED=true`). Só deve ser ligado depois de confirmar HTTPS de ponta a ponta no Render.
2. **Domínio CORS:** a origem oficial `https://eranitor-web.vercel.app` foi informada pelo dono do projeto e fixada como padrão. Se o domínio mudar, atualizar `CORS_ALLOWED_ORIGINS` no Render — nunca reintroduzir `*.vercel.app`.
3. **`ddl-auto`:** o padrão permanece `update` por compatibilidade; não existe Flyway/Liquibase no projeto. Recomenda-se validar o schema e definir `JPA_DDL_AUTO=validate` no Render em etapa separada, com autorização e backup.
4. **CSP não implementada:** omitida deliberadamente (política genérica quebraria Swagger/SPA). Requer inventário de scripts/styles do frontend para uma política restritiva.
5. **OWASP Dependency-Check não executado:** ausente do cache e não instalado. O SCA usou `dependency:tree` + OSV/GHSA/Maven Central; cobertura limitada ao que essas fontes publicaram até 28/11/2026.
6. **Perfil `test` com documentação pública:** `api.security.docs.public=true` e springdoc habilitado no perfil de teste para preservar o teste P1–P3. Isso não se aplica ao perfil de produção (padrão fail-closed), mas exige que o perfil `test` nunca seja usado em deploy.
7. **Config local fora do Git:** `src/main/resources/application.properties` é ignorado e não versionado; a config efetiva de produção depende das variáveis definidas no Render e não é reproduzível apenas a partir do repositório.
8. **Nenhuma verificação em produção:** não foi feito deploy, restart, teste de origem real, teste de TLS nem leitura de logs do Render/Supabase. Todas as evidências são locais (MockMvc/H2) ou de fontes públicas.
9. **README desatualizado:** afirmativas sobre `/auth/**` público e `api.security.refresh.window-days` foram corrigidas no P4-FINAL (item 16.3).

## 16. P4-FINAL — fechamento das pendências

Escopo: **somente as pendências da P4**. Não houve nova fase de auditoria, deploy, acesso ao Render/Supabase, leitura de variáveis de ambiente reais, alteração de frontend, commit ou push. Classificação usada abaixo: **(C)** comprovado por análise de código/configuração, **(T)** comprovado por teste automatizado local, **(M)** depende de validação manual no ambiente real.

### 16.1 HTTPS e HSTS no Render

**(C) Estado do HSTS antes do fechamento.** `SecurityConfigurations` continha HSTS opt-in (`api.security.headers.hsts.enabled=${API_SECURITY_HSTS_ENABLED:false}`), sem preload, mas com `includeSubDomains(true)` quando habilitado. O `HstsHeaderWriter` do Spring Security 7.0.9 só emite o header quando `HttpServletRequest.isSecure()` é verdadeiro (confirmado por inspeção do bytecode da classe no artefato local). Não foi encontrada configuração `server.forward-headers-strategy` nem `server.tomcat.remoteip.*` no repositório.

**(C) Evidência pública sobre o Render (não é evidência do serviço específico).** A documentação oficial do Render afirma que todo web service recebe certificado TLS gerenciado, que requisições HTTP são redirecionadas para HTTPS e que o load balancer termina o TLS e encaminha o tráfego ao serviço por HTTP (`https://render.com/docs/web-services.md`, `https://render.com/docs/tls.md`, consultado em 29/11/2026). Isso descreve a plataforma, mas **não prova** que o domínio deste projeto esteja com certificado ativo, redirecionamento funcionando ou domínio customizado configurado — isso exige consulta ao painel, que estava fora do escopo.

**(C) Proxy e headers encaminhados.** O Spring Boot 4.0.10 não detecta Render como plataforma com proxy (`CloudPlatform` não contém Render); sem `server.forward-headers-strategy`, o Tomcat não instala o `RemoteIpValve` por dedução. Consequentemente, `X-Forwarded-Proto: https` enviado pelo load balancer não marcaria a requisição como segura e o HSTS, mesmo ligado, poderia não aparecer. A estratégia `framework` do Spring aceita headers encaminhados sem allowlist configurável aqui; por isso **foi descartada**. A estratégia `native` usa o `RemoteIpValve` do Tomcat, que só confia nos proxies listados em `internalProxies`/`trustedProxies` e exige que o primeiro proxy sobrescreva/remova os headers vindos do cliente (documentação oficial do Tomcat 11, `config/valve.html`, seção Remote IP Valve).

**Correção aplicada (C/T):**

- `SecurityConfigurations` passou a emitir `max-age=31536000; includeSubDomains=false; preload=false`. Não há subdomínios confirmados que justifiquem `includeSubDomains`, e nenhum preload foi solicitado.
- `application.properties` e `application.properties.example` passaram a explicitar, com padrão inalterado:
  `server.forward-headers-strategy=${FORWARD_HEADERS_STRATEGY:none}`,
  `server.tomcat.remoteip.trusted-proxies=${FORWARD_HEADERS_TRUSTED_PROXIES:}` e
  `server.tomcat.remoteip.internal-proxies=${FORWARD_HEADERS_INTERNAL_PROXIES:}`.
  Assim, nenhum `X-Forwarded-*` é aceito sem decisão explícita do operador; a allowlist e a lista de proxies internos começam vazias (sem confiar nas faixas privadas padrão do Tomcat).
- Testes: `HstsHabilitadoIntegrationTest.comHttps_deveEmitirHstsSemPreloadOuSubdominios` e
  `ConfiguracaoProducaoIntegrationTest.headersDeProxy_devemSerDesconfiadosPorPadrao`.

**Conclusão (C/M):** a aplicação agora tem um caminho seguro e explícito para operar atrás do proxy TLS, mas **HSTS continua desligado** e a configuração de proxy continua no padrão `none`. Não havia evidência suficiente neste repositório para ativá-los.

**(M) Checklist manual antes de habilitar HSTS no Render:**

1. Confirmar no painel do Render que o serviço está publicado com custom domain/TLS ativo e que `http://...` redireciona para `https://...`.
2. Confirmar numa requisição real que o backend recebe `X-Forwarded-Proto: https` **do load balancer** e que um `X-Forwarded-Proto` enviado pelo cliente é sobrescrito/removido antes de chegar à JVM.
3. Identificar o IP/CIDR do peer do load balancer (via logs/Shell do Render) e usá-lo como allowlist; nunca usar `framework` nem `trusted-proxies` irrestrito.
4. Configurar `FORWARD_HEADERS_STRATEGY=native`, `FORWARD_HEADERS_TRUSTED_PROXIES=<allowlist confirmada>` (e `FORWARD_HEADERS_INTERNAL_PROXIES` apenas se o peer estiver nessa lista) e `API_SECURITY_HSTS_ENABLED=true`.
5. Após o deploy manual, validar `curl -I https://<domínio>/auth/login` contém
   `Strict-Transport-Security: max-age=31536000` e **não** contém `includeSubDomains`/`preload`.
   Se o header não aparecer, revisar os itens 2–4 antes de insistir na ativação.

### 16.2 Situação final do CORS

**(C/T) Inalterado e consistente.** `cors.allowed-origins=${CORS_ALLOWED_ORIGINS:https://eranitor-web.vercel.app}` permanece como origem exata de produção; `cors.allowed-origin-patterns` continua vazio; `setAllowCredentials(false)` continua alinhado ao frontend, que envia `Authorization: Bearer` e não usa cookies/`withCredentials`. Nenhum wildcard `https://*.vercel.app` foi reintroduzido. `application.properties.example` e o perfil `test` mantêm localhost apenas para desenvolvimento/testes. Spring Security usa `.cors(Customizer.withDefaults())` com o `CorsConfigurationSource` explícito; os testes `cors_*` e `authPublicas_devemResponderSemToken` continuaram verdes. Nenhuma alteração de domínio foi feita sem evidência.

### 16.3 Correções no README

**(C) Antes:** o README afirmava que `/auth/**` inteiro era público e citava `api.security.refresh.window-days` (padrão 7 dias) para renovar com token antigo. Também usava `JWT_SECRET`, `JWT_EXPIRATION` e `JWT_REFRESH_EXPIRATION`, nomes inexistentes no código, e sugeria `mvn flyway:migrate` apesar de não haver Flyway.

**(C) Depois:**

- Públicos listados: `POST /auth/register`, `POST /auth/login`, `POST /auth/refresh` (somente refresh token).
- Privados explicitados: `GET /auth/validate`, `POST /auth/logout` (Bearer obrigatório), demais rotas de domínio e `/admin/**` com `ROLE_ADMIN`.
- Documentação marcada como pública somente no perfil `test`; produção permanece `denyAll()`/desligada.
- Renovação descrita com as propriedades reais: `api.security.refresh.expiration-days=30` e validação de `tipo=refresh`, `ver` e `gen`; a propriedade `window-days` foi removida do texto.
- Exemplo de setup atualizado para `API_SECURITY_TOKEN_SECRET`, `API_SECURITY_TOKEN_EXPIRATION_HOURS=2` e `API_SECURITY_REFRESH_EXPIRATION_DAYS=30`.
- Instrução de Flyway substituída pela avaliação de `JPA_DDL_AUTO` (item 16.4).
- Nenhum endpoint ou propriedade foi inventado: as rotas foram conferidas em `AuthenticationController`/`SecurityConfigurations` e as propriedades em `TokenService`/`application.properties`.

### 16.4 Avaliação de `JPA_DDL_AUTO`

**(C) Valor efetivo esperado:** `spring.jpa.hibernate.ddl-auto=${JPA_DDL_AUTO:update}`; portanto, sem a variável no Render, o valor é `update`. Não existem arquivos `.sql`, Flyway ou Liquibase no repositório, nem dependências dessas ferramentas no `pom.xml`.

| Valor | Comportamento | Avaliação para produção |
|---|---|---|
| `update` | Hibernate compara entidades com o schema e cria colunas/tabelas ausentes | É o padrão atual. Não derruba dados, mas pode emitir DDL implícito no startup e esconder divergências de schema; manter por compatibilidade até validação |
| `create` | Recria o schema no startup | **Inaceitável**: perda de dados |
| `create-drop` | Recria no startup e remove no shutdown | **Inaceitável**: perda de dados (usado apenas em H2 nos testes) |
| `validate` | Apenas compara entidades com o schema e falha se houver divergência | Desejável como meta, mas **não comprovado** para o PostgreSQL de produção |

**(C) Alterações de schema que dependem de atualização automática:** não há histórico de migraçãoversionado no repositório. A documentação P1 registra duas colunas em `usuario` (`credential_version`, `refresh_generation`) introduzidas sem Flyway/Liquibase; o código as trata como `0` quando nulas. Isso indica que o schema existente pode ter sido atualizado por `update`, mas **não prova** que o banco de produção tenha as colunas, tipos e restrições esperados.

**(M) Compatibilidade com `validate`:** não foi verificada. Não houve acesso ao PostgreSQL de produção, dump de schema nem execução de Hibernate com `ddl-auto=validate` contra um clone do banco real. Um teste com H2 criado pelo próprio Hibernate provaria apenas coerência interna das entidades, não compatibilidade com o schema legado.

**(M) Recomendação/decisão pendente:** manter `JPA_DDL_AUTO=update` até que o dono do ambiente faça, em janela autorizada: (1) dump **somente do schema** da produção; (2) comparação com as entidades (tabelas/colunas/chaves/nulabilidade); (3) execução de `JPA_DDL_AUTO=validate` num clone/staging; (4) correção explícita de divergências antes de trocar o valor no Render. Não foi feita alteração automática de produção.

### 16.5 Testes executados no fechamento

| Comando | Resultado |
|---|---|
| `mvn -o -ntp -Dtest=ConfiguracaoProducaoIntegrationTest,HstsHabilitadoIntegrationTest test` | **7 testes, 0 falhas, 0 erros, 0 pulados — BUILD SUCCESS** |
| `mvn -o -ntp -DFORWARD_HEADERS_STRATEGY=native -Dtest=HstsHabilitadoIntegrationTest test` | **2 testes, 0 falhas, 0 erros, 0 pulados — BUILD SUCCESS** (contexto sobe com a estratégia `native` e listas vazias; não implica confiar em headers reais) |
| `mvn -o -ntp test` | **254 testes, 0 falhas, 0 erros, 0 pulados — BUILD SUCCESS** (253 da P4 + 1 novo) |
| `mvn -o -ntp -DskipTests package` | **BUILD SUCCESS** (jar repackaged) |

### 16.6 Arquivos alterados no P4-FINAL

| Arquivo | Alteração |
|---|---|
| `infra/security/SecurityConfigurations.java` | HSTS sem `includeSubDomains` e sem preload |
| `src/main/resources/application.properties` | opções explícitas e desligadas de forwarded headers (`FORWARD_HEADERS_STRATEGY`, `FORWARD_HEADERS_TRUSTED_PROXIES`, `FORWARD_HEADERS_INTERNAL_PROXIES`) |
| `src/main/resources/application.properties.example` | mesmo modelo seguro, com aviso contra `framework` |
| `integration/HstsHabilitadoIntegrationTest.java` | valida `max-age`, ausência de subdomínios/preload e ausência de HSTS sem HTTPS |
| `integration/ConfiguracaoProducaoIntegrationTest.java` | valida padrão `none` e allowlist vazia de proxy |
| `README.md` | rotas de auth, refresh, nomes de variáveis e schema corrigidos |
| `docs/SEGURANCA-AUDITORIA.md` | seções 15 e 16 atualizadas |

### 16.7 Riscos residuais e pendências manuais

1. **(M) HSTS não ativado:** depende de confirmar TLS/domínio e do comportamento real dos `X-Forwarded-*` no Render (checklist 16.1).
2. **(M) Proxy não habilitado:** `FORWARD_HEADERS_STRATEGY=none` e allowlist vazia são seguros, mas impedem que `isSecure()` reflita o TLS terminado no load balancer; ativar sem validar o peer pode confiar em headers spoofados.
3. **(M) `ddl-auto=validate` não comprovado:** depende de dump/clone do schema e decisão do dono do banco (16.4).
4. **(C/M) CORS depende do domínio real:** a origem oficial foi informada pelo dono do projeto, mas não foi testada contra uma requisição real ao frontend em produção.
5. **(C) Limite conhecido do SCA:** continua valendo a limitação 15.8 do OWASP Dependency-Check; nenhuma nova busca de CVE foi necessária nesta etapa.
6. **(C) Documentação do teste:** o perfil `test` continua com Swagger público para preservar testes antigos; deve nunca ser usado em deploy.

Nenhuma credencial real foi lida, logada ou reproduzida. Nenhum commit, push, deploy ou alteração no frontend Angular foi realizado. As modificações preexistentes nos repositórios foram preservadas.
