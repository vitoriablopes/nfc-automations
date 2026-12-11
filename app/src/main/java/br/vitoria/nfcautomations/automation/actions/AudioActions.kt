package br.vitoria.nfcautomations.automation.actions

import android.content.Intent
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import br.vitoria.nfcautomations.automation.engine.ActionResult
import br.vitoria.nfcautomations.automation.engine.VarScope
import br.vitoria.nfcautomations.core.model.ActionCategory
import br.vitoria.nfcautomations.core.model.ActionDefinition
import br.vitoria.nfcautomations.core.model.ParamSpec
import br.vitoria.nfcautomations.core.model.ParamType
import br.vitoria.nfcautomations.core.model.choices
import br.vitoria.nfcautomations.integration.spotify.SpotifyLinks
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

object AudioActions {
    private val STREAMS = choices(
        "music" to "Mídia", "ring" to "Toque", "notification" to "Notificações", "alarm" to "Alarmes", "call" to "Chamadas",
    )

    fun stream(name: String): Int = when (name) {
        "ring" -> AudioManager.STREAM_RING
        "notification" -> AudioManager.STREAM_NOTIFICATION
        "alarm" -> AudioManager.STREAM_ALARM
        "call" -> AudioManager.STREAM_VOICE_CALL
        else -> AudioManager.STREAM_MUSIC
    }

    private fun streamLabel(name: String) = STREAMS.firstOrNull { it.value == name }?.label ?: "Mídia"

    private const val RESTORE_PREFIX = "__restore.volume."
    private const val SET_PREFIX = "__set.volume."

