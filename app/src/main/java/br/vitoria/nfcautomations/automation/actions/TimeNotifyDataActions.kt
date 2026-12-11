package br.vitoria.nfcautomations.automation.actions

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.widget.Toast
import androidx.core.app.NotificationCompat
import br.vitoria.nfcautomations.R
import br.vitoria.nfcautomations.automation.engine.ActionCall
import br.vitoria.nfcautomations.automation.engine.ActionResult
import br.vitoria.nfcautomations.automation.engine.ConditionEvaluator
import br.vitoria.nfcautomations.automation.engine.ExecutionRunner
import br.vitoria.nfcautomations.automation.engine.JsonPath
import br.vitoria.nfcautomations.automation.engine.MathExpression
import br.vitoria.nfcautomations.automation.engine.VarScope
import br.vitoria.nfcautomations.automation.engine.parseKeyValueLines
import br.vitoria.nfcautomations.core.model.ActionCategory
import br.vitoria.nfcautomations.core.model.ActionDefinition
import br.vitoria.nfcautomations.core.model.EscapeMode
import br.vitoria.nfcautomations.core.model.ParamSpec
import br.vitoria.nfcautomations.core.model.ParamType
import br.vitoria.nfcautomations.core.model.choices
import br.vitoria.nfcautomations.integration.android.Channels
import br.vitoria.nfcautomations.integration.android.Notifier
import br.vitoria.nfcautomations.integration.android.Permissions
import br.vitoria.nfcautomations.service.RunActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private val SCOPES = choices("local" to "Local (só esta execução)", "global" to "Global (até fechar o app)", "persistent" to "Persistente (permanente)")

private fun scopeOf(s: String) = when (s) { "global" -> VarScope.GLOBAL; "persistent" -> VarScope.PERSISTENT; else -> VarScope.LOCAL }

/** Lê/grava variável no escopo indicado (locais ficam no contexto da execução). */
internal suspend fun ActionCall.setVar(name: String, value: String, scope: VarScope) {
    when (scope) {
        VarScope.LOCAL -> ctx.locals[name] = value
        else -> ctx.variables.set(scope, name, value)
    }
}

internal fun ActionCall.getVar(name: String, scope: VarScope): String? = when (scope) {
    VarScope.LOCAL -> ctx.locals[name]
    else -> ctx.variables.get(scope, name)
}

