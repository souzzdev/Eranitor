# ERANITOR — Errata da revisão corretiva 0.6.2

Extrato de `ERANITOR_FASE_0.6.2_REVISAO_CORRETIVA.md`, linhas 751–769. A errata atualiza as recomendações da revisão original. A identidade operacional foi resumida. Consulte o [encerramento 0.6](ERANITOR_FASE_0.6_ENCERRAMENTO.md) e o [registro de decisões](DECISOES_E_HISTORICO.md).

## ERRATA — estado deste documento após o encerramento da Fase 0.6

A revisão original foi preservada na fonte. A Fase 0.6 encerrou as 11 decisões então pendentes.

| Item deste documento | Status após o encerramento |
|---|---|
| D-M4 (meta afim × water-filling) | **Resolvida — meta afim.** Medição nova: o algoritmo realiza a meta afim (erro 3×10⁻⁵) e **não** realiza water-filling (erro 4–6%). Ver `ERANITOR_FASE_0.6_ENCERRAMENTO.md` §4. |
| D-M5 (épocas) | **Resolvida.** Reinício também em mudança de `N`. Medição: transiente de até 3.950 execuções sem reinício. Encerramento §5. |
| D-N4 (paginação) | **Resolvida** — três endpoints. Encerramento §6. |
| D-N5 (ordenação) | **Resolvida** — substituição total sob lock. Encerramento §7. |
| D-N6 (arquivamento) | **Resolvida.** Encerramento §8. |
| D-N7 (interrupção) | **Resolvida — `INTERROMPIDA` aprovado**, com guarda `descartarPendentes`. Encerramento §9. |
| D-F2, D-F3, D-F4 | **Resolvidas.** Encerramento §10, §11, §12. |
| D-S3 (identidade JDBC) | **Avaliação histórica concluída.** O [registro de decisões](DECISOES_E_HISTORICO.md) mantém o requisito de verificação. A evidência operacional fica na fonte privada (§3 do encerramento original). A validação da remediação no ambiente atual permanece pendente. |
| D-S4 (404) | **Resolvida.** Encerramento §13. |

### Correção a este documento

A §5.7 (Lacuna 1) afirma que "o requisito 3 e o contrato não são compatíveis na forma atual". A incompatibilidade era real e foi resolvida por D-N7 com uma guarda explícita: `DELETE /ciclos/atual` responde **409** quando há execução aberta, e só prossegue com `descartarPendentes=true`. Assim o usuário nunca perde acesso involuntário, e a execução não fica órfã.
