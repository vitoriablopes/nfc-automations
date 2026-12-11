# Configuração do Spotify

O app usa o **Spotify App Remote SDK** oficial (`spotify-app-remote-release-0.8.0.aar`), que controla o app do Spotify instalado no celular. Não há Client Secret envolvido e nada de segredo vai para o APK.

## O que é possível

- Reproduzir faixa, playlist, álbum, artista, episódio ou podcast por link/URI
- Começar uma playlist/álbum numa faixa específica (`skipToIndex`)
- Posição inicial, aleatório, repetição, volume de mídia
- Pausar, retomar, avançar, voltar, ir para posição
- Consultar o que está tocando (usado para **verificar** se a reprodução começou)

Links colados (`https://open.spotify.com/track/ID?si=…`, inclusive `/intl-pt/`) são convertidos para `spotify:track:ID`.

## Regras atuais da plataforma (verifique antes de configurar)

Desde fevereiro de 2026, o **Development Mode** do Spotify exige que o **dono do app tenha Spotify Premium**, permite **um Client ID em modo de desenvolvimento por desenvolvedor** e **até 5 usuários autorizados** por Client ID. Para uso pessoal isso é suficiente. Além disso, tocar uma faixa específica sob demanda exige Premium na conta que está ouvindo. Essas regras podem mudar: consulte developer.spotify.com.

## Passo a passo

1. Abra **developer.spotify.com › Dashboard** e crie um app (nome livre). Em "Which API/SDKs are you planning to use?", marque **Android**.
2. Em **Redirect URIs**, cadastre: `nfcautomations://spotify-callback` (ou outra; use a mesma no app).
3. Em **Android packages**, cadastre:
   - Package name: `br.vitoria.nfcautomations`
   - SHA-1: copie de **Integrações › Spotify › SHA-1 da assinatura** no app.
4. Em **User Management**, adicione o e-mail da sua conta Spotify (se necessário).
5. Copie o **Client ID** para **Integrações › Spotify** e toque em **Salvar**.
6. Toque em **Conectar / testar**. Na primeira vez, o app do Spotify pede autorização.
7. Cole um link em "Testar reprodução".

> **SHA-1 e assinatura**: se o APK for assinado com outra chave (ex.: o CI sem keystore fixa gera uma chave nova a cada versão), o SHA-1 muda e a conexão passa a falhar com "não autorizado". Configure a assinatura fixa descrita em BUILD.md e cadastre o SHA-1 dela.

## Quando não dá para reproduzir

A ação "Reproduzir no Spotify" informa a causa (não instalado, não autorizado, Premium necessário, offline, tempo esgotado…) e, se configurado, **abre o conteúdo pelo Deep Link** — registrando claramente que a reprodução **não** foi confirmada. A ação então falha, e a política de erro da ação decide se a automação continua (os modelos usam "Ignorar e continuar").

## Ainda não implementado

- Busca de músicas por nome (Web API com PKCE). A seleção por link/URI funciona sem ela.