    fun register(c: ActionCatalog, env: ActionEnv) {
        val am = env.context.getSystemService(AudioManager::class.java)

        fun dndBlocked(e: SecurityException) = ActionResult.blocked(
            "O Android bloqueou a alteração (Não Perturbe ativo). Conceda \"Acesso ao Não Perturbe\" na Central de permissões. (${e.message ?: ""})",
        )

        c.register(
            ActionDefinition(
                "audio.set_volume", "Definir volume", ActionCategory.AUDIO, "Define o volume de um canal (mídia, toque, notificações, alarmes) em porcentagem.", "🔊",
                params = listOf(
                    ParamSpec("stream", "Canal", ParamType.CHOICE, default = "music", options = STREAMS),
                    ParamSpec("percent", "Volume (%)", ParamType.PERCENT, required = true, default = "50", min = 0, max = 100),
                    ParamSpec("showUi", "Mostrar controle de volume na tela", ParamType.BOOLEAN, default = "false", advanced = true),
                    ParamSpec("save", "Guardar volume anterior para restaurar", ParamType.BOOLEAN, default = "true", advanced = true),
                ),
                restrictions = listOf("Volume de toque/notificação pode exigir acesso ao Não Perturbe quando ele estiver ativo."),
                resourceGroup = "audio",
            ),
        ) { call ->
            val s = call.str("stream")
            val st = stream(s)
            val max = am.getStreamMaxVolume(st)
            val min = am.getStreamMinVolume(st)
            val target = (call.double("percent", 50.0).coerceIn(0.0, 100.0) / 100.0 * max).let { Math.round(it).toInt() }.coerceIn(min, max)
            val before = am.getStreamVolume(st)
            if (call.bool("save", true)) env.variables.set(VarScope.PERSISTENT, RESTORE_PREFIX + s, before.toString())
            try {
                am.setStreamVolume(st, target, if (call.bool("showUi")) AudioManager.FLAG_SHOW_UI else 0)
            } catch (e: SecurityException) { return@register dndBlocked(e) }
            val after = am.getStreamVolume(st)
            env.variables.set(VarScope.PERSISTENT, SET_PREFIX + s, after.toString())
            val pct = if (max > 0) after * 100 / max else 0
            if (after == target) ActionResult.verified("${streamLabel(s)} em $pct% ($after/$max)", mapOf("level" to after.toString(), "percent" to pct.toString()), pct.toString())
            else ActionResult.requested("${streamLabel(s)}: solicitado ${target}/$max, sistema aplicou $after/$max (limite de volume seguro ou modo do aparelho)", main = pct.toString())
        }

        c.register(
            ActionDefinition(
                "audio.adjust_volume", "Aumentar/diminuir volume", ActionCategory.AUDIO, "Muda o volume em passos.", "🔉",
                params = listOf(
                    ParamSpec("stream", "Canal", ParamType.CHOICE, default = "music", options = STREAMS),
                    ParamSpec("direction", "Direção", ParamType.CHOICE, default = "up", options = choices("up" to "Aumentar", "down" to "Diminuir")),
                    ParamSpec("steps", "Passos", ParamType.INTEGER, default = "1", min = 1, max = 30),
                ),
                resourceGroup = "audio",
            ),
        ) { call ->
            val st = stream(call.str("stream"))
            val dir = if (call.str("direction") == "down") AudioManager.ADJUST_LOWER else AudioManager.ADJUST_RAISE
            try { repeat(call.int("steps", 1).coerceIn(1, 30)) { am.adjustStreamVolume(st, dir, 0) } } catch (e: SecurityException) { return@register dndBlocked(e) }
            val v = am.getStreamVolume(st)
            ActionResult.verified("${streamLabel(call.str("stream"))}: nível $v/${am.getStreamMaxVolume(st)}", main = v.toString())
        }

        c.register(
            ActionDefinition(
                "audio.mute", "Silenciar canal", ActionCategory.AUDIO, "Silencia ou reativa um canal de áudio.", "🔇",
                params = listOf(
                    ParamSpec("stream", "Canal", ParamType.CHOICE, default = "music", options = STREAMS),
                    ParamSpec("mute", "Ação", ParamType.CHOICE, default = "mute", options = choices("mute" to "Silenciar", "unmute" to "Reativar", "toggle" to "Alternar")),
                ),
                resourceGroup = "audio",
            ),
        ) { call ->
            val s = call.str("stream")
            val st = stream(s)
            val dir = when (call.str("mute")) {
                "unmute" -> AudioManager.ADJUST_UNMUTE
                "toggle" -> AudioManager.ADJUST_TOGGLE_MUTE
                else -> AudioManager.ADJUST_MUTE
            }
            if (dir == AudioManager.ADJUST_MUTE) env.variables.set(VarScope.PERSISTENT, RESTORE_PREFIX + s, am.getStreamVolume(st).toString())
            try { am.adjustStreamVolume(st, dir, 0) } catch (e: SecurityException) { return@register dndBlocked(e) }
            val muted = am.isStreamMute(st)
            ActionResult.verified("${streamLabel(s)} ${if (muted) "silenciado" else "ativo"}", main = muted.toString())
        }

        c.register(
            ActionDefinition(
                "audio.restore_volume", "Restaurar volume anterior", ActionCategory.AUDIO,
                "Volta ao volume guardado pela última ação \"Definir volume\" ou \"Silenciar\".", "↩️",
                params = listOf(
                    ParamSpec("stream", "Canal", ParamType.CHOICE, default = "music", options = STREAMS),
                    ParamSpec("policy", "Se o volume foi alterado manualmente depois", ParamType.CHOICE, default = "skip",
                        options = choices("skip" to "Não restaurar (respeitar a alteração manual)", "force" to "Restaurar mesmo assim")),
                ),
                resourceGroup = "audio",
            ),
        ) { call ->
            val s = call.str("stream")
            val st = stream(s)
            val saved = env.variables.get(VarScope.PERSISTENT, RESTORE_PREFIX + s)?.toIntOrNull()
                ?: return@register ActionResult.skipped("Nenhum volume anterior guardado para ${streamLabel(s)}")
            val setByUs = env.variables.get(VarScope.PERSISTENT, SET_PREFIX + s)?.toIntOrNull()
            val current = am.getStreamVolume(st)
            if (call.str("policy") != "force" && setByUs != null && current != setByUs) {
                return@register ActionResult.skipped("Volume alterado manualmente ($current ≠ $setByUs); restauração ignorada conforme a política")
            }
            try { am.setStreamVolume(st, saved, 0) } catch (e: SecurityException) { return@register dndBlocked(e) }
            env.variables.delete(VarScope.PERSISTENT, RESTORE_PREFIX + s)
            env.variables.delete(VarScope.PERSISTENT, SET_PREFIX + s)
            ActionResult.verified("${streamLabel(s)} restaurado para ${am.getStreamVolume(st)}/${am.getStreamMaxVolume(st)}")
        }

        c.register(
            ActionDefinition(
                "media.command", "Comando de mídia", ActionCategory.AUDIO,
                "Envia play/pausa/próxima/anterior ao player ativo (qualquer app com sessão de mídia).", "⏯️",
                params = listOf(
                    ParamSpec("command", "Comando", ParamType.CHOICE, default = "play_pause", options = choices(
                        "play_pause" to "Reproduzir/pausar", "play" to "Reproduzir", "pause" to "Pausar", "next" to "Próxima faixa",
                        "previous" to "Faixa anterior", "stop" to "Parar", "forward" to "Avançar", "rewind" to "Retroceder",
                    )),
                ),
                restrictions = listOf("Comando genérico: não escolhe uma música específica. O app que responde é o que tem a sessão de mídia ativa."),
                resourceGroup = "audio",
            ),
        ) { call ->
            val code = when (call.str("command")) {
                "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
                "forward" -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                "rewind" -> KeyEvent.KEYCODE_MEDIA_REWIND
                else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            }
            val t = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
            ActionResult.requested("Comando enviado à sessão de mídia ativa" + if (am.isMusicActive) " (há áudio tocando)" else "")
        }

        c.register(
            ActionDefinition(
                "audio.play_file", "Reproduzir áudio local", ActionCategory.AUDIO, "Toca um arquivo de áudio escolhido no editor.", "🎧",
                params = listOf(
                    ParamSpec("file", "Arquivo de áudio", ParamType.FILE, required = true),
                    ParamSpec("wait", "Aguardar terminar", ParamType.BOOLEAN, default = "false"),
                ),
                resourceGroup = "audio",
                timeoutMs = 0,
            ),
        ) { call ->
            val uri = Uri.parse(call.str("file"))
            val done = CompletableDeferred<String?>()
            withContext(Dispatchers.Main) {
                try {
                    MediaPlayer().apply {
                        setDataSource(env.context, uri)
                        setOnCompletionListener { done.complete(null); it.release() }
                        setOnErrorListener { mp, what, _ -> done.complete("erro $what"); mp.release(); true }
                        prepare()
                        start()
                    }
                } catch (e: Exception) { null }
            } ?: return@register ActionResult.failed("Não foi possível abrir o arquivo (permissão de leitura expirada? escolha o arquivo de novo)")
            if (!call.bool("wait")) return@register ActionResult.verified("Reprodução iniciada")
            val err = done.await()
            if (err == null) ActionResult.verified("Reprodução concluída") else ActionResult.failed("Falha na reprodução: $err")
        }
    }
}

