# Relatório de Auditoria Final — Centro de Custos (Fases 0 a 10)

**Data:** 2026-12-13  
**Branch de auditoria:** `feature/cc-f10-auditoria` (baseada em `main` `e15fe4f`)  
**Status final:** 🟡 **IMPLEMENTADO, NÃO VERIFICADO NO APARELHO** (100% dos testes unitários, build debug/release e `lintDebug` aprovados; verificação manual em aparelho real e execução da migração SQL no Supabase de produção do app permanecem pendentes).

---

## 1. Resumo Executivo

Todas as fases do plano `docs/plano-centro-de-custos.md` (F0 a F9, incluindo F6B) foram implementadas e integradas na branch `main`. Na Fase 10, foram executadas verificações independentes de compilação, testes unitários (Debug e Release), lint do Android, integridade dos testes, busca por segredos/stubs e auditoria da migração SQL e Room.

### Evidências de Execução (F10)
- **Comando executado:** `./gradlew testDebugUnitTest testReleaseUnitTest assembleDebug lintDebug --no-daemon`
- **Resultado:** `BUILD SUCCESSFUL in 7m 21s` (`98 actionable tasks: 8 executed, 90 up-to-date`)
- **Testes Debug (`testDebugUnitTest`):** 72 arquivos, **457 executados, 457 aprovados, 0 falhas, 0 erros, 0 ignorados**
  - Relatório: `app/build/reports/tests/testDebugUnitTest/index.html`
- **Testes Release (`testReleaseUnitTest`):** 72 arquivos, **457 executados, 457 aprovados, 0 falhas, 0 erros, 0 ignorados**
  - Relatório: `app/build/reports/tests/testReleaseUnitTest/index.html`
- **Lint (`lintDebug`):** 0 erros bloqueantes (`app/build/reports/lint-results-debug.html`)
- **Workflow CI inspecionado:** `.github/workflows/android-ci.yml` (executa `testDebugUnitTest`, `testReleaseUnitTest`, `assembleDebug` e `bundleRelease` condicional a keystore)

---

## 2. Matriz Requisito → Arquivo → Teste → Resultado

