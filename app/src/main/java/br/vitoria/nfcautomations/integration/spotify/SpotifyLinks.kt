package br.vitoria.nfcautomations.integration.spotify

/**
 * Conversão de links do Spotify para URIs:
 * https://open.spotify.com/track/ID?si=... → spotify:track:ID
 * Suporta track, album, playlist, artist, episode, show e links com prefixo de idioma (/intl-pt/).
 */
object SpotifyLinks {
    val TYPES = setOf("track", "album", "playlist", "artist", "episode", "show", "user", "collection")
    private val ID_RE = Regex("^[A-Za-z0-9]{10,40}$")

    data class Parsed(val uri: String, val type: String, val id: String) {
        val webUrl: String get() = "https://open.spotify.com/$type/$id"
        val typeLabel: String get() = when (type) {
            "track" -> "Faixa"; "album" -> "Álbum"; "playlist" -> "Playlist"; "artist" -> "Artista"
            "episode" -> "Episódio"; "show" -> "Podcast"; else -> type
        }
    }

    fun parse(input: String): Parsed? {
        val s = input.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("spotify:")) {
            val parts = s.split(':')
            if (parts.size >= 3) {
                // spotify:user:xxx:playlist:ID (formato antigo)
                if (parts[1] == "user" && parts.size >= 5 && parts[3] == "playlist") {
                    return parsed("playlist", parts[4])
                }
                if (parts[1] == "user" && parts.size == 4 && parts[3] == "collection") {
                    return Parsed(s, "collection", parts[2])
                }
                return parsed(parts[1], parts[2])
            }
            return null
        }
        val noScheme = s.removePrefix("https://").removePrefix("http://")
        if (!(noScheme.startsWith("open.spotify.com/") || noScheme.startsWith("play.spotify.com/"))) return null
        val path = noScheme.substringAfter('/').substringBefore('?').substringBefore('#')
        val segs = path.split('/').filter { it.isNotBlank() && !it.startsWith("intl-") && it != "embed" }
        if (segs.size >= 4 && segs[0] == "user" && segs[2] == "playlist") return parsed("playlist", segs[3])
        if (segs.size < 2) return null
        return parsed(segs[0], segs[1])
    }

    private fun parsed(type: String, id: String): Parsed? {
        if (type !in TYPES || !ID_RE.matches(id)) return null
        return Parsed("spotify:$type:$id", type, id)
    }
}
