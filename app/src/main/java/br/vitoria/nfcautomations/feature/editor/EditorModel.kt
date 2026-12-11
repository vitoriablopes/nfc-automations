package br.vitoria.nfcautomations.feature.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.vitoria.nfcautomations.AppContainer
import br.vitoria.nfcautomations.automation.engine.AutomationDef
import br.vitoria.nfcautomations.automation.engine.ExecutionOutcome
import br.vitoria.nfcautomations.automation.engine.Interpolator
import br.vitoria.nfcautomations.automation.engine.TriggerInfo
import br.vitoria.nfcautomations.core.database.AutomationEntity
import br.vitoria.nfcautomations.core.database.TriggerEntity
import br.vitoria.nfcautomations.core.database.TriggerType
import br.vitoria.nfcautomations.core.model.ActionStep
import br.vitoria.nfcautomations.core.model.Flow
import br.vitoria.nfcautomations.core.model.IfStep
import br.vitoria.nfcautomations.core.model.ParallelStep
import br.vitoria.nfcautomations.core.model.RepeatStep
import br.vitoria.nfcautomations.core.model.Step
import br.vitoria.nfcautomations.core.model.allActionSteps
import br.vitoria.nfcautomations.core.model.newId
import br.vitoria.nfcautomations.core.model.referencedAutomations
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Caminho até uma lista de blocos aninhada (ramo de um SE, corpo de repetição etc.). */
sealed class PathSeg {
    abstract val stepId: String
    data class IfBranch(override val stepId: String, val index: Int) : PathSeg()
    data class IfElse(override val stepId: String) : PathSeg()
    data class RepeatBody(override val stepId: String) : PathSeg()
    data class ParallelBranch(override val stepId: String, val index: Int) : PathSeg()
    data class Fallback(override val stepId: String) : PathSeg()
}

object StepPaths {
    fun listAt(root: List<Step>, path: List<PathSeg>): List<Step> {
        var cur = root
        for (seg in path) {
            val s = cur.firstOrNull { it.id == seg.stepId } ?: return emptyList()
            cur = when (seg) {
                is PathSeg.IfBranch -> (s as? IfStep)?.branches?.getOrNull(seg.index)?.steps
                is PathSeg.IfElse -> (s as? IfStep)?.elseSteps
                is PathSeg.RepeatBody -> (s as? RepeatStep)?.steps
                is PathSeg.ParallelBranch -> (s as? ParallelStep)?.branches?.getOrNull(seg.index)
                is PathSeg.Fallback -> (s as? ActionStep)?.onError?.fallbackSteps
            } ?: return emptyList()
        }
        return cur
    }

    fun update(root: List<Step>, path: List<PathSeg>, f: (List<Step>) -> List<Step>): List<Step> {
        if (path.isEmpty()) return f(root)
        val seg = path.first()
        val rest = path.drop(1)
        return root.map { s ->
            if (s.id != seg.stepId) s else when (seg) {
                is PathSeg.IfBranch -> (s as IfStep).copy(branches = s.branches.mapIndexed { i, b -> if (i == seg.index) b.copy(steps = update(b.steps, rest, f)) else b })
                is PathSeg.IfElse -> (s as IfStep).copy(elseSteps = update(s.elseSteps, rest, f))
                is PathSeg.RepeatBody -> (s as RepeatStep).copy(steps = update(s.steps, rest, f))
                is PathSeg.ParallelBranch -> (s as ParallelStep).copy(branches = s.branches.mapIndexed { i, b -> if (i == seg.index) update(b, rest, f) else b })
                is PathSeg.Fallback -> (s as ActionStep).copy(onError = s.onError.copy(fallbackSteps = update(s.onError.fallbackSteps, rest, f)))
            }
        }
    }

    fun label(root: List<Step>, path: List<PathSeg>, describe: (Step) -> String): List<String> {
        val out = mutableListOf("Fluxo")
        var cur = root
        for (seg in path) {
            val s = cur.firstOrNull { it.id == seg.stepId } ?: break
            out += describe(s) + when (seg) {
                is PathSeg.IfBranch -> if (seg.index == 0) " › SE" else " › SENÃO SE ${seg.index}"
                is PathSeg.IfElse -> " › SENÃO"
                is PathSeg.RepeatBody -> " › repetir"
                is PathSeg.ParallelBranch -> " › ramo ${seg.index + 1}"
                is PathSeg.Fallback -> " › alternativa"
            }
            cur = listAt(cur, listOf(seg))
        }
        return out
    }
}

data class EditorDraft(
    val automation: AutomationEntity,
    val triggers: List<TriggerEntity>,
)

data class TestResult(val title: String, val lines: List<String>, val ok: Boolean)

class EditorViewModel(private val c: AppContainer, private val automationId: String, private val templateId: String?, private val tagId: String?) : ViewModel() {
    private val _draft = MutableStateFlow<EditorDraft?>(null)
    val draft: StateFlow<EditorDraft?> = _draft.asStateFlow()
    val isNew = automationId == "new"
    private val undo = ArrayDeque<EditorDraft>()
    private val redo = ArrayDeque<EditorDraft>()
    val canUndo = MutableStateFlow(false)
    val canRedo = MutableStateFlow(false)
    val dirty = MutableStateFlow(false)
    val testResult = MutableStateFlow<TestResult?>(null)

