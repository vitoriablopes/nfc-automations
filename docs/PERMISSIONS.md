# Permissões e limitações

O app pede cada permissão **somente quando uma funcionalidade precisa dela** e continua funcionando quando alguma é negada (a ação afetada termina como "Bloqueada por permissão", com explicação). A **Central de permissões** (Ajustes › Central de permissões) mostra finalidade, funcionalidades dependentes, estado, botão de concessão e como revogar.

| Permissão | Tipo | Para quê | Sem ela |
|---|---|---|---|
| NFC | normal + interruptor do sistema | Ler/gravar tags, gatilhos | Automações só por manual/atalho/horário |
| Internet / estado da rede | normal | HTTP, comandos, condições de conectividade | — |
| Notificações (Android 13+) | em tempo de execução | Temporizadores, lembretes, confirmações fora do app, "Toque para abrir", avisos de falha, serviço em primeiro plano visível | Ações de notificação ficam bloqueadas; perguntas só aparecem com o app aberto |
| Acesso ao Não Perturbe | especial (Configurações) | Regra própria de Não Perturbe; volume de toque com DND ativo | Ação "Não Perturbe" bloqueada |
| Modificar configurações do sistema | especial | Brilho | Ação "Alterar brilho" bloqueada |
| Alarmes e lembretes exatos | especial (negada por padrão no Android 14+) | Horários e temporizadores no segundo exato | Alarmes aproximados (podem atrasar minutos); o histórico avisa |
| Sobrepor a outros apps | especial | Abrir apps a partir de gatilhos em segundo plano | Notificação "Toque para abrir" |
| Dispositivos próximos (Bluetooth) | em tempo de execução | Condição Bluetooth; pedir ativação | Condição retorna "sem dispositivos" |
| Localização | em tempo de execução | O Android só revela o nome da rede Wi-Fi com localização | Condição de Wi-Fi não sabe o nome da rede |
| Ignorar otimização de bateria | especial | Reduz atrasos de gatilhos em segundo plano (Samsung) | Gatilhos podem atrasar |
| Serviço em primeiro plano (specialUse) | normal | Manter automações longas vivas | — |
| Biometria | normal | Automações sensíveis | Opção indisponível |
| Iniciar no boot | normal | Reagendar horários e temporizadores | Horários perdidos após reiniciar até abrir o app |
| SET_ALARM | normal | Criar alarme/temporizador no app Relógio | — |
| Acessibilidade | serviço | Planejado (Fase 5). Nunca exigido | — |

O app **não** declara `QUERY_ALL_PACKAGES`: a visibilidade de pacotes é limitada a apps com tela inicial, que tratam links web/Spotify, que oferecem atalhos e ao Spotify. Por isso, Intents para apps fora desses grupos podem aparecer como "nenhum app visível" no testador.

## Limitações do Android (sem contorno legítimo)

- **Wi-Fi, Bluetooth, dados móveis, modo avião**: apps comuns não ligam/desligam desde o Android 10 (Bluetooth desde o 13). O app abre o painel do sistema.
- **Abrir apps em segundo plano** (Android 10+): bloqueado; ver "Sobrepor a outros apps".
- **Telas internas de outros apps**: só por Deep Links, atalhos ou Intents exportados pelo próprio app.
- **Controle de mídia de outros apps**: comandos genéricos (play/pausa/próxima) via sessão de mídia; escolher uma música específica só com integração oficial (Spotify).
- **Manter a tela ligada**: só enquanto uma tela deste app está visível.
- **Tags com a tela bloqueada/desligada**: depende do aparelho; geralmente exige desbloqueio.

## Samsung (One UI)

O "Device Care" pode colocar o app em suspensão. Veja Ajustes › Diagnóstico para o passo a passo (bateria "Sem restrições", remover de "Apps em suspensão"). O app **nunca altera** essas configurações sozinho.
