# Estado das funcionalidades

Classificação:

- ✅ **Implementada e testada** — coberta por testes automatizados (JVM) e/ou verificada no teste ponta a ponta do emulador Android 14 (CI).
- 📱 **Implementada, aguardando teste físico** — código completo e compilado, mas depende de hardware/serviços reais (NFC, Spotify, alarmes, permissões) ainda não validados num aparelho.
- 🟡 **Parcialmente implementada**
- 🔑 **Dependente de credenciais externas**
- 🗓️ **Planejada**
- ⛔ **Incompatível com determinada versão do Android**

> Nenhuma funcionalidade foi marcada como concluída só porque a tela existe. Até o primeiro teste num aparelho real, tudo o que toca hardware NFC, Spotify ou serviços do sistema está em 📱.

**Verificado no emulador (CI, sem NFC):** 23 telas abrem sem erros; modelo "Alternar entre dois estados" salvo, executado pelo editor e pela lista, alternando a variável persistente; histórico e detalhes da execução; automação com Não Perturbe sem permissão termina como "Bloqueada por permissão" sem travar e gera aviso na tela inicial; teste isolado de "Definir volume" verificado (8/15).

## Fundação

| Funcionalidade | Estado | Observações |
|---|---|---|
| Projeto Kotlin/Compose/Material 3, navegação inferior (5 abas) | ✅ | Compila no CI; telas abertas no emulador |
| Tema claro/escuro/automático, cor de destaque, Material You | 📱 | |
| Banco Room (10 tabelas), DataStore, esquema exportado | ✅ | Compilação + serialização testadas; migrações: nenhuma ainda |
| Interface em pt-BR | ✅ | |
| Preparação para internacionalização | 🟡 | `localeConfig` e strings do sistema em recursos; a maior parte dos textos ainda está no código Kotlin |

## NFC

| Funcionalidade | Estado | Observações |
|---|---|---|
| Leitura (UID, tipo, tecnologias, capacidade, gravável, bloqueável, registros, hex) | 📱 | Decodificação de registros ✅ (NdefCodec) |
| Identificação NTAG213/215/216 (GET_VERSION) e dump de memória | 📱 | |
| MIFARE Classic | ⛔ | Depende do chip NFC do aparelho; apenas leitura de metadados |
| Gravação: texto, URL, e-mail, telefone, SMS, vCard, geo, Wi-Fi, URI de app, Spotify, documento, rede social, MIME, externo, AAR, bruto | 📱 | Codificação ✅ (testes de texto, URI, Wi-Fi) |
| Prévia antes de gravar, conferência de UID, verificação após gravar | 📱 | |
| QR Code de Wi-Fi | ✅ | Texto do QR testado; renderização via ZXing |
| Apagar, formatar, copiar, exportar/importar, bloquear | 📱 | |
| Cadastro de tags (identificador gravado / UID) | 📱 | |
| Despacho com app fechado (NDEF externo próprio) | 📱 | |
| Reconhecimento por UID com app fechado (alias opcional) | 📱 | |
| Debounce por tag (intervalo, limite por minuto) | ✅ | `TriggerGate` testado |
| Comportamentos: todas em ordem, alternar, primeira com condição, menu | ✅ | Planejador testado; UI 📱 |
| Simular leitura (modo de teste interno) | 📱 | |

## Motor e editor

| Funcionalidade | Estado | Observações |
|---|---|---|
| Motor independente da UI (estados, IDs, histórico) | ✅ | 18 testes + execução real no emulador |
| SE/SENÃO SE/SENÃO, E/OU/NÃO | ✅ | |
| Repetir N vezes / enquanto, limites | ✅ | |
| Esperar (duração, horário, condição) | ✅ | duração testada |
| Paralelo com exclusão por recurso | ✅ | |
| Subautomações (ciclo/profundidade bloqueados) | ✅ | |
| Políticas de erro (interromper, continuar, repetir, alternativa, recuperação, perguntar) | ✅ | "perguntar" via fake |
| Tempo limite por ação e por automação | ✅ | |
| Concorrência (ignorar, cancelar, fila, paralelo) e cancelamento | ✅ | ignorar e cancelar testados |
| Variáveis locais/globais/persistentes, contexto, interpolação com escape | ✅ | |
| Expressões matemáticas seguras, JSON, comparação | ✅ | |
| Recuperação: execuções interrompidas não são retomadas | 📱 | |
| Editor em cartões: adicionar, remover, duplicar, arrastar e soltar, ativar/desativar, editar parâmetros, testar ação, testar automação | 🟡 | Adicionar, editar parâmetros, testar ação e salvar e testar ✅ no emulador; arrastar e soltar 📱 |
| Desfazer/refazer | 📱 | |
| Seletor visual de variáveis | 📱 | |
| Modelos prontos (14) | 🟡 | "Alternar" e "Pomodoro" ✅ no emulador; demais 📱. Sem credenciais fictícias |
| Editor de fluxograma (modo avançado) | 🗓️ | Fase 4 |
| Restauração de estado (volume, brilho, Não Perturbe) com política de alteração manual | 📱 | |