    init {
        viewModelScope.launch {
            val d = if (!isNew) {
                val a = c.automations.get(automationId)
                if (a != null) EditorDraft(a, c.automations.triggers(a.id)) else null
            } else null
            _draft.value = d ?: run {
                val base = templateId?.let { t -> Templates.all.firstOrNull { it.id == t }?.build() }
                    ?: AutomationEntity(id = newId(), name = "")
                val trig = mutableListOf<TriggerEntity>()
                if (tagId != null) trig += TriggerEntity(newId(), base.id, TriggerType.NFC_TAG, tagId = tagId)
                EditorDraft(base, trig)
            }
        }
    }

    fun edit(record: Boolean = true, f: (EditorDraft) -> EditorDraft) {
        val cur = _draft.value ?: return
        val next = f(cur)
        if (next == cur) return
        if (record) {
            undo.addLast(cur); if (undo.size > 100) undo.removeFirst()
            redo.clear()
        }
        _draft.value = next
        dirty.value = true
        canUndo.value = undo.isNotEmpty(); canRedo.value = redo.isNotEmpty()
    }

    fun undo() {
        val prev = undo.removeLastOrNull() ?: return
        _draft.value?.let { redo.addLast(it) }
        _draft.value = prev
        canUndo.value = undo.isNotEmpty(); canRedo.value = redo.isNotEmpty()
    }

    fun redo() {
        val nxt = redo.removeLastOrNull() ?: return
        _draft.value?.let { undo.addLast(it) }
        _draft.value = nxt
        canUndo.value = undo.isNotEmpty(); canRedo.value = redo.isNotEmpty()
    }

    fun editAutomation(f: (AutomationEntity) -> AutomationEntity) = edit { it.copy(automation = f(it.automation)) }
    fun editSteps(path: List<PathSeg>, f: (List<Step>) -> List<Step>) =
        editAutomation { a -> a.copy(flow = a.flow.copy(steps = StepPaths.update(a.flow.steps, path, f))) }

    fun replaceStep(path: List<PathSeg>, step: Step) = editSteps(path) { list -> list.map { if (it.id == step.id) step else it } }

    /** Validação antes de salvar. */
    fun validate(): List<String> {
        val d = _draft.value ?: return listOf("Carregando")
        val errs = mutableListOf<String>()
        if (d.automation.name.isBlank()) errs += "Dê um nome à automação"
        if (d.automation.id in d.automation.flow.steps.referencedAutomations()) errs += "A automação não pode chamar a si mesma"
        for (s in d.automation.flow.steps.allActionSteps()) {
            val def = c.catalog.definition(s.type)
            if (def == null) { errs += "Ação desconhecida: ${s.type}"; continue }
            def.validate(s.params).forEach { errs += "${s.label ?: def.name}: $it" }
            s.params.values.flatMap { Interpolator.referencedNames(it) }.forEach { n ->
                if (n.isBlank()) errs += "${def.name}: variável sem nome"
            }
        }
        d.triggers.filter { it.type == TriggerType.SCHEDULE }.forEach { t ->
            if (t.config["time"].isNullOrBlank()) errs += "Horário programado sem hora definida"
        }
        return errs
    }

    fun save(onDone: (String) -> Unit) {
        val d = _draft.value ?: return
        viewModelScope.launch {
            c.automations.save(d.automation, d.triggers.map { it.copy(automationId = d.automation.id) })
            c.schedules.rescheduleAll()
            dirty.value = false
            onDone(d.automation.id)
        }
    }

    /** Testa uma ação isoladamente (registra no histórico como "Teste"). */
    fun testStep(step: Step) {
        val d = _draft.value ?: return
        testResult.value = TestResult("Executando teste…", emptyList(), true)
        viewModelScope.launch {
            val def = AutomationDef(d.automation.id, "${d.automation.name.ifBlank { "Sem nome" }} (teste)", Flow(listOf(step)), 5 * 60_000L)
            val out: ExecutionOutcome = c.runner.run(def, TriggerInfo(TriggerInfo.TEST, "Teste no editor"))
            val logs = c.db.executions().logs(out.executionId).map { it.message }
            testResult.value = TestResult(out.status.label, logs, out.status.name in setOf("COMPLETED", "PARTIAL", "SKIPPED"))
        }
    }

    fun clearTest() { testResult.value = null }

    fun addTrigger(t: TriggerEntity) = edit { it.copy(triggers = it.triggers + t) }
    fun removeTrigger(id: String) = edit { it.copy(triggers = it.triggers.filterNot { t -> t.id == id }) }
    fun updateTrigger(t: TriggerEntity) = edit { it.copy(triggers = it.triggers.map { x -> if (x.id == t.id) t else x }) }
}
