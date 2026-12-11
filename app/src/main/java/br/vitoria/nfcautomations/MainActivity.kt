@file:OptIn(ExperimentalMaterial3Api::class)

package br.vitoria.nfcautomations

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import br.vitoria.nfcautomations.feature.automations.AutomationsScreen
import br.vitoria.nfcautomations.feature.editor.EditorScreen
import br.vitoria.nfcautomations.feature.history.ExecutionDetailScreen
import br.vitoria.nfcautomations.feature.history.HistoryScreen
import br.vitoria.nfcautomations.feature.home.HomeScreen
import br.vitoria.nfcautomations.feature.integrations.CredentialsScreen
import br.vitoria.nfcautomations.feature.integrations.HttpBuilderScreen
import br.vitoria.nfcautomations.feature.integrations.IntegrationsScreen
import br.vitoria.nfcautomations.feature.integrations.IntentTesterScreen
import br.vitoria.nfcautomations.feature.integrations.SpotifyScreen
import br.vitoria.nfcautomations.feature.integrations.WebAppEditorScreen
import br.vitoria.nfcautomations.feature.integrations.WebAppsScreen
import br.vitoria.nfcautomations.feature.nfc.NfcScreen
import br.vitoria.nfcautomations.feature.nfc.RegisterTagScreen
import br.vitoria.nfcautomations.feature.nfc.TagDetailScreen
import br.vitoria.nfcautomations.feature.settings.BackupScreen
import br.vitoria.nfcautomations.feature.settings.DiagnosticsScreen
import br.vitoria.nfcautomations.feature.settings.DocsScreen
import br.vitoria.nfcautomations.feature.settings.PermissionsScreen
import br.vitoria.nfcautomations.feature.settings.SettingsScreen
import br.vitoria.nfcautomations.feature.settings.VariablesScreen
import br.vitoria.nfcautomations.service.RunActivity
import br.vitoria.nfcautomations.ui.components.InteractionHost
import br.vitoria.nfcautomations.ui.theme.NfcAutomationsTheme
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private val pendingRoute = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val c = appContainer
        pendingRoute.value = intent?.getStringExtra(EXTRA_ROUTE)
        // Leituras de tag com o app aberto (reader mode): se nenhuma tela pediu a tag,
        // executa as automações da tag cadastrada.
        c.nfcSession.defaultHandler = { tag ->
            lifecycleScope.launch {
                if (!c.settingsCache.runAutomationsInApp) return@launch
                val res = c.coordinator.resolve(tag, null)
                startActivity(RunActivity.tagIntent(this@MainActivity, res))
            }
        }
        setContent {
            val settings by c.settings.flow.collectAsState(initial = c.settingsCache)
            NfcAutomationsTheme(settings) {
                val nav = rememberNavController()
                val route by pendingRoute
                LaunchedEffect(route) {
                    route?.let { r -> pendingRoute.value = null; runCatching { nav.navigate(r) } }
                }
                AppScaffold(nav)
                InteractionHost(c.interaction)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_ROUTE)?.let { pendingRoute.value = it }
    }

    override fun onResume() {
        super.onResume()
        appContainer.nfcSession.enable(this)
    }

    override fun onPause() {
        appContainer.nfcSession.disable(this)
        super.onPause()
    }

    companion object {
        const val EXTRA_ROUTE = "route"
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("home", "Início", Icons.Default.Home),
    Tab("automations", "Automações", Icons.Default.List),
    Tab("nfc", "NFC", Icons.Default.Share),
    Tab("integrations", "Integrações", Icons.Default.Share),
    Tab("settings", "Ajustes", Icons.Default.Settings),
)

@Composable
private fun AppScaffold(nav: NavHostController) {
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    val showBar = TABS.any { it.route == current }
    Scaffold(
        bottomBar = {
            if (showBar) NavigationBar {
                TABS.forEach { t ->
                    NavigationBarItem(
                        selected = current == t.route,
                        onClick = {
                            nav.navigate(t.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            if (t.route == "nfc") Icon(br.vitoria.nfcautomations.ui.components.NfcIcon, null)
                            else if (t.route == "integrations") Icon(br.vitoria.nfcautomations.ui.components.PlugIcon, null)
                            else Icon(t.icon, null)
                        },
                        label = { Text(t.label, maxLines = 1, softWrap = false, style = androidx.compose.material3.MaterialTheme.typography.labelSmall) },
                        alwaysShowLabel = true,
                    )
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = "home", modifier = Modifier.padding(padding)) {
            composable("home") { HomeScreen(nav) }
            composable("automations") { AutomationsScreen(nav) }
            composable("nfc") { NfcScreen(nav) }
            composable("integrations") { IntegrationsScreen(nav) }
            composable("settings") { SettingsScreen(nav) }

            composable(
                "editor/{id}?template={template}&tag={tag}",
                arguments = listOf(
                    navArgument("id") { type = NavType.StringType },
                    navArgument("template") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("tag") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { e ->
                EditorScreen(nav, e.arguments?.getString("id") ?: "new", e.arguments?.getString("template"), e.arguments?.getString("tag"))
            }
            composable("history") { HistoryScreen(nav, null) }
            composable("history/automation/{id}") { e -> HistoryScreen(nav, e.arguments?.getString("id")) }
            composable("history/{id}") { e -> ExecutionDetailScreen(nav, e.arguments?.getString("id") ?: "") }
            composable("register_tag") { RegisterTagScreen(nav) }
            composable("tag/{id}") { e -> TagDetailScreen(nav, e.arguments?.getString("id") ?: "") }
            composable("nfc/{tab}") { e -> NfcScreen(nav, e.arguments?.getString("tab")?.toIntOrNull() ?: 0, showBack = true) }
            composable("spotify") { SpotifyScreen(nav) }
            composable("webapps") { WebAppsScreen(nav) }
            composable("webapp/{id}") { e -> WebAppEditorScreen(nav, e.arguments?.getString("id") ?: "new") }
            composable("credentials") { CredentialsScreen(nav) }
            composable("http") { HttpBuilderScreen(nav) }
            composable("intent") { IntentTesterScreen(nav) }
            composable("permissions") { PermissionsScreen(nav) }
            composable("diagnostics") { DiagnosticsScreen(nav) }
            composable("docs") { DocsScreen(nav) }
            composable("backup") { BackupScreen(nav) }
            composable("variables") { VariablesScreen(nav) }
        }
    }
}
