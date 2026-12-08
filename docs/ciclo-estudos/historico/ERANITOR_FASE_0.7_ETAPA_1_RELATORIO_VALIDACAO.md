# ERANITOR — Fase 0.7 Etapa 1

Extrato de evidências de `ERANITOR_FASE_0.7_ETAPA_1_RELATORIO_VALIDACAO.md`. O escopo é a validação histórica de ACLs e rollbacks. Inventário de acesso, identidades operacionais, comandos e logs ficam na fonte original.

- §4, linhas 123–142. O ambiente local PostgreSQL 17 reproduziu um baseline extraído em leitura. Cada cenário começou no baseline e terminou com comparação de snapshots.
- §5–6 e §11, linhas 394–413. O relatório registra cenários A–E, rejeição de inventário divergente e diff vazio após rollback da falha deliberada. O veredito foi aprovação para revisão humana.
- Para V1, o relatório sustenta a proveniência do baseline histórico. Ainda é necessário comparar schema e ACLs no ambiente autorizado e validar um backup restaurável. Consulte a [estratégia de baseline](../modelagem.md#103-baseline-flyway).

## 8. Validação de backup e restauração

A validação da restauração permanece pendente. Os detalhes operacionais ficam na documentação privada. A evidência histórica do ensaio de ACLs e rollback sustenta a proveniência do baseline, e a conferência do schema e das permissões efetivas e a demonstração de uma restauração íntegra permanecem requisitos antes de aplicar o baseline em ambiente existente.
