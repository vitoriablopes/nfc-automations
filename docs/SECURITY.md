# Segurança

## Princípios implementados

- **Tags não carregam comandos.** O registro do app contém apenas `nfca:1:<UUID>`. O payload é validado com expressão regular e limitado a 64 bytes; qualquer outro conteúdo é ignorado. O UUID só aponta para uma tag **cadastrada localmente**; tags desconhecidas abrem uma tela "Tag não cadastrada" sem executar nada.
- **UID nunca é autenticação.** É apenas um identificador de conveniência (pode ser clonado ou aleatório).
- **Componentes expostos mínimos**: só `MainActivity` (launcher) e `NfcReceiverActivity` (filtro NDEF restrito ao tipo externo próprio) são exportadas; o alias de UID é opcional e desativado por padrão. `RunActivity`, serviço, receivers de alarme e de interação **não são exportados**. O `BootReceiver` só reage a ações do sistema.
- **Intents recebidos são validados**: a `NfcReceiverActivity` exige `EXTRA_TAG` real e ações NFC; caso contrário, fecha.
- **Intents enviados**: a ação "Enviar Intent" recusa componentes deste próprio app, componentes não exportados e componentes protegidos por permissões que o app não tem. Deep Links não aceitam `intent:`, `file:` ou `javascript:`.
- **Credenciais**: valores cifrados com AES-256-GCM; a chave é gerada e mantida no **Android Keystore** (não exportável). Automações guardam só o identificador (ex.: `oficina-api`). Credenciais só são enviadas por **HTTPS** e, se configurado, apenas para hosts permitidos.
- **Logs sem segredos**: o `Redactor` remove valores de credenciais resolvidos, cabeçalhos `Authorization`/`Cookie`/`X-API-Key`, tokens Bearer/Basic, JWTs, parâmetros de URL como `api_key`, `token`, `password`, e campos sensíveis em JSON — no histórico e na exportação do histórico.
- **TLS**: nunca desativado (o importador de cURL ignora `--insecure`). HTTP sem criptografia é bloqueado por padrão e só é permitido por requisição, explicitamente.
- **Importações**: validação de formato/versão, prévia com servidores, apps e permissões envolvidos, automações sempre **desativadas** ao importar, nenhuma execução automática.
- **Backups e exportações** não incluem credenciais nem estados internos. O backup automático do Android está desativado (as credenciais dependem da chave local do Keystore).
- **Sem eval**: expressões matemáticas usam um analisador próprio; JSON é lido com kotlinx.serialization; não há execução de scripts.
- **Proteção adicional**: por automação, "Pedir confirmação" e "Exigir biometria ou bloqueio de tela" (BiometricPrompt, fraco + credencial do aparelho). Gatilhos em segundo plano de automações protegidas geram notificação em vez de executar.
- **Ações sensíveis**: cada ação pode exigir confirmação; ações de mensagem apenas **abrem** a composição (o envio é sempre do usuário). Não há ações de compra/pagamento.
- **Interrupção visível**: botão "Parar" na tela de execução, na tela inicial, nos detalhes da execução e "Parar tudo" na notificação do serviço.
- **Limites**: repetições, duração e profundidade de subautomações limitadas.
- **Sem rastreadores, anúncios ou analytics.** Nenhum dado sai do aparelho exceto nas requisições que você configurar.

## Modelo de ameaça (resumo)

| Ameaça | Mitigação |
|---|---|
| Tag maliciosa com comandos | Conteúdo nunca é interpretado como código; só UUIDs cadastrados |
| Tag clonada (mesmo UUID/UID) | Executa apenas o que você já configurou; marque automações sensíveis com biometria |
| Outro app forjando Intent NFC | Exige objeto `Tag`; UUIDs aleatórios (122 bits); automações sensíveis pedem biometria/confirmação |
| Vazamento de token por log/backup | Redação de logs; credenciais fora de exportações |
| Envio de token a servidor errado | HTTPS obrigatório + hosts permitidos por credencial |
| Arquivo importado com ações perigosas | Importado desativado, com prévia |
| Loops infinitos | Limites configuráveis |

## Limitações conhecidas

- Um app malicioso com privilégios de sistema poderia, em tese, montar um Intent NFC com um UUID copiado de uma tag física. Por isso, automações que fazem algo sensível devem usar biometria.
- O SHA-1 do APK muda se a assinatura mudar (ver BUILD.md) — afeta o Spotify, não a segurança local.
