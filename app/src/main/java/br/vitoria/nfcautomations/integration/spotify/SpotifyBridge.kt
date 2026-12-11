package br.vitoria.nfcautomations.integration.spotify

data class NowPlaying(
    val trackName: String,
    val artist: String,
    val uri: String,
    val isPaused: Boolean,
    val positionMs: Long,
    val durationMs: Long,
)

/**
 * Ponte com o Spotify App Remote SDK oficial. A implementação real fica em
 * src/spotify (compilada quando o .aar do SDK está em app/libs); src/nospotify
 * contém uma versão que apenas informa a ausência do SDK.
 */
interface SpotifyBridge {
    val sdkAvailable: Boolean
    fun isSpotifyInstalled(): Boolean
    fun isConnected(): Boolean
    suspend fun connect(clientId: String, redirectUri: String, showAuthView: Boolean): Result<Unit>
    fun disconnect()
    suspend fun play(uri: String): Result<Unit>
    suspend fun skipToIndex(contextUri: String, index: Int): Result<Unit>
    suspend fun pause(): Result<Unit>
    suspend fun resume(): Result<Unit>
    suspend fun next(): Result<Unit>
    suspend fun previous(): Result<Unit>
    suspend fun seekTo(ms: Long): Result<Unit>
    suspend fun setShuffle(enabled: Boolean): Result<Unit>
    /** 0 = desligado, 1 = repetir faixa, 2 = repetir tudo */
    suspend fun setRepeat(mode: Int): Result<Unit>
    suspend fun nowPlaying(): Result<NowPlaying>
}

/** Traduz erros do SDK para mensagens claras (pelo nome da classe, sem depender do SDK). */
fun describeSpotifyError(t: Throwable): String = when (t::class.java.simpleName) {
    "CouldNotFindSpotifyApp" -> "O app do Spotify não está instalado"
    "NotLoggedInException" -> "Nenhuma conta conectada no app do Spotify"
    "UserNotAuthorizedException" -> "Autorização negada ou Client ID/Redirect URI não cadastrados no painel do Spotify"
    "AuthenticationFailedException" -> "Falha de autenticação com o Spotify"
    "OfflineModeException" -> "O Spotify está em modo offline"
    "UnsupportedFeatureVersionException" -> "Versão do app do Spotify não suporta este recurso; atualize o Spotify"
    "SpotifyDisconnectedException", "SpotifyConnectionTerminatedException" -> "Conexão com o Spotify encerrada"
    "SpotifyRemoteServiceException" -> "O Spotify recusou o comando" + (t.message?.let { ": $it" } ?: "") + " (faixas específicas exigem Spotify Premium)"
    else -> t.message ?: t::class.java.simpleName
}