object TimeActions {
    fun register(c: ActionCatalog, env: ActionEnv) {
        val ctx = env.context
        val exactNote = "Sem a permissão \"Alarmes exatos\", o aviso pode atrasar alguns minutos."

        c.register(
            ActionDefinition(
                "timer.start", "Iniciar temporizador", ActionCategory.TIME,
                "Contagem regressiva com notificação. Ao terminar, pode executar outra automação.", "⏲️",
                params = listOf(
                    ParamSpec("minutes", "Duração (minutos)", ParamType.NUMBER, required = true, default = "45"),
                    ParamSpec("name", "Nome", default = "Temporizador"),
                    ParamSpec("message", "Mensagem ao terminar", advanced = true),
                    ParamSpec("then", "Ao terminar, executar a automação", ParamType.AUTOMATION),
                ),
                permissions = listOf(Permissions.EXACT_ALARMS, Permissions.NOTIFICATIONS),
                restrictions = listOf(exactNote),
            ),
        ) { call ->
            val ms = (call.double("minutes", 0.0) * 60_000).toLong()
            if (ms <= 0) return@register ActionResult.failed("Duração inválida")
            val (t, exact) = env.timers.startTimer(call.str("name").ifBlank { "Temporizador" }, ms, call.str("message"), call.strOrNull("then"))
            ActionResult.verified(
                "Temporizador \"${t.name}\" de ${ExecutionRunner.formatDuration(ms)} criado" + if (exact) "" else " (horário aproximado: sem permissão de alarme exato)",
                mapOf("ends_at" to t.endsAt.toString(), "id" to t.id), t.id,
            )
        }

        c.register(
            ActionDefinition(
                "timer.control", "Pausar/retomar/cancelar temporizador", ActionCategory.TIME, "Controla um temporizador ou Pomodoro pelo nome.", "⏸️",
                params = listOf(
                    ParamSpec("name", "Nome", required = true, default = "Temporizador"),
                    ParamSpec("command", "Comando", ParamType.CHOICE, default = "cancel", options = choices("pause" to "Pausar", "resume" to "Retomar", "cancel" to "Cancelar")),
                ),
            ),
        ) { call ->
            val name = call.str("name")
            when (call.str("command")) {
                "pause" -> env.timers.pause(name)?.let { ActionResult.verified("\"$name\" pausado") } ?: ActionResult.skipped("Nenhum temporizador \"$name\" ativo")
                "resume" -> env.timers.resume(name)?.let { ActionResult.verified("\"$name\" retomado") } ?: ActionResult.skipped("Nenhum temporizador \"$name\" ativo")
                else -> env.timers.stop(name)?.let { ActionResult.verified("\"$name\" cancelado") } ?: ActionResult.skipped("Nenhum temporizador \"$name\" ativo")
            }
        }

        c.register(
            ActionDefinition(
                "stopwatch", "Cronômetro", ActionCategory.TIME,
                "Inicia, pausa, retoma ou encerra um cronômetro. Ao encerrar, a duração fica na variável de saída.", "⏱️",
                params = listOf(
                    ParamSpec("command", "Comando", ParamType.CHOICE, default = "start", options = choices("start" to "Iniciar", "pause" to "Pausar", "resume" to "Retomar", "stop" to "Encerrar")),
                    ParamSpec("name", "Nome", default = "Cronômetro"),
                ),
                outputs = listOf("duration_ms", "duration"),
            ),
        ) { call ->
            val name = call.str("name").ifBlank { "Cronômetro" }
            when (call.str("command")) {
                "pause" -> env.timers.pause(name)?.let { ActionResult.verified("Cronômetro \"$name\" pausado em ${ExecutionRunner.formatDuration(it.accumulatedMs)}") } ?: ActionResult.skipped("Cronômetro \"$name\" não está ativo")
                "resume" -> env.timers.resume(name)?.let { ActionResult.verified("Cronômetro \"$name\" retomado") } ?: ActionResult.skipped("Cronômetro \"$name\" não está ativo")
                "stop" -> env.timers.stop(name)?.let { ms ->
                    val f = ExecutionRunner.formatDuration(ms)
                    ActionResult.verified("Cronômetro \"$name\" encerrado: $f", mapOf("duration_ms" to ms.toString(), "duration" to f), f)
                } ?: ActionResult.skipped("Cronômetro \"$name\" não está ativo")
                else -> env.timers.startStopwatch(name).let { ActionResult.verified("Cronômetro \"$name\" iniciado", main = it.id) }
            }
        }

        c.register(
            ActionDefinition(
                "pomodoro", "Pomodoro", ActionCategory.TIME, "Ciclos de foco e pausa com notificações.", "🍅",
                params = listOf(
                    ParamSpec("command", "Comando", ParamType.CHOICE, default = "start", options = choices("start" to "Iniciar", "stop" to "Encerrar")),
                    ParamSpec("focus", "Foco (min)", ParamType.INTEGER, default = "25", min = 1, max = 240, visibleWhenKey = "command", visibleWhenValues = setOf("start")),
                    ParamSpec("break", "Pausa (min)", ParamType.INTEGER, default = "5", min = 1, max = 120, visibleWhenKey = "command", visibleWhenValues = setOf("start")),
                    ParamSpec("cycles", "Ciclos", ParamType.INTEGER, default = "4", min = 1, max = 20, visibleWhenKey = "command", visibleWhenValues = setOf("start")),
                    ParamSpec("name", "Nome", default = "Pomodoro"),
                    ParamSpec("then", "Ao terminar todos os ciclos, executar", ParamType.AUTOMATION, advanced = true),
                ),
                restrictions = listOf(exactNote),
            ),
        ) { call ->
            val name = call.str("name").ifBlank { "Pomodoro" }
            if (call.str("command") == "stop") {
                return@register env.timers.stop(name)?.let { ActionResult.verified("Pomodoro encerrado após ${ExecutionRunner.formatDuration(it)}") }
                    ?: ActionResult.skipped("Nenhum Pomodoro \"$name\" ativo")
            }
            val (_, exact) = env.timers.startPomodoro(name, call.int("focus", 25), call.int("break", 5), call.int("cycles", 4), call.strOrNull("then"))
            ActionResult.verified("Pomodoro iniciado: ${call.int("cycles", 4)}× ${call.int("focus", 25)}/${call.int("break", 5)} min" + if (exact) "" else " (horários aproximados)")
        }

        c.register(
            ActionDefinition(
                "reminder", "Programar lembrete", ActionCategory.TIME, "Mostra uma notificação depois de um intervalo ou num horário.", "🔔",
                params = listOf(
                    ParamSpec("text", "Lembrete", required = true),
                    ParamSpec("mode", "Quando", ParamType.CHOICE, default = "in", options = choices("in" to "Daqui a…", "at" to "No horário")),
                    ParamSpec("minutes", "Minutos", ParamType.NUMBER, default = "30", visibleWhenKey = "mode", visibleWhenValues = setOf("in")),
                    ParamSpec("time", "Horário (HH:mm)", ParamType.TIME, default = "08:00", visibleWhenKey = "mode", visibleWhenValues = setOf("at")),
                ),
                permissions = listOf(Permissions.NOTIFICATIONS, Permissions.EXACT_ALARMS),
                restrictions = listOf(exactNote),
            ),
        ) { call ->
            val at = if (call.str("mode") == "at") {
                val t = ConditionEvaluator.parseTime(call.str("time")) ?: return@register ActionResult.failed("Horário inválido")
                var z = ZonedDateTime.now().with(t).withSecond(0).withNano(0)
                if (!z.isAfter(ZonedDateTime.now())) z = z.plusDays(1)
                z.toInstant().toEpochMilli()
            } else System.currentTimeMillis() + (call.double("minutes", 30.0) * 60_000).toLong()
            val (_, exact) = env.timers.startReminder(call.str("text"), at)
            val when_ = DateTimeFormatter.ofPattern("dd/MM HH:mm").format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))
            ActionResult.verified("Lembrete programado para $when_" + if (exact) "" else " (aproximado)")
        }

        c.register(
            ActionDefinition(
                "clock.alarm", "Criar alarme no app Relógio", ActionCategory.TIME, "Cria um alarme no app de relógio do aparelho.", "⏰",
                params = listOf(
                    ParamSpec("time", "Horário", ParamType.TIME, required = true, default = "07:00"),
                    ParamSpec("label", "Rótulo"),
                    ParamSpec("skipUi", "Criar sem abrir o Relógio", ParamType.BOOLEAN, default = "true"),
                ),
                restrictions = listOf("Depende do app de relógio do fabricante aceitar o pedido."),
                resourceGroup = "ui",
            ),
        ) { call ->
            val t = ConditionEvaluator.parseTime(call.str("time")) ?: return@register ActionResult.failed("Horário inválido")
            val i = Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, t.hour).putExtra(AlarmClock.EXTRA_MINUTES, t.minute)
                .putExtra(AlarmClock.EXTRA_MESSAGE, call.str("label")).putExtra(AlarmClock.EXTRA_SKIP_UI, call.bool("skipUi", true))
            env.launcher.launch(i, "Alarme ${call.str("time")}").toActionResult("Alarme às ${call.str("time")}")
        }

        c.register(
            ActionDefinition(
                "clock.timer", "Criar temporizador no app Relógio", ActionCategory.TIME, "Usa o temporizador do app de relógio do aparelho.", "⌛",
                params = listOf(
                    ParamSpec("minutes", "Minutos", ParamType.NUMBER, required = true, default = "10"),
                    ParamSpec("label", "Rótulo"),
                    ParamSpec("skipUi", "Iniciar sem abrir o Relógio", ParamType.BOOLEAN, default = "true"),
                ),
                resourceGroup = "ui",
            ),
        ) { call ->
            val secs = (call.double("minutes", 10.0) * 60).toInt()
            val i = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, secs)
                .putExtra(AlarmClock.EXTRA_MESSAGE, call.str("label")).putExtra(AlarmClock.EXTRA_SKIP_UI, call.bool("skipUi", true))
            env.launcher.launch(i, "Temporizador").toActionResult("Temporizador de ${secs / 60} min no Relógio")
        }

        c.register(
            ActionDefinition(
                "time.record", "Registrar horário", ActionCategory.TIME, "Guarda o horário atual numa variável (início/término).", "🕒",
                params = listOf(
                    ParamSpec("name", "Variável", ParamType.VARIABLE_NAME, required = true, default = "inicio"),
                    ParamSpec("scope", "Escopo", ParamType.CHOICE, default = "persistent", options = SCOPES),
                ),
            ),
        ) { call ->
            val now = System.currentTimeMillis()
            call.setVar(call.str("name"), now.toString(), scopeOf(call.str("scope")))
            ActionResult.success("${call.str("name")} = ${DateTimeFormatter.ofPattern("HH:mm:ss").format(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()))}", main = now.toString())
        }

        c.register(
            ActionDefinition(
                "time.duration", "Calcular duração", ActionCategory.TIME, "Calcula o tempo desde um horário registrado.", "📏",
                params = listOf(
                    ParamSpec("from", "Variável com o início", ParamType.VARIABLE_NAME, required = true, default = "inicio"),
                    ParamSpec("scope", "Escopo da variável", ParamType.CHOICE, default = "persistent", options = SCOPES),
                ),
                outputs = listOf("ms", "minutes", "text"),
            ),
        ) { call ->
            val start = call.getVar(call.str("from"), scopeOf(call.str("scope")))?.toLongOrNull()
                ?: call.ctx.lookup(call.str("from"))?.toLongOrNull()
                ?: return@register ActionResult.failed("Variável \"${call.str("from")}\" sem horário registrado")
            val ms = System.currentTimeMillis() - start
            val text = ExecutionRunner.formatDuration(ms)
            ActionResult.success("Duração: $text", mapOf("ms" to ms.toString(), "minutes" to (ms / 60_000).toString(), "text" to text), text)
        }
    }
}

