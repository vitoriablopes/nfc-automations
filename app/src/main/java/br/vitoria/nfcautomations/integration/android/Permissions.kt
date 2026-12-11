package br.vitoria.nfcautomations.integration.android

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Como a permissão é concedida. */
enum class GrantKind { RUNTIME, SPECIAL_SETTINGS, SYSTEM_TOGGLE, INFO }

data class PermissionInfo(
    val key: String,
    val name: String,
    val purpose: String,
    val features: List<String>,
    val kind: GrantKind,
    val runtime: List<String> = emptyList(),
    val revokeHint: String,
    val optional: Boolean = true,
)

/** Central de permissões: tudo o que o app pode pedir, por quê e como revogar. */
object Permissions {
    const val NFC = "nfc"
    const val NOTIFICATIONS = "notifications"
    const val DND = "dnd"
    const val WRITE_SETTINGS = "write_settings"
    const val EXACT_ALARMS = "exact_alarms"
    const val OVERLAY = "overlay"
    const val BLUETOOTH = "bluetooth"
    const val LOCATION = "location"
    const val BATTERY = "battery_optimization"
    const val ACCESSIBILITY = "accessibility"
    const val NOTIFICATION_LISTENER = "notification_listener"
    const val INTERNET = "internet"
    const val FOREGROUND_SERVICE = "foreground_service"

    val all: List<PermissionInfo> = listOf(
        PermissionInfo(NFC, "NFC", "Ler e gravar tags e reconhecer tags de automação.", listOf("Leitura/gravação de tags", "Gatilho por tag"), GrantKind.SYSTEM_TOGGLE,
            revokeHint = "Desative o NFC nas configurações rápidas do Android.", optional = false),
        PermissionInfo(INTERNET, "Internet", "Requisições HTTP, webhooks e APIs dos seus apps. Concedida automaticamente.", listOf("HTTP e APIs", "Comandos de apps web"), GrantKind.INFO,
            revokeHint = "Algumas versões da Samsung permitem bloquear dados por app em Configurações > Aplicativos > NFC Automations > Dados móveis."),
        PermissionInfo(NOTIFICATIONS, "Notificações", "Mostrar execuções, temporizadores, confirmações e avisos de falha.", listOf("Notificações das automações", "Temporizadores", "Confirmações fora do app", "Toque para abrir"), GrantKind.RUNTIME,
            runtime = if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList(),
            revokeHint = "Configurações > Notificações > NFC Automations."),
        PermissionInfo(DND, "Acesso ao Não Perturbe", "Ativar e desativar a regra de Não Perturbe do app.", listOf("Ação Não Perturbe", "Volume de toque com Não Perturbe ativo"), GrantKind.SPECIAL_SETTINGS,
            revokeHint = "Configurações > Notificações > Não perturbe > Acesso de apps."),
        PermissionInfo(WRITE_SETTINGS, "Modificar configurações do sistema", "Alterar o brilho da tela.", listOf("Ação Alterar brilho"), GrantKind.SPECIAL_SETTINGS,
            revokeHint = "Configurações > Aplicativos > Acesso especial > Modificar configurações do sistema."),
        PermissionInfo(EXACT_ALARMS, "Alarmes e lembretes exatos", "Disparar temporizadores, lembretes e gatilhos de horário no segundo exato.", listOf("Temporizadores", "Lembretes", "Gatilho por horário"), GrantKind.SPECIAL_SETTINGS,
            revokeHint = "Configurações > Aplicativos > Acesso especial > Alarmes e lembretes. Sem ela, os horários podem atrasar alguns minutos."),
        PermissionInfo(OVERLAY, "Sobrepor a outros apps", "Permite que automações abram outros apps quando o NFC Automations não está na tela (o Android bloqueia isso por padrão).", listOf("Abrir apps/links a partir de gatilhos em segundo plano"), GrantKind.SPECIAL_SETTINGS,
            revokeHint = "Configurações > Aplicativos > Acesso especial > Aparecer na parte superior. Sem ela, o app mostra uma notificação \"Toque para abrir\"."),
        PermissionInfo(BLUETOOTH, "Dispositivos próximos (Bluetooth)", "Verificar dispositivos Bluetooth conectados e solicitar ativação do Bluetooth.", listOf("Condição Bluetooth", "Solicitar Bluetooth"), GrantKind.RUNTIME,
            runtime = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyList(),
            revokeHint = "Configurações > Aplicativos > NFC Automations > Permissões > Dispositivos próximos."),
        PermissionInfo(LOCATION, "Localização", "O Android só informa o nome da rede Wi-Fi conectada a apps com localização.", listOf("Condição Rede Wi-Fi"), GrantKind.RUNTIME,
            runtime = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            revokeHint = "Configurações > Aplicativos > NFC Automations > Permissões > Localização."),
        PermissionInfo(BATTERY, "Sem restrição de bateria", "Evita que o Android (especialmente Samsung) encerre o app e atrase gatilhos em segundo plano.", listOf("Gatilhos por horário", "Temporizadores longos", "Automações longas"), GrantKind.SPECIAL_SETTINGS,
            revokeHint = "Configurações > Aplicativos > NFC Automations > Bateria > Otimizado."),
        PermissionInfo(FOREGROUND_SERVICE, "Serviço em primeiro plano", "Mantém automações longas rodando com uma notificação visível. Concedido automaticamente.", listOf("Execução de automações"), GrantKind.INFO,
            revokeHint = "Não pode ser revogado separadamente; a notificação pode ser ocultada nas configurações de notificação."),
        PermissionInfo(ACCESSIBILITY, "Serviço de acessibilidade", "Automação de interfaces de outros apps (planejada para a Fase 5). Nunca é necessária para as funções básicas.", listOf("Automação de interface (planejada)"), GrantKind.INFO,
            revokeHint = "Configurações > Acessibilidade > Apps instalados."),
    )

