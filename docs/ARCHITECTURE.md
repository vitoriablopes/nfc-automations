# Arquitetura

## Visão geral

```
┌──────────── Interface (Jetpack Compose, Material 3) ─────────────┐
│ feature/home · automations · editor · nfc · integrations ·        │
│ history · settings          ui/components · ui/theme              │
└──────────────┬───────────────────────────────────┬───────────────┘
               │ definições de ação (metadados)     │ repositórios (Flow)
┌──────────────▼──────────────┐     ┌──────────────▼───────────────┐
│ automation/engine (puro)    │     │ core/data · core/database     │
│ ExecutionRunner, Engine,    │◄────│ Room, DataStore, Keystore     │
│ condições, variáveis,       │     └──────────────────────────────┘
│ interpolação, debounce      │
└──────────────┬──────────────┘
               │ ActionExecutor (interface)
┌──────────────▼──────────────────────────────────────────────────┐
│ automation/actions — módulos: App, WebApp, Audio, Spotify,       │
│ System, Time, Notify, Data, Http                                 │
└──────────────┬──────────────────────────────────────────────────┘
               │
┌──────────────▼──────────────────────────────────────────────────┐
│ integration/android (launcher, DND, timers, permissões, interação)│
│ integration/http (OkHttp) · integration/spotify (App Remote SDK)  │
│ nfc (NdefCodec puro, NfcTools, NfcSession, RecordFactory)          │
└─────────────────────────────────────────────────────────────────┘
```

## Módulos

O enunciado sugere módulos Gradle separados (`core/model`, `automation/engine`…). Para o tamanho atual, optou-se por **um único módulo `app`** com pacotes equivalentes — menos configuração e builds mais rápidos — mantendo as mesmas fronteiras:

| Pacote | Responsabilidade | Depende de Android? |
|---|---|---|
| `core.model` | Modelo de fluxo (blocos), condições, definições de ação | Não |
| `automation.engine` | Motor, contexto, condições, interpolação, expressões, debounce, planejador de tags | Não (testável em JVM) |
| `core.database` | Entidades e DAOs Room, conversores | Room |
| `core.data` | Repositórios; implementações de `VariableStore`, `ExecutionRecorder` | Room |
| `core.security` | `Crypto` (AES-GCM com chave no Android Keystore), `Redactor` | Parcial |
| `core.settings` | Preferências (DataStore) | Sim |
| `automation.actions` | Catálogo e executores de ações | Sim |
| `automation.triggers` | `RunCoordinator`: tags, horários, temporizadores, término de automações | Sim |
| `integration.*` | Android, HTTP, Spotify, apps web | Sim |
| `nfc` | `NdefCodec` (puro), `NfcTools`, `NfcSession`, `RecordFactory` | Parcial |
| `service` | `ExecutionService` (primeiro plano), `RunActivity`, `NfcReceiverActivity` | Sim |
| `feature.*`, `ui.*` | Telas e componentes | Sim |

A extração para módulos Gradle é direta porque `core.model` e `automation.engine` não importam nada de Android.

## Decisões

- **Injeção de dependências manual** (`AppContainer`) em vez de Hilt: o enunciado aceita "mecanismo equivalente"; evita processamento de anotações extra e simplifica o build.
- **Fluxo como árvore serializada**: a automação guarda o fluxo (`Flow`) em JSON numa coluna Room, com `schemaVersion`. Os conceitos `ActionNode`/`FlowEdge` do enunciado são representados por `Step` (nós) e pelo aninhamento (arestas implícitas: sequência, ramos, corpo de repetição, ramos paralelos, ações alternativas). Isso garante que o modo simples (cartões) e o motor usem exatamente o mesmo modelo. O editor de fluxograma (Fase 4) poderá projetar essa árvore em nós/arestas; fluxos com saltos arbitrários exigiriam um `FlowGraph` adicional.
- **Definição × implementação**: `ActionDefinition` (metadados, esquema de parâmetros, permissões, restrições, saídas, erros, grupo de recurso) é separada do `ActionExecutor`. O editor só conhece definições.
- **Parâmetros como texto** com `ParamSpec` tipado: permite `${variáveis}` em qualquer campo e validação/escape por contexto (URL, JSON, cabeçalho).
- **Gatilhos em tabela própria** (`triggers`): uma automação pode ter vários gatilhos; uma tag pode acionar várias automações (ordem em `sortOrder`, comportamento na tag).
- **Spotify SDK opcional na compilação**: source sets `src/spotify` e `src/nospotify` escolhidos conforme a presença do `.aar`.
- **Abertura de apps**: `ActivityLauncher` respeita as restrições de abertura em segundo plano (BAL) do Android 10+.

## Banco de dados (Room, versão 1)

Tabelas: `tags`, `automations`, `triggers`, `executions`, `execution_logs`, `variables`, `credentials`, `categories`, `webapps`, `timers`. Esquema exportado em `app/schemas/`. Migrações são registradas em `AppDatabase.MIGRATIONS` (nunca destrutivas).

Entidades citadas no enunciado: `Tag` → `TagEntity`; `Automation` → `AutomationEntity`; `Trigger` → `TriggerEntity`; `ActionNode`/`FlowEdge`/`Condition` → dentro de `Flow` (JSON); `Variable` → `VariableEntity` (persistentes; globais em memória); `Integration` → `WebAppEntity` + configurações; `CredentialReference` → `CredentialEntity` (valor cifrado); `Execution`/`ExecutionLog`; `Category` → `CategoryEntity` (as categorias também podem ser texto livre na automação); `UserSettings` → DataStore.

## Fluxo de uma leitura NFC com o app fechado

1. O Android encontra o registro externo `nfcautomations.vitoria.br:tag` e entrega `ACTION_NDEF_DISCOVERED` à `NfcReceiverActivity` (tela translúcida).
2. `RunCoordinator.resolve` extrai o UUID (ou UID) e procura a tag cadastrada. Tags desconhecidas não executam nada.
3. `decide` aplica debounce, comportamento da tag (todas em ordem / alternar / primeira com condição / menu) e condições iniciais.
4. A activity pede confirmação/biometria se a automação exigir e chama `AutomationEngine.start` (política de concorrência).
5. `ExecutionService` sobe em primeiro plano enquanto houver execuções. A activity mostra o progresso, permite parar e fecha sozinha ao concluir com sucesso.
