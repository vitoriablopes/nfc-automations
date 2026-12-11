package br.vitoria.nfcautomations.core.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode(val label: String) { SYSTEM("Automático"), LIGHT("Claro"), DARK("Escuro") }

data class UserSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val accent: Long = 0xFF3B6FE0,
    val defaultDebounceMs: Long = 3000,
    val runAutomationsInApp: Boolean = true,
    val uidBackgroundEnabled: Boolean = false,
    val maxIterations: Int = 1000,
    val maxExecutionMinutes: Int = 360,
    val actionTimeoutSeconds: Int = 60,
    val historyDays: Int = 30,
    val notifyOnFailure: Boolean = true,
    val closeRunScreenOnSuccess: Boolean = true,
    val keepScreenOnDuringRun: Boolean = false,
    val writeAarRecord: Boolean = false,
    val spotifyClientId: String = "",
    val spotifyRedirectUri: String = "nfcautomations://spotify-callback",
    val onboardingDone: Boolean = false,
)

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsStore(private val context: Context) {
    private object K {
        val theme = stringPreferencesKey("theme")
        val dynamic = booleanPreferencesKey("dynamic_color")
        val accent = longPreferencesKey("accent")
        val debounce = longPreferencesKey("debounce_ms")
        val runInApp = booleanPreferencesKey("run_in_app")
        val uidBg = booleanPreferencesKey("uid_background")
        val maxIter = intPreferencesKey("max_iterations")
        val maxExec = intPreferencesKey("max_exec_minutes")
        val actionTimeout = intPreferencesKey("action_timeout_s")
        val historyDays = intPreferencesKey("history_days")
        val notifyFail = booleanPreferencesKey("notify_failure")
        val closeRun = booleanPreferencesKey("close_run_on_success")
        val keepScreen = booleanPreferencesKey("keep_screen_on")
        val aar = booleanPreferencesKey("write_aar")
        val spClient = stringPreferencesKey("spotify_client_id")
        val spRedirect = stringPreferencesKey("spotify_redirect")
        val onboarding = booleanPreferencesKey("onboarding_done")
    }

    val flow: Flow<UserSettings> = context.dataStore.data.map { p -> p.toSettings() }

    suspend fun current(): UserSettings = flow.first()

    private fun Preferences.toSettings(): UserSettings {
        val d = UserSettings()
        return UserSettings(
            theme = this[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.theme,
            dynamicColor = this[K.dynamic] ?: d.dynamicColor,
            accent = this[K.accent] ?: d.accent,
            defaultDebounceMs = this[K.debounce] ?: d.defaultDebounceMs,
            runAutomationsInApp = this[K.runInApp] ?: d.runAutomationsInApp,
            uidBackgroundEnabled = this[K.uidBg] ?: d.uidBackgroundEnabled,
            maxIterations = this[K.maxIter] ?: d.maxIterations,
            maxExecutionMinutes = this[K.maxExec] ?: d.maxExecutionMinutes,
            actionTimeoutSeconds = this[K.actionTimeout] ?: d.actionTimeoutSeconds,
            historyDays = this[K.historyDays] ?: d.historyDays,
            notifyOnFailure = this[K.notifyFail] ?: d.notifyOnFailure,
            closeRunScreenOnSuccess = this[K.closeRun] ?: d.closeRunScreenOnSuccess,
            keepScreenOnDuringRun = this[K.keepScreen] ?: d.keepScreenOnDuringRun,
            writeAarRecord = this[K.aar] ?: d.writeAarRecord,
            spotifyClientId = this[K.spClient] ?: d.spotifyClientId,
            spotifyRedirectUri = this[K.spRedirect] ?: d.spotifyRedirectUri,
            onboardingDone = this[K.onboarding] ?: d.onboardingDone,
        )
    }

    suspend fun update(transform: (UserSettings) -> UserSettings) {
        context.dataStore.edit { p ->
            val n = transform(p.toSettings())
            p[K.theme] = n.theme.name
            p[K.dynamic] = n.dynamicColor
            p[K.accent] = n.accent
            p[K.debounce] = n.defaultDebounceMs
            p[K.runInApp] = n.runAutomationsInApp
            p[K.uidBg] = n.uidBackgroundEnabled
            p[K.maxIter] = n.maxIterations
            p[K.maxExec] = n.maxExecutionMinutes
            p[K.actionTimeout] = n.actionTimeoutSeconds
            p[K.historyDays] = n.historyDays
            p[K.notifyFail] = n.notifyOnFailure
            p[K.closeRun] = n.closeRunScreenOnSuccess
            p[K.keepScreen] = n.keepScreenOnDuringRun
            p[K.aar] = n.writeAarRecord
            p[K.spClient] = n.spotifyClientId
            p[K.spRedirect] = n.spotifyRedirectUri
            p[K.onboarding] = n.onboardingDone
        }
    }
}