    fun info(key: String) = all.firstOrNull { it.key == key }

    fun isGranted(context: Context, key: String): Boolean = when (key) {
        NFC -> NfcAdapter.getDefaultAdapter(context)?.isEnabled == true
        INTERNET, FOREGROUND_SERVICE -> true
        NOTIFICATIONS -> (Build.VERSION.SDK_INT < 33 || granted(context, Manifest.permission.POST_NOTIFICATIONS)) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        DND -> context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        WRITE_SETTINGS -> Settings.System.canWrite(context)
        EXACT_ALARMS -> Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        OVERLAY -> Settings.canDrawOverlays(context)
        BLUETOOTH -> Build.VERSION.SDK_INT < 31 || granted(context, Manifest.permission.BLUETOOTH_CONNECT)
        LOCATION -> granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
        BATTERY -> context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        ACCESSIBILITY -> false
        else -> false
    }

    private fun granted(context: Context, p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    /** Tela do sistema para conceder permissões especiais (nunca alteramos nada automaticamente). */
    fun settingsIntent(context: Context, key: String): Intent {
        val pkg = Uri.parse("package:${context.packageName}")
        return when (key) {
            NFC -> Intent(Settings.ACTION_NFC_SETTINGS)
            NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            DND -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            WRITE_SETTINGS -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg)
            EXACT_ALARMS -> if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg) else appDetails(context)
            OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)
            BATTERY -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            else -> appDetails(context)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun appDetails(context: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    /** Fabricante Samsung (para orientações específicas de bateria). */
    val isSamsung: Boolean get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    /** Tenta abrir a tela de "Apps em suspensão" da Samsung (Device Care); cai para detalhes do app. */
    fun samsungBatteryIntent(context: Context): Intent {
        val candidates = listOf(
            ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
            ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
        )
        for (c in candidates) {
            val i = Intent().setComponent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (i.resolveActivity(context.packageManager) != null) return i
        }
        return appDetails(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