| Requisito (Plano Seção 10) | Arquivos Principais | Testes de Cobertura | Resultado |
| :--- | :--- | :--- | :--- |
| **Sem custos cadastrados:** Histórico e Home iguais à baseline, indicador "estimado" sinalizado | `CostCenterSnapshotProvider.kt`, `RealProfitCard.kt`, `HistoricoViewModel.kt`, `HomeViewModel.kt` | `CostCenterAndReserveCalculatorTest.kt` | ✅ Passou (cálculo); 🟡 UI no aparelho |
| **Lista pré-cadastrada sem valores (G15):** sem valores no JSON/código, exclusão não volta, readicionar pelo catálogo | `app/src/main/assets/fixed_cost_templates.json`, `FixedCostTemplateRepository.kt`, `FixedCostSeeder.kt`, `FixedCostCatalogSheet.kt` | `FixedCostSeederAndCatalogGuardTest.kt`, `LogicalDeletionTest.kt` | ✅ Passou |
| **Rateio de custos fixos:** R$ 120/mês em fev (28/29 dias) soma exata R$ 120; IPVA anual 365/366 sem cobrar de novo no pagamento; seguro em dias sem entrega | `util/FixedCostCalculator.kt`, `FixedCostsViewModel.kt` | `FixedCostCalculatorTest.kt`, `FixedCostsViewModelTest.kt` | ✅ Passou |
| **Desgaste de peça por km:** R$ 300 / 10.000 km com 100 km → R$ 3,00; dia sem km → "km não informado" | `util/CostCenterCalculator.kt`, `CostCenterSnapshotProvider.kt`, `RealProfitCard.kt` | `CostCenterAndReserveCalculatorTest.kt` | ✅ Passou |
| **Abastecimento e alimentação (PIX/Débito):** pagamento gera despesa única + baixa na caixinha/conta via saga | `ExpenseSettlementCoordinator.kt`, `FuelExpenseViewModel.kt`, `MealExpenseViewModel.kt` | `Phase9ExtensionsTest.kt` | ✅ Passou |
| **Aporte na caixinha:** aporte de R$ 50 aumenta saldo em +50 e não altera lucro | `LedgerRepository.kt`, `AccountsVaultsViewModel.kt`, `CostCenterSnapshotProvider.kt` | `LedgerRepositoryTest.kt`, `AccountsVaultsViewModelTest.kt` | ✅ Passou |
| **Pagamento dividido (PIX R$ 100, caixinha R$ 60):** aviso, bloqueio saldo negativo, restante na conta, valor editável | `PaymentSplitCalculator.kt`, `PaymentSourceValidator.kt`, `PaymentSourceSheet.kt`, `MaintenancePaymentSaga.kt` | `PaymentSplitCalculatorTest.kt`, `PaymentSourceValidatorTest.kt`, `MaintenancePaymentSagaTest.kt` | ✅ Passou |
| **Idempotência de `operation_id`:** queda de rede/reenvio sem duplicar despesa, débito ou parcela | `MaintenancePaymentSaga.kt`, `LedgerRepository.kt`, `CostCenterSyncHandlers.kt` | `LedgerRepositoryTest.kt`, `MaintenancePaymentSagaTest.kt`, `CostCenterSyncHandlersTest.kt` | ✅ Passou |
| **Falha ao salvar peça / conciliador:** sem despesa nem débito órfão | `MaintenancePaymentSaga.kt`, `ExpenseSettlementCoordinator.kt` | `MaintenancePaymentSagaTest.kt`, `Phase9ExtensionsTest.kt` | ✅ Passou |
| **Edição e exclusão de pagamento PIX:** PIX 100→80 ajuste +20; PIX→Cartão estorna; exclusão estorna | `MaintenancePaymentSaga.kt`, `ExpenseDeletionHookTest.kt`, `MaintenancePixEditFailureTest.kt` | `MaintenancePixEditFailureTest.kt`, `MaintenancePixFlowTest.kt`, `ExpenseDeletionHookTest.kt` | ✅ Passou |
| **Cartões de crédito e débito:** débito exige conta vinculada e gera extrato mensal; 3× R$ 100,01 soma exata; fechamento/dia 31; pagar fatura sem segunda despesa nem alterar Lucro real | `util/CardInvoiceCalculator.kt`, `CardInvoiceRepository.kt`, `CardDetailViewModel.kt`, `CardsOverviewViewModel.kt`, `CardAccountLinkSheet.kt`, `InvoicePaymentSheet.kt` | `CardInvoiceCalculatorTest.kt`, `CardInvoiceRepositoryAndPayTest.kt` | ✅ Passou |
| **Isolamento multiusuário e troca de conta:** RLS + FK composta no SQL; limpeza do Room local na troca de conta | `docs/backend/migracao-centro-de-custos.sql`, `UserDatabaseGuard.kt`, `CostCenterDatabase.kt` | `UserDatabaseGuardTest.kt` | ✅ Passou (Room); ⛔ SQL pendente em prod |
| **Offline-first e outbox:** persistência local, fila outbox, erro permanente visível ao usuário | `SyncEngine.kt`, `OutboxEntity.kt`, `PostgrestErrorClassifier.kt`, `AccountsVaultsViewModel.kt` | `SyncEngineTest.kt`, `PostgrestErrorClassifierTest.kt`, `AccountsVaultsViewModelTest.kt`, `AccountsVaultsViewModelErrorTest.kt` | ✅ Passou |
| **Notificações sem permissão:** app funciona e exibe alerta interno na aba Cartões | `CardInvoiceReminderPlanner.kt`, `InvoiceNotifier.kt`, `CardInvoiceReminderWorker.kt`, `CardsOverviewTab.kt` | `CardInvoiceReminderPlannerTest.kt` | ✅ Passou |
| **Bloqueio de saldo acima do máximo / exceção de estorno:** retirada/transferência/ajuste bloqueados; só estorno deixa negativo com aviso | `LedgerRepository.kt`, `AccountsVaultsViewModel.kt`, `ReserveAllocationService.kt` | `LedgerRepositoryTest.kt`, `ReserveAllocationServiceAndUndoTest.kt` | ✅ Passou |
| **Pagamento dividido em todos os fluxos:** Manutenção, Custo Fixo, Fatura de Cartão, Débito, Combustível e Alimentação | `PaymentSourceSheet.kt`, `FixedCostPaymentSheet.kt`, `InvoicePaymentSheet.kt`, `ExpenseSettlementCoordinator.kt` | `PaymentSplitCalculatorTest.kt`, `CardInvoiceRepositoryAndPayTest.kt`, `Phase9ExtensionsTest.kt` | ✅ Passou |
| **Baixa de fatura da plataforma:** rateio proporcional por plataforma, dia sem ganho na 1ª baixa, teto no líquido, prévia editável, caixinha desmarcada `DISPENSADA`, corte `cost_center_started_on`, fatura inalterada | `util/ReserveAllocationCalculator.kt`, `ReserveAllocationService.kt`, `ReserveAllocationReconcilerWorker.kt`, `FaturasViewModel.kt` | `ReserveAllocationCalculatorTest.kt`, `ReserveAllocationServiceAndUndoTest.kt` | ✅ Passou |
| **Desfazer baixa:** fatura volta para `a_vencer` com `payment_received_date = null`, aportes estornados, dias liberados, re-baixa cria nova alocação | `BillingCycleRepository.kt`, `ReserveAllocationService.kt` | `ReserveAllocationServiceAndUndoTest.kt`, `BillingCycleLiquidationTest.kt` | ✅ Passou |
| **Tela "Reserva a separar":** filtros iguais ao Histórico, subtotais dia/semana/mês, estados Previsto/Aportado/Pendente | `ReserveToSeparateViewModel.kt`, `ReserveToSeparateScreen.kt`, `ReserveProgressRepository.kt` | `ReserveAllocationServiceAndUndoTest.kt` | ✅ Passou |
| **Modo "dias trabalhados":** semana começa domingo a sábado | `ReserveSuggestionCalculator.kt`, `ReserveSettingsSection.kt` | `CostCenterAndReserveCalculatorTest.kt` | ✅ Passou |
| **Aba Resumo e Chip na Home (F9):** visão consolidada e reserva sugerida de hoje na Home | `CostCenterSummaryViewModel.kt`, `CostCenterSummaryTab.kt`, `HomeViewModel.kt`, `TodayReserveChip.kt` | `Phase9ExtensionsTest.kt` | ✅ Passou |

