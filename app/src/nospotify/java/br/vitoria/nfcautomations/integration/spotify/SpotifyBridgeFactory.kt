package br.vitoria.nfcautomations.integration.spotify

import android.content.Context

object SpotifyBridgeFactory {
    fun create(context: Context): SpotifyBridge = MissingSdkBridge(context)
}

private class MissingSdkBridge(private val context: Context) : SpotifyBridge {
    private val err = IllegalStateException("Este APK foi compilado sem o Spotify App Remote SDK; use a abertura por Deep Link")
    override val sdkAvailable = false
    override fun isSpotifyInstalled() = try { context.packageManager.getPackageInfo("com.spotify.music", 0); true } catch (_: Exception) { false }
    override fun isConnected() = false
    override suspend fun connect(clientId: String, redirectUri: String, showAuthView: Boolean) = Result.failure<Unit>(err)
    override fun disconnect() {}
    override suspend fun play(uri: String) = Result.failure<Unit>(err)
    override suspend fun skipToIndex(contextUri: String, index: Int) = Result.failure<Unit>(err)
    override suspend fun pause() = Result.failure<Unit>(err)
    override suspend fun resume() = Result.failure<Unit>(err)
    override suspend fun next() = Result.failure<Unit>(err)
    override suspend fun previous() = Result.failure<Unit>(err)
    override suspend fun seekTo(ms: Long) = Result.failure<Unit>(err)
    override suspend fun setShuffle(enabled: Boolean) = Result.failure<Unit>(err)
    override suspend fun setRepeat(mode: Int) = Result.failure<Unit>(err)
    override suspend fun nowPlaying() = Result.failure<NowPlaying>(err)
}
