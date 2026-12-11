package br.vitoria.nfcautomations.integration.android

import android.Manifest
import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiInfo
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.service.notification.Condition
import androidx.core.content.ContextCompat
import br.vitoria.nfcautomations.MainActivity
import br.vitoria.nfcautomations.automation.engine.DeviceState
import br.vitoria.nfcautomations.core.database.AppDatabase
import kotlinx.coroutines.runBlocking

/** Estado do aparelho para condições e variáveis de contexto. */
class AndroidDeviceState(private val context: Context, private val db: AppDatabase) : DeviceState {
    override fun batteryLevel(): Int? {
        val bm = context.getSystemService(BatteryManager::class.java) ?: return null
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
    }

    override fun isCharging(): Boolean? {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }

    override fun connectivity(): Set<String> {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return setOf("none")
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return setOf("none")
        val out = mutableSetOf<String>()
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) out += "wifi"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) out += "cellular"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) out += "ethernet"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) out += "vpn"
        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) out += "internet"
        return out.ifEmpty { setOf("none") }
    }

    /** Nome da rede Wi-Fi: o Android só informa com permissão de localização concedida. */
    override fun wifiSsid(): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return null
        val info = caps.transportInfo as? WifiInfo ?: return null
        return info.ssid?.removeSurrounding("\"")?.takeIf { it != "<unknown ssid>" }
    }

    /** Dispositivos Bluetooth conectados (perfil de áudio); exige BLUETOOTH_CONNECT no Android 12+. */
    override fun bluetoothDevices(): List<String>? {
        if (Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) return null
        val am = context.getSystemService(AudioManager::class.java) ?: return null
        return try {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .filter { it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                .map { it.productName.toString() }
        } catch (_: SecurityException) { null }
    }

    override fun isAppInstalled(pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0); true
    } catch (_: PackageManager.NameNotFoundException) { false }

    override fun hasPermission(key: String): Boolean = Permissions.isGranted(context, key)

    override fun isTimerRunning(name: String): Boolean = runBlocking { db.timers().activeByName(name) != null }

    override fun lastExecutionAt(automationId: String): Long? = runBlocking { db.executions().lastStart(automationId) }
}

/**
 * Não Perturbe por meio de uma regra automática do próprio app (AutomaticZenRule).
 * Requer "Acesso ao Não Perturbe" concedido pelo usuário nas configurações.
 */
class DndController(private val context: Context) {
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val conditionUri: Uri = Uri.parse("condition://br.vitoria.nfcautomations/dnd")
    private val prefs = context.getSharedPreferences("dnd", Context.MODE_PRIVATE)

    fun hasAccess() = nm.isNotificationPolicyAccessGranted

    private fun ruleId(filter: Int): String {
        val key = "rule_$filter"
        prefs.getString(key, null)?.let { id -> if (nm.getAutomaticZenRule(id) != null) return id }
        val rule = AutomaticZenRule(
            "NFC Automations",
            null,
            ComponentName(context, MainActivity::class.java),
            conditionUri,
            null,
            filter,
            true,
        )
        val id = nm.addAutomaticZenRule(rule)
        prefs.edit().putString(key, id).apply()
        return id
    }

    /** filter: NotificationManager.INTERRUPTION_FILTER_PRIORITY / ALARMS / NONE */
    fun setActive(active: Boolean, filter: Int = NotificationManager.INTERRUPTION_FILTER_PRIORITY) {
        val id = ruleId(filter)
        nm.setAutomaticZenRuleState(
            id,
            Condition(conditionUri, if (active) "Ativado por automação" else "Desativado", if (active) Condition.STATE_TRUE else Condition.STATE_FALSE),
        )
        if (!active) {
            // Desativa também as regras de outros níveis criadas pelo app.
            listOf(NotificationManager.INTERRUPTION_FILTER_PRIORITY, NotificationManager.INTERRUPTION_FILTER_ALARMS, NotificationManager.INTERRUPTION_FILTER_NONE)
                .filter { it != filter }
                .mapNotNull { prefs.getString("rule_$it", null) }
                .forEach { rid -> runCatching { nm.setAutomaticZenRuleState(rid, Condition(conditionUri, "Desativado", Condition.STATE_FALSE)) } }
        }
    }

    fun currentFilter(): Int = nm.currentInterruptionFilter
    fun isOn(): Boolean = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
}

class TorchController(context: Context) {
    private val cm = context.getSystemService(CameraManager::class.java)
    @Volatile var isOn = false
        private set

    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { if (cameraId == torchId) isOn = enabled }
    }
    private val torchId: String? = try {
        cm.cameraIdList.firstOrNull { id ->
            val ch = cm.getCameraCharacteristics(id)
            ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                ch.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }
    } catch (_: Exception) { null }

    init { runCatching { cm.registerTorchCallback(callback, null) } }

    fun available() = torchId != null
    fun set(on: Boolean) {
        val id = torchId ?: throw IllegalStateException("Lanterna indisponível neste aparelho")
        cm.setTorchMode(id, on)
        isOn = on
    }
}

/** Leitura e escrita de brilho (requer "Modificar configurações do sistema"). */
object Brightness {
    fun canWrite(context: Context) = Settings.System.canWrite(context)
    fun get(context: Context): Int = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
    fun isAuto(context: Context) = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
    fun set(context: Context, percent: Int, disableAuto: Boolean) {
        val r = context.contentResolver
        if (disableAuto) Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, (percent.coerceIn(0, 100) * 255 / 100).coerceIn(1, 255))
    }
    fun setRaw(context: Context, value: Int, auto: Boolean) {
        val r = context.contentResolver
        Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, value.coerceIn(1, 255))
        Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, if (auto) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
    }
}
