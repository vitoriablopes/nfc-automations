# CLAUDE.md — contexto do projeto NFC Automations

## O que é

App Android nativo (Kotlin, Jetpack Compose, Material 3) de automações acionadas por NFC e outros gatilhos. Especificação completa original: ver histórico do projeto; resumo em README.md e docs/.

Dona do projeto: Vitória (usa celular Samsung; instala o APK pelas Releases do GitHub).

## Ambiente de build

- O ambiente de desenvolvimento do assistente **não tem Android SDK** e não acessa Maven/Google; a compilação acontece no **GitHub Actions** (`.github/workflows/build.yml`).
- Cada push em `main`: baixa o Spotify App Remote SDK → testes unitários → `assembleRelease` → publica logs/APK no branch **`ci-logs`** → teste de fumaça no emulador (capturas em `ci-logs:smoke/`) → Release `v0.3.N`.
- Para ler resultados: `git fetch origin ci-logs && git show origin/ci-logs:status.txt`, `…:build.log`, `…:tests.log`, `…:smoke/result.txt`, `…:smoke/*.png`.
- Erros de compilação Kotlin: `git show origin/ci-logs:build.log | grep '^e: '`.

## Arquitetura (resumo)

- `core.model` (puro): `Flow`/`Step` (árvore de blocos; discriminador JSON **"block"** — não use "type", conflita com `ActionStep.type`), `Condition`, `ActionDefinition`/`ParamSpec`.
- `automation.engine` (puro, testável): `ExecutionRunner`, `AutomationEngine`, `ExecutionContext`, `ConditionEvaluator`, `Interpolator`, `MathExpression`, `JsonPath`, `TriggerGate`, `TagDispatchPlanner`.
- `automation.actions`: catálogo (`ActionCatalog`) + módulos por categoria. Cada ação = `ActionDefinition` + `ActionExecutor`.
- `automation.triggers.RunCoordinator`: tags, horários, temporizadores, término de automações.
- `core.database` (Room v1, conversores em `Converters.kt` com **tipos explícitos** — o KSP não enxerga `serializer()` gerado), `core.data` (repositórios), `core.security` (`Crypto`, `Redactor`), `core.settings` (DataStore).
- `integration.android` (launcher com regras de abertura em segundo plano, DND, timers/alarms, permissões, interação), `integration.http` (OkHttp), `integration.spotify` (interface + `src/spotify` / `src/nospotify`).
- `nfc`: `NdefCodec` (puro), `NfcTools`, `NfcSession` (reader mode), `RecordFactory`.
- `service`: `ExecutionService` (FGS specialUse), `RunActivity` (não exportada), `NfcReceiverActivity` (exportada, filtro NDEF externo `nfcautomations.vitoria.br:tag`).
- DI manual: `AppContainer` (acesse com `context.appContainer`).

## Regras de manutenção

1. Manter o projeto compilável a cada push; corrigir erros antes de avançar.
2. Não substituir código funcional por placeholders; não simular funcionalidades.
3. Não inventar resultados de testes. Atualizar **docs/FEATURES.md** com o estado real (📱 até haver teste físico).
4. Nenhuma credencial no código, logs ou exportações. Novas ações que enviam dados devem usar `CredentialRepository.resolve` (registra no `Redactor`).
5. Ações novas: definir `ActionDefinition` (parâmetros com `escape` correto, `permissions`, `restrictions`, `resourceGroup`, `retrySafe=false` se alteram dados externos) e registrar o módulo em `ActionCatalog.create`.
6. Mudanças no banco: incrementar `version`, adicionar `Migration` em `AppDatabase.MIGRATIONS` (nunca destrutiva).
7. Respeitar as limitações do Android (abertura em segundo plano, Wi-Fi/Bluetooth, visibilidade de pacotes) — documentar em vez de contornar.
8. Interface em pt-BR; textos novos de preferência em `strings.xml`.

## Pendências conhecidas

Ver docs/ROADMAP.md. Principais: assinatura fixa (secrets `KEYSTORE_B64`/`KEYSTORE_PASSWORD`), testes físicos, editor de fluxograma, acessibilidade, widget, gatilhos avançados, sincronização.
