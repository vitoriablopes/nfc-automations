package br.vitoria.nfcautomations.automation.actions

import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import br.vitoria.nfcautomations.automation.engine.ActionResult
import br.vitoria.nfcautomations.automation.engine.VarScope
import br.vitoria.nfcautomations.core.model.ActionCategory
import br.vitoria.nfcautomations.core.model.ActionDefinition
import br.vitoria.nfcautomations.core.model.ParamSpec
import br.vitoria.nfcautomations.core.model.ParamType
import br.vitoria.nfcautomations.core.model.choices
import br.vitoria.nfcautomations.integration.android.Brightness
import br.vitoria.nfcautomations.integration.android.Permissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object SystemActions {
    private const val DND_RESTORE = "__restore.dnd"
    private const val BRIGHT_RESTORE = "__restore.brightness"

    fun register(c: ActionCatalog, env: ActionEnv) {
        val ctx = env.context

        c.register(
            ActionDefinition(
                "system.dnd", "Não Perturbe", ActionCategory.SYSTEM,
                "Ativa ou desativa a regra de Não Perturbe do NFC Automations.", "🌙",
                params = listOf(
                    ParamSpec("mode", "Ação", ParamType.CHOICE, default = "on", options = choices("on" to "Ativar", "off" to "Desativar", "toggle" to "Alternar", "restore" to "Restaurar estado anterior")),
                    ParamSpec("level", "Nível", ParamType.CHOICE, default = "priority", visibleWhenKey = "mode", visibleWhenValues = setOf("on", "toggle"),
                        options = choices("priority" to "Somente prioridade", "alarms" to "Somente alarmes", "none" to "Silêncio total")),
                ),
                permissions = listOf(Permissions.DND),
                restrictions = listOf("Usa uma regra automática própria: não desliga um Não Perturbe ativado manualmente ou por outro app."),
                resourceGroup = "system",
            ),
        ) { call ->
            if (!env.dnd.hasAccess()) return@register ActionResult.blocked("Conceda \"Acesso ao Não Perturbe\" na Central de permissões")
            val level = when (call.str("level")) {
                "alarms" -> NotificationManager.INTERRUPTION_FILTER_ALARMS
                "none" -> NotificationManager.INTERRUPTION_FILTER_NONE
                else -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
            }
            val wasOn = env.dnd.isOn()
            val turnOn = when (call.str("mode")) {
                "off" -> false
                "toggle" -> !wasOn
                "restore" -> env.variables.get(VarScope.PERSISTENT, DND_RESTORE)?.let { it == "true" }
                    ?: return@register ActionResult.skipped("Nenhum estado anterior guardado")
                else -> true
            }
            if (call.str("mode") != "restore") env.variables.set(VarScope.PERSISTENT, DND_RESTORE, wasOn.toString())
            env.dnd.setActive(turnOn, level)
            delay(400)
            val now = env.dnd.isOn()
            when {
                now == turnOn -> ActionResult.verified(if (turnOn) "Não Perturbe ativado" else "Não Perturbe desativado")
                !turnOn && now -> ActionResult.requested("Regra do app desativada, mas o Não Perturbe continua ativo (ativado manualmente ou por outra regra)")
                else -> ActionResult.requested("Regra enviada ao sistema; o aparelho ainda não confirmou o estado")
            }
        }

        c.register(
            ActionDefinition(
                "system.brightness", "Alterar brilho", ActionCategory.SYSTEM, "Define o brilho da tela.", "🔆",
                params = listOf(
                    ParamSpec("percent", "Brilho (%)", ParamType.PERCENT, required = true, default = "50", min = 0, max = 100),
                    ParamSpec("disableAuto", "Desativar brilho automático", ParamType.BOOLEAN, default = "true"),
                ),
                permissions = listOf(Permissions.WRITE_SETTINGS),
                resourceGroup = "system",
            ),
        ) { call ->
            if (!Brightness.canWrite(ctx)) return@register ActionResult.blocked("Conceda \"Modificar configurações do sistema\" na Central de permissões")
            env.variables.set(VarScope.PERSISTENT, BRIGHT_RESTORE, "${Brightness.get(ctx)},${Brightness.isAuto(ctx)}")
            Brightness.set(ctx, call.int("percent", 50), call.bool("disableAuto", true))
            ActionResult.verified("Brilho definido em ${call.int("percent", 50)}%")
        }

        c.register(
            ActionDefinition(
                "system.restore_brightness", "Restaurar brilho anterior", ActionCategory.SYSTEM, "Volta ao brilho guardado pela última ação \"Alterar brilho\".", "↩️",
                permissions = listOf(Permissions.WRITE_SETTINGS),
                resourceGroup = "system",
            ),
        ) { _ ->
            if (!Brightness.canWrite(ctx)) return@register ActionResult.blocked("Conceda \"Modificar configurações do sistema\"")
            val saved = env.variables.get(VarScope.PERSISTENT, BRIGHT_RESTORE) ?: return@register ActionResult.skipped("Nenhum brilho guardado")
            val (v, auto) = saved.split(',').let { (it.getOrNull(0)?.toIntOrNull() ?: 128) to (it.getOrNull(1) == "true") }
            Brightness.setRaw(ctx, v, auto)
            env.variables.delete(VarScope.PERSISTENT, BRIGHT_RESTORE)
            ActionResult.verified("Brilho restaurado")
        }

        c.register(
            ActionDefinition(
                "system.vibrate", "Vibrar", ActionCategory.SYSTEM, "Aciona a vibração (duração ou padrão).", "📳",
                params = listOf(
                    ParamSpec("ms", "Duração (ms)", ParamType.INTEGER, default = "300", min = 10, max = 10_000),
                    ParamSpec("pattern", "Padrão (ms separados por vírgula: pausa,vibra,pausa,vibra…)", advanced = true, placeholder = "0,200,100,200"),
                ),
            ),
        ) { call ->
            val vib: Vibrator = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java).defaultVibrator
            else ctx.getSystemService(Vibrator::class.java)
            if (!vib.hasVibrator()) return@register ActionResult.failed("Aparelho sem vibração")
            val pattern = call.str("pattern").split(',').mapNotNull { it.trim().toLongOrNull() }
            if (pattern.size >= 2) vib.vibrate(VibrationEffect.createWaveform(pattern.toLongArray(), -1))
            else vib.vibrate(VibrationEffect.createOneShot(call.long("ms", 300).coerceIn(10, 10_000), VibrationEffect.DEFAULT_AMPLITUDE))
            ActionResult.requested("Vibração solicitada")
        }

        c.register(
            ActionDefinition(
                "system.flashlight", "Lanterna", ActionCategory.SYSTEM, "Acende ou apaga a lanterna.", "🔦",
                params = listOf(ParamSpec("mode", "Ação", ParamType.CHOICE, default = "toggle", options = choices("on" to "Acender", "off" to "Apagar", "toggle" to "Alternar"))),
                resourceGroup = "torch",
            ),
        ) { call ->
            if (!env.torch.available()) return@register ActionResult.failed("Lanterna indisponível neste aparelho")
            val on = when (call.str("mode")) { "on" -> true; "off" -> false; else -> !env.torch.isOn }
            try { env.torch.set(on) } catch (e: Exception) { return@register ActionResult.failed("A câmera está em uso ou bloqueada: ${e.message}") }
            ActionResult.verified(if (on) "Lanterna acesa" else "Lanterna apagada")
        }

        c.register(
            ActionDefinition(
                "system.keep_screen_on", "Manter tela ativa", ActionCategory.SYSTEM,
                "Mantém a tela ligada enquanto uma tela do NFC Automations estiver aberta (limite do Android).", "☀️",
                params = listOf(ParamSpec("minutes", "Por quantos minutos", ParamType.INTEGER, default = "10", min = 1, max = 240)),
                restrictions = listOf("Só funciona com o app em primeiro plano; o Android não permite manter a tela ligada para outros apps."),
            ),
        ) { call ->
            val act = env.tracker.currentActivity ?: return@register ActionResult.skipped("Nenhuma tela do app visível; o Android não permite manter a tela ativa em segundo plano")
            val minutes = call.long("minutes", 10).coerceIn(1, 240)
            withContext(Dispatchers.Main) { act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            kotlinx.coroutines.GlobalScope.launch(Dispatchers.Main) {
                delay(minutes * 60_000)
                runCatching { act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
            ActionResult.verified("Tela mantida ativa por $minutes min enquanto o app estiver aberto")
        }

        c.register(
            ActionDefinition(
                "system.request_bluetooth", "Solicitar ativação do Bluetooth", ActionCategory.SYSTEM,
                "Mostra o pedido do sistema para ligar o Bluetooth (o usuário confirma).", "🔵",
                permissions = listOf(Permissions.BLUETOOTH),
                restrictions = listOf("Apps não podem ligar o Bluetooth sozinhos desde o Android 13."),
                resourceGroup = "ui",
            ),
        ) { _ ->
            if (!Permissions.isGranted(ctx, Permissions.BLUETOOTH)) return@register ActionResult.blocked("Conceda a permissão \"Dispositivos próximos\"")
            env.launcher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), "Ativar Bluetooth").toActionResult("Pedido de ativação do Bluetooth")
        }

        c.register(
            ActionDefinition(
                "system.device_info", "Consultar bateria e conectividade", ActionCategory.SYSTEM,
                "Lê nível de bateria, carregamento e conexão para usar em condições e textos.", "🔋",
                outputs = listOf("battery", "charging", "network"),
            ),
        ) { _ ->
            val st = br.vitoria.nfcautomations.integration.android.AndroidDeviceState(ctx, env.db)
            val b = st.batteryLevel()
            val ch = st.isCharging()
            val net = st.connectivity().joinToString(",")
            ActionResult.success(
                "Bateria ${b ?: "?"}%${if (ch == true) " (carregando)" else ""}, rede: $net",
                mapOf("battery" to (b?.toString() ?: ""), "charging" to (ch?.toString() ?: ""), "network" to net), b?.toString(),
            )
        }
    }
}
