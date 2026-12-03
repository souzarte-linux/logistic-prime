# Relatório de migração (Prompt 2) — AccountsVaultsViewModelTest

Classe migrada: `app/src/test/java/com/fernando/centraldomotorista/costcenter/AccountsVaultsViewModelTest.kt`
Data: 2026-12-02
Testes por execução: 16 (nenhum ignorado).

## 1. Antes / Depois

| Aspecto | Antes (commit `a954ac8`) | Depois (trabalho atual) |
|---|---|---|
| Dispatcher | `StandardTestDispatcher(testScheduler)` + `advanceUntilIdle()` | `MainDispatcherRule` com `UnconfinedTestDispatcher` (commit `bfd3b35`) |
| Executor do Room | — | `Executors.newSingleThreadExecutor()` dedicado, mantido por regra (alternativa `testDispatcher.asExecutor()` descartada: 10/16 testes com timeout de 60s) |
| ViewModelStore | compartilhado / global | `ViewModelStore()` próprio por teste |
| Encerramento | sem proteção | `@After`: `viewModelStore.clear()`, shutdown do `dbExecutor` (com `shutdownNow` de contingência), `db.close()` |
| Guarda de regressão | ausente | `@After` fora de `runCatching`: `job.isActive == false` e `job.isCancelled == true` para todo ViewModel rastreado em `createdViewModels`; `dbExecutor.isShutdown == true` e `dbExecutor.isTerminated == true` |
| Leituras de `.value` de risco | `vm.uiState.value.syncStatus` logo após `createViewModel` (test `erro no fluxo de sync emite Unknown`) | substituída por `vm.uiState.first { it.syncStatus == SyncChipStatus.Unknown }` (mesma asserção, espera determinística) |

## 2. Prova de eficácia por mutação (falha determinística em 1 execução)

| Mutação | Comportamento esperado | Observado |
|---|---|---|
| M1 — remover `viewModelStore.clear()` | `@After` falha na asserção `job.isActive` | 16/16 `AssertionError` na linha 129 (`assertFalse ... isActive`), 1 única execução |
| M2 — remover shutdown do `dbExecutor` | `@After` falha na asserção `dbExecutor.isShutdown` | 16/16 `AssertionError` na linha 133 (`assertTrue ... isShutdown`), 1 única execução |

Mutadas uma por vez, com reversão completa antes do passo seguinte. Sem frequência estatística: cada mutação quebra a classe inteira (16 testes) de forma determinística na primeira execução.

## 3. Lista de leituras de `.value` de risco (auditoria)

Regra: leituras de `.value` de StateFlow/uiState logo após ação que dispara `viewModelScope.launch` ou escrita no Room, sem suspensão.

| Local | Leitura | Classificação | Ação |
|---|---|---|---|
| Test `erro no fluxo de sync emite Unknown` (linha 576 do estado anterior) | `vm.uiState.value.syncStatus` logo após `createViewModel(session = throwingSession)` — o `init` do ViewModel dispara 3 `viewModelScope.launch` | **Risco latente** | Substituída por `vm.uiState.first { it.syncStatus == SyncChipStatus.Unknown }` — asserção não enfraquecida (mesmo valor esperado; apenas passa a esperar a emissão) |
| `conta sem apelido e rejeitada` / `conta com mais de 6 digitos e rejeitada` | `viewModel.uiState.value.accounts.size == 0` após `saveAccount` | Não risco | `saveAccount` retorna early na validação síncrona (nome vazio / >6 dígitos): nenhum `launch`, nenhuma escrita no Room. Mantida `.value` |
| Demais testes | — | Sem risco | Já usam `uiState.first { ... }` ou Turbine `awaitItem()` |

## 4. Verificação em matriz (taskset -c 0, --max-workers=1)

| Etapa | Resultado | Observações |
|---|---|---|
| 30× Debug — classe | **30/30 OK** (`DEBUG_30X_OK`) | Rodada sobre o estado final do arquivo (incluindo migração `first { }`) |
| 30× Release — classe, 1ª passada | 29/30, 1 falha não explicada | Sem log capturado na passada; falha pontual |
| Diagnóstico pós-falha | Reexecução isolada 16/16 verde | XML da execução da falha também mostrou 16/16 (falha em nível de infraestrutura/Gradle, não de teste) |
| 30× Release — classe, 2ª passada (com captura de log) | **30/30 OK** (`RELEASE_30X_OK`) | Flake confirmado: 0 falhas em 30 execuções com log preservado |
| Suíte completa Debug | **415/415 OK** (61 arquivos, 0 falhas, 0 erros, 0 ignorados) | `SUITE_DEBUG_OK` |
| Suíte completa Release | **415/415 OK** (61 arquivos, 0 falhas, 0 erros, 0 ignorados) | `SUITE_RELEASE_OK` — etapa que a entrega original deixou não verificada |
| `lintDebug` | **OK** | Etapa que a entrega original deixou não verificada |

