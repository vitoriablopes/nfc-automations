# NFC: formatos, leitura, gravação e despacho

## Tecnologias suportadas

Leitura via API nativa (`android.nfc`): NDEF, NfcA, NfcB, NfcF, NfcV, IsoDep, MIFARE Ultralight e MIFARE Classic (quando o hardware suporta — muitos chips não-NXP, inclusive em alguns Samsung, não leem MIFARE Classic).

Tags recomendadas: **NTAG213** (144 bytes; ~137 utilizáveis em NDEF), **NTAG215** (504; ~496) e **NTAG216** (888; ~868). O modelo é identificado pelo comando `GET_VERSION` (0x60) e a memória acessível é lida página a página (4 bytes); páginas protegidas encerram a leitura sem erro.

O que a leitura mostra: UID (quando disponível), tipo, tecnologias, capacidade, espaço usado/livre, gravável, pode bloquear, registros NDEF (decodificados e em hexadecimal) e dump da memória. Tudo pode ser copiado.

> O UID pode não ser único, pode ser aleatório (ex.: alguns cartões ISO-DEP e celulares emulando tags) e pode ser clonado. O app **nunca** usa o UID como autenticação.

## Tags de automação

### Modo 1 — identificador gravado (recomendado)

Um registro NDEF de **tipo externo** NFC Forum:

```
TNF  = 0x04 (External)
Tipo = "nfcautomations.vitoria.br:tag"
Payload (ASCII) = "nfca:1:<UUID v4 da tag cadastrada>"
```

- Nenhum comando é gravado: o UUID só aponta para um cadastro local. Uma tag com UUID desconhecido não executa nada.
- O registro é colocado **em primeiro lugar** (o despacho do Android olha o primeiro registro). Registros anteriores podem ser mantidos depois dele; nesse caso, outros celulares passam a ignorar o conteúdo antigo (ex.: uma URL).
- Opcional (Ajustes › Execução): incluir um **Android Application Record** (`android.com:pkg`), que força o Android a abrir este app mesmo que outro tenha um filtro concorrente. Em celulares sem o app, o AAR abre a Play Store — por isso vem desativado.

Intent filter (em `AndroidManifest.xml`):

```xml
<action android:name="android.nfc.action.NDEF_DISCOVERED" />
<data android:scheme="vnd.android.nfc" android:host="ext"
      android:pathPrefix="/nfcautomations.vitoria.br:tag" />
```

Não há filtros genéricos: o app não intercepta URLs, textos ou tags de outros apps.

### Modo 2 — UID (sem gravar nada)

O UID da tag é associado a um cadastro local. Funciona:

- com o app aberto (reader mode), sempre;
- com o app fechado, **somente** se "Reconhecer tags por UID com o app fechado" estiver ativo (Ajustes › Execução). Isso liga um `activity-alias` com `TECH_DISCOVERED`, que só recebe tags que nenhum outro app/filtro reivindicou (ex.: tags vazias). Tags com URL vão para o navegador, não para o app.

## Despacho NFC e estados do aparelho

| Situação | Comportamento |
|---|---|
| App aberto | Reader mode da `MainActivity`; telas que pedem uma tag a recebem; senão, executa as automações da tag cadastrada (pode ser desligado) |
| App minimizado ou removido dos recentes | `NfcReceiverActivity` é aberta pelo sistema (modo 1) |
| App **interrompido à força** | O Android não entrega Intents a apps em estado "stopped" até que sejam abertos manualmente. Abra o app uma vez |
| Tela desbloqueada | Leitura normal |
| Tela bloqueada | Em geral o Android não lê tags com a tela bloqueada; alguns aparelhos leem, mas exigem desbloqueio para abrir a atividade |
| Tela desligada | NFC inativo |
| NFC desligado | Nada é lido; a tela inicial avisa |
| Leituras repetidas | Enquanto a tag fica encostada, o Android não a relê. Debounce adicional por tag (intervalo mínimo, limite por minuto) |

"Fechado" (sem processo) é diferente de "interrompido à força": no primeiro caso o sistema inicia o app normalmente.

### Android 16

No Android 16, tags NDEF com URL `http`/`https` são entregues como `ACTION_VIEW` (navegador/App Links), e não como `NDEF_DISCOVERED`. As tags de automação deste app usam o tipo externo próprio e **não dependem de URLs**. Para que uma tag abra uma página **e** dispare automações, grave o identificador do app (1º registro) e use a ação "Abrir URL"/"Abrir página de app web" dentro da automação.

### Quando o sistema impede a execução automática

A tela de execução sempre aparece em primeiro plano após a leitura, então abrir apps funciona. Para gatilhos sem tela (horário, término de temporizador), o Android proíbe abrir outros apps; o app publica uma notificação **"Toque para abrir"** (ou abre diretamente se você conceder "Sobrepor a outros apps").

## Gravação

Registros disponíveis e compatibilidade (mostrada no app):

| Registro | Formato | Observação |
|---|---|---|
| Texto | RTD Text (UTF-8, idioma) | Exibido apenas |
| URL / documento / rede social | RTD URI (prefixo comprimido) | Abre em Android e iPhone XS+ |
| E-mail | `mailto:` com assunto/corpo | Envio manual |
| Telefone | `tel:` | Abre o discador |
| SMS | `sms:<número>?body=` | Envio manual; suporte limitado no iPhone |
| vCard | MIME `text/vcard` | iPhone não lê vCard em segundo plano |
| Localização | `geo:lat,lng?q=…` | iPhone não reconhece `geo:` |
| Wi-Fi | MIME `application/vnd.wfa.wsc` (Credential TLV) | Não garantido em todos os Android; iPhone não suporta. **QR Code gerado** como alternativa |
| URI de app | ex.: `obsidian://…` | Depende do app instalado |
| Link do Spotify | URL `open.spotify.com/...` | Abre no app ou navegador |
| MIME / tipo externo personalizados | — | Só apps que registraram o tipo |
| AAR | `android.com:pkg` | Ignorado pelo iPhone |
| Registro bruto | TNF + tipo/id/payload em hex | Avançado |

Antes de gravar: o app lê a tag e mostra conteúdo atual, novo conteúdo, espaço necessário, capacidade e aviso de sobrescrita. A gravação exige aproximar **a mesma tag** (UID conferido). Depois, relê e compara byte a byte ("Gravado e verificado").

## Ferramentas

Apagar NDEF (mensagem vazia), formatar para NDEF, copiar de uma tag para outra (somente NDEF), exportar/importar conteúdo (JSON com TNF/tipo/id/payload em hex), tornar somente leitura (exige digitar **BLOQUEAR**; irreversível na maioria das tags).

Não suportado por segurança: clonar UIDs, cartões bancários, crachás de acesso ou dados criptografados.
