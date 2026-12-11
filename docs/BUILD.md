# Compilação e instalação

## Requisitos

- JDK 17 (o projeto compila com 17; JDK 21 também funciona)
- Android SDK com a plataforma 35 (Android 15) e build-tools recentes
- Gradle 8.11.1 (via `./gradlew`, incluído)

Versões principais (em `gradle/libs.versions.toml`): AGP 8.7.3, Kotlin 2.0.21, KSP 2.0.21-1.0.28, Compose BOM 2024.12.01, Room 2.6.1, OkHttp 4.12.0, kotlinx.serialization 1.7.3.

`minSdk = 29` (Android 10) · `targetSdk = 35` · testado para rodar em Android 16 (API 36) sem alterações de comportamento específicas além das documentadas em NFC.md.

## Compilação automática (GitHub Actions)

Cada push no branch `main` executa `.github/workflows/build.yml`:

1. baixa o **Spotify App Remote SDK** (`spotify-app-remote-release-0.8.0.aar`) do repositório oficial `spotify/android-sdk`, fixado num commit — o SDK não está no Maven e não é redistribuído neste repositório;
2. roda os testes unitários (`./gradlew testDebugUnitTest`);
3. gera o APK (`./gradlew assembleRelease`);
4. publica logs, resultados de testes e o APK no branch `ci-logs` (para revisão);
5. publica uma Release `v0.3.N` com o arquivo `NFCAutomations.apk`.

Link fixo para a versão mais nova:
`https://github.com/vitoriablopes/nfc-automations/releases/latest/download/NFCAutomations.apk`

## Compilação local

```bash
# opcional: SDK do Spotify (sem ele, a ação "Reproduzir no Spotify" usa apenas Deep Link)
curl -L -o app/libs/spotify-app-remote-release-0.8.0.aar \
  https://raw.githubusercontent.com/spotify/android-sdk/master/app-remote-lib/spotify-app-remote-release-0.8.0.aar

./gradlew testDebugUnitTest      # testes unitários
./gradlew assembleDebug          # APK de depuração
./gradlew assembleRelease        # APK "release" (assinado com a chave de depuração, se não houver keystore)
```

O build detecta automaticamente a presença do `.aar` (`BuildConfig.HAS_SPOTIFY_SDK`) e compila `src/spotify` ou `src/nospotify`.

## Assinatura (importante para atualizações e para o Spotify)

Sem configuração, o CI assina com uma chave de depuração **gerada a cada execução**. Consequências:

- uma versão nova **não instala por cima** da anterior (é preciso desinstalar, perdendo os dados — faça backup antes em Ajustes › Backup);
- o **SHA-1** muda a cada versão, e o Spotify exige o SHA-1 cadastrado no painel.

Para uma assinatura fixa, crie uma keystore uma única vez e cadastre dois *secrets* no repositório (Settings › Secrets and variables › Actions):

```bash
keytool -genkeypair -v -keystore release.jks -alias nfcautomations -keyalg RSA -keysize 4096 -validity 36500
base64 -w0 release.jks > release.jks.b64
```

- `KEYSTORE_B64`: conteúdo de `release.jks.b64`
- `KEYSTORE_PASSWORD`: senha usada (a mesma para a keystore e a chave)

Guarde `release.jks` em local seguro e **nunca** o envie ao repositório (o `.gitignore` já bloqueia `*.jks`).

## Instalação no celular

1. Baixe `NFCAutomations.apk` na página de Releases.
2. Abra o arquivo; permita "Instalar apps desconhecidos" para o navegador/gerenciador de arquivos.
3. Na primeira abertura, conceda notificações. As demais permissões são pedidas apenas quando uma ação precisar.
4. Em aparelhos Samsung, veja Ajustes › Diagnóstico (restrições de bateria).
