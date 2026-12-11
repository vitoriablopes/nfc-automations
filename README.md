# NFC Automations

Aplicativo Android nativo (Kotlin + Jetpack Compose + Material 3) para criar automações acionadas por **tags NFC** — e também por execução manual, atalhos na tela inicial, horários, término de temporizadores e término de outras automações.

Aproxime o celular de uma tag e o app pode, por exemplo: ativar o Não Perturbe, baixar o volume, tocar uma playlist específica no Spotify, iniciar um temporizador de 45 minutos e abrir a página "Cálculo 3" do seu app web — registrando cada passo no histórico.

## Principais recursos

- **NFC completo**: leitura (UID, tipo, capacidade, registros, memória em hexadecimal), gravação de registros padrão (texto, URL, e-mail, telefone, SMS, vCard, localização, Wi-Fi + QR Code, links do Spotify, MIME, tipo externo, registro bruto), ferramentas (apagar, formatar, copiar, exportar/importar, bloquear).
- **Tags de automação**: o app grava apenas um identificador (UUID) num tipo externo próprio; nenhum comando fica na tag. Também é possível reconhecer tags pelo UID, sem gravar nada.
- **Editor de automações** em cartões, com arrastar e soltar, blocos aninhados (SE / SENÃO SE / SENÃO, repetir, esperar, paralelo, subautomação, encerrar), variáveis `${nome}`, teste de cada ação e da automação completa, desfazer/refazer e modelos prontos.
- **~50 ações**: apps, Deep Links, Intents, atalhos de apps, volume, mídia, Spotify (App Remote SDK oficial), Não Perturbe, brilho, lanterna, vibração, temporizadores, cronômetros, Pomodoro, lembretes, notificações com botões, perguntas ao usuário, variáveis, JSON, expressões, HTTP autenticado, comandos dos seus apps web.
- **Motor de execução** independente da interface: estados, políticas de erro por ação, tempo limite, cancelamento, concorrência, debounce, histórico com linha do tempo ("verificada" × "solicitada ao sistema").
- **Segurança**: credenciais criptografadas com Android Keystore e referenciadas por identificador; logs sem segredos; importações chegam desativadas; tags desconhecidas nunca executam nada.
- **Local-first**: funciona offline, sem conta, sem anúncios, sem analytics.

## Instalação

Baixe o APK mais recente em **Releases**:
`https://github.com/vitoriablopes/nfc-automations/releases/latest/download/NFCAutomations.apk`
e abra o arquivo no celular (permita a instalação de fontes desconhecidas quando o Android pedir). Detalhes em [docs/BUILD.md](docs/BUILD.md).

## Primeiros passos

1. **NFC › Registrar tag** — aproxime a tag, dê um nome e escolha "Gravar identificador do app".
2. **Automações › Nova** — ou comece por um modelo (Modo estudo, Pomodoro, Alternar entre dois estados…).
3. Em **Gatilhos**, adicione a tag. Preencha os campos marcados com `*` e toque em **Salvar e testar**.
4. Feche o app e aproxime a tag do celular desbloqueado.
5. Veja o resultado detalhado em **Início › Histórico**.

## Documentação

| Documento | Conteúdo |
|---|---|
| [ARCHITECTURE.md](docs/ARCHITECTURE.md) | Arquitetura técnica e decisões |
| [AUTOMATION_ENGINE.md](docs/AUTOMATION_ENGINE.md) | Motor de execução, blocos, variáveis, erros |
| [NFC.md](docs/NFC.md) | Formatos, leitura, gravação e despacho NFC |
| [INTEGRATIONS.md](docs/INTEGRATIONS.md) | Como integrar seus apps web (rotas, Workers, Firebase) |
| [SPOTIFY_SETUP.md](docs/SPOTIFY_SETUP.md) | Configuração do Spotify |
| [PERMISSIONS.md](docs/PERMISSIONS.md) | Permissões e limitações do Android |
| [SECURITY.md](docs/SECURITY.md) | Mecanismos de segurança |
| [TESTING.md](docs/TESTING.md) | Testes automatizados e roteiro de testes físicos |
| [FEATURES.md](docs/FEATURES.md) | Estado real de cada funcionalidade |
| [ROADMAP.md](docs/ROADMAP.md) | Próximas fases |
| [BUILD.md](docs/BUILD.md) | Compilação, assinatura e instalação |
| [CLAUDE.md](CLAUDE.md) | Contexto para manutenção do projeto |

Toda a documentação também está dentro do app em **Ajustes › Documentação**.