---

## 3. Migrações (Room e Supabase SQL)

### 3.1 Room (`CostCenterDatabase`)
- **Versão atual:** `4` (`app/schemas/com.fernando.centraldomotorista.data.local.CostCenterDatabase/4.json` exportado)
- **Migrations implementadas e testadas:**
  - `MIGRATION_1_2` (`CostCenterDatabaseMigrationTest.kt`)
  - `MIGRATION_2_3` (`CostCenterDatabaseMigrationTest.kt`)
  - `MIGRATION_3_4` — adiciona tabela `notified_events` (`CostCenterDatabaseMigration3To4Test.kt`)
- **Fallback destrutivo:** ausente; `UserDatabaseGuard.kt` isola banco por `userId`.

### 3.2 Supabase SQL (`docs/backend/migracao-centro-de-custos.sql`)
- **Tabelas criadas:** `bank_accounts`, `vaults`, `vault_ledger`, `expense_settlements`, `fixed_costs`, `fixed_cost_versions`, `fixed_cost_payments`, `card_invoice_payments`, `cost_center_settings`, `reserve_allocations`, `reserve_allocation_days`, `card_account_links` (12 tabelas) + view `vault_balances` + função `get_vault_balances()`.
- **Tabelas legadas (`expenses`, `credit_cards`, `part_maintenance`):** inalteradas pela migração.
- **Status de execução via MCP:** ⛔ **Pendente de execução manual no projeto Supabase do app**. O servidor Supabase MCP conectado nesta sessão lista apenas a organização `devsouzarte` com os projetos `mapeamento-mapa-rua` (`ocgzcidtyxrekybszsov`) e `Koinonia_v3` (`wpgplnsopcqoldqalhrq`, inativo). Por segurança, o SQL não foi aplicado em projeto divergente.