object NotifyActions {
    private val keyIds = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun register(c: ActionCatalog, env: ActionEnv) {
        val ctx = env.context

        c.register(
            ActionDefinition(
                "notify.show", "Exibir notificação", ActionCategory.NOTIFY,
                "Mostra uma notificação com título, texto, prioridade e até 3 botões.", "🔔",
                params = listOf(
                    ParamSpec("title", "Título", required = true),
                    ParamSpec("text", "Mensagem", ParamType.MULTILINE),
                    ParamSpec("priority", "Prioridade", ParamType.CHOICE, default = "default", options = choices("low" to "Baixa", "default" to "Normal", "high" to "Alta")),
                    ParamSpec("key", "Identificador (para remover depois)", advanced = true),
                    ParamSpec("buttons", "Botões (Rótulo=destino)", ParamType.KEY_VALUE_LINES, advanced = true,
                        help = "Destino: uma URL https://… ou automation:<id da automação>"),
                    ParamSpec("ongoing", "Fixa (não pode ser dispensada)", ParamType.BOOLEAN, default = "false", advanced = true),
                ),
                permissions = listOf(Permissions.NOTIFICATIONS),
            ),
        ) { call ->
            if (!Notifier.canPost(ctx)) return@register ActionResult.blocked("Notificações desativadas para o app")
            val key = call.str("key").ifBlank { call.step.id }
            val id = keyIds.getOrPut(key) { Notifier.nextId() }
            val b = NotificationCompat.Builder(ctx, Channels.USER)
                .setSmallIcon(R.drawable.ic_stat_auto)
                .setContentTitle(call.str("title"))
                .setContentText(call.str("text"))
                .setStyle(NotificationCompat.BigTextStyle().bigText(call.str("text")))
                .setPriority(when (call.str("priority")) { "low" -> NotificationCompat.PRIORITY_LOW; "high" -> NotificationCompat.PRIORITY_HIGH; else -> NotificationCompat.PRIORITY_DEFAULT })
                .setOngoing(call.bool("ongoing"))
                .setAutoCancel(true)
                .setContentIntent(Notifier.openAppIntent(ctx))
            parseKeyValueLines(call.str("buttons")).take(3).forEachIndexed { i, (label, target) ->
                val pi = when {
                    target.startsWith("automation:") -> PendingIntent.getActivity(
                        ctx, id * 8 + i, RunActivity.manualIntent(ctx, target.removePrefix("automation:").trim(), "Botão de notificação"),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    target.startsWith("https://") || target.startsWith("http://") -> PendingIntent.getActivity(
                        ctx, id * 8 + i, Intent(Intent.ACTION_VIEW, Uri.parse(target)), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    else -> null
                }
                if (pi != null) b.addAction(0, label, pi)
            }
            if (Notifier.post(ctx, id, b)) ActionResult.verified("Notificação exibida") else ActionResult.blocked("Notificações desativadas")
        }

        c.register(
            ActionDefinition(
                "notify.toast", "Exibir mensagem curta", ActionCategory.NOTIFY, "Mostra uma mensagem rápida (toast) na tela.", "💬",
                params = listOf(ParamSpec("text", "Mensagem", required = true), ParamSpec("long", "Duração longa", ParamType.BOOLEAN, default = "false")),
            ),
        ) { call ->
            withContext(Dispatchers.Main) { Toast.makeText(ctx, call.str("text"), if (call.bool("long")) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show() }
            ActionResult.requested("Mensagem exibida")
        }

        c.register(
            ActionDefinition(
                "notify.confirm", "Pedir confirmação", ActionCategory.NOTIFY,
                "Pergunta se deve continuar. Se o usuário cancelar, a ação falha (use a política de erro para decidir).", "❓",
                params = listOf(ParamSpec("title", "Título", required = true, default = "Continuar?"), ParamSpec("message", "Mensagem", ParamType.MULTILINE)),
                outputs = listOf("confirmed"),
                timeoutMs = 0,
            ),
        ) { call ->
            val ok = env.interaction.confirm(call.ctx.executionId, call.str("title"), call.str("message"))
            if (ok) ActionResult.verified("Confirmado pelo usuário", mapOf("confirmed" to "true"), "true")
            else ActionResult.failed("Usuário não confirmou", mapOf("confirmed" to "false"))
        }

        c.register(
            ActionDefinition(
                "notify.input", "Solicitar texto", ActionCategory.NOTIFY, "Pede um texto ao usuário e guarda na variável de saída.", "⌨️",
                params = listOf(ParamSpec("title", "Pergunta", required = true), ParamSpec("hint", "Dica")),
                timeoutMs = 0,
            ),
        ) { call ->
            val text = env.interaction.input(call.ctx.executionId, call.str("title"), call.str("hint"))
                ?: return@register ActionResult.failed("Sem resposta do usuário")
            ActionResult.verified("Resposta recebida", mapOf("text" to text), text)
        }

        c.register(
            ActionDefinition(
                "notify.choice", "Solicitar escolha", ActionCategory.NOTIFY, "Pede para escolher uma opção (uma por linha).", "🔘",
                params = listOf(ParamSpec("title", "Pergunta", required = true), ParamSpec("options", "Opções (uma por linha)", ParamType.MULTILINE, required = true)),
                outputs = listOf("index", "text"),
                timeoutMs = 0,
            ),
        ) { call ->
            val opts = call.str("options").lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (opts.isEmpty()) return@register ActionResult.failed("Nenhuma opção")
            val idx = env.interaction.choose(call.ctx.executionId, call.str("title"), opts) ?: return@register ActionResult.failed("Nenhuma opção escolhida")
            val text = opts.getOrElse(idx) { "" }
            ActionResult.verified("Escolhido: $text", mapOf("index" to idx.toString(), "text" to text), text)
        }

        c.register(
            ActionDefinition(
                "notify.dismiss", "Remover notificação", ActionCategory.NOTIFY, "Remove notificações criadas pelo próprio app.", "🧹",
                params = listOf(ParamSpec("key", "Identificador (vazio = todas desta sessão)")),
            ),
        ) { call ->
            val key = call.strOrNull("key")
            if (key == null) {
                keyIds.values.forEach { Notifier.cancel(ctx, it) }
                ActionResult.verified("${keyIds.size} notificação(ões) removida(s)").also { keyIds.clear() }
            } else {
                val id = keyIds.remove(key) ?: return@register ActionResult.skipped("Nenhuma notificação com identificador \"$key\"")
                Notifier.cancel(ctx, id)
                ActionResult.verified("Notificação removida")
            }
        }
    }
}

object DataActions {
    fun register(c: ActionCatalog, env: ActionEnv) {
        c.register(
            ActionDefinition(
                "var.set", "Definir variável", ActionCategory.DATA, "Cria ou altera uma variável (aceita textos com outras variáveis).", "📝",
                params = listOf(
                    ParamSpec("name", "Nome", ParamType.VARIABLE_NAME, required = true),
                    ParamSpec("value", "Valor", ParamType.MULTILINE),
                    ParamSpec("scope", "Escopo", ParamType.CHOICE, default = "local", options = SCOPES),
                ),
            ),
        ) { call ->
            val name = call.str("name").trim()
            if (!Regex("^[A-Za-z_][A-Za-z0-9_.\\-]*$").matches(name)) return@register ActionResult.failed("Nome de variável inválido")
            call.setVar(name, call.str("value"), scopeOf(call.str("scope")))
            ActionResult.success("$name = ${call.str("value").take(80)}", main = call.str("value"))
        }

        fun numeric(type: String, label: String, icon: String, sign: Int) = c.register(
            ActionDefinition(
                type, label, ActionCategory.DATA, "$label o valor numérico de uma variável.", icon,
                params = listOf(
                    ParamSpec("name", "Nome", ParamType.VARIABLE_NAME, required = true),
                    ParamSpec("by", "Quantidade", ParamType.NUMBER, default = "1"),
                    ParamSpec("scope", "Escopo", ParamType.CHOICE, default = "persistent", options = SCOPES),
                ),
            ),
        ) { call ->
            val scope = scopeOf(call.str("scope"))
            val name = call.str("name")
            val cur = call.getVar(name, scope)?.replace(',', '.')?.toDoubleOrNull() ?: 0.0
            val v = MathExpression.format(cur + sign * call.double("by", 1.0))
            call.setVar(name, v, scope)
            ActionResult.success("$name = $v", main = v)
        }
        numeric("var.increment", "Incrementar", "➕", 1)
        numeric("var.decrement", "Decrementar", "➖", -1)

        c.register(
            ActionDefinition(
                "var.toggle", "Alternar valor booleano", ActionCategory.DATA, "Troca true ↔ false.", "🔁",
                params = listOf(ParamSpec("name", "Nome", ParamType.VARIABLE_NAME, required = true), ParamSpec("scope", "Escopo", ParamType.CHOICE, default = "persistent", options = SCOPES)),
            ),
        ) { call ->
            val scope = scopeOf(call.str("scope"))
            val v = (call.getVar(call.str("name"), scope) != "true").toString()
            call.setVar(call.str("name"), v, scope)
            ActionResult.success("${call.str("name")} = $v", main = v)
        }

        c.register(
            ActionDefinition(
                "var.delete", "Apagar variável", ActionCategory.DATA, "Remove uma variável.", "🗑️",
                params = listOf(ParamSpec("name", "Nome", ParamType.VARIABLE_NAME, required = true), ParamSpec("scope", "Escopo", ParamType.CHOICE, default = "persistent", options = SCOPES)),
            ),
        ) { call ->
            val scope = scopeOf(call.str("scope"))
            if (scope == VarScope.LOCAL) call.ctx.locals.remove(call.str("name")) else call.ctx.variables.delete(scope, call.str("name"))
            ActionResult.success("${call.str("name")} apagada")
        }

        c.register(
            ActionDefinition(
                "data.text", "Montar texto", ActionCategory.DATA, "Concatena textos e variáveis (ex.: \"Sessão de \${materia} às \${time}\").", "🔤",
                params = listOf(ParamSpec("template", "Texto", ParamType.MULTILINE, required = true)),
            ),
        ) { call -> ActionResult.success(call.str("template").take(80), main = call.str("template")) }

        c.register(
            ActionDefinition(
                "data.json_get", "Ler propriedade JSON", ActionCategory.DATA, "Extrai um valor de um JSON (ex.: resposta HTTP).", "🧾",
                params = listOf(
                    ParamSpec("source", "JSON (ou variável, ex.: \${http.body})", ParamType.MULTILINE, required = true, escape = EscapeMode.NONE),
                    ParamSpec("path", "Caminho", required = true, placeholder = "data.items[0].nome"),
                ),
            ),
        ) { call ->
            if (JsonPath.parse(call.str("source")) == null) return@register ActionResult.failed("O conteúdo não é um JSON válido")
            val v = JsonPath.extract(call.str("source"), call.str("path")) ?: return@register ActionResult.failed("Caminho \"${call.str("path")}\" não encontrado")
            ActionResult.success("${call.str("path")} = ${v.take(80)}", main = v)
        }

        c.register(
            ActionDefinition(
                "data.math", "Calcular expressão", ActionCategory.DATA, "Expressões simples: + - * / %, parênteses, min, max, abs, round.", "🧮",
                params = listOf(ParamSpec("expression", "Expressão", required = true, placeholder = "\${contador} * 2 + 1")),
            ),
        ) { call ->
            try {
                val v = MathExpression.format(MathExpression.evaluate(call.str("expression")))
                ActionResult.success("= $v", main = v)
            } catch (e: MathExpression.ParseException) {
                ActionResult.failed("Expressão inválida: ${e.message}")
            }
        }

        c.register(
            ActionDefinition(
                "data.format_date", "Formatar data", ActionCategory.DATA, "Formata a data/hora atual ou de um registro (milissegundos).", "📅",
                params = listOf(
                    ParamSpec("pattern", "Formato", default = "dd/MM/yyyy HH:mm", help = "Padrões Java: dd, MM, yyyy, HH, mm, EEEE (dia da semana)"),
                    ParamSpec("timestamp", "Data em milissegundos (vazio = agora)", advanced = true),
                ),
            ),
        ) { call ->
            val ts = call.strOrNull("timestamp")?.toLongOrNull() ?: System.currentTimeMillis()
            val f = try { DateTimeFormatter.ofPattern(call.str("pattern"), Locale("pt", "BR")) } catch (e: Exception) {
                return@register ActionResult.failed("Formato inválido")
            }
            val v = f.format(Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()))
            ActionResult.success(v, main = v)
        }

        c.register(
            ActionDefinition("data.uuid", "Gerar UUID", ActionCategory.DATA, "Gera um identificador único aleatório.", "🆔"),
        ) { _ -> UUID.randomUUID().toString().let { ActionResult.success(it, main = it) } }
    }
}
