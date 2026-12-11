# Testes

## Automatizados (rodam no CI a cada push)

`./gradlew testDebugUnitTest` — testes JVM em `app/src/test`:

| Arquivo | Cobre |
|---|---|
| `EngineTest` | fluxo linear, falha interrompe, continuar (parcial), nova tentativa, ação alternativa, blocos desativados, SE/SENÃO SE/SENÃO por variável e por horário, limite de repetições, laço "enquanto" com limite, interpolação com saídas e contexto, encerrar com falha, condição inicial, confirmação recusada, ciclo de subautomações, execução paralela, política "ignorar nova solicitação", cancelamento |
| `LogicTest` | escape de interpolação (JSON, URL, cabeçalho, filtros, literal), expressões matemáticas (inclusive erros e funções proibidas), comparações, JsonPath, debounce, planejador de tags (alternância, menu, primeira com condição), serialização ida-e-volta do fluxo, validação de parâmetros |
| `ParsersTest` | links do Spotify, cURL, remoção de segredos (Redactor), codec NDEF (UUID, URI, texto, Wi-Fi WSC, QR de Wi-Fi, hex), cliente HTTP com MockWebServer (retry só em GET, Idempotency-Key, bloqueio de HTTP) |

Integrações externas são testadas com **serviços falsos** (`Fakes.kt`, MockWebServer); nada nos testes é apresentado como integração real.

### Teste de fumaça em emulador

O CI também sobe um emulador Android 14, instala o APK, abre ~20 telas por rota (`MainActivity --es route …`) e falha se houver `FATAL EXCEPTION`/ANR. As capturas ficam no branch `ci-logs` (pasta `smoke/`). Script: `scripts/smoke.sh`.

### Modo de teste interno

Em **NFC › tag › Simular leitura**, a tag é processada como se tivesse sido lida (debounce, comportamento, automações), sem hardware. É acessível apenas pela interface do app (a `RunActivity` não é exportada).

No editor: **Testar ação** (executa um bloco isolado e mostra o log) e **Salvar e testar** (automação completa).

### Ainda não automatizado

- Testes instrumentados de Room/migrações (`MigrationTestHelper`) — necessários quando houver a versão 2 do banco.
- Testes de UI com Compose Test.

## Testes físicos (com tags NFC reais)

Use NTAG213/215/216 e um aparelho Samsung com Android 16, se possível. Registre os resultados em FEATURES.md.

**NFC**
1. Ler uma tag vazia, uma com URL e uma NTAG215 — conferir UID, modelo, capacidade, registros e dump.
2. Gravar URL; ler a tag num iPhone e noutro Android sem o app (Cenário B).
3. Gravar Wi-Fi; testar em outro Android; conferir o QR Code com a câmera.
4. Gravar vários registros; conferir "espaço necessário" e a verificação após gravar.
5. Copiar tag A → B; exportar/importar JSON; apagar; formatar uma tag nova.
6. (Opcional, tag descartável) Tornar somente leitura.

**Tags de automação**
7. Registrar com identificador gravado (mantendo e sem manter registros).
8. Registrar por UID; com o app aberto deve funcionar; com o app fechado, só com a opção de UID ativa.
9. App aberto / minimizado / removido dos recentes / após "Forçar parada" / tela bloqueada / tela desligada / NFC desligado.
10. Encostar e manter a tag: não deve repetir; afastar e reaproximar antes do intervalo mínimo: ignorada.
11. Tag desconhecida (identificador de outro aparelho): não executa nada.

**Cenários de aceitação**
- **A — Tag de estudo**: volume 35%, Spotify (playlist), temporizador 45 min, abrir página "Cálculo 3"; sair do app; aproximar; ver histórico.
- **C — App próprio**: comando com credencial Bearer para um Worker de teste; conferir status, corpo e campos extraídos.
- **D — Condicional por horário**: modelo "Playlist conforme o horário"; testar alterando o relógio do aparelho.
- **E — Alternância**: modelo "Alternar entre dois estados" (ou duas automações + comportamento "Alternar").
- **F — Persistência**: reiniciar o celular; automações, associações, variáveis e horários continuam.
- **G — Falha de integração**: sem Spotify instalado / sem internet; conferir política de erro e causa no histórico.
- **H — Segurança**: importar automação (chega desativada); tag desconhecida; testar Intent para componente não exportado (recusado).
- **I — Backup**: exportar, apagar dados do app, importar, conferir fluxos.
- **J — Permissões negadas**: negar notificações, DND, alarmes exatos; o app não fecha e explica a limitação.

**Spotify**: conectar com Client ID/SHA-1 corretos; tocar faixa (Premium), playlist a partir da faixa 3, aleatório; testar com Spotify fechado; testar sem Premium.