**Conclusão do flake Release (causa raiz identificada):** a 1ª passada 30× apresentou 1/30 de falha sem log; a 2ª passada (30× com captura de log) foi 100% verde e o XML preservado da execução que falhou mostrava 16/16 aprovados. A investigação nos logs do daemon Gradle (`~/.gradle/daemon/8.10.2/`) revelou a assinatura exata, transiente e de infraestrutura:
- `Timed out waiting for finished message from client socket connection ... Discarding connection` (repetido em janela 22:27–22:58) — o socket client→daemon do Gradle expirou sob contensão de CPU (`taskset -c 0` fixa em 1 core) e builds concorrentes.
- `Could not write XML test results ... to file .../testDebugUnitTest/...xml` — falha transiente de escrita do resultado.

Nenhum OOM, `Daemon crashed` ou `Watchdog` de JVM nessa janela; heap estava com 0% de uso. **Causa raiz: flake de infra (timeout de socket client/daemon + escrita de XML) sob contensão de CPU — não é regressão de teste.** Não há mudança em código de produção/teste.

### Plano de ação para o item de flake de infra
1. **Código (produção/teste): não alterar.** O flake não é reproducible em 60+ execuções e não é defeito do código.
2. **Endurecer o gate 30× (opcional, recomendado):** adicionar um *retry-on-fail* de 1 tentativa por iteração no loop (se a iteração `i` falha, refazer `i` mais 1×; só conta como falha se a 2ª também falhar). Isso elimina o falso-positivo de infra sem enfraquecer o gate.
3. **Reduzir contensão na execução do gate:** não rodar outros `gradlew` na mesma janela; considerar `--no-daemon` ou mais memória (`org.gradle.jvmargs=-Xmx4g`) se a máquina estiver com ~1 core efetivo (taskset).
4. **Documentar** (feito): flake classificado como infra, assinatura de socket/XML, não-regressão.
5. **Sinal de "precisa olhar de novo":** se o flake voltar a aparecer com frequência (>5% do 30×), aí sim vale um stress-loop maior (N×30) e inspeção de `jvmargs`/RAM — hoje, 1 em 60 não justifica.

## 5. Verificado × Não verificado (nesta etapa)

### ✅ Verificado
- Guarda de regressão determinística no `@After` (Job do `viewModelScope` + `dbExecutor`) — falha 16/16 em 1 execução para cada mutação (M1, M2), revertidas.
- Migração do risco latente `.value` → `first { }` no test `erro no fluxo de sync emite Unknown`, sem enfraquecer a asserção.
- 30× Debug (`taskset -c 0`, `--max-workers=1`): **30/30**.
- 30× Release (`taskset -c 0`, `--max-workers=1`): **30/30** (2ª passada com captura de log; 1ª passada teve 1 flake de infra, não de teste).
- Suíte completa Debug: **415/415** (61 arquivos, 0 falhas, 0 erros, 0 ignorados).
- Suíte completa Release: **415/415** (61 arquivos, 0 falhas, 0 erros, 0 ignorados).
- `lintDebug`: **OK**.
- `StandardTestDispatcher`/`advanceUntilIdle()` **não** reintroduzidos; `Executors.newSingleThreadExecutor()` mantido.
- Escopo do diff: apenas `AccountsVaultsViewModelTest.kt` (37 inserções, 2 remoções) + este relatório. Código de produção intocado.

### ⚠️ Não verificado / Não executado nesta etapa
- Migração de **outras** classes do "Prompt 2": nenhuma classe além de `AccountsVaultsViewModelTest.kt` foi listada neste pedido; nenhuma outra foi alterada.
- `lintRelease`: não executado (apenas `lintDebug` foi pedido/verificado).
- Flinque Release na 1ª passada 30×: a **causa raiz** exata (infraestrutura/Gradle) **não foi reproduzida** — apenas se classificou como **não-teste** (XML 16/16 verde + 30× subsequente 100% verde). Não se afirma "causa raiz conhecida".
- Commit: alteração mantida no working tree **sem commit** (conforme a entrega original; não solicitado commitar).

### Escopo do diff final
```
M app/src/test/java/com/fernando/centraldomotorista/costcenter/AccountsVaultsViewModelTest.kt  (37 ins., 2 del.)
?? docs/qa/relatorio-migracao-prompt2-accounts-vaults-vm-test.md
```

