# logistic-prime (Central do Motorista)

Aplicativo Android nativo (Kotlin, Jetpack Compose, MVVM, Room) com sincronização opcional via Supabase.

## Configuração do ambiente local

1. Copie `local.properties.example` para `local.properties` (arquivo ignorado pelo Git).
2. Configure `sdk.dir` com o caminho do Android SDK.
3. Para conectar ao Supabase em desenvolvimento ou gerar builds de **release**, configure `SUPABASE_URL` e `SUPABASE_ANON_KEY` em uma das fontes abaixo (em ordem de prioridade):
   - Propriedade Gradle (`-PSUPABASE_URL=... -PSUPABASE_ANON_KEY=...`)
   - Variável de ambiente (`SUPABASE_URL`, `SUPABASE_ANON_KEY`)
   - `local.properties`

Sem essas variáveis, builds de `debug` e testes unitários usam `https://placeholder.invalid` (sem conexão ao Supabase), enquanto `assembleRelease` e `bundleRelease` são bloqueados.
