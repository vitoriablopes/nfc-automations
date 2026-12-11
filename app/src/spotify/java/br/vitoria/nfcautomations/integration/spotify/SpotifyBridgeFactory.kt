package br.vitoria.nfcautomations.integration.spotify

import android.content.Context
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.protocol.client.CallResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

object SpotifyBridgeFactory {
    fun create(context: Context): SpotifyBridge = AppRemoteBridge(context.applicationContext)
}

private class AppRemoteBridge(private val context: Context) : SpotifyBridge {
    @Volatile private var remote: SpotifyAppRemote? = null
    private val connectLock = Mutex()

    override val sdkAvailable = true
    override fun isSpotifyInstalled() = SpotifyAppRemote.isSpotifyInstalled(context)
    override fun isConnected() = remote?.isConnected == true

    override suspend fun connect(clientId: String, redirectUri: String, showAuthView: Boolean): Result<Unit> = connectLock.withLock {
        if (isConnected()) return@withLock Result.success(Unit)
        if (clientId.isBlank()) return@withLock Result.failure(IllegalStateException("Client ID do Spotify não configurado (Integrações > Spotify)"))
        val params = ConnectionParams.Builder(clientId).setRedirectUri(redirectUri).showAuthView(showAuthView).build()
        val result = withTimeoutOrNull(20_000) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<Result<Unit>> { cont ->
                    SpotifyAppRemote.connect(context, params, object : Connector.ConnectionListener {
                        override fun onConnected(appRemote: SpotifyAppRemote) {
                            remote = appRemote
                            if (cont.isActive) cont.resume(Result.success(Unit))
                        }
                        override fun onFailure(error: Throwable) {
                            if (cont.isActive) cont.resume(Result.failure(IllegalStateException(describeSpotifyError(error), error)))
                        }
                    })
                }
            }
        }
        result ?: Result.failure(IllegalStateException("Tempo esgotado ao conectar ao Spotify (abra o Spotify uma vez e tente de novo)"))
    }

    override fun disconnect() {
        remote?.let { SpotifyAppRemote.disconnect(it) }
        remote = null
    }

    private suspend fun <T> CallResult<T>.awaitResult(): Result<T> = withTimeoutOrNull(15_000) {
        suspendCancellableCoroutine<Result<T>> { cont ->
            setResultCallback { v -> if (cont.isActive) cont.resume(Result.success(v)) }
            setErrorCallback { e -> if (cont.isActive) cont.resume(Result.failure(IllegalStateException(describeSpotifyError(e), e))) }
        }
    } ?: Result.failure(IllegalStateException("O Spotify não respondeu a tempo"))

    private suspend fun player(block: (com.spotify.android.appremote.api.PlayerApi) -> CallResult<*>): Result<Unit> {
        val r = remote?.takeIf { it.isConnected } ?: return Result.failure(IllegalStateException("Spotify não conectado"))
        return block(r.playerApi).awaitResult().map { }
    }

    override suspend fun play(uri: String) = player { it.play(uri) }
    override suspend fun skipToIndex(contextUri: String, index: Int) = player { it.skipToIndex(contextUri, index) }
    override suspend fun pause() = player { it.pause() }
    override suspend fun resume() = player { it.resume() }
    override suspend fun next() = player { it.skipNext() }
    override suspend fun previous() = player { it.skipPrevious() }
    override suspend fun seekTo(ms: Long) = player { it.seekTo(ms) }
    override suspend fun setShuffle(enabled: Boolean) = player { it.setShuffle(enabled) }
    override suspend fun setRepeat(mode: Int) = player { it.setRepeat(mode) }

    override suspend fun nowPlaying(): Result<NowPlaying> {
        val r = remote?.takeIf { it.isConnected } ?: return Result.failure(IllegalStateException("Spotify não conectado"))
        return r.playerApi.playerState.awaitResult().map { s ->
            val t = s.track
            NowPlaying(
                trackName = t?.name ?: "",
                artist = t?.artist?.name ?: "",
                uri = t?.uri ?: "",
                isPaused = s.isPaused,
                positionMs = s.playbackPosition,
                durationMs = t?.duration ?: 0,
            )
        }
    }
}
