package br.vitoria.nfcautomations.engine

import br.vitoria.nfcautomations.core.security.Redactor
import br.vitoria.nfcautomations.integration.http.BodyType
import br.vitoria.nfcautomations.integration.http.CurlParser
import br.vitoria.nfcautomations.integration.http.HttpAuth
import br.vitoria.nfcautomations.integration.http.HttpEngine
import br.vitoria.nfcautomations.integration.http.HttpRequestSpec
import br.vitoria.nfcautomations.integration.spotify.SpotifyLinks
import br.vitoria.nfcautomations.nfc.NdefCodec
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class ParsersTest {

    @Test fun spotifyLinks() {
        assertEquals("spotify:track:4uLU6hMCjMI75M1A2tKUQC", SpotifyLinks.parse("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=abc123")?.uri)
        assertEquals("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M", SpotifyLinks.parse("https://open.spotify.com/intl-pt/playlist/37i9dQZF1DXcBWIGoYBM5M")?.uri)
        assertEquals("spotify:album:1DFixLWuPkv3KT3TnV35m3", SpotifyLinks.parse("spotify:album:1DFixLWuPkv3KT3TnV35m3")?.uri)
        assertEquals("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M", SpotifyLinks.parse("spotify:user:fulano:playlist:37i9dQZF1DXcBWIGoYBM5M")?.uri)
        assertEquals("episode", SpotifyLinks.parse("https://open.spotify.com/episode/512ojhOuo1ktJprKbVcKyQ")?.type)
        assertNull(SpotifyLinks.parse("https://example.com/track/x"))
        assertNull(SpotifyLinks.parse("spotify:hack:123"))
        assertNull(SpotifyLinks.parse(""))
    }

    @Test fun curl() {
        val r = CurlParser.parse("""curl -X POST 'https://api.x.com/start?y=1' -H 'Content-Type: application/json' -H "Authorization: Bearer abc" -d '{"subject":"calc"}' -k""")
        assertEquals("POST", r.method)
        assertEquals("https://api.x.com/start?y=1", r.url)
        assertEquals("application/json", r.headers.first { it.first == "Content-Type" }.second)
        assertEquals("""{"subject":"calc"}""", r.body)
        assertTrue(r.warnings.isNotEmpty())
        val g = CurlParser.parse("curl https://x.com/a")
        assertEquals("GET", g.method)
        assertEquals("POST", CurlParser.parse("curl https://x.com --data a=1").method)
    }

    @Test fun redactor() {
        Redactor.registerSecret("super-secreto-123")
        val out = Redactor.redact("Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abcdefghijk\ntoken super-secreto-123\nhttps://x.com/?api_key=ABC&ok=1\n{\"password\":\"abc\"}")
        assertFalse(out.contains("super-secreto-123"))
        assertFalse(out.contains("ABC&"))
        assertFalse(out.contains("\"abc\""))
        assertFalse(out.contains("eyJzdWIi"))
        assertTrue(out.contains("ok=1"))
    }

    @Test fun ndefCodec() {
        val id = "123e4567-e89b-12d3-a456-426614174000"
        assertEquals(id, NdefCodec.decodeTagId(NdefCodec.encodeTagId(id)))
        assertNull(NdefCodec.decodeTagId("rm -rf /".toByteArray()))
        assertNull(NdefCodec.decodeTagId("nfca:1:../../etc".toByteArray()))
        val uri = "https://www.ufrj.br/x"
        assertEquals(uri, NdefCodec.decodeUriPayload(NdefCodec.encodeUriPayload(uri)))
        assertEquals(0x02, NdefCodec.encodeUriPayload(uri)[0].toInt())
        val t = NdefCodec.decodeText(NdefCodec.encodeText("Olá, mesa", "pt"))
        assertEquals("pt", t?.language); assertEquals("Olá, mesa", t?.text)
        val wifi = NdefCodec.buildWifiWsc("Casa", "senha123", NdefCodec.WifiAuth.WPA2)
        val parsed = NdefCodec.parseWifiWsc(wifi)
        assertEquals("Casa", parsed?.ssid); assertEquals("senha123", parsed?.password); assertEquals(0x0020, parsed?.authType)
        assertEquals("WIFI:T:WPA;S:Minha\\;Rede;P:a\\:b;;", NdefCodec.wifiQrText("Minha;Rede", "a:b", NdefCodec.WifiAuth.WPA2))
        assertArrayEquals(byteArrayOf(0x0A, 0xFF.toByte()), NdefCodec.fromHex("0a ff"))
    }

    @Test fun httpEngine() = runBlocking<Unit> {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
        server.enqueue(MockResponse().setResponseCode(503))
        server.start()
        val engine = HttpEngine()
        val url = server.url("/x").toString()
        // GET é idempotente: repete após 503
        val r = engine.execute(HttpRequestSpec("GET", url, auth = HttpAuth.Bearer("tok"), retries = 2, retryDelayMs = 1, allowHttp = true))
        assertEquals(200, r.status); assertEquals(2, r.attempts)
        val first = server.takeRequest(); assertEquals("Bearer tok", first.getHeader("Authorization"))
        server.takeRequest()
        // POST sem permissão explícita: não repete
        val p = engine.execute(HttpRequestSpec("POST", url, bodyType = BodyType.JSON, body = "{}", retries = 3, retryDelayMs = 1, allowHttp = true, idempotencyKey = "k1"))
        assertEquals(503, p.status); assertEquals(1, p.attempts)
        assertEquals("k1", server.takeRequest().getHeader("Idempotency-Key"))
        // HTTP sem permissão é bloqueado
        val blocked = engine.execute(HttpRequestSpec("GET", url))
        assertNotNull(blocked.error)
        server.shutdown()
    }
}