object SpotifyActions {
    fun register(c: ActionCatalog, env: ActionEnv) {
        val sp = env.spotify

        suspend fun ensureConnected(): String? {
            if (sp.isConnected()) return null
            if (!sp.sdkAvailable) return "SDK do Spotify ausente nesta compilação"
            if (!sp.isSpotifyInstalled()) return "O app do Spotify não está instalado"
            val s = env.settings.current()
            val r = sp.connect(s.spotifyClientId, s.spotifyRedirectUri, showAuthView = env.tracker.currentActivity != null)
            return r.exceptionOrNull()?.message
        }

        c.register(
            ActionDefinition(
                "spotify.play", "Reproduzir no Spotify", ActionCategory.SPOTIFY,
                "Toca uma faixa, playlist, álbum, artista ou podcast específico pelo app oficial do Spotify (App Remote SDK).", "🎵",
                params = listOf(
                    ParamSpec("content", "Link ou URI do Spotify", ParamType.SPOTIFY_URI, required = true,
                        placeholder = "https://open.spotify.com/playlist/…", help = "Cole o link de compartilhar do Spotify; ele é convertido para spotify:tipo:id."),
                    ParamSpec("startIndex", "Começar na faixa nº (playlist/álbum)", ParamType.INTEGER, min = 1, advanced = true),
                    ParamSpec("position", "Posição inicial (segundos)", ParamType.INTEGER, min = 0, advanced = true),
                    ParamSpec("shuffle", "Aleatório", ParamType.CHOICE, default = "keep", options = choices("keep" to "Manter", "on" to "Ativar", "off" to "Desativar"), advanced = true),
                    ParamSpec("repeat", "Repetição", ParamType.CHOICE, default = "keep", options = choices("keep" to "Manter", "off" to "Desligada", "one" to "Repetir faixa", "all" to "Repetir tudo"), advanced = true),
                    ParamSpec("volume", "Volume de mídia (%)", ParamType.PERCENT, min = 0, max = 100, advanced = true),
                    ParamSpec("fallback", "Se não conseguir reproduzir", ParamType.CHOICE, default = "deeplink",
                        options = choices("deeplink" to "Abrir o conteúdo no app (Deep Link)", "none" to "Apenas registrar a falha")),
                ),
                permissions = listOf("Conta Spotify conectada"),
                restrictions = listOf(
                    "Exige o app oficial do Spotify instalado e Client ID cadastrado (Integrações > Spotify).",
                    "Tocar uma faixa específica exige Spotify Premium; contas gratuitas têm reprodução limitada.",
                    "O Deep Link apenas abre o conteúdo: a reprodução não é garantida e não é registrada como iniciada.",
                ),
                outputs = listOf("track", "artist", "uri"),
                errors = listOf("Spotify não instalado", "Não autorizado", "Premium necessário", "Sem conexão"),
                resourceGroup = "spotify",
                integration = "spotify",
                timeoutMs = 45_000,
            ),
        ) { call ->
            val parsed = SpotifyLinks.parse(call.str("content")) ?: return@register ActionResult.failed("Link ou URI do Spotify não reconhecido")
            call.strOrNull("volume")?.toIntOrNull()?.let { pct ->
                val am = env.context.getSystemService(AudioManager::class.java)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, pct.coerceIn(0, 100) * max / 100, 0) }
            }
            val connErr = ensureConnected()
            var failure: String? = connErr
            if (failure == null) {
                val idx = call.strOrNull("startIndex")?.toIntOrNull()
                val r = if (idx != null && idx > 1 && parsed.type in setOf("playlist", "album")) sp.skipToIndex(parsed.uri, idx - 1) else sp.play(parsed.uri)
                failure = r.exceptionOrNull()?.message
                if (failure == null) {
                    when (call.str("shuffle")) { "on" -> sp.setShuffle(true); "off" -> sp.setShuffle(false) }
                    when (call.str("repeat")) { "off" -> sp.setRepeat(0); "one" -> sp.setRepeat(1); "all" -> sp.setRepeat(2) }
                    call.strOrNull("position")?.toLongOrNull()?.let { if (it > 0) sp.seekTo(it * 1000) }
                }
            }
            if (failure == null) {
                // Verificação: consulta o que está tocando.
                delay(1200)
                val np = sp.nowPlaying().getOrNull()
                val outputs = np?.let { mapOf("track" to it.trackName, "artist" to it.artist, "uri" to it.uri) } ?: emptyMap()
                return@register when {
                    np == null -> ActionResult.requested("Comando aceito pelo Spotify (${parsed.typeLabel}); estado não confirmado", outputs)
                    parsed.type == "track" && np.uri == parsed.uri && !np.isPaused -> ActionResult.verified("Tocando: ${np.trackName} — ${np.artist}", outputs, np.trackName)
                    parsed.type != "track" && !np.isPaused -> ActionResult.verified("${parsed.typeLabel} iniciada: ${np.trackName} — ${np.artist}", outputs, np.trackName)
                    else -> ActionResult.requested("Comando aceito, mas o Spotify informa: ${if (np.isPaused) "pausado" else np.trackName}", outputs)
                }
            }
            if (call.str("fallback") == "deeplink") {
                val i = Intent(Intent.ACTION_VIEW, Uri.parse(parsed.uri))
                val launched = env.launcher.launch(i, "Spotify: ${parsed.typeLabel}")
                val how = when (launched) {
                    is br.vitoria.nfcautomations.integration.android.ActivityLauncher.LaunchResult.Failed -> "e o Deep Link também falhou (${launched.reason})"
                    else -> "conteúdo aberto pelo Deep Link — a reprodução NÃO foi confirmada"
                }
                ActionResult.failed("Reprodução não iniciada: $failure; $how")
            } else ActionResult.failed("Reprodução não iniciada: $failure")
        }

        c.register(
            ActionDefinition(
                "spotify.control", "Controlar Spotify", ActionCategory.SPOTIFY, "Pausar, retomar, avançar, voltar, buscar posição, aleatório e repetição.", "🎛️",
                params = listOf(
                    ParamSpec("command", "Comando", ParamType.CHOICE, default = "pause", options = choices(
                        "pause" to "Pausar", "resume" to "Retomar", "next" to "Próxima", "previous" to "Anterior", "seek" to "Ir para posição",
                        "shuffle_on" to "Aleatório ligado", "shuffle_off" to "Aleatório desligado",
                        "repeat_off" to "Repetição desligada", "repeat_one" to "Repetir faixa", "repeat_all" to "Repetir tudo",
                    )),
                    ParamSpec("seconds", "Posição (segundos)", ParamType.INTEGER, min = 0, visibleWhenKey = "command", visibleWhenValues = setOf("seek")),
                ),
                resourceGroup = "spotify",
                integration = "spotify",
                timeoutMs = 30_000,
            ),
        ) { call ->
            ensureConnected()?.let { return@register ActionResult.failed(it) }
            val r = when (call.str("command")) {
                "resume" -> sp.resume(); "next" -> sp.next(); "previous" -> sp.previous()
                "seek" -> sp.seekTo(call.long("seconds", 0) * 1000)
                "shuffle_on" -> sp.setShuffle(true); "shuffle_off" -> sp.setShuffle(false)
                "repeat_off" -> sp.setRepeat(0); "repeat_one" -> sp.setRepeat(1); "repeat_all" -> sp.setRepeat(2)
                else -> sp.pause()
            }
            r.exceptionOrNull()?.let { ActionResult.failed(it.message ?: "Falha no Spotify") } ?: ActionResult.verified("Comando aceito pelo Spotify")
        }

        c.register(
            ActionDefinition(
                "spotify.now_playing", "Consultar música atual (Spotify)", ActionCategory.SPOTIFY, "Lê o que está tocando no Spotify.", "🎼",
                outputs = listOf("track", "artist", "uri", "paused"),
                integration = "spotify",
                timeoutMs = 30_000,
            ),
        ) { _ ->
            ensureConnected()?.let { return@register ActionResult.failed(it) }
            val np = sp.nowPlaying().getOrElse { return@register ActionResult.failed(it.message ?: "Falha") }
            ActionResult.verified(
                if (np.trackName.isBlank()) "Nada tocando" else "${np.trackName} — ${np.artist}${if (np.isPaused) " (pausado)" else ""}",
                mapOf("track" to np.trackName, "artist" to np.artist, "uri" to np.uri, "paused" to np.isPaused.toString()), np.trackName,
            )
        }

        // Conveniência: com o Deep Link é possível abrir (não reproduzir) sem SDK.
        c.register(
            ActionDefinition(
                "spotify.open", "Abrir no Spotify (sem reproduzir)", ActionCategory.SPOTIFY,
                "Abre a página de uma faixa/playlist no app do Spotify. Não inicia a reprodução.", "📂",
                params = listOf(ParamSpec("content", "Link ou URI do Spotify", ParamType.SPOTIFY_URI, required = true)),
                resourceGroup = "ui",
                integration = "spotify",
            ),
        ) { call ->
            val p = SpotifyLinks.parse(call.str("content")) ?: return@register ActionResult.failed("Link do Spotify não reconhecido")
            env.launcher.launch(Intent(Intent.ACTION_VIEW, Uri.parse(p.uri)), "Spotify").toActionResult("${p.typeLabel} aberto(a) no Spotify")
        }

    }
}