## Ações

| Grupo | Estado | Observações |
|---|---|---|
| Abrir app, URL, Deep Link, App Link, atalhos de apps, compartilhar texto/arquivo, abrir documento, mapas, composição de mensagem, telas do Android | 📱 | Abertura em segundo plano limitada pelo Android (notificação "Toque para abrir") |
| Enviar Intent + testador com resolução | 📱 | Construção/validação compilada; recusa componentes internos |
| Volume (definir, ajustar, silenciar, restaurar), comandos de mídia, áudio local | 🟡 | "Definir volume" ✅ (emulador); demais 📱 |
| Spotify: tocar (faixa/playlist/álbum/artista/podcast), começar em faixa, posição, aleatório, repetição, controles, música atual, abrir sem tocar | 🔑 | Requer Client ID + SHA-1 no painel do Spotify (Premium do dono do app) |
| Conversão de links do Spotify | ✅ | |
| Busca de músicas no Spotify | 🗓️ | |
| Não Perturbe (regra própria), brilho, vibração, lanterna, manter tela ativa, pedir Bluetooth, consultar bateria/conectividade | 📱 | |
| Ligar/desligar Wi-Fi, Bluetooth, dados, modo avião | ⛔ | Android 10+ (Bluetooth: 13+); o app abre o painel |
| Temporizador, cronômetro, Pomodoro, lembretes, alarme/temporizador no Relógio, registrar horário, duração | 📱 | |
| Notificações (com botões), toast, confirmação, entrada de texto, escolha, remover notificações | 📱 | |
| Variáveis, texto, JSON, expressão, data, UUID | ✅ | Lógica testada; variáveis persistentes verificadas no emulador |
| Requisição HTTP (métodos, query, headers, JSON/texto/form/multipart, Bearer/API Key/Basic/token OAuth, timeout, retries seguros, extração JSON, status de sucesso) | ✅ | Cliente testado com MockWebServer |
| OAuth 2.0 com fluxo de autorização no app | 🗓️ | Hoje: token obtido externamente, guardado como credencial |
| Construtor HTTP (testar, copiar cURL, importar cURL, salvar como automação) | 📱 | Parser de cURL ✅ |
| Apps web personalizados: rotas, PWA, comandos com campos amigáveis | 📱 | |
| Automação de interfaces (acessibilidade) | 🗓️ | Fase 5 |

## Gatilhos

| Gatilho | Estado |
|---|---|
| Tag NFC, manual, favoritos | 📱 |
| Atalho fixado na tela inicial | 📱 |
| Horário programado (dias da semana) | 📱 |
| Término de temporizador, término de outra automação | 📱 |
| Widget | 🗓️ |
| Bluetooth, Wi-Fi, carregamento, bateria, notificação, região, boot, comando externo | 🗓️ (como **condições**, Bluetooth/Wi-Fi/carregamento/bateria já existem 📱) |

## Dados, segurança e sistema

| Funcionalidade | Estado | Observações |
|---|---|---|
| Credenciais cifradas (Keystore) referenciadas por ID, hosts permitidos | 📱 | |
| Remoção de segredos em logs/exportação | ✅ | |
| Histórico com linha do tempo (verificada × solicitada), limpar, exportar sem dados sensíveis | 🟡 | Linha do tempo ✅ (emulador); exportação 📱 |
| Biometria/confirmação por automação | 📱 | |
| Exportar/importar automações e backup completo (JSON versionado, prévia, importação desativada) | 📱 | |
| Central de permissões, diagnóstico Samsung | 🟡 | Telas ✅; bloqueio por permissão negada ✅ (emulador); fluxo de concessão 📱 |
| Serviço em primeiro plano com "Parar tudo" | 📱 | |
| Sincronização entre dispositivos | 🗓️ | |
| Integração direta com Firebase | 🗓️ | Recomendado hoje: Worker + HTTP (INTEGRATIONS.md) |
| Testes instrumentados (Room, UI) | 🗓️ | |
