# Ciclo de Estudos — plano de execução P2

## Estado e limites

Preparação documental P2.0 em 2026-12-08, sobre `docs/study-cycle-p1.1`, HEAD `2809a7ad5ebeb42ee51d5888605feafe94332b7b`; árvore inicialmente limpa. Ratificações registradas no [histórico](historico/DECISOES_E_HISTORICO.md#p20--ratificação-humana-e-preparação-2026-12-08). Este plano é uma proposta de engenharia para as fases seguintes, não autorização de execução. P2.0 aguarda validação independente; nenhuma implementação ou validação de runtime do módulo foi realizada.

Escopo inicial autorizado: documentação e inspeção local. A diretiva posterior `DOCUMENTATION_FINALIZATION / P2.0` autoriza commit e push exclusivamente dos quatro documentos indicados, para revisão independente. Permanecem vedados Java, migrations executáveis, instalação, configuração de sistema, conexões de produção, frontend, merge e deploy. Cada fase exige autorização explícita e revisão independente antes de conclusão. Regras: [modelagem](modelagem.md), [contrato](api-contract.md); não se aprovam outras decisões de produto.

## Evidência do backend e ambiente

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

## Etapas, dependências e aceite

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
- [ ] Validação independente deste diff e do plano antes de declarar P2.0 concluída.
- [ ] Autorização humana específica de P2.1; nenhuma aprovação automática das fases seguintes.
- [ ] Ambiente PostgreSQL 17 descartável e harness autorizados, JDK21 selecionado e dependências disponíveis.
- [ ] Baseline integral sanitizado, equivalência V1, backup restaurável e ACLs demonstrados.
- [ ] Resolver detalhes de mapping/flush/selagem e runner Flyway em revisão de engenharia P2.1–3.

Produção permanece proibida nesta preparação. Mesmo após implementação, qualquer operação de produção exige autorização própria, backup/restore demonstrado, diff de schema/ACL revisado, papéis separados, conexão direta de migração, migrations fora do boot e estratégia de recuperação ensaiada. Aprovação de regra, implementação e resultado de teste devem permanecer estados separados.

Validação documental local: `git diff --check` passou; conferência automatizada dos destinos de links locais, pares de cercas Markdown, status M-1/M-2/M-4/M-5 e checklists passou. Diff restrito aos três documentos canônicos e a este plano novo; HEAD preservado. Essas verificações foram feitas pelo autor e não substituem a validação independente pendente. Consulta ao daemon Docker falhou por permissão; nenhuma suíte Java/PostgreSQL foi executada.
