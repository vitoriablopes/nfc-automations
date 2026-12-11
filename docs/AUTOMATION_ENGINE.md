# Motor de automações

O motor (`automation/engine`) é Kotlin puro: recebe tudo por interfaces (`ActionRegistry`, `VariableStore`, `ExecutionRecorder`, `DeviceState`, `UserInteraction`, `Clock`), o que permite testá-lo na JVM com serviços falsos.

## Componentes

- **`ExecutionRunner`** — executa o fluxo de uma automação: condição inicial, blocos, políticas de erro, tempo limite, subautomações, registro no histórico.
- **`AutomationEngine`** — coordena execuções: política de concorrência por automação, cancelamento, lista de execuções ativas (`StateFlow`), que alimenta a interface e o serviço em primeiro plano.
- **`ExecutionContext`** — variáveis locais, contexto do gatilho, último resultado; resolve `${nome}`.
- **`ConditionEvaluator`** — avalia condições (horário, dia, data, bateria, conectividade, Wi-Fi, Bluetooth, variáveis, comparação, resultado anterior, status HTTP, app instalado, permissão, temporizador ativo, última execução, E/OU/NÃO).
- **`Interpolator`**, **`MathExpression`**, **`Compare`**, **`JsonPath`** — utilitários seguros (sem `eval`).
- **`TriggerGate`** — debounce por chave (intervalo mínimo + limite por janela).
- **`TagDispatchPlanner`** — escolhe o que uma tag executa.

## Blocos

| Bloco | Descrição |
|---|---|
| `action` | Uma ação do catálogo, com parâmetros, variável de saída, confirmação, tempo limite e política de erro |
| `if` | SE / SENÃO SE / SENÃO |
| `repeat` | Repetir N vezes ou enquanto a condição for verdadeira (`${loop.index}`, `${loop.count}`) |
| `wait` | Esperar duração, até um horário ou até uma condição (com tempo máximo) |
| `parallel` | Ramos simultâneos (ações do mesmo grupo de recurso nunca rodam ao mesmo tempo) |
| `sub` | Executar outra automação (aguardando ou não); ciclos e profundidade > 8 são bloqueados |
| `stop` | Encerrar com sucesso ou falha |

Blocos desativados são pulados e registrados como "ignorados".

## Estados de execução

Pendente → Em execução → (Aguardando | Aguardando interação do usuário) → Concluída | Concluída parcialmente | Ignorada (condição inicial) | Falhou | Cancelada | Bloqueada por permissão | Interrompida pelo sistema.

Ao abrir o app, execuções que ficaram "em andamento" (processo encerrado) são marcadas como **Interrompida pelo sistema** e **nunca são retomadas automaticamente** — ações potencialmente irreversíveis não se repetem.

## Resultado das ações

Cada ação retorna `VERIFIED` (o app confirmou o efeito, ex.: volume lido de volta), `REQUESTED` (pedido entregue ao sistema sem confirmação, ex.: abrir um app), `SUCCESS` (operação interna), `SKIPPED`, `FAILED` ou `BLOCKED_PERMISSION`. O histórico mostra essa diferença (✓ / →).

## Tratamento de erros (por ação)

- **Interromper automação** (padrão)
- **Ignorar e continuar** (resultado final "parcial")
- **Tentar novamente** (N vezes, intervalo; aviso para ações não idempotentes)
- **Ação alternativa** (lista de blocos)
- **Automação de recuperação** (subautomação)
- **Perguntar ao usuário** (tentar de novo / continuar / encerrar)

Tempo limite: por ação (padrão configurável, 60 s; ações que esperam o usuário não têm limite) e por automação (padrão 120 min, teto global configurável).

## Concorrência

Por automação: ignorar nova solicitação (padrão), cancelar a anterior, enfileirar, ou permitir paralelo. Ações declaram `resourceGroup` (`ui`, `audio`, `system`, `spotify`, `torch`); o `ResourceLocks` garante exclusão mútua entre execuções e ramos paralelos.

## Variáveis

| Escopo | Duração | Como criar |
|---|---|---|
| Contexto | Sempre disponíveis | `tag.id`, `tag.name`, `automation.id`, `automation.name`, `execution.id`, `trigger.type`, `date`, `date.br`, `time`, `datetime`, `timestamp`, `weekday`, `battery`, `charging`, `last.status`, `last.message`, `last.output` |
| Local | Uma execução | "Variável de saída" de uma ação ou "Definir variável" (local) |
| Global | Até o app ser encerrado | "Definir variável" (global) |
| Persistente | Permanente (Room) | "Definir variável" (persistente), contadores, registrar horário |

Resolução: local → contexto → global → persistente.

### Interpolação

`${nome}` em qualquer parâmetro. Filtros: `${x|upper}`, `|lower`, `|trim`, `|default:valor`, `|raw`, `|url`, `|json`, `|header`. Sem filtro, o valor é escapado conforme o campo:

- **URL**: codificado como componente; se a variável começa a URL (`${base}/rota`) entra sem alteração.
- **JSON**: escapado como conteúdo de string (aspas, barras, controles).
- **Cabeçalho**: quebras de linha removidas.

`$${x}` produz o texto literal `${x}`. Variáveis sem valor viram texto vazio e geram um aviso no histórico.

## Gatilhos

| Gatilho | Implementação |
|---|---|
| Tag NFC | `NfcReceiverActivity` (app fechado) ou reader mode (app aberto) |
| Manual / favoritos | Lista de automações, tela inicial |
| Atalho na tela inicial | `ShortcutManagerCompat.requestPinShortcut` → `RunActivity` (não exportada) |
| Horário programado | `AlarmManager` exato quando permitido; reagendado após reinício |
| Término de temporizador | `TimerManager` (por nome ou qualquer) e "ao terminar, executar" |
| Término de outra automação | Filtro por resultado (qualquer / sucesso / falha) |

Gatilhos em segundo plano de automações que exigem confirmação/biometria geram uma notificação para o usuário concluir.

## Limites de segurança

Repetições (padrão 1000), duração máxima (360 min), profundidade de subautomações (8), tempo por ação — todos configuráveis em Ajustes › Execução.
