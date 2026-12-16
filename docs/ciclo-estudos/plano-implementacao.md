# Ciclo de Estudos — plano de execução P2

## Estado e limites

**Estado atual (2026-12-16): P2 COMPLETED por decisão final do supervisor**, P2.4 APPROVED sobre `fd1b91ebb2e7682f547f7cffe39de032c03d757b`. Adoção produtiva **BLOCKED**. O [encerramento abaixo](#encerramento-final-p2--aprovação-do-supervisor-2026-12-16) substitui os estados pendentes das seções históricas; não elimina sua proveniência nem autoriza P3.

Preparação documental P2.0 em 2026-12-08, sobre `docs/study-cycle-p1.1`, HEAD `2809a7ad5ebeb42ee51d5888605feafe94332b7b`; árvore inicialmente limpa. Ratificações registradas no [histórico](historico/DECISOES_E_HISTORICO.md#p20--ratificação-humana-e-preparação-2026-12-08). Este plano é uma proposta de engenharia para as fases seguintes, não autorização de execução. P2.0 foi aprovada pelo supervisor na diretiva P2.1.1; este parágrafo registra a preparação original, sem implementação de negócio. O estado posterior da infraestrutura está em P2.1.2 abaixo.

Escopo inicial autorizado: documentação e inspeção local. A diretiva posterior `DOCUMENTATION_FINALIZATION / P2.0` autoriza commit e push exclusivamente dos quatro documentos indicados, para revisão independente. Permanecem vedados Java, migrations executáveis, instalação, configuração de sistema, conexões de produção, frontend, merge e deploy. Cada fase exige autorização explícita e revisão independente antes de conclusão. Regras: [modelagem](modelagem.md), [contrato](api-contract.md); não se aprovam outras decisões de produto.

## Evidência do backend e ambiente — levantamento P2.0

Caminhos de código abaixo são relativos à raiz. Versões gerenciadas foram lidas do BOM local `org.springframework.boot:spring-boot-dependencies:4.0.10`, não de um processo em execução.

| Item | Evidência observada e limite |
|---|---|
| Java | `java -version`: OpenJDK 25.0.5.1 padrão; `/usr/lib/jvm/java-21-openjdk/bin/java -version`: 21.0.13.1 disponível; `pom.xml` exige 21. Usar 21 explicitamente nas futuras validações. |
| Maven | `mvn -version`: comando ausente do PATH. Wrapper `mvnw`/`mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties`: wrapper 3.3.4, distribuição 3.9.14; binário já em cache confirmou Maven 3.9.14. Nenhum download executado. |
| Dependências | `pom.xml`: Boot 4.0.10; BOM gerencia Hibernate 7.2.25.Final e JDBC PostgreSQL 42.7.14. README anuncia 4.0.5: divergência documental, não versão efetiva. Não foi executada resolução completa do grafo. |
| Flyway/Testcontainers | Ausentes do POM. BOM gerencia Flyway 11.14.1 e Testcontainers 2.0.5, o que não significa integração instalada. Validar módulos e versões em P2.1. |
| Testes | POM: starters de teste JPA, REST client, Security e MVC; H2 test scope; JUnit/Mockito usados nas suítes. `src/test/java/com/eranitor/tcc/`: services, controller, infra/security, integration e `TccApplicationTests`. Há testes de autenticação, ownership, identidade, indisponibilidade, rate limit e idempotência. |
| Convenções Maven | CONTRIBUTING: `mvn test`, seleção `-Dtest=...`, `mvn verify`; POM não configura Failsafe nem JaCoCo. `verify` não prova uma suíte PostgreSQL separada nem cobertura. Futuras classes `*IT` exigem binding explícito, ou nomes aceitos pelo Surefire. |
| Perfis | Único perfil versionado encontrado: `src/test/resources/application-test.properties`, H2/create-drop, open-in-view desativado. Integrações existentes usam perfil test; `TccApplicationTests` também declara `@ActiveProfiles("test")`. Conferir overrides de configuração antes de execução geral. Não há perfil PostgreSQL de integração versionado. |
| Configuração | `src/main/resources/application.properties` local não versionado: datasource e segurança por configuração externa; ddl-auto parametrizado com default update. README/CONTRIBUTING têm instruções de setup que não comprovam um perfil dev disponível/ativado. Valores operacionais omitidos. |
| Containers | Docker CLI 29.10.1 presente; `docker info` falhou por permissão no socket. Daemon funcional e compatibilidade Testcontainers não comprovados. Podman ausente do PATH. Nenhuma alteração de permissão realizada. |
| PostgreSQL local | `psql`, `postgres`, `pg_dump`, `pg_restore` ausentes do PATH; isso não prova ausência em outras instalações. Não houve conexão a banco. |
| Persistência | `entity/*.java`: oito entidades existentes, identidade IDENTITY, nomes legados explícitos e relações JPA. `Materia.java`: `idmateria`, `usuario_idusuario`, dificuldade; não tem conteúdo/peso. Isso é evidência Java, não inventário SQL. |
| Repositories/services | `repository/MateriaRepository.java`: JpaRepository, consultas derivadas escopadas por usuário; `services/MateriaService.java`: CRUD e ownership; injeção de campos frequente. Há `jakarta.transaction.Transactional` em MetaService e Spring Transactional/REQUIRES_NEW em UsuarioService; não há infraestrutura específica de retry do ciclo. |
| Segurança | `infra/security/SecurityConfigurations.java`: JWT stateless, demais rotas autenticadas, filtros de rate limit/idempotência. `OwnershipService.java` fornece ID estável autenticado e verifica dono com 403. Ciclos usarão identidade, mas consultas escopadas com 404 conforme D-S4. |
| Erros/mappers | `dto/ErrorResponseDTO.java`: status/message/timestamp/errors, NON_NULL; ainda sem code/details. `infra/exception/GlobalExceptionHandler.java`: handlers globais, inclusive transientes como 503. `mapper/MateriaMapper.java`: ModelMapper; ciclos exigem mapper explícito pelo contrato §6.3. |

Não se executou aplicação, build ou suíte nesta inspeção: evita boot com datasource local e não instala dependências. Inspeção de versões e arquivos não é teste comportamental.

## Baseline e compatibilidade

Separar três evidências:

1. **Inferência Java:** oito entidades (`Usuario`, `Materia`, `Topico`, `Tarefa`, `TempoEstudo`, `Agenda`, `Desempenho`, `JwtIdentidadeEmail`). Anotações não reproduzem necessariamente constraints, índices, defaults, funções, extensões, ACLs ou drift acumulado por update.
2. **Histórico:** [extrato 0.7](historico/ERANITOR_FASE_0.7_ETAPA_1_RELATORIO_VALIDACAO.md) registra reprodução PostgreSQL 17, ACLs e rollback. Não inclui um baseline SQL integral/restaurável no repositório nem comprova o ambiente atual. Nenhum SQL versionado ou diretório db/migration encontrado.
3. **Schema vivo verificado nesta fase:** nenhum. Não houve conexão; V1 ainda não pode ser considerada validada.

Procedimento futuro seguro, somente após autorização de P2.1:

- Obter export de schema sanitizado autorizado ou baseline histórico completo com proveniência; remover identidades operacionais e segredos, sem descartar diferenças estruturais relevantes. Não extrair produção nesta preparação.
- Inventariar tabelas/colunas/tipos, sequences/identities, PK/FK/unique/check, índices parciais, funções/triggers, extensões, owners e ACLs/default privileges. Comparar nomes e tipos com todas as entidades, inclusive `jwt_identidade_email`.
- Derivar V1 do inventário revisado e reproduzi-la em PostgreSQL 17 descartável vazio, com papel de migração separado. Comparar catálogo normalizado ao export; documentar divergências, não as encobrir com Hibernate update.
- Integrar Flyway (core e suporte PostgreSQL compatíveis com BOM; runner/plugin fora do boot) e testar validate/checksums, banco vazio e adoção de banco preexistente clonado. `baseline` marca uma versão sem executar V1: exige prova de equivalência anterior. Não usar baselineOnMigrate automático para aceitar schema desconhecido.
- Ensaiar backup e restore integral em outro banco descartável; conferir objetos, integridade, sequences e ACLs efetivas. Export só de schema não demonstra recuperação de dados. Validar com papel runtime real, sem superuser, inclusive memberships, herança, PUBLIC e acesso público.
- Só depois propor mudança de ddl-auto para validate e migrations fora do boot (D-F2/F3). Impedir auto-DDL e Flyway automático no runtime; startup deve falhar em drift conhecido.

PostgreSQL 17 é alvo obrigatório D-F4. Identidade, coluna gerada STORED, JSONB, índices parciais, FKs compostas e constraint triggers diferidos precisam de prova nessa versão. A presença do JDBC/BOM não comprova funcionamento conjunto. P2.1 deve conferir documentação oficial das versões escolhidas e executar smoke JDBC/Flyway/Hibernate em PostgreSQL 17 antes de aprovar compatibilidade.

## Roadmap vigente — consolidação autorizada P2.1

O supervisor aprovou P2.1.2 e resolveu B-13–B-16 sobre o commit `67351d3cc3b4b39ee0a008978d5841710440635e`. A diretiva `CONSOLIDATED_IMPLEMENTATION` substitui **as etapas restantes** pelas quatro fases abaixo. Os registros e a tabela anterior ficam preservados como proveniência histórica, sem autorizar sua execução em paralelo. Cada fase mantém testes incrementais e validação independente; publicação não significa conclusão aprovada.

| Fase vigente | Dependências | Entrega / aceite incremental | Testes obrigatórios |
|---|---|---|---|
| P2.1 Persistência | Infraestrutura P2.1.2 aprovada; V1 depende de evidência estrutural autoritativa | V2 tabelas/constraints/índices; V3 integridade e B-01–B-08; V4 privilégios. Sem V1, validar isoladamente contra fixture provisória de teste, sem declarar equivalência | PostgreSQL 17: FKs/dono, índices parciais, limite concorrente, READ COMMITTED, invariantes diferidas, selagem, histórico, SET NULL, arquivo, rollback e ACLs. Com V1: banco vazio, equivalência de catálogo, Hibernate validate, restore/ACLs efetivas |
| P2.2 Domínio e aplicação transacional | Persistência validada; baseline necessário para integração JPA completa | Cinco entidades/repositories; motor Java puro com racionais exatos/ordenação; serviços e retries. Entregas pequenas conforme modelagem §§7–9 | Mapeamentos/coluna gerada/SQL compatível com ACL; alocação exata e empates; concorrência/idempotência/sucessora/arquivo fiel; rollback e retries em nova transação |
| P2.3 REST e segurança | P2.2 aprovada | DTOs/mappers/controlador; erros globais compatíveis; integração JWT/ownership e exclusões | Contrato REST, 401/404, validação 40/41, A-8, idempotência e regressão de autenticação/exclusão |
| P2.4 Validação final | P2.1–P2.3 aprovadas e gates de baseline resolvidos | Auditoria independente backend e rastreio das decisões; nenhuma autorização de deploy implícita | Regressão completa e PostgreSQL real, cenários concorrentes, catálogo/Hibernate/restore/ACL e gates de produção |

### Roadmap original — registro histórico P2.0 (substituído)


Cada linha é uma fase; subdividir entregas em alterações pequenas antes de codificar. Testes acompanham cada etapa; P2.8 consolida evidências, não inaugura testes. Todas dependem de autorização humana específica e validação independente.

| Fase | Dependência | Entrega e critério de aceite | Testes obrigatórios |
|---|---|---|---|
| P2.0 Preparação | HEAD esperado | Ratificações, inspeção, este plano e bloqueios revisados independentemente | Diff apenas documental; coerência entre tabelas, checklists, histórico e fontes |
| P2.1 Flyway e V1 | P2.0 validada; ambiente descartável autorizado | Primeiro runner separado e perfil de integração; depois V1 com equivalência demonstrada e restore comprovado | Banco vazio e clone sanitizado; checksum/drift; baseline explícito; restore; JDBC/ORM PG17 |
| P2.2 Schema | P2.1 | V2 tabelas/constraints, V3 triggers/B-07, V4 ACLs em incrementos separados, conforme modelagem §10 | Matriz §12.1: FKs, limite 40/41 concorrente, commit diferido, selagem irreversível, anexos negados, runtime sem privilégios indevidos |
| P2.3 JPA | P2.2 | Cinco entidades e repositories, primeiro raiz/vínculos, depois snapshots/sessões; validate sem DDL | IDs, JSONB, instantes, numeric escala 6, coluna gerada, locks, SQL emitido compatível com ACL; commit real |
| P2.4 Motor puro | P2.0 e regras ratificadas; integração depende P2.3 | Razões exatas, alocação por regime e ordenação em alterações separadas; nenhuma dependência Spring/JPA | Modelagem §7 e §12.2: soma exata, Hamilton no excedente, teto, empates D-D3, N=M, déficit nominal, BigInteger além de long, round-robin |
| P2.5 Serviços | P2.3/P2.4 | Criar; substituir configuração; concluir/sucessora; arquivar; ler histórico em incrementos separados, conforme §9 | Rollback integral, geração/selagem, última sessão concorrente, replays pós-arquivo, snapshot final fiel, retries em nova transação, leitura coerente |
| P2.6 REST | P2.5 | DTOs/mapper explícito, controller, extensão global de erros A-4 preservando compatibilidade | MockMvc contrato §5–7, 40/41, códigos/details/errors, nulos semânticos, paginação, A-8 inclusive legado sem execuções |
| P2.7 Segurança | P2.6 | Integração com JWT/ID estável, filtros e exclusão de matéria; nenhum bypass de ownership | 401, 404 uniforme entre donos, payload sem usuarioId, idempotência sem chave, ACL real, regressão de auth e exclusão |
| P2.8 Auditoria | P2.1–P2.7 | Revisão independente final backend, regressão e rastreio das decisões; pendências explícitas | Todas as suítes anteriores, PG17 real, concorrência repetível, restore/ACL e ausência de regressão; registrar falhas, sem declarar deploy |

## Estrutura proposta (nenhum arquivo Java criado)

Base `src/main/java/com/eranitor/tcc/`, preservando os pacotes por camada atuais. Nomes auxiliares são proposta de engenharia, não nova decisão de produto.

| Caminho proposto | Responsabilidade |
|---|---|
| `entity/Ciclo.java` | Raiz, configuração, época, arquivo JSONB; sem cascade de exclusão histórica |
| `entity/CicloMateria.java` | Vínculos ordenados e mesmo dono; peso gerado somente leitura |
| `entity/ExecucaoCiclo.java` | Snapshots de versão/N/época, status e marcador interno de selagem B-07 |
| `entity/ExecucaoMateria.java` | Snapshot de todas as matérias, inclusive zero sessões, referência original anulável |
| `entity/SessaoCiclo.java` | Ordem, execução/snapshot, duração fixa e conclusão monotônica |
| `repository/{Ciclo,CicloMateria,ExecucaoCiclo,ExecucaoMateria,SessaoCiclo}Repository.java` | Cinco interfaces, consultas escopadas, locks na ordem §6.1, projeções históricas/paginadas e agregações exatas |
| `domain/ciclo/Racional.java` | Par BigInteger numerador/denominador positivo; operações e comparação exatas, sem produto primitivo intermediário |
| `domain/ciclo/AlocadorCiclo.java` | Entradas/saídas imutáveis Java, q/p e contagens; n/S em BigInteger; regimes M-1, sem Spring/JPA |
| `domain/ciclo/OrdenadorSessoes.java` | Round-robin M-4 sobre saldos copiados, sem alterar contagens do resultado |
| `services/CicloService.java` | Fachada/retry fora da transação; sucesso somente após commit; limite de tentativas da modelagem §6.1 |
| `services/CicloTransacionalService.java` | Unidade transacional separada para evitar self-invocation; READ COMMITTED e locks; geração/sucessora/arquivo atômicos |
| `services/CicloConsultaService.java` | Consultas coerentes em uma instrução conforme contrato §3.3 e histórico escopado |
| `dto/ciclo/*DTO.java` | Requests/respostas enumerados no contrato §6, incluindo configuração arquivada; sem receber dono |
| `mapper/CicloMapper.java` | Conversão explícita, snapshots e nulos semânticos; arredondar somente ao persistir meta, não na serialização |
| `controller/CicloController.java` | Endpoints do contrato; validação e identidade obtida via OwnershipService |
| `infra/exception/CicloException.java` e handler existente | Catálogo de erros do módulo; extensão aditiva do ErrorResponseDTO, sem alterar 403 dos demais módulos |
| Segurança existente | Reutilizar identidade JWT estável e cadeia autenticada; verificar IdempotencyFilter, sem depender dele para efeito único |
| `src/test/java/com/eranitor/tcc/domain/ciclo/*Test.java` | Testes puros de razão, alocação e ordenação |
| `src/test/java/com/eranitor/tcc/{repository,services,controller}/*Ciclo*Test.java` | Mappings/queries, orquestração e MockMvc |
| `src/test/java/com/eranitor/tcc/integration/*Ciclo*Test.java` | PG17, migrations, SQL direto, ACLs, commits, concorrência e segurança |
| `src/test/resources/application-ciclo-integration.properties` | Proposta de perfil isolado; dados de conexão injetados pelo harness autorizado, sem segredos versionados |

Reuso avaliado: identidade de OwnershipService, convenção JpaRepository e infraestrutura de erros; ModelMapper não atende snapshots com nulos semânticos. `MetaService.sugerirDistribuicao` usa dificuldade isolada, Hamilton sobre todas as horas, limites até 168, desempate por ID e ordenação por nome, sem época; conflita com M-1/M-4/D-D3 e não será reutilizado (DIV-04).

## Ambiente de testes e alternativas

D-F4 exige unitários sem banco, web MockMvc e integração Testcontainers PostgreSQL 17. O Docker negado e dependências ausentes impedem declarar prontidão. Não instalar nem alterar permissões nesta fase. Validar futuramente daemon/API compatível, imagem PG17 e suporte de Testcontainers 2.0.5 antes da execução.

Se Testcontainers continuar indisponível: executor CI com runtime compatível preserva D-F4 e oferece isolamento, mas exige job autorizado; PostgreSQL 17 descartável provisionado externamente permite validar SQL/ACL e concorrência, mas exige limpeza, isolamento e autorização explícita de desvio do harness; servidor PG17 local dedicado tem menor custo de inicialização, com maior risco de estado residual e configuração manual. Nenhuma alternativa é adotada automaticamente. H2 existente pode cobrir regressões legadas; não substitui testes PostgreSQL de triggers, locks, ACLs ou migrations.

## Registro de riscos de engenharia

| ID / gravidade | Evidência e fase afetada | Mitigação / validação pendente |
|---|---|---|
| R1 Alta — ErrorResponseDTO global | DTO/handler e construtores em controllers/filtros; P2.6–7 | Manter assinaturas/campos anteriores, incluir code/details e testes JSON NON_NULL com serializer atual; regressão de auth e erros existentes |
| R2 Alta — autenticação/ownership | OwnershipService lança 403; D-S4 exige 404; P2.5–7 | Obter apenas ID estável, escopar queries antes de carregar recurso; testes cruzados entre usuários e identidade alterada |
| R3 Alta — flush Hibernate | D-N5 substitui lista com unique de ordem; sucessora usa unique parcial; P2.3–5 | Validar ordem SQL: deletar/flush antes de reinserir, encerrar/flush antes da sucessora; selar em comando isolado após filhos |
| R4 Alta — triggers diferidos | Modelagem §4.5/§12.1; erro pode surgir só no commit; P2.2–5 | Commit real e nova conexão para resultado; nunca tratar rollback automático de teste como prova de constraint |
| R5 Alta — retry | Handler atual trata transientes como 503; 23505 aborta transação; P2.5–7 | Classificar SQLSTATE, rollback completo, nova transação fora do proxy, revalidar dono/estado; 40001/40P01 até duas repetições, esgotamento 409; conflito conhecido relido após rollback |
| R6 Alta — colunas geradas | Peso STORED e selagem isolada B-07; P2.3 | Peso insertable/updatable false e leitura correta; impedir UPDATE amplo pelo dirty checking; testar SQL real e campos imutáveis |
| R7 Alta — privilégios por coluna | Modelagem §10.4, update padrão ORM pode incluir colunas proibidas; P2.2–5 | Operações SQL estreitas ou mapeamento comprovado; ensaio com papel runtime sem owner/superuser e ACLs efetivas, inclusive marcador B-07 |
| R8 Alta — exclusão de matéria/conta | MateriaService.deleteMateria usa deleteById; UsuarioController/Service sem fluxo de expurgo aprovado; P2.2/7 | RESTRICT no vínculo/usuário, 409 matéria em ciclo, SET NULL estreito no snapshot; não inventar expurgo/anonimização |
| R9 Alta — retenção histórica | Terminalidade e FK de usuário; política de expurgo permanece pendente; P2.2/7–8 | Preservar histórico, sem prazo inventado; decisão humana específica se exclusão de conta for requerida |
| R10 Crítica — V1 incorreta | Schema Java, extrato histórico e banco vivo não equivalentes; P2.1 | Inventário sanitizado completo, diff catálogo, clone/restore e revisão independente; sem baseline automático |
| R11 Alta — diferenças de ambiente | Java padrão 25, alvo 21, H2, Docker negado; P2.1–8 | Fixar JDK21 no executor e PG17 real; verificar BOM/runtime, não aprovar por H2 |
| R12 Alta — backup/ACL | Extrato 0.7 deixa restore pendente; P2.1–2/8 | Backup restaurado integralmente e permissões conferidas com identidades efetivas; evidência sensível fora do repo |
| R13 Média — payload/consistência | Contrato §3.3 mantém orçamento de bytes sem aprovação e leitura em uma instrução; P2.5–6 | Testar cardinalidade ratificada sem prometer 64 KB universal; medir tamanho sem criar novo teto de produto |

## Gates e pendências

- [x] Branch/HEAD e árvore inicial conferidos; seis ratificações registradas, sem alterar proveniência histórica.
- [x] Validação independente P2.0 aprovada pelo supervisor na diretiva P2.1.1; a aprovação não valida runtime nem baseline.
- [x] Autorização recortada para preflight P2.1.1 e infraestrutura P2.1.2; demais entregas P2.1 e fases seguintes não autorizadas automaticamente.
- [x] Ambiente PostgreSQL 17 descartável e harness autorizados, JDK21 e dependências validados no smoke P2.1.2; não comprova o schema Eranitor.
- [ ] Baseline integral sanitizado, equivalência V1, backup restaurável e ACLs demonstrados.
- [ ] Resolver detalhes de mapping/flush/selagem e runner Flyway em revisão de engenharia P2.1–3.

Produção permanece proibida nesta preparação. Mesmo após implementação, qualquer operação de produção exige autorização própria, backup/restore demonstrado, diff de schema/ACL revisado, papéis separados, conexão direta de migração, migrations fora do boot e estratégia de recuperação ensaiada. Aprovação de regra, implementação e resultado de teste devem permanecer estados separados.

**Registro histórico da validação documental P2.0, anterior à aprovação do supervisor:** `git diff --check` passou; conferência automatizada dos destinos de links locais, pares de cercas Markdown, status M-1/M-2/M-4/M-5 e checklists passou. Diff restrito aos três documentos canônicos e a este plano novo; HEAD preservado. Essas verificações foram feitas pelo autor e não substituíam a validação independente então pendente. Naquela inspeção, a consulta ao daemon Docker falhou por permissão e nenhuma suíte Java/PostgreSQL foi executada.


## P2.1.1 / P2.1.2 — infraestrutura isolada (2026-12-09)

O supervisor aprovou P2.1.1 **com requisitos** B-09–B-12. Runtime e baseline continuavam não verificados naquela aprovação. P2.1.2 autoriza infraestrutura de testes, resolução Maven e PostgreSQL descartável; não autoriza negócio, V1 oficial, produção, commit/push, merge ou deploy. Branch `feature/study-cycle`, base `68f68fe4399e440cf3e13549fbfe61775450499a`; branches de origem e main preservadas.

### Implementação e fronteiras

- `pom.xml`: Enforcer exige JDK `[21,22)`; dependências Flyway e Testcontainers em **test scope**; Surefire preserva a descoberta anterior; perfil `pg-it` seleciona `*PostgresIT` com Failsafe e falha se não descobrir testes. Bindings `integration-test`/`verify` do parent foram conferidos no effective POM. Agente Mockito explícito nos forks evita self-attach bloqueado no sandbox, sem trocar versão ou desabilitar testes.
- Versões resolvidas: Boot **4.0.10**, Flyway Core/PostgreSQL **11.14.1**, JDBC PostgreSQL **42.7.14**, Testcontainers PostgreSQL/JUnit Jupiter **2.0.5**, Enforcer **3.6.3**, Surefire/Failsafe **3.5.6**, Mockito **5.20.0**, JDK **21.0.13.1**, wrapper Maven **3.9.14**. As coordenadas novas 2.x são `testcontainers-postgresql` e `testcontainers-junit-jupiter`; imports conferidos nos JARs resolvidos. Sem alteração das versões gerenciadas.
- **B-09** — `scripts/safe-migrations.py`: somente `info`, `validate`, `migrate`; autorização explícita em arquivo efêmero privado `0600`, com expiração e identidade do container. Exige URL exata de loopback, porta dinâmica autorizada, database sintético, papel migrador e credenciais presentes; rejeita todos os parâmetros JDBC. Reconfere identidade/label/imagem/porta no Docker local antes de conectar. Rejeita configurações JVM/Maven/Flyway/Spring herdadas e arquivos de configuração relevantes; usa POM temporário fixo, `.mvn` local vazio, `MAVEN_BASEDIR` fixo, sem mavenrc e settings global/usuário substituídos. Não repassa argumentos Maven arbitrários nem saída Maven/Flyway potencialmente sensível. As flags são `baselineOnMigrate=false`, `cleanDisabled=true`, `validateOnMigrate=true`.
- O perfil manual `db-migrations` não tem executions e aponta **somente** para o smoke desta fase. **O perfil sozinho não é uma fronteira de segurança**: chamada Maven direta pode aceitar overrides; a via controlada é o script. O mecanismo protege contra herança/configuração acidental; não contra um operador que altere código, executáveis, cache Maven ou controle o Docker. Não é um runner de produção.
- **B-10** — `src/test/java/com/eranitor/tcc/testinfra/`: um EnvironmentPostProcessor de teste impõe localização de config versionada antes de ConfigData/imports. Um initializer Boot e um customizer TestContext verificam o estado final antes dos beans, inclusive chamadas diretas a SpringApplication. Rejeitam imports indexados antes de ConfigData, fontes não enumeráveis desconhecidas, URLs externas, JNDI, caminhos Hikari/JPA alternativos e overrides de ambiente/JVM. H2 aceita somente URL em memória estrita, driver/dialeto e credenciais de teste; PostgreSQL exige a autorização criada pelo harness. Os recursos e registros Spring ficam exclusivamente em `src/test`.
- **B-11** — `PostgresHarness`: `postgres:17.7-bookworm` oficial, credenciais efêmeras, porta dinâmica, tmpfs sem dados do host e reuse desativado. Bloqueia seletores Docker remotos; verifica identidade antes da readiness JDBC e antes dos acessos seguintes. Bootstrap local cria papéis migrador/runtime distintos, ambos sem superuser; Flyway roda explicitamente antes do contexto mínimo. `DynamicPropertySource` fornece apenas o datasource runtime autorizado. Cleanup remove autorização e container e exige inspeção independente com NotFound; falha de remoção não passa silenciosamente. Ryuk permanece habilitado.
- **B-12** — `src/test/resources/db/smoke/V1__synthetic_probe.sql` cria somente a tabela sintética `smoke.probe` e grants de teste. **Não é V1 do Eranitor**, não foi derivado das entidades e não está em `src/main/resources/db/migration`. O contexto Spring mínimo não carrega `TccApplication`, entidades ou Hibernate contra schema incompleto. `ddl-auto=validate` da aplicação completa segue adiado até existir o schema anterior validado.

### Execução reproduzível

Pré-requisitos: JDK21 no caminho indicado, Python3 com biblioteca padrão, Maven Wrapper, Docker local autorizado e acesso aos repositórios para dependências/imagens ainda não armazenadas. Não fornecer variáveis Spring/Flyway/overrides JVM/Maven à execução isolada. O runner intencionalmente rejeita ambiente contaminado. Nesta fase ele fixa o caminho Linux do JDK21 e o socket `/var/run/docker.sock`; não oferece suporte portátil a outros layouts/endpoints.

```bash
# Regressão H2 e build normal: não inicia PostgreSQL nem executa migrations.
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -B package
# Regressão + PostgreSQL/Flyway/ACLs: no Codex, requer aprovação específica de acesso ao Docker do host.
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -B -Ppg-it verify
# Evidência de modelo/dependências, arquivos somente no target ignorado.
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -B -Ppg-it help:effective-pom -Doutput=target/p2-effective-pom.xml
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -B dependency:tree -DoutputFile=target/p2-dependency-tree.txt
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -B dependency:build-classpath -DincludeScope=runtime -Dmdep.outputFile=target/p2-runtime-classpath.txt
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s scripts/tests -v
```

O harness invoca o script com `--authorization ARQUIVO_EFEMERO --authorize-disposable --goal validate` e depois `migrate`. O arquivo só é válido enquanto o container identificado existir, expira em dez minutos e é removido no cleanup. Não persistir nem versionar seu conteúdo; não passar credenciais em argumentos. Não usar o perfil Maven direto como substituto da autorização. Nenhum `clean` ou `baseline` é exposto.

### Evidência e revisão

As primeiras tentativas tiveram falhas explícitas: instrumentação Mockito no sandbox, DNS dos repositórios Maven/Docker, duas inicializações PostgreSQL interrompidas antes dos testes, e um teste do runner que rejeitou variáveis exportadas pelo próprio Maven. As causas foram isoladas; nenhuma versão foi trocada, Ryuk não foi desabilitado e nenhum teste foi marcado skip. A chamada autorizada pelo harness agora entrega ambiente mínimo; a rejeição de configurações externas continua testada.

A revisão independente encontrou e verificou a correção de: bypass por SpringApplication direto, fonte não enumerável, herança de `.mvn` ancestral e cleanup Docker silencioso. A conferência final também adicionou reprodução e correção de imports indexados antes de ConfigData. Testes de reprodução falharam antes das correções e passaram depois; a revisão estática independente não substitui a execução.

Resultado final de execução: **build `verify` aprovado com JDK21**. Surefire executou **271 testes** (254 anteriores + 17 de infraestrutura), Failsafe executou **7 testes PostgreSQL**; ambos com **0 falhas, 0 erros e 0 skips**. Os 13 testes Python do runner passaram também, chamados por um dos testes Java e diretamente. Fonte dos totais: log da execução final `target/p2-final-verify.log`; relatórios antigos de tentativas focadas em Surefire não devem ser somados ao resultado final.

PostgreSQL confirmou **17.7 (Debian 17.7-3.pgdg12+1)** via JDBC; imagem oficial obtida com digest `postgres@sha256:86e0b703649d7a792bd9243ee28afc9d8f7c6b2b5638077c9d6882d4d472bbfd`. Os sete testes demonstraram: conectividade/versão, Flyway explícito e schema history, validate, migrate repetido sem duplicação, migrador distinto sem superuser, DML runtime permitido, DDL runtime negado, rollback, runner controlado e rejeição de ambiente contaminado, além do contexto Spring mínimo com propriedades dinâmicas. Cleanup foi conferido independentemente após cada harness; a consulta final do host não encontrou containers com a label smoke. A falha anterior do runner também percorreu cleanup sem ocultar a falha do teste.

O Enforcer aceitou JDK21 durante o build e rejeitou JDK25 no teste negativo com `[21,22)`. Effective POM e dependency tree foram gerados; os bindings Failsafe e as versões/scopes foram inspecionados. O classpath runtime resolvido e o JAR empacotado não contêm Flyway/Testcontainers; o JAR também não contém classes testinfra, smoke SQL, configs/registro Spring de teste ou logback-test. O build normal `package` passou sem iniciar migrations; `pg-it` somente executa migrations dentro do setup explícito dos testes. As falhas de DNS anteriores foram transitórias e superadas, sem mudança de sistema. A limitação de acesso ao Docker **dentro do sandbox** permanece; as execuções de container foram aprovadas individualmente e realizadas pelo usuário normal fora dele. Baseline V1, equivalência de schema, backup restaurado, ACLs do ambiente existente e autorização de produção continuam pendentes. ACLs de smoke demonstram apenas os papéis do schema sintético. Não houve conexão a produção nem migration oficial; ao encerrar a implementação, a publicação ainda aguardava autorização. P2.1.2 pode ser submetida à revisão de encerramento; não foi declarada concluída automaticamente nem avançou para outra fase.


### Publicação para auditoria independente

A diretiva humana `IMPLEMENTATION_PUBLICATION / P2.1.2` autorizou commit e push exclusivamente dos 17 arquivos desta entrega (14 novos e 3 modificados). Os resultados reportados receberam avaliação favorável; a auditoria independente integral do código permanece **pendente**, e a conclusão de P2.1.2 **não foi aprovada**. As revisões pontuais de segurança registradas acima não equivalem a essa auditoria. A publicação não autoriza implementação adicional, acesso a produção, merge, deploy ou avanço automático para P2.1.3. Os logs brutos, exports Maven, artefatos e autorizações efêmeras não integram a publicação.


## Remediação dirigida B-13–B-16 — P2.1.2 (2026-12-09)

Fonte: diretiva `TARGETED_IMPLEMENTATION_REMEDIATION`, base `8aab0b305ac985ff172a0d998d12dd866b3f7e90`, branch `feature/study-cycle`. O supervisor aceitou arquitetura e escopo e condicionou o encerramento à remediação. Foram autorizados somente esses ajustes, testes descartáveis e commit/push após validação; negócio, migrations oficiais, produção, merge, deploy e avanço automático continuam proibidos. Esta seção atualiza a evidência da entrega; os números da publicação anterior acima são preservados como histórico.

| Finding | Alteração e prova executada |
|---|---|
| B-13 | O harness publica `5432/tcp` somente em `127.0.0.1`, com porta de host atribuída dinamicamente pelo Docker. A inspeção real exige mapa de portas exato, um único binding e porta autorizada, antes da readiness JDBC e dos acessos posteriores. O runner aplica a mesma restrição ao mapa inteiro. Negativos cobrem wildcard IPv4/IPv6, endereço inesperado, binding misto, porta incorreta e porta publicada adicional. As verificações reais ocorreram em todos os containers dos testes PostgreSQL. |
| B-14 | A autorização completa é revalidada imediatamente antes de iniciar Maven, depois da inspeção de identidade e da preparação temporária: expiração, campos, destino, papel e credenciais. Um relógio simulado expira a autorização durante a inspeção; o mock do subprocesso comprova que Maven não é iniciado. Configurações herdadas e autorizações inválidas também são rejeitadas sem chegar ao subprocesso Maven. |
| B-15 | Os três DDLs não autorizados exigem SQLException com SQLSTATE **42501**; os testes conferem ausência das tabelas/coluna proibidas e DML autorizado ainda funcional depois das rejeições. A exceção de isolamento agora possui tipo e código próprios, `IsolationRejectedException` / `TEST_ISOLATION_REJECTED`: startup com erro não relacionado não satisfaz as asserções. Um sentinela HTTP em loopback registra **zero requisições** e um sentinela de datasource registra **zero criações** antes da rejeição. |
| B-16 | O contexto Spring usa recurso de lifecycle no Store de classe do JUnit, cujo fechamento independe de `AfterAll` ou de injeção Spring bem-sucedida. Cenários comprovam remoção do container/arquivo de autorização e revogação do permit após falha de inicialização do container, erro PostgreSQL de role duplicada (**42710**), erro Flyway por fixture ausente, falha deliberada do contexto Spring e término normal. Os cenários de startup exigem etapa e categoria de causa observadas, evitando aceitar erro genérico ou fallback como prova. Uma configuração com propriedades antigas é rejeitada após cleanup. |

Para executar a falha Spring pelo lifecycle real do JUnit sem transformar o teste externo em falha, foi adicionada apenas a dependência **test scope** `org.junit.platform:junit-platform-launcher:6.0.3`, gerenciada pelo BOM já existente. Nenhuma dependência foi atualizada. A fixture interna gera **uma falha intencional**, de tipo conferido pelo teste externo, e seu fechamento é verificado; ela não é contada como falha inesperada nem somada aos totais Maven. Permanece o contrato CloseableResource do JUnit (também AutoCloseable), depreciado na versão 6 atual, sem supressão de warnings, mudança de versão ou relaxamento do cleanup.

### Execução e resultado da remediação

Com JDK **21.0.13.1**, wrapper Maven **3.9.14**, PostgreSQL **17.7**, Flyway **11.14.1** e Testcontainers **2.0.5**, foram executados:

```bash
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s scripts/tests -q
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -B -o -Ppg-it verify
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -B -o dependency:tree -DoutputFile=target/remediation-dependency-tree.txt
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -B -o dependency:build-classpath -DincludeScope=runtime -Dmdep.outputFile=target/remediation-runtime-classpath.txt
```

O `verify` final aprovou **274 testes Surefire** (254 anteriores + 20 de isolamento/infraestrutura), **10 testes PostgreSQL Failsafe**, **0 falhas inesperadas, 0 erros e 0 skips**. Os **18 testes Python** passaram e também são invocados por um teste Java; não somá-los novamente ao total Surefire. Fonte local: `target/remediation-final-verify.log`, sem publicação do log bruto. O Docker foi acessado fora do sandbox mediante aprovação específica; a consulta final não encontrou containers smoke remanescentes. O sentinela HTTP abre somente loopback e também exige executor com permissão para sockets locais; no sandbox restrito, o primeiro ensaio foi negado por permissão e repetido no host autorizado, sem skip ou alteração de sistema.

A árvore e o classpath runtime foram conferidos e o JAR final foi inspecionado: Flyway, Testcontainers e o launcher de teste ficam fora do runtime; nenhum SQL smoke, classe testinfra, configuração/registro Spring de teste ou logback-test integra o artefato de produção. `git diff --check` e a revisão de segurança de publicação são gates antes do commit. Não publicar os arquivos `target/`, autorizações, caches ou saídas brutas.

Testes de reprodução falharam antes das correções B-13/B-14 e da checagem de porta adicional. A revisão independente do recorte identificou e verificou a correção do mapa de portas incompleto no runner e de uma asserção de falha de migration que podia aceitar falso positivo; não restaram findings concretos nessa revisão estática. Ela não substitui a ratificação de encerramento pelo supervisor.

Limites preservados: apenas Docker local/Linux/JDK no layout documentado; nenhuma proteção é prometida contra operador hostil com controle de Docker, repositório ou executáveis. Classes continuam sequenciais e os forks não são reutilizados. O schema é sintético; equivalência V1, restauração, ACLs do ambiente existente e Hibernate validate completo continuam pendentes para as etapas correspondentes. Publicação após os gates não conclui automaticamente P2.1.2 nem autoriza P2.1.3.

## P2.1 — persistência consolidada (2026-12-09–10)

**Autorização vigente:** `CONSOLIDATED_IMPLEMENTATION`, base `67351d3cc3b4b39ee0a008978d5841710440635e`, branch `feature/study-cycle`. P2.1.2 aprovada e B-13–B-16 resolvidos pelo supervisor; os registros anteriores preservam o estado de cada revisão. Persistência, testes descartáveis e publicação após validação autorizados. Não autoriza P2.2, produção, merge ou deploy.

### Baseline: limitação material

A busca em arquivos versionados, nomes no histórico Git e arquivos não versionados disponíveis não encontrou export estrutural sanitizado autorizado nem SQL completo do baseline. O [extrato 0.7](historico/ERANITOR_FASE_0.7_ETAPA_1_RELATORIO_VALIDACAO.md) comprova proveniência de ensaios, não reproduz catálogo, dados ou ACLs. Anotações JPA são inferência Java. **Nenhuma V1 oficial foi criada ou marcada como equivalente.** Não houve acesso a produção.

`src/test/resources/db/ciclo-prerequisites/prerequisites.sql` é uma fixture **provisória e exclusivamente de teste**, com duas tabelas mínimas para as chaves referenciadas (`usuario`/`materia`). Não reproduz as oito entidades legadas nem seus tipos/defaults/índices/ACLs completos. Não é uma migration versionada, não recebe versão 1 e não entra no JAR. O harness usa um schema vazio separado `ciclo_history` para o histórico desta suíte e aplica explicitamente V2–V4 no schema sintético qualificado `smoke`. Não executa `baseline` e mantém `baselineOnMigrate=false`, `cleanDisabled=true`, `validateOnMigrate=true`.

### Entregas e limites

| Arquivo | Responsabilidade / limite |
|---|---|
| `src/main/resources/db/migration/V2__study_cycle_tables.sql` | Cinco tabelas, identity, checks, peso STORED, FKs compostas, uniques e índices parciais. Adiciona a unique composta em `materia`. Depende dos nomes/estrutura legados ainda não verificados por V1. Índices de ordenação já cobertos por unique não são duplicados. |
| `src/main/resources/db/migration/V3__study_cycle_integrity.sql` | Guardas VOLATILE/READ COMMITTED, locks raiz→execução, contagem em comando separado, teto 40, arquivo diferido, selagem B-07 e três invariantes diferidas. Histórico imutável; exceção restrita à ação referencial SET NULL após exclusão da matéria. Funções SECURITY INVOKER com search_path fixo. |
| `src/main/resources/db/migration/V4__study_cycle_runtime_privileges.sql` | Revoga ACLs de tabela **e coluna**, sequences e funções do módulo de PUBLIC/papéis públicos/runtime e concede apenas a matriz §10.4. Exige inventário explícito de papéis. Rejeita papéis privilegiados/com memberships e runtime/papéis públicos proprietários do schema ou banco. Não altera ACLs de tabelas legadas nem papéis administrativos. |
| `src/test/java/com/eranitor/tcc/testinfra/PersistencePostgresIT.java` | Integração JDBC/Flyway/ACL/concorrência em PostgreSQL 17 real, com fixture declaradamente provisória; sem inicializar JPA/aplicação completa. |
| `PostgresHarness.java` existente | Reutilizado: mantém identidade, loopback dinâmico, credenciais efêmeras, tmpfs, ausência de reuse e cleanup aprovado. Extensão localizada para fixture/histórico de persistência e probe controlado de proprietário do schema. Runner Python e perfis Maven permanecem intactos. |

Representação técnica da selagem ratificada: `composicao_selada BOOLEAN NOT NULL DEFAULT false`, isoladamente `false→true`, protegida por trigger. Corrigidas no ponto canônico duas referências documentais: a FK simples de `execucao_materia` não usa `(id_execucao,ciclo_id)`; e selagem não aguardava nova ratificação. Campos legados de `Materia` permanecem. Nenhuma regra de produto foi reaberta.

V4 exige, **na mesma conexão de migração**, `eranitor.runtime_role` e `eranitor.public_roles` (array JSON explícito, inclusive `[]` quando confirmado pelo inventário). O harness define apenas papéis sintéticos; as declarações não são configuração operacional. Identificadores substituídos em `${ciclo_schema}` são configuração de migração confiável e devem ser revisados antes da execução, nunca dados da API. O inventário de papéis públicos deve incluir todos os papéis efetivos de acesso e sua herança; sua completude no ambiente existente continua um gate. A migração não pode descobrir a finalidade de um papel pelo nome. Poderes administrativos/operador que controla Docker ou artefatos continuam fora da garantia.

V2–V4 são artefatos preparados e validados independentemente, **não uma cadeia oficial executável desde banco vazio** enquanto faltar V1. O runner controlado B-09 e o perfil manual continuam restritos ao smoke; não foram ampliados para estas migrations ou produção. Flyway continua test scope e não roda no startup. Nenhum arquivo Java de produção, entidade, repository, serviço, motor ou REST foi implementado. `ddl-auto` da aplicação existente não foi alterado sem baseline; a adoção de `validate` permanece condicionada ao gate de equivalência.

### Execução reproduzível e evidência

Requer JDK21 e autorização específica do host para Docker e sentinelas loopback. Apenas o executor dos testes abre PostgreSQL descartável verificado; nenhuma URL operacional deve ser fornecida.

```bash
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s scripts/tests -q
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q -Ppg-it clean verify
# Seleção focada, sem substituir a regressão final:
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q -Ppg-it -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=PersistencePostgresIT verify
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q dependency:build-classpath -DincludeScope=runtime -Dmdep.outputFile=target/persistence-runtime-classpath.txt
```

O primeiro ensaio falhou antes dos testes: Flyway recusou schema não vazio sem histórico. A correção foi separar o schema vazio de histórico da fixture; **não** habilitar baseline automático. O teste inicial de presença das cinco tabelas passou após V2–V4. A revisão independente identificou o poder residual do dono de schema mesmo sem CREATE; V4 foi corrigida e o negativo exige SQLSTATE P0001 antes de concessões. Outros negativos exigem SQLException/SQLSTATE específico, não erros genéricos de inicialização. As disputas concorrentes observam espera real com `pg_blocking_pids`, não inferem concorrência apenas por temporização.

**Resultado final:** `clean verify` passou com JDK21: **274 testes Surefire** (254 anteriores + 20 de infraestrutura/isolamento) e **34 testes Failsafe PostgreSQL** (24 novos de persistência + 10 da infraestrutura aprovada), todos com **0 falhas, 0 erros e 0 skips**. Os **18 testes Python** passaram diretamente e também são invocados por um dos testes Java; não são somados novamente. PostgreSQL **17.7**, Flyway **11.14.1**, Testcontainers **2.0.5**, JDBC **42.7.14**, Boot **4.0.10** e Hibernate **7.2.25.Final** preservados. A execução usou aprovação específica do host; sem instalação ou mudança de permissões. Fonte local: relatórios limpos Surefire/Failsafe e saída de execução em `/tmp`, não publicados.

O classpath runtime resolvido não contém Flyway/Testcontainers/launcher JUnit. Inspeção do JAR confirmou ausência de testinfra, fixtures smoke/provisória, configs de teste e dependências de teste; contém apenas os três SQLs preparados V2–V4 em `db/migration`. Não contém V1 oficial. As migrations só foram executadas explicitamente no setup JDBC do harness; o build normal não ganhou binding de migration. O fechamento do harness exige remoção do container e autorização, e a inspeção final independente por label retornou **zero containers**. `git diff --check` passou. A revisão estática independente não encontrou bloqueio remanescente de integridade/segurança; não substitui a aprovação independente de P2.1 nem remove os gates de baseline.

Cobertura da suíte nova: dono/FKs compostas, índices únicos parciais, checks/coluna gerada, 40/41 serial e concorrente, READ COMMITTED obrigatório, pai sem filhos, composição não selada, cada invariante numérica, snapshot de zero sessões, soma arredondada sem constraint exata, selagem isolada/irreversível, anexos negados, transições terminais, conclusão monotônica, imutabilidade inclusive pelo proprietário, SET NULL em histórico aberto e arquivado (incluindo múltiplos NULLs), retenção de conta, rollback integral e arquivo sem vínculos. A disputa arquivo/INSERT cobre arquivo confirmado primeiro, INSERT confirmado primeiro com leitura da lista final e rollback do arquivo liberando o escritor. O teste SQL da captura do arquivo não substitui o futuro teste do serviço/JSON contratual.

ACLs: runtime distinto sem UPDATE amplo/DELETE histórico/TRUNCATE/DDL/disable trigger/replication override; SQLSTATE **42501**, ausência dos objetos proibidos e DML autorizado subsequente. Revogação de grants preexistentes de tabela/coluna/sequence e ausência de acesso pelo papel público sintético; configurações V4 ausentes e runtime dono do schema são rejeitados. As permissões de manipulação das duas tabelas legadas são **apenas fixture**, não proposta de ACLs legadas reais.

### Gates pendentes e próximo passo

**Bloqueio material:** obter evidência estrutural autoritativa sanitizada, com proveniência, incluindo colunas/tipos/defaults/identity, constraints/índices, funções/triggers/extensões, schemas, owners, ACLs/default ACLs/memberships e versão do catálogo. Não extrair produção nesta fase. Derivar/revisar V1 a partir dela, migrar banco vazio e comparar catálogos normalizados. Só então ensaiar Hibernate validate completo, clone preexistente, restauração de backup com dados e ACLs efetivas, inclusive privileges herdados/role ownership. Nenhum desses cenários é declarado aprovado pela fixture.

Também dependem de P2.2: mínimo/contiguidade de lista, fidelidade de snapshots, regra de concluir apenas sem pendentes, interrupção no arquivo, retry da transação inteira e consultas por dono; são responsabilidades da aplicação já definidas na modelagem. As limitações de DML direto sem pré-lock de raízes, DDL privilegiado/TRUNCATE e retry de deadlock permanecem as de §6.1. Não se promete RLS nem autorização por usuário SQL: o papel runtime é compartilhado, e o futuro serviço restringe pelo usuário autenticado.

Submeter esta entrega parcial à validação independente e solicitar a evidência de baseline. Publicação segura autorizada não conclui integralmente P2.1 e não inicia P2.2. Gates de produção permanecem fechados: equivalência V1, restore e ACL efetiva, revisão independente e autorização específica.

Fontes técnicas verificadas: PostgreSQL 17 [snapshots de funções VOLATILE](https://www.postgresql.org/docs/17/xfunc-volatility.html), [execução de triggers](https://www.postgresql.org/docs/17/trigger-definition.html) e [privilégios por coluna e objeto](https://www.postgresql.org/docs/17/sql-grant.html). A documentação embasa o desenho; os testes reais fornecem a evidência comportamental parcial.

## P2.1 — baseline autoritativa e validação consolidada (2026-12-10)

Esta seção atualiza o bloqueio da entrega `357f7b126add104bccd5da55248f5fc9a317f419`, sem apagar sua proveniência. A autorização humana `BASELINE_ACQUISITION_AND_PERSISTENCE_COMPLETION` permitiu conexão ao Supabase **exclusivamente para catálogos em transações somente leitura**, implementação de V1 e operações/testes descartáveis, commit e push. Não permitiu leitura de registros pessoais, DDL/DML/migrations de produção, restauração de backup de produção, merge, deploy ou P2.2. O roadmap vigente continua com quatro fases.

### Evidência autoritativa e escopo da equivalência

A integração Supabase executou `BEGIN ... READ ONLY` / `COMMIT`, com confirmação de `transaction_read_only=on`; a identidade do banco conectado e a versão **PostgreSQL 17.6** foram conferidas, e as **oito tabelas da aplicação foram localizadas em `public`**, sem presumir o schema. A exportação estrutural foi obtida por funções nativas `pg_catalog` compatíveis com essa versão, não pelo arquivo MySQL histórico nem por geração JPA. Não houve Flyway, Hibernate ou export de registros contra produção. Não foi necessário instalar cliente; `pg_dump`/`pg_restore` são usados somente no container descartável.

Foram coletados separadamente owners/ACLs de tabelas, sequences, schema e database, ACLs por coluna, default ACLs e memberships/atributos relevantes dos papéis. Os três arquivos brutos permanecem privados fora do repositório, em `/tmp`, com modo `0600`; não são artefatos publicados. Nenhum valor de sequence corrente, credencial, endpoint ou registro da aplicação foi exportado. Os papéis operacionais não foram reproduzidos em SQL versionado.

A evidência sanitizada versionada é `src/test/resources/db/baseline/authoritative-structure.json` (SHA-256 `0dd333e41a9a7394e6fa819754c67b0667ea79da43d9a9d6e7919ed89b529eaf`). Contém apenas as oito relações mapeadas, colunas/tipos/defaults/nullabilidade/identity, constraints validadas, índices, estado de RLS, triggers/policies e definições das oito sequences. Não contém ACLs ou owners reais. O query reproduzível `db/baseline/catalog.sql` foi reexecutado em produção **somente leitura** ao final da aquisição e confirmou que esse catálogo não mudou durante o trabalho.

Não há tipos de coluna próprios, collations explícitas diferentes da default, armazenamento especial, índices adicionais fora das constraints, triggers de aplicação ou funções próprias em `public`. As dependências estruturais dessas oito tabelas usam tipos/funções built-in; `plpgsql` é necessário para V3. Extensões gerenciadas da plataforma foram inventariadas, mas não copiadas indiscriminadamente para V1: elas não compõem a dependência estrutural dessas tabelas. A equivalência é do **catálogo da aplicação**, com normalização explícita do schema de origem/destino; não promete equivalência do cluster Supabase, configurações de locale/encoding, extensões da plataforma ou ACLs operacionais.

### Implementação e reconciliação

- `src/main/resources/db/migration/V1__authoritative_existing_schema.sql`: reproduz as oito tabelas existentes, constraints e sequences a partir da evidência. Preserva serials legados e identity `BY DEFAULT`, defaults e ações de FK reais. Não contém dados, `setval`, owners, grants operacionais ou baseline automático.
- Sete sequences legadas são **integer**, inclusive algumas usadas por PKs bigint. V1 preserva o limite observado, sem alargamento silencioso. A sequence de identity é bigint, com limite exportado como **texto** para evitar perda de precisão em JSON/JavaScript. Crescimento além do teto legado exigirá mudança futura própria, não inferência nesta fase.
- As oito classes JPA existentes foram reconciliadas e submetidas a Hibernate `validate`, usando apenas datasource autorizado do container. Defaults SQL reais de `materia`, flags de tarefas/tópicos e contadores diferem de simples inicializadores Java; `credential_version` e `refresh_generation` continuam anuláveis e sem default SQL, conforme a fonte. Nenhuma entidade de produção foi alterada.
- V2 encontra os nomes/tipos reais de `usuario`/`materia`; a unique composta continua aditiva. V3 e V4 foram revisadas contra essa base sem necessidade de mudar regras ratificadas. FKs legadas com CASCADE foram preservadas; a retenção introduzida por `ciclo.usuario_id ... RESTRICT` continua coberta pelos testes.
- A fixture provisória `db/ciclo-prerequisites/prerequisites.sql` foi removida. Os **24 testes de persistência permanecem**, agora executados sobre **V1–V4**, não sobre duas tabelas fabricadas. Ajustes de dados sintéticos atendem às colunas obrigatórias reais do legado.
- O harness aprovado foi estendido somente para iniciar aplicação/schema vazio sem o probe smoke, executar a cadeia completa, probes controlados de catálogo e backup sintético. Os testes smoke originais e seus controles de identidade/loopback/cleanup continuam independentes. Credenciais seguem geradas em runtime; fixtures de usuário usam domínio reservado `example.invalid` e senha explicitamente não autenticável.

### Adoção explícita, ACLs e restore

`BaselinePostgresIT` testa V1 em schema vazio, comparação de catálogo antes de V2, V2–V4, history/checksums e migrate repetido sem reaplicação. A adoção reproduz um schema equivalente em banco descartável **sem histórico Flyway**, exige comparação bem-sucedida e só então chama `baselineVersion("1").baseline()` explicitamente; depois aplica V2–V4. Default alterado ou FK/sequence referenciando outro schema são rejeitados antes de marcar o histórico. Não foi testada nem executada adoção do banco de produção. `baselineOnMigrate` permanece false.

A revisão adversarial encontrou uma falha no comparador inicial, que removia simultaneamente `public.` e `smoke.` e poderia esconder referência ao schema errado. Um teste negativo reproduziu a aceitação indevida tanto de FK quanto de sequence (uma falha JUnit com duas asserções). A correção força deparse com `search_path=pg_catalog` e normaliza **separadamente** o schema esperado e o efetivo, preservando referências externas. O cenário passa após a correção; a equivalência não foi aceita com o comparador defeituoso.

V4 continua exigindo papéis explícitos sem privilégios/memberships/propriedade indevidos. O inventário real foi adquirido, mas não se assume que o papel operacional atual seja runtime elegível. O mapeamento dos owners/grants legados para papéis de um futuro ambiente deve ser revisado explicitamente. `grantLegacyTestAccess()` é configuração **sintética de teste**, não cópia de ACLs de produção nem prova de todos os fluxos legados. Os testes confirmam separação migrador/runtime, ACLs por coluna, ausência de privilégios do papel público sintético e DDL/alterações históricas negados.

O backup sintético usa clientes PostgreSQL **17** do próprio container: `pg_dump --format=custom` e `pg_restore --exit-on-error` para **outro database no mesmo cluster descartável**, com roles previamente existentes. Confere dados sintéticos, avanço de sequence sem colisão, histórico/checksums Flyway, Hibernate validate, trigger de selagem e ACLs restauradas, incluindo DDL runtime negado e DML permitido. O arquivo efêmero fica somente dentro do container e é removido. Esse ensaio **não** valida dump/restore de roles globais, recuperação entre clusters, um backup real de produção ou recuperação operacional do Supabase.

### Resultado consolidado

**Build final `clean verify` aprovado com JDK21:** **274 testes Surefire** (254 anteriores + 20 de infraestrutura/isolamento), **39 testes PostgreSQL Failsafe** (24 de persistência preservados + 10 de infraestrutura + 5 de baseline), **0 falhas, 0 erros e 0 skips**. Os **18 testes Python** passaram diretamente e também pelo teste Java existente; não foram somados novamente. As falhas intermediárias do teste negativo do comparador são a reprodução corrigida descrita acima, não skips ou falhas ocultadas. Fonte: relatórios limpos Surefire/Failsafe e saída local em `/tmp/eranitor-baseline-final.log`, sem publicação de logs brutos.

PostgreSQL descartável **17.7**, Flyway **11.14.1**, Testcontainers **2.0.5**, JDBC **42.7.14**, Boot **4.0.10** e Hibernate **7.2.25.Final** preservados. A matriz foi executada com Docker host aprovado, sem mudança de sistema/socket ou instalação. O classpath runtime resolvido continua sem Flyway/Testcontainers/launcher JUnit. O JAR exclui catálogo/fixtures/classes/configs/dependências de teste e contém exatamente os quatro SQLs V1–V4. O fechamento validou a remoção dos containers/autorizações e a consulta final independente encontrou **zero containers** com a label do harness. `git diff --check` passou. A revisão estática independente verificou o ajuste do comparador e não encontrou bloqueio material remanescente para publicação; não equivale à aprovação final do supervisor.

Comandos locais de reprodução (JDK21; Docker/sentinelas de loopback exigem aprovação específica do executor host):

```bash
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s scripts/tests -q
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q -Ppg-it clean verify
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q -Ppg-it -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=BaselinePostgresIT,PersistencePostgresIT verify
```

Não há novo runner de produção nem ampliação do script B-09: ele e o perfil manual continuam limitados ao smoke. Flyway permanece fora do runtime, sem binding no lifecycle normal ou autoexecução no startup. Esta publicação entrega a persistência validada para revisão independente de encerramento de P2.1; não aprova automaticamente a fase nem inicia P2.2.

**Gates operacionais que permanecem fechados:** adoção/equivalência do destino existente antes de qualquer baseline real; provisionamento e conferência das ACLs efetivas do runtime e owners/default privileges/memberships no destino autorizado; configuração de Hibernate validate no runtime no momento da adoção; restauração e validação de um backup real de produção mediante autorização específica. Nenhum desses gates é satisfeito por dados sintéticos. A revisão independente final do supervisor continua necessária. Referências: [pg_dump PostgreSQL 17](https://www.postgresql.org/docs/17/app-pgdump.html), [pg_restore PostgreSQL 17](https://www.postgresql.org/docs/17/app-pgrestore.html).

## P2.2 — domínio e aplicação transacional (2026-12-15)

**Autorização:** diretiva humana `CONSOLIDATED_IMPLEMENTATION / BEGIN_P2_2`, branch `feature/study-cycle`, base `0c405c8f6e4ffc852da2c44393aff8f4e7e2cb2a`; P2.1 `APPROVED_FOR_DEVELOPMENT`. Implementação e publicação da P2.2 autorizadas após testes e revisão de segurança da publicação. Adoção em produção continua **BLOCKED**. Esta seção atualiza a estrutura proposta acima: os arquivos descritos abaixo agora existem; não altera regras ratificadas nem autoriza P2.3.

### Implementado

- Cinco entidades JPA e cinco repositories de leitura escopada por dono, em `entity/` e `repository/`. Entidades sem setters e com `@Immutable`; `peso` gerado não participa de INSERT/UPDATE, snapshots numéricos usam precisão/escala 8/6 e configuração arquivada usa JSON. As constraints/FKs compostas continuam sob autoridade de V1–V4; nenhuma migration foi alterada.
- `domain/ciclo/Racional` e `AlocadorCiclo`: BigInteger, meta afim D-M4, déficits nominais com teto em N<M e Hamilton somente no excedente em N≥M (M-1), desempates D-D3 e apresentação round-robin M-4. Entradas/saídas imutáveis. A única conversão decimal ocorre ao gravar a meta, HALF_UP/6; nenhuma leitura realimenta o cálculo com a meta armazenada. Histórico de n/S é agregado como NUMERIC antes de converter para BigInteger.
- `ConfiguracaoCiclo`: lista completa imutável, limites 1–40, D/C 1–5 e duplicatas; `CicloException`: código/status/details internos, sem controlador ou alteração do envelope REST global.
- `CicloService`: identidade estável via OwnershipService; fachada fora da unidade transacional. `CicloTransacionalService`: cada tentativa usa REQUIRES_NEW/READ COMMITTED, com locks raiz → execução → sessão, descoberta escopada e revalidação; criação e selagem atômicas, substituição D-N5, versão/época D-M5, conclusão livre/idempotente, sucessora por `(ciclo, numero+1)` e arquivamento terminal D-N6/D-N7. Épocas alteradas usam precisão de microssegundo e avanço monotônico para não colidir com a época anterior.
- Escritas usam JdbcTemplate com parâmetros e comandos por coluna, participando da transação Spring; os repositories JPA são modelos de leitura. Essa escolha de engenharia evita dirty checking com UPDATE amplo proibido por V4 e mantém a selagem B-07 em comando isolado. Não há cascade de remoção do histórico nem operação pública de CRUD genérico nos repositories.
- Retry de 40001/40P01: até duas repetições após rollback integral, com pequeno atraso. Unicidade conhecida é resolvida repetindo descoberta em nova transação; criação concorrente relê o ciclo ativo e emite CICLO_JA_ATIVO. Unicidade sem resolução/esgotamento emite CONFLITO_CONCORRENCIA. Nenhum efeito externo é executado nas tentativas.
- `CicloConsultaService`: leitura atual composta em uma instrução, histórico paginado de ciclos/execuções e detalhe somente dos snapshots. Todas as leituras usam o dono autenticado; histórico inclui configuração final arquivada, inclusive ciclo sem execuções. Os resultados JSON são modelos internos de leitura SQL, **não DTOs públicos**; mapeamento explícito e serialização do contrato REST continuam em P2.3.

### Evidência de validação

`CicloDomainPostgresIT` usa o harness autorizado, V1–V4 e papel runtime não proprietário. Os onze testes passaram no incremento: mappings Hibernate validate, leitura do peso gerado e escala 6 via repositories; criação/limite 40/ownership; versão/época/no-op; histórico nominal após mudança de ordem; geração com configuração vigente; replay após arquivo; rollback da conclusão/sucessora e do arquivo; criação concorrente; conclusão concorrente da mesma sessão e das duas últimas; arquivo versus conclusão. As disputas de conclusão/arquivo pré-bloqueiam a raiz e exigem dois escritores realmente bloqueados, observados por `pg_blocking_pids`, antes da liberação. Falhas SQLSTATE 40001/40P01 injetadas depois da geração comprovam três IDs de transação distintos e rollback dos efeitos das tentativas anteriores.

O teste de baseline existente foi ampliado para validar as cinco entidades novas junto às oito legadas. Testes puros cobrem os 1.600 pares N/M, limites por regime, soma racional exata, determinismo, saturação, round-robin, dízimas, HALF_UP e valores muito superiores a long. Testes de retry cobrem esgotamento e ausência de retry para constraint de negócio.

Falhas intermediárias: uma expectativa de teste confundia a distribuição Hamilton dos pesos `[1,4,1]` com as contagens `[1,3,1]`; corrigida para os pesos `[1,25,1]`, sem mudança de regra. A primeira tentativa PostgreSQL foi rejeitada antes da conexão por acesso ao Docker no sandbox; repetida com acesso autorizado ao daemon local, sem fallback. Não são evidências de execução em produção.

**Validação final:** `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q -Ppg-it clean verify` passou: 282 testes Surefire e 49 PostgreSQL, zero falhas, erros ou skips. Depois foi acrescentado um cenário histórico e o contexto transacional foi reforçado para usar **JpaTransactionManager com as treze entidades**, como no backend. A seleção `-Dtest=AlocadorCicloTest,RacionalTest,CicloRetryTest -Dit.test=CicloDomainPostgresIT verify -Ppg-it` passou com os onze testes novos PostgreSQL. Conjunto final de relatórios: **282 Surefire + 50 PostgreSQL**, sem somar novamente a seleção repetida; zero falhas, erros ou skips. Nenhum código de produção mudou entre a regressão completa e essa seleção final. Os testes Python continuam executados pelo teste Java de infraestrutura existente, sem contagem duplicada.

A prova adicional cobre snapshots após alteração/exclusão de matéria (nome original e materia_id nulo), replay de execução antiga com outro ciclo ativo, sucessoras já encerradas/arquivadas e configuração arquivada de legado sem execuções. A repetição com JpaTransactionManager confirmou que JDBC usa a mesma transação JPA, inclusive rollback e retries após falhas injetadas.

**Revisão própria de publicação:** somente caminhos P2.2, sem migrations/REST/frontend/configuração operacional ou dependências novas. SQL parametrizado, escritas por coluna e consultas por dono; fixtures sintéticas e credenciais geradas pelo harness, sem segredos adicionados. O JAR foi inspecionado e não contém testinfra, fixtures/configs de teste ou bibliotecas Flyway/Testcontainers. O HEAD remoto foi conferido contra a base esperada antes da publicação; push restrito a `HEAD:refs/heads/feature/study-cycle`, sem force. A revisão própria de segurança não substitui a validação independente.

### Limites e próximo gate

Implementado e testado incrementalmente; **encerramento da P2.2 depende de validação independente do supervisor**. Nenhuma revisão própria é apresentada como independente. Não foram criados controllers, DTOs REST públicos ou frontend, nem alterados main, migrations, configurações operacionais ou produção. Permanecem os gates operacionais de P2.1 acima e a autorização específica para iniciar P2.3.

## P2.2 — follow-up da revisão independente (2026-12-15)

O supervisor reteve a aprovação (`APPROVAL_WITHHELD`) sobre `5520bfcd07008f1b83fd82c7ff82c258a8d5d86a` e autorizou somente investigação/validação descartável de F-01–F-03. O [relatório reproduzível](historico/REVISAO_P22_FOLLOWUP.md) registra a janela entre validação e vínculo de matéria, FK/ownership preservados, proposta pendente de estabilização com lock compartilhado, propriedades matemáticas adicionais e medição de agregação agrupada. A caracterização PostgreSQL passou, mas a guarda opt-in que exige atividade até o vínculo falhou intencionalmente e permanece sem correção produtiva. Isso não aprova uma nova invariante de atividade permanente.

Foram acrescentados apenas testes e documentação locais, sem commit/push ou mudança em Java produtivo/migrations. Não há autorização para aplicar a proposta F-01, otimizar gerar(), iniciar P2.3 ou adotar em produção. A decisão sobre a proposta e a revisão de eventual correção permanecem com o supervisor independente.

## P2.2 — remediação F-01 autorizada (2026-12-16)

Diretiva F01_REMEDIATION_AND_FULL_REGRESSION: F-01 confirmado e corrigido localmente por SELECT FOR SHARE em ID crescente, após a raiz, preservando payload e contratos. F-02 CLOSED com propriedades determinísticas preservadas; F-03 DEFERRED no backlog do relatório de follow-up, sem alteração de gerar(). Validação completa em andamento; aprovação independente, commit/push, produção e P2.3 continuam bloqueados. O relatório de follow-up registra a análise de locks e a evidência antes/depois.

Resultado final em 2026-12-16: JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q -Ppg-it clean verify aprovado, 287 Surefire e 59 Failsafe PostgreSQL 17, zero falhas, erros ou skips. F-01 não reproduziu nos testes de regressão; F-02 preservado. git diff --check passou; docker ps -a por label de teste retornou zero containers. Revisão própria do diff: SQL parametrizado, ownership/atividade preservados, nenhuma migration, segredo, frontend, controller, dependência ou configuração operacional adicionada. ACL adicional exclusivamente sintética no harness; adoção produtiva continua bloqueada.

Status local: REMEDIATED_TESTED_PENDING_INDEPENDENT_REVIEW. HEAD 5520bfcd07008f1b83fd82c7ff82c258a8d5d86a, alterações não staged, nenhum commit/push. Revisão do supervisor ainda necessária. Riscos remanescentes: contenção legítima por locks até commit; SQL externo pode adquirir locks em outra ordem e continua sujeito a deadlocks/retries; privilégios do destino devem ser conferidos antes de adoção. Duas raízes ativas graváveis por proprietário continuam proibidas pelo índice, sem desabilitação para testes.

## Publicação da remediação autorizada

A diretiva REMEDIATION_PUBLICATION autoriza commit e push exclusivamente da remediação revisada em feature/study-cycle. F-01 preliminarmente aceito; F-02 sem defeito confirmado; F-03 adiado. Os bloqueios anteriores de publicação ficam substituídos somente por esta autorização. P2.2 permanece APPROVAL_WITHHELD, produção e P2.3 bloqueadas. Revisão própria do diff e relatórios confirmou 287 Surefire/59 Failsafe, zero falhas, erros e skips; nenhuma alteração adicional de implementação ou migration.

## P2.3 — API REST e segurança (2026-12-16)

Diretivas humanas CONSOLIDATED_IMPLEMENTATION / BEGIN_P2_3 e CONTRACT_RATIFICATION_AND_RESUME / RESUME_P2_3, base `f632a0b78b8622d079cb952421e28612035e7c02`: P2.2 **APPROVED**, F-01 RESOLVED, F-02 CLOSED, F-03 **DEFERRED**. A autorização anterior para desenvolvimento da P2.1 permanece; adoção produtiva **BLOCKED**. A aprovação P2.2 substitui os estados pendentes anteriores, preservados acima como histórico.

Implementados oito endpoints em `CicloController`, DTOs record explícitos em `dto/ciclo` e mapper dedicado `CicloRestMapper`, reutilizando os serviços de domínio/aplicação existentes. O histórico foi complementado com data/número da última execução na mesma instrução SQL. Configuração arquivada A-8, nulos semânticos, paginação explícita, snapshots e BigDecimal com escala seis são expostos pelo mapper, sem recalcular alocação. Requests validam limites 1–40, D/C 1–5, IDs positivos e itens não nulos; identidade permanece exclusivamente no OwnershipService/JWT. Não há parâmetro público de proprietário.

O envelope global mantém os quatro campos e os construtores legados, adicionando code/details. CicloException preserva status/código/detalhes; somente a FK composta específica de matéria vinculada traduz 23503 para MATERIA_EM_CICLO_ATIVO, após rollback pelo repository. Outros erros de integridade permanecem falhas internas. O filtro de idempotência ignora `/ciclos` e seus subcaminhos: a aplicação sempre exerce a idempotência estrutural, inclusive com chave opcional, evitando colisões do cache legado entre corpos/rotas. Demais rotas preservam o comportamento do filtro. OpenAPI usa a infraestrutura e o esquema bearerAuth existentes.

Resolução documental autorizada: §5.1 agora exige MATERIA_REPETIDA/400 com details.materiaId para duplicatas, conforme ratificação explícita do §7.2; ConfiguracaoCiclo não foi alterado. Registro no histórico de decisões existente. Nenhuma migration, frontend, configuração produtiva, dependência ou regra de alocação alterada; P2.4 não iniciada.

Validação em andamento. Primeira execução sandbox: 292 Surefire, uma falha de infraestrutura por socket local proibido; repetição autorizada fora do sandbox: 292 Surefire sem falhas, 60 PostgreSQL com uma asserção nova de precisão falhando porque o parser do teste normalizou 1.000000 para 1.0. A asserção foi corrigida para verificar o corpo HTTP bruto; não se alterou o valor serializado. Regressores P2.1/P2.2 preservados. Resultado final será registrado abaixo; revisão própria não substitui validação independente do supervisor.

Validação consolidada: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q -Ppg-it clean verify` aprovado fora do sandbox, **296 Surefire + 60 Failsafe PostgreSQL 17**, zero falhas, erros e skips. Uma rodada intermediária teve erro no teste de catálogo: o restubbing Mockito `when` invocava o stub anterior que lançava exceção; corrigido para `doThrow`, sem alteração produtiva. A retomada após interrupção voltou a encontrar a restrição de socket no sandbox; a execução autorizada completa passou. Logs brutos privados em `/tmp`, não publicados.

Cobertura nova: oito testes MockMvc para duplicatas com details ratificados, validação de payloads/nulos/limites, ausência 204, arquivo 204, 404 uniforme, catálogo de negócio, paginação e nulos explícitos; teste JWT nas oito rotas, incluindo tokens inválidos; cenário REST com serviços transacionais reais, V1–V4 e runtime não proprietário no PostgreSQL 17 para criação com usuarioId intruso ignorado, precisão HTTP de seis casas, conflito específico de exclusão de matéria, acesso cruzado, conclusão/replay com sucessora única, substituição completa, paginação de execuções, arquivamento e configuração final A-8. As provas existentes de concorrência, rollback, falhas no commit, 40/41 matérias, snapshots e retenção permanecem na regressão. A seleção final de controller/integração também verifica GET atual e detalhe histórico bem-sucedidos; não há mudança produtiva após a regressão completa.

Revisão própria de publicação: oito rotas ratificadas, identidade obtida nos serviços, SQL parametrizado e consultas escopadas; nenhuma mudança em migrations, algoritmo, frontend, dependências ou configuração operacional. `git diff --check` aprovado; JAR contém CicloController e não contém testinfra, Testcontainers ou Flyway core. HEAD remoto conferido igual à base esperada antes da publicação. F-03 continua DEFERRED e adoção produtiva BLOCKED. Implementação/testes não representam encerramento independente: **P2.3 aguarda validação do supervisor**, sem início de P2.4.

Seleção final `-Dtest=CicloControllerTest -Dit.test=CicloDomainPostgresIT verify -Ppg-it` aprovada: oito MockMvc e doze PostgreSQL, sem somar novamente à regressão. Conjunto final de relatórios permanece 296/60, todos aprovados. Conferência final `docker ps -aq --filter label=com.eranitor.smoke` retornou zero containers. Nenhum acesso produtivo realizado.

## P2.3 — F-04: consistência da resposta transacional (2026-12-16)

Diretiva TARGETED_REVIEW_AND_REMEDIATION sobre `d626224ac0997da550d9bd3220b59d2fa9c84aac`. F-04 reproduzida deterministicamente em PostgreSQL 17 descartável: um spy da fachada aguarda o arquivamento em executor separado **depois do commit real** da criação e antes de entregar o controle ao controller. O caminho original lança `NoSuchElementException` em `CicloController.criar`, após persistir a mutação. Comando de reprodução: `-Ppg-it -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=CicloDomainPostgresIT#responseMustSurviveConcurrentArchiveAfterCreateCommit verify`. Uma tentativa no sandbox falhou antes da conexão Docker; a reprodução autorizada fora dele atingiu precisamente a exceção reportada.

Correção: métodos de resultado na fachada reutilizam o mesmo mecanismo de retry e chamam métodos REQUIRES_NEW do serviço transacional. Cada tentativa executa a mutação existente e constrói o DTO por callback de leitura/mapeamento, ainda sob o lock raiz; o proxy Spring somente entrega esse valor depois do commit, inclusive constraints diferidas. Falha de montagem causa rollback integral. Callbacks são internos de leitura/mapeamento, sem efeitos externos, pois podem ser repetidos. Nenhum sucesso é enviado antes do commit. Os métodos preexistentes continuam disponíveis e suas regressões foram preservadas.

Em `concluir`, a releitura posterior ao commit também poderia observar avanço/arquivo da sucessora. O DTO completo agora é construído na mesma tentativa. Além disso, as duas execuções são lidas em **uma instrução SQL**, escopada pelo proprietário, inclusive para manter referências de matéria coerentes quando uma exclusão concorrente as torna nulas em snapshots arquivados. Não muda o critério de localização da sucessora nem a idempotência estrutural.

Regressões novas usam transações PostgreSQL reais e futures com timeout: arquivo após criação; arquivo, substituição e arquivo seguido de recriação após PUT; conclusão concorrente da sucessora; rollback por erro de montagem; resultado construído que não escapa de falha de constraint diferida no commit; retries da nova via de resposta em 40001/40P01. As mutações concorrentes terminam depois do commit e antes do retorno da fachada instrumentada, sem sleeps ou alteração de produção para criar a janela.

Revisão das oito rotas: POST e PUT retornam o resultado da própria tentativa, não um ciclo posterior; conclusão retorna sessão/execução/sucessora coerentes; DELETE continua terminal com 204 após commit; GET atual mantém instrução única e 200/204; históricos mantêm paginação e filtros por dono; detalhe continua restrito a snapshots. Catálogo code/details, 400 MATERIA_REPETIDA, A-8, nulls e escala seis permanecem inalterados. Sem nova rota, regra de negócio, migration, frontend, dependência ou otimização F-03. O contrato foi esclarecido no ponto da regra.

Keep-awake: inibidor temporário systemd-inhibit em modo block para sleep:idle, confirmado via listagem do sistema, com monitor a cada 300 segundos. Sem root, instalação, mudança de locking ou política permanente. Será liberado no encerramento. Validação completa e revisão de publicação em andamento; não é aprovação independente da fase.

Resultado final F-04: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q -Ppg-it clean verify` aprovado com **296 Surefire + 66 Failsafe PostgreSQL 17**, zero falhas, erros ou skips. Os seis testes PostgreSQL adicionais incluem subcenários de arquivo/substituição/recriação tanto no POST quanto no PUT. A falha intermediária do teste de commit ocorreu porque a fixture tentava inserir diretamente uma execução terminal, rejeitada corretamente pela guarda imediata: foi corrigida para interromper a execução selada e inserir uma nova execução aberta não selada, rejeitada pela constraint diferida após construir o resultado. A asserção confirma que a construção ocorreu e que nenhum ciclo da tentativa permaneceu após rollback. O teste novo de retries confirmou três transações distintas para cada SQLSTATE, preservando o teste anterior.

Revisão própria de publicação: somente os nove arquivos de REST/serviços/mapper/testes/documentação desta remediação; sem alterações em migrations, frontend, autenticação, filtro de idempotência ou algoritmo. SQL parametrizado e escopado; nenhum segredo ou log bruto versionado. `git diff --check` passou; JAR sem testinfra/Testcontainers/Flyway core; zero containers com label do harness após a execução. HEAD remoto confirmado igual à base esperada antes da publicação. F-04 **corrigida e testada**, aguardando validação independente do supervisor; P2.3 não declarada encerrada. F-03 permanece adiado, produção bloqueada e P2.4 não iniciada. Keep-awake confirmado periodicamente durante a execução e mantido até o encerramento.

## P2.4 — validação final do backend (2026-12-16)

Autorização FINAL_BACKEND_VALIDATION / BEGIN_FINAL_BACKEND_VALIDATION sobre `63b72fb3b47a1365d49d2832f51814071b2ef5ce`, branch feature/study-cycle. P2.3 **APPROVED**, F-04 RESOLVED; P2.2 APPROVED e P2.1 APPROVED_FOR_DEVELOPMENT preservados. F-01 RESOLVED, F-02 CLOSED e F-03 DEFERRED. Os estados pendentes anteriores ficam preservados como histórico, substituídos por esta decisão. P2.4 autoriza validação e publicação do backend, sem aprovação automática de produção, merge ou deploy.

### Inventário implementado e integração frontend

| Método | Rota do controller | Sucesso |
|---|---|---|
| POST | `/ciclos` | 201: ciclo e primeira execução |
| GET | `/ciclos/atual` | 200: ciclo ativo; 204 sem corpo quando ausente |
| PUT | `/ciclos/atual` | 200: configuração substituída e snapshot aberto preservado |
| DELETE | `/ciclos/atual?descartarPendentes=true` | 204 após arquivamento; sem confirmação retorna 409 com pendentes |
| POST | `/ciclos/sessoes/{sessaoId}/concluir` | 200: sessão, execução e sucessora quando existente |
| GET | `/ciclos/historico` | 200: página de ciclos e configArquivada A-8 |
| GET | `/ciclos/historico/{cicloId}/execucoes` | 200: página de resumos |
| GET | `/ciclos/historico/execucoes/{execucaoId}` | 200: snapshot detalhado |

Frontend deve seguir o [contrato](api-contract.md): Bearer JWT em todas as rotas, sem usuarioId; `/api` somente quando o proxy configurado o exigir; lista completa ordenada em POST/PUT, N e M entre 1 e 40, D/C entre 1 e 5, sem peso/ordem calculados no request. Tratar 204 sem parse de JSON; erros por code, errors e details do catálogo, incluindo MATERIA_REPETIDA/details.materiaId e EXECUCAO_EM_ANDAMENTO/details.sessoesPendentes. Recurso alheio é 404 uniforme. Paginação base zero, size padrão 10, máximo 50; não depender de ordenação estável entre requisições concorrentes de páginas distintas. Preservar nulls semânticos, timestamps Instant UTC e exibir metaSessoes sem realimentar o cálculo; JSON numérico preserva seis casas na transmissão. Configuração vigente e snapshot podem divergir legitimamente após PUT. Idempotência de conclusão é estrutural, sem chave obrigatória; repetição após arquivamento continua permitida para sessão já concluída. A resposta da mutação representa sua própria tentativa confirmada, podendo existir estado posterior no momento em que chega ao cliente (F-04). Nenhum código frontend foi alterado.

### Evidência ponta a ponta e regressões

`CicloRestPostgresIT` inicia a aplicação Spring real com servidor HTTP efêmero em loopback, filtros Security/JWT reais, repositories, serviços e entidades produtivas, runtime não proprietário e V1–V4 em PostgreSQL 17 descartável. Usa HTTP autenticado para registro/login, criação de matéria, criação e geração inicial, leitura atual, PUT com snapshot preservado, conclusão/sucessora/replay, arquivamento, histórico paginado, detalhe e exclusão da matéria após arquivo com snapshot preservado e materiaId nulo. Inclui usuarioId intruso ignorado, isolamento entre contas, 404, payload inválido, limite 41, duplicatas/details ratificados, 409 de exclusão/arquivo, precisão HTTP e nulls, OpenAPI e DDL runtime negado. Nenhum serviço mockado nesse E2E. A seleção inicial passou. O harness acrescenta apenas configuração **sintética específica do E2E**: search_path do papel descartável e UPDATE em usuario para fluxos legados reais; não altera V4 nem presume ACLs de produção.

As seis regressões F-04 foram revisadas: transações reais com janela determinística entre commit e retorno da fachada; POST/PUT contra arquivo, substituição e recriação; conclusão da sucessora; erro de montagem com rollback; constraint diferida que falha após construir o resultado; retries 40001/40P01 com transações distintas. Preservados os testes F-01 de FOR SHARE em IDs crescentes, concorrência/selagem/imutabilidade/rollback, constraints diferidas, baseline/checksums e alocação racional exata (M-1/M-2/M-4/M-5, BigInteger e seis casas somente na persistência). Nenhuma regra matemática ou SQL de gerar() foi alterada.

Comandos reproduzíveis (JDK21, Docker local autorizado; sem datasource externo):

```bash
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s scripts/tests -q
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q -Ppg-it clean verify
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q -Ppg-it -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=CicloRestPostgresIT verify
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./mvnw -q dependency:tree -Dscope=runtime
```

### Checklist acionável de adoção produtiva — não executado

- [ ] Obter autorização específica e revisão independente para o destino, janela operacional, responsáveis e recuperação. Esta validação não autoriza conexão produtiva.
- [ ] Adquirir backup autorizado e ensaiar restauração com dados reais em ambiente isolado aprovado, incluindo roles globais/owners/ACLs. O ensaio sintético anterior no mesmo cluster não substitui recuperação operacional entre clusters.
- [ ] Comparar o catálogo real autorizado com a estrutura V1 autoritativa antes de qualquer baseline; rejeitar divergências, dependências externas e schema incorreto. Não marcar versão para contornar diferenças.
- [ ] Definir explicitamente schema (`ciclo_schema`), tabela de histórico Flyway e papéis migrador/runtime/públicos. Usar runner externo aprovado, conexão direta e credenciais efêmeras fora dos arquivos. Configurar os parâmetros de sessão exigidos por V4 (`eranitor.runtime_role`, `eranitor.public_roles`) com papéis efetivamente auditados.
- [ ] Em destino vazio aprovado aplicar V1–V4; em destino existente comprovadamente equivalente, executar baseline **explícito na versão 1** e depois V2–V4. Manter baselineOnMigrate=false, cleanDisabled=true, validateOnMigrate=true; conferir versões/checksums e validate ao final. Nada disso roda automaticamente no boot.
- [ ] Auditar grants por tabela/coluna/sequence, schema/database, default privileges, memberships, ownership e ausência de BYPASSRLS/superuser/DDL no runtime. Confirmar privilégios legados necessários para autenticação/CRUD e UPDATE de coluna em materia para FOR SHARE; não copiar cegamente grants sintéticos dos testes.
- [ ] Configurar seleção de schema e Hibernate validate no runtime (`JPA_DDL_AUTO=validate` conforme configuração existente), sem update/create-drop. Conferir todas as treze entidades. Não adicionar Flyway/Testcontainers ao classpath produtivo.
- [ ] Configurar segredo JWT, CORS, perfis, documentação e observabilidade no ambiente autorizado; nunca versionar credenciais. Confirmar que Swagger continua desligado/negado em produção por padrão.
- [ ] Executar smoke funcional e isolamento com contas controladas no destino somente após autorização, verificar locks, retries e erros sem dados sensíveis; conferir dependências e JAR publicados contra o commit aprovado.
- [ ] Aprovar estratégia de recuperação/compatibilidade antes da janela, monitorar após a adoção e só então registrar aceite operacional independente. Nenhum merge/deploy é autorizado por este checklist.

Limitações: F-03 (agregação histórica em gerar()) permanece adiada; locks podem gerar contenção legítima e deadlocks com SQL externo em ordem diferente; retry limitado não promete sucesso indefinido. Política de expurgo/anonimização de conta com ciclos continua pendente; FK de retenção impede exclusão não aprovada. Sem cronômetro, frontend, reativação ou novos endpoints. Checks sintéticos não atestam permissões, backup ou equivalência do destino produtivo. Resultado final da validação será registrado abaixo; encerramento P2.4 exige revisão independente.

Resultado P2.4: build limpo JDK21 `-Ppg-it clean verify` aprovado, **296 Surefire + 67 Failsafe PostgreSQL 17**, zero falhas, erros ou skips. Os **18 testes Python** passaram diretamente e pelo teste Java de infraestrutura existente; não foram somados novamente. O E2E HTTP é um dos 67 testes PostgreSQL. A aplicação real iniciou com Hibernate validate e runtime não proprietário; Flyway validate/checksums e quatro versões aplicadas foram confirmados no E2E, além das regressões próprias de baseline/persistência. Nenhuma falha funcional encontrada nesta fase. A primeira inspeção de dependências runtime falhou por cache Maven somente leitura no sandbox; repetida com autorização fora dele e aprovada, sem alteração de dependências.

Inspeção runtime: ausência de Flyway, Testcontainers, JUnit e H2. JAR produtivo sem classes/fixtures/configs de teste e sem essas bibliotecas, contendo exatamente os quatro SQLs V1–V4. SHA-256 local de `tcc-0.0.1-SNAPSHOT.jar`: `044d02518d15ae5fe10d7e520c729ea2389965b6005bedf2fcadb8a50636790e` (artefato local inspecionado, não promessa de build bit a bit reproduzível). Auditoria de publicação restrita a testes/harness e documentação canônica; nenhum Java produtivo, migration, frontend ou regra ratificada foi alterado. Fixtures usam contas reservadas example.invalid e senha sintética; configuração operacional e logs brutos ficam fora dos arquivos publicados. Relatórios locais Surefire/Failsafe e logs privados `/tmp/p24-final.log` e `/tmp/p24-e2e-final.log` sustentam a execução; não são publicados nem contêm evidência de acesso produtivo.

Backend implementado e validado para revisão final, **não adotado em produção**. P2.4 permanece pendente de aceite independente do supervisor. O checklist acima continua integralmente não executado; F-03 continua DEFERRED. Keep-awake temporário sleep:idle confirmado e monitorado a cada 300 segundos durante a tarefa; será liberado ao encerramento.

Fechamento da evidência: seleção E2E final com loopback explícito aprovada (um teste, sem somar novamente); relatórios consolidados continuam 296/67, sem falhas, erros ou skips. `docker ps -aq --filter label=com.eranitor.smoke` retornou zero containers; checksum do JAR permaneceu igual após a seleção. `git diff --check` aprovado. HEAD remoto conferido contra a base esperada antes da publicação; push limitado a feature/study-cycle, sem force. Nenhuma conexão produtiva, merge ou deploy executado.

## Encerramento final P2 — aprovação do supervisor (2026-12-16)

Fonte: diretiva humana FINAL_PHASE_CLOSURE / CLOSE_P2, branch `feature/study-cycle`, HEAD esperado e evidência final [fd1b91ebb2e7682f547f7cffe39de032c03d757b](https://github.com/souzzdev/Eranitor/commit/fd1b91ebb2e7682f547f7cffe39de032c03d757b). O supervisor aprovou P2.4 e declarou **P2 COMPLETED**. Esta é aprovação independente recebida, distinta das revisões próprias anteriores. P2.1 permanece APPROVED_FOR_DEVELOPMENT; P2.2, P2.3 e P2.4 APPROVED. F-01 RESOLVED, F-02 CLOSED, F-03 DEFERRED e F-04 RESOLVED.

Evidência final preservada, sem nova execução nesta publicação documental: **296 testes Surefire, 67 PostgreSQL Failsafe e 18 testes Python**, zero falhas, erros ou skips. Os 18 Python também são exercitados pela infraestrutura Java e **não são somados novamente**; seleções repetidas tampouco aumentam os totais. Backend entregue com **oito endpoints REST** e **quatro migrations V1–V4**, conforme inventário, comandos e validações P2.4 acima.

Os registros anteriores de aprovação pendente, bloqueio de fases e propostas documentam o estado na ocasião e não representam o estado atual. A aprovação final encerra a P2, mas **não** aprova adoção produtiva: o checklist operacional P2.4 continua integralmente não executado, incluindo autorização específica, backup/restauração real, equivalência antes de baseline e conferência efetiva de ACLs/configuração runtime. Permanecem as limitações documentadas de contenção/retries, política pendente de expurgo de conta e F-03 adiado. Não há avanço automático à P3, conexão produtiva, alteração de frontend, merge ou deploy.

Escopo desta publicação: somente este plano e o registro existente de decisões; nenhuma implementação, migration ou teste alterado. Testes não reexecutados por se tratar de encerramento documental autorizado. `git diff --check` exigido antes do commit; publicação restrita à branch feature/study-cycle. Inibição temporária sleep:idle mantida e monitorada a cada 300 segundos durante a tarefa, sem alterar política permanente ou bloqueio de tela, com liberação ao término.
