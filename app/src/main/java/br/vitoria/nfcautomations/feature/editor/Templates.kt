package br.vitoria.nfcautomations.feature.editor

import br.vitoria.nfcautomations.core.database.AutomationEntity
import br.vitoria.nfcautomations.core.model.ActionStep
import br.vitoria.nfcautomations.core.model.Condition
import br.vitoria.nfcautomations.core.model.ConditionalBranch
import br.vitoria.nfcautomations.core.model.ErrorMode
import br.vitoria.nfcautomations.core.model.ErrorPolicy
import br.vitoria.nfcautomations.core.model.Flow
import br.vitoria.nfcautomations.core.model.IfStep
import br.vitoria.nfcautomations.core.model.Step
import br.vitoria.nfcautomations.core.model.newId

/**
 * Modelos editáveis. Não contêm credenciais nem links fictícios: campos obrigatórios
 * ficam vazios e o editor pede que sejam preenchidos antes de salvar.
 */
data class AutomationTemplate(
    val id: String,
    val name: String,
    val icon: String,
    val color: Long,
    val description: String,
    val category: String,
    val steps: () -> List<Step>,
) {
    fun build() = AutomationEntity(
        id = newId(), name = name, icon = icon, color = color, description = description, category = category,
        flow = Flow(steps()),
    )
}

private fun a(type: String, vararg p: Pair<String, String>, label: String? = null, onError: ErrorPolicy = ErrorPolicy(), out: String? = null) =
    ActionStep(type = type, params = mapOf(*p), label = label, onError = onError, outputVar = out)

private val continueOnError = ErrorPolicy(ErrorMode.CONTINUE)