---

## 4. Versões das Dependências (`gradle/libs.versions.toml`)

- AGP: `8.8.2` | Kotlin: `2.1.0` | KSP: `2.1.0-1.0.29`
- Compose BOM: `2024.12.01` | Navigation Compose: `2.8.8` | Lifecycle: `2.8.7` | Activity Compose: `1.10.1`
- Hilt: `2.55` | Hilt Ext (`androidx.hilt`): `1.2.0`
- Room: `2.6.1` | WorkManager: `2.10.0` | DataStore: `1.1.2`
- Retrofit: `2.11.0` | OkHttp: `4.12.0` | Coroutines: `1.10.1`
- Supabase-kt BOM: `3.1.1` | Ktor: `3.1.1`
- Testes: JUnit `4.13.2`, Turbine `1.2.0`, Robolectric `4.14.1`, AndroidX Test Core `1.6.1`

---

## 5. Auditoria de Segurança e Integridade

1. **RLS e GRANTs no SQL (`docs/backend/migracao-centro-de-custos.sql`):**
   - Todas as 12 tabelas possuem `ENABLE ROW LEVEL SECURITY` e políticas restritas a `authenticated` com `auth.uid() = user_id`.
   - `REVOKE ALL ... FROM anon` aplicado em todas as tabelas, na view `vault_balances` e na função `get_vault_balances()`.
   - `vault_ledger` possui trigger `trg_vault_ledger_prevent_mutation` (`BEFORE UPDATE OR DELETE`) e `GRANT SELECT, INSERT ON TABLE public.vault_ledger TO authenticated` (sem `UPDATE` ou `DELETE`).
2. **Busca por stubs/mocks/TODOs em `app/src/main/java`:**
   - Resultado: 1 ocorrência textual legítima de UX (`RelatoriosComponents.kt:484` — `"Programe a manutenção preventiva desta peça/serviço em breve."`), **0 stubs ou mocks em produção**.
3. **Busca por testes desabilitados ou asserções vazias em `app/src/test`:**
   - Resultado: **0 ocorrências** de `@Ignore`, `assertTrue(true)` ou `assertEquals(n, n)`.
4. **Busca por segredos no código:**
   - Resultado: **0 ocorrências** de `service_role`, chaves privadas ou segredos hardcoded (apenas referências de UI de senha em `LoginScreen.kt` e `KeyboardType.NumberPassword` em `MealExpenseScreen.kt`).

---

## 6. Verificação Manual Pendente (Aparelho Real + Supabase Produção)

Os itens abaixo dependem de aparelho Android físico/emulador e do projeto Supabase de produção (`centraldomotorista`):

1. **Aplicar SQL no Supabase de produção:** executar `docs/backend/migracao-centro-de-custos.sql` e validar com `docs/backend/validacao-centro-de-custos.sql`.
2. **Testes no aparelho (fluxo ponta a ponta):**
   - Lançar manutenção (PIX com saldo parcial na caixinha + restante na conta, Cartão e Dinheiro).
   - Lançar Combustível e Alimentação em PIX e Cartão de Débito (vinculando conta).
   - Conferir Histórico (Lucro real vs. Lucro estimado nos períodos Hoje, 7 dias, Mês) e Home (`TodayReserveChip`).
   - Conferir Cartões (fatura de crédito, pagamento total/parcial sem alterar lucro, extrato de débito).
   - Conferir Faturas (baixa de fatura com prévia de aporte proporcional e desfazer baixa).
   - Conferir tela "Reserva a separar", "Contas & Caixinhas" e "Custos Fixos" (informar valor, editar, pagar, excluir e readicionar do catálogo).
   - Testar modo offline (lançar movimentação na caixinha, fechar o app, reconectar e validar sincronização do outbox) e notificação sem permissão `POST_NOTIFICATIONS`.
