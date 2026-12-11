@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package br.vitoria.nfcautomations.feature.integrations

import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.feature.editor.launcherApps
import br.vitoria.nfcautomations.ui.components.AppCard
import br.vitoria.nfcautomations.ui.components.Pill
import kotlinx.coroutines.launch
import java.security.MessageDigest

private data class IntegrationCard(
    val icon: String,
    val name: String,
    val description: String,
    val status: String,
    val ok: Boolean?,
    val permissions: List<String>,
    val features: List<String>,
    val limitations: List<String>,
    val configure: (() -> Unit)? = null,
    val test: (() -> Unit)? = null,
    val disconnect: (() -> Unit)? = null,
)

/** SHA-1 do certificado que assinou este APK (exigido no painel do Spotify). */
fun signingSha1(ctx: Context): String = try {
    val info = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    val sig = info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray() ?: ByteArray(0)
    MessageDigest.getInstance("SHA-1").digest(sig).joinToString(":") { "%02X".format(it) }
} catch (e: Exception) { "indisponível" }

@Composable
fun IntegrationsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val scope = rememberCoroutineScope()
    val settings by c.settings.flow.collectAsState(initial = c.settingsCache)
    val creds by c.credentials.all.collectAsState(initial = emptyList())
    val webApps by c.db.webApps().observeAll().collectAsState(initial = emptyList())
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { refresh++; onPauseOrDispose { } }
    val appsCount = remember(refresh) { launcherApps(ctx).size }
    val spInstalled = remember(refresh) { c.spotify.isSpotifyInstalled() }
    val spConnected = remember(refresh) { c.spotify.isConnected() }

    val cards = listOf(
        IntegrationCard(
            "🤖", "Android", "Volume, Não Perturbe, brilho, lanterna, vibração, temporizadores, notificações e telas do sistema.",
            "Disponível", true,
            listOf("Não Perturbe", "Modificar configurações (brilho)", "Alarmes exatos", "Notificações"),
            listOf("Volume por canal com restauração", "Regra própria de Não Perturbe", "Painéis de Wi-Fi/Bluetooth/NFC"),
            listOf("O Android não permite ligar/desligar Wi-Fi, Bluetooth, dados ou modo avião por apps comuns: o app abre o painel do sistema."),
            configure = { nav.navigate("permissions") },
            test = { c.scope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { Toast.makeText(ctx, "Integração Android funcionando", Toast.LENGTH_SHORT).show() } } },
        ),
        IntegrationCard(
            "🎵", "Spotify", "Reproduz faixas, playlists, álbuns e podcasts específicos pelo App Remote SDK oficial.",
            when {
                !c.spotify.sdkAvailable -> "SDK ausente nesta compilação"
                !spInstalled -> "Spotify não instalado"
                settings.spotifyClientId.isBlank() -> "Client ID não configurado"
                spConnected -> "Conectado"
                else -> "Configurado (conecta ao executar)"
            },
            if (spConnected) true else if (settings.spotifyClientId.isNotBlank() && spInstalled && c.spotify.sdkAvailable) null else false,
            listOf("App do Spotify instalado e logado", "Client ID do painel de desenvolvedor"),
            listOf("Tocar faixa/playlist/álbum/artista", "Começar em faixa específica", "Pausar/retomar/avançar/voltar", "Aleatório e repetição", "Consultar música atual"),
            listOf("Faixas específicas exigem Premium", "Sem o SDK, apenas abre o link (sem confirmar reprodução)", "Busca por nome ainda não implementada: use links"),
            configure = { nav.navigate("spotify") },
            test = {
                scope.launch {
                    val r = c.spotify.connect(settings.spotifyClientId, settings.spotifyRedirectUri, true)
                    Toast.makeText(ctx, r.exceptionOrNull()?.message ?: "Conectado ao Spotify", Toast.LENGTH_LONG).show()
                    refresh++
                }
            },
            disconnect = { c.spotify.disconnect(); refresh++ },
        ),
        IntegrationCard(
            "📱", "Aplicativos instalados", "Abre apps, atalhos oferecidos por eles, documentos e composições de mensagem.",
            "$appsCount apps visíveis", true, emptyList(),
            listOf("Abrir app", "Atalhos de apps (ACTION_CREATE_SHORTCUT)", "Compartilhar texto/arquivo"),
            listOf("Não é possível abrir telas internas privadas de outros apps", "A lista respeita as regras de visibilidade de pacotes do Android"),
        ),
        IntegrationCard(
            "🧭", "Deep Links e Intents", "Abre URIs de apps (spotify:, obsidian://, whatsapp://…), App Links e Intents personalizados.",
            "Disponível", true, emptyList(),
            listOf("Testador de Intents com resolução e diagnóstico", "Extras tipados, flags e categorias"),
            listOf("Componentes não exportados ou protegidos são recusados"),
            configure = { nav.navigate("intent") }, test = { nav.navigate("intent") },
        ),
        IntegrationCard(
            "🌐", "HTTP, APIs REST e Webhooks", "Requisições autenticadas com tratamento de resposta, extração de JSON e condições por status.",
            "${creds.size} credencial(is)", true, listOf("Internet"),
            listOf("GET/POST/PUT/PATCH/DELETE/HEAD", "Bearer, API Key, Basic, token OAuth", "Importar cURL", "Idempotency-Key automática"),
            listOf("Requisições que alteram dados não são repetidas automaticamente sem configuração explícita"),
            configure = { nav.navigate("credentials") }, test = { nav.navigate("http") },
        ),
        IntegrationCard(
            "🧩", "Aplicativos personalizados", "Seus apps web (GitHub Pages, PWA): rotas para abrir páginas e comandos autorizados via API.",
            "${webApps.size} app(s) cadastrado(s)", webApps.isNotEmpty(), emptyList(),
            listOf("Abrir rota (ex.: /#/study/calculo-3)", "Preferir PWA instalado", "Comandos com campos amigáveis"),
            listOf("Abrir dentro do PWA depende do navegador ter instalado o app como WebAPK"),
            configure = { nav.navigate("webapps") },
        ),
        IntegrationCard(
            "🔥", "Firebase", "Recomendado: API intermediária autenticada (Cloudflare Worker) chamada pela integração HTTP. Veja INTEGRATIONS.md.",
            "Via HTTP (integração direta planejada)", null, emptyList(),
            listOf("Comandos via Worker com Firebase Auth/ID token", "Idempotência"),
            listOf("O app nunca contém credenciais administrativas", "SDK direto do Firebase planejado para a Fase 6"),
            configure = { nav.navigate("docs") },
        ),
        IntegrationCard(
            "♿", "Serviço de acessibilidade", "Automação de interfaces de apps sem API (opcional, com autorização explícita).",
            "Planejada (Fase 5)", false, listOf("Serviço de acessibilidade"),
            listOf("Seletores por texto/ID/descrição", "Espera por elementos", "Gravador de ações"),
            listOf("Ainda não implementada nesta versão; nunca será exigida para funções básicas"),
        ),
    )

    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Integrações") })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                    TextButton(onClick = { nav.navigate("credentials") }) { Text("🔑 Credenciais") }
                    TextButton(onClick = { nav.navigate("http") }) { Text("🧪 Testar HTTP") }
                    TextButton(onClick = { nav.navigate("webapps") }) { Text("🧩 Apps web") }
                }
            }
            items(cards) { card -> IntegrationItem(card) }
        }
    }
}

@Composable
private fun IntegrationItem(card: IntegrationCard) {
    AppCard(Modifier.padding(bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(card.icon, fontSize = 24.sp); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(card.name, style = MaterialTheme.typography.titleSmall)
                Pill(card.status, color = when (card.ok) {
                    true -> MaterialTheme.colorScheme.tertiaryContainer; false -> MaterialTheme.colorScheme.errorContainer; null -> MaterialTheme.colorScheme.secondaryContainer
                })
            }
        }
        Text(card.description, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        if (card.features.isNotEmpty()) Text("Funcionalidades: " + card.features.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        if (card.permissions.isNotEmpty()) Text("Requer: " + card.permissions.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        card.limitations.forEach { Text("ⓘ $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            card.configure?.let { TextButton(onClick = it) { Text("Configurar") } }
            card.test?.let { TextButton(onClick = it) { Text("Testar") } }
            card.disconnect?.let { TextButton(onClick = it) { Text("Desconectar") } }
        }
    }
}