object Templates {
    val all = listOf(
        AutomationTemplate("study", "Modo estudo", "📚", 0xFF6366F1, "Não Perturbe, volume baixo, playlist de foco, temporizador de 45 min e página da matéria.", "Estudos") {
            listOf(
                a("system.dnd", "mode" to "on", "level" to "priority"),
                a("audio.set_volume", "stream" to "music", "percent" to "35"),
                a("spotify.play", "content" to "", "shuffle" to "on", label = "Playlist de concentração", onError = continueOnError),
                a("timer.start", "minutes" to "45", "name" to "Estudo", "message" to "Hora da pausa!"),
                a("webapp.open", "app" to "", "route" to "", label = "Abrir página da matéria", onError = continueOnError),
            )
        },
        AutomationTemplate("work", "Modo trabalho", "💼", 0xFF0EA5E9, "Silencia notificações, abre o app de tarefas e inicia um cronômetro.", "Trabalho") {
            listOf(
                a("system.dnd", "mode" to "on", "level" to "priority"),
                a("app.open", "package" to "", label = "Abrir app de tarefas"),
                a("stopwatch", "command" to "start", "name" to "Trabalho"),
            )
        },
        AutomationTemplate("morning", "Rotina matinal", "☀️", 0xFFF59E0B, "Desativa o Não Perturbe, volume médio e playlist matinal.", "Rotinas") {
            listOf(
                a("system.dnd", "mode" to "off"),
                a("audio.set_volume", "stream" to "music", "percent" to "50"),
                a("spotify.play", "content" to "", label = "Playlist matinal", onError = continueOnError),
                a("notify.show", "title" to "Bom dia!", "text" to "Hoje é \${weekday}, \${date.br}."),
            )
        },
        AutomationTemplate("night", "Rotina noturna", "🌙", 0xFF4F46E5, "Não Perturbe, brilho baixo, volume baixo e lembrete.", "Rotinas") {
            listOf(
                a("system.dnd", "mode" to "on", "level" to "alarms"),
                a("system.brightness", "percent" to "15", "disableAuto" to "true", onError = continueOnError),
                a("audio.set_volume", "stream" to "music", "percent" to "20"),
                a("reminder", "text" to "Hora de dormir", "mode" to "in", "minutes" to "30"),
            )
        },
        AutomationTemplate("reading", "Sessão de leitura", "📖", 0xFF14B8A6, "Registra o início, silencia e inicia um temporizador de 30 min.", "Estudos") {
            listOf(
                a("time.record", "name" to "leitura_inicio", "scope" to "persistent"),
                a("system.dnd", "mode" to "on", "level" to "priority"),
                a("timer.start", "minutes" to "30", "name" to "Leitura"),
            )
        },
        AutomationTemplate("workout", "Sessão de exercícios", "🏃", 0xFFEF4444, "Volume alto, playlist de treino e cronômetro.", "Saúde") {
            listOf(
                a("audio.set_volume", "stream" to "music", "percent" to "80"),
                a("spotify.play", "content" to "", label = "Playlist de treino", onError = continueOnError),
                a("stopwatch", "command" to "start", "name" to "Treino"),
            )
        },
        AutomationTemplate("pomodoro", "Pomodoro", "🍅", 0xFFDC2626, "4 ciclos de 25/5 minutos com Não Perturbe.", "Estudos") {
            listOf(
                a("system.dnd", "mode" to "on", "level" to "priority"),
                a("pomodoro", "command" to "start", "focus" to "25", "break" to "5", "cycles" to "4", "name" to "Pomodoro"),
            )
        },
        AutomationTemplate("open_page", "Abrir app em página específica", "🧭", 0xFF0891B2, "Abre uma rota de um app web cadastrado ou um Deep Link.", "Apps") {
            listOf(a("webapp.open", "app" to "", "route" to ""))
        },
        AutomationTemplate("music", "Reproduzir música", "🎵", 0xFF22C55E, "Toca uma faixa específica no Spotify.", "Música") {
            listOf(a("spotify.play", "content" to "", "fallback" to "deeplink"))
        },
        AutomationTemplate("playlist", "Reproduzir playlist", "🎶", 0xFF16A34A, "Toca uma playlist a partir de uma faixa escolhida, em modo aleatório opcional.", "Música") {
            listOf(a("spotify.play", "content" to "", "startIndex" to "1", "shuffle" to "keep"))
        },
        AutomationTemplate("habit", "Registrar hábito", "✅", 0xFF10B981, "Envia o registro para o seu app (comando cadastrado) e conta localmente.", "Hábitos") {
            listOf(
                a("webapp.command", "app" to "", "command" to "", label = "Registrar no app", out = "registro"),
                a("var.increment", "name" to "habito_contador", "by" to "1", "scope" to "persistent"),
                a("notify.toast", "text" to "Hábito registrado (\${habito_contador} no total)"),
            )
        },
        AutomationTemplate("webhook", "Executar webhook", "🌐", 0xFF64748B, "POST com JSON para um webhook; continua só se o servidor responder 2xx.", "Integrações") {
            listOf(
                a("http.request", "method" to "POST", "url" to "", "bodyType" to "json",
                    "bodyJson" to "{\n  \"source\": \"nfc\",\n  \"tag\": \"\${tag.name}\",\n  \"at\": \"\${datetime}\"\n}", out = "http"),
                a("notify.toast", "text" to "Webhook respondeu \${http.status}"),
            )
        },
        AutomationTemplate("toggle", "Alternar entre dois estados", "🔁", 0xFF8B5CF6, "1ª leitura inicia uma sessão; a seguinte encerra e mostra a duração.", "Estudos") {
            listOf(
                IfStep(
                    branches = listOf(
                        ConditionalBranch(
                            Condition("variable", mapOf("name" to "sessao_ativa", "op" to "ne", "value" to "true")),
                            listOf(
                                a("var.set", "name" to "sessao_ativa", "value" to "true", "scope" to "persistent"),
                                a("time.record", "name" to "sessao_inicio", "scope" to "persistent"),
                                a("notify.toast", "text" to "Sessão iniciada às \${time}"),
                            ),
                        ),
                    ),
                    elseSteps = listOf(
                        a("var.set", "name" to "sessao_ativa", "value" to "false", "scope" to "persistent"),
                        a("time.duration", "from" to "sessao_inicio", "scope" to "persistent", out = "dur"),
                        a("notify.show", "title" to "Sessão encerrada", "text" to "Duração: \${dur}"),
                    ),
                ),
            )
        },
        AutomationTemplate("by_time", "Playlist conforme o horário", "🕒", 0xFFEAB308, "Manhã, tarde ou noite: playlists diferentes (exemplo de condição).", "Música") {
            listOf(
                IfStep(
                    branches = listOf(
                        ConditionalBranch(Condition("time_between", mapOf("start" to "06:00", "end" to "12:00")), listOf(a("spotify.play", "content" to "", label = "Playlist matinal"))),
                        ConditionalBranch(Condition("time_between", mapOf("start" to "12:00", "end" to "18:00")), listOf(a("spotify.play", "content" to "", label = "Playlist de trabalho"))),
                    ),
                    elseSteps = listOf(a("spotify.play", "content" to "", label = "Playlist relaxante")),
                ),
            )
        },
    )
}
