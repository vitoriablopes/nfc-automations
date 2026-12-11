package br.vitoria.nfcautomations.service

import android.content.Context
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.IntentCompat
import br.vitoria.nfcautomations.core.database.ExecutionLogEntity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import br.vitoria.nfcautomations.MainActivity
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.automation.engine.ExecutionStatus
import br.vitoria.nfcautomations.automation.engine.LogKind
import br.vitoria.nfcautomations.automation.engine.StartResult
import br.vitoria.nfcautomations.automation.engine.TriggerInfo
import br.vitoria.nfcautomations.automation.triggers.TagDecision
import br.vitoria.nfcautomations.automation.triggers.TagResolution
import br.vitoria.nfcautomations.core.database.AutomationEntity
import br.vitoria.nfcautomations.core.database.ExecutionEntity
import br.vitoria.nfcautomations.core.database.TagEntity
import br.vitoria.nfcautomations.nfc.NfcTools
import br.vitoria.nfcautomations.ui.components.EmojiBadge
import br.vitoria.nfcautomations.ui.components.InteractionHost
import br.vitoria.nfcautomations.ui.components.StatusPill
import br.vitoria.nfcautomations.ui.theme.NfcAutomationsTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

sealed interface RunUi {
    data object Loading : RunUi
    data class Unknown(val res: TagResolution) : RunUi
    data class Message(val emoji: String, val title: String, val text: String) : RunUi
    data class Menu(val tag: TagEntity, val automations: List<AutomationEntity>) : RunUi
    data class Confirm(val automation: AutomationEntity) : RunUi
    data class Running(val title: String, val executionIds: List<String>, val expected: Int) : RunUi
}

/**
 * Tela compacta (sobre o app atual) que executa automações a partir de gatilhos:
 * tags NFC, atalhos, botões de notificação e confirmações de gatilhos em segundo plano.
 * Não é exportada: apenas [NfcReceiverActivity] (filtros NFC) recebe Intents de fora.
 */
open class RunActivity : FragmentActivity() {
    protected val state = MutableStateFlow<RunUi>(RunUi.Loading)
    private var confirmDeferred: CompletableDeferred<Boolean>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(false)
        val c = appContainer
        if (c.settingsCache.keepScreenOnDuringRun) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val settings by c.settings.flow.collectAsState(initial = c.settingsCache)
            NfcAutomationsTheme(settings) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 3.dp,
                        modifier = Modifier.fillMaxWidth().padding(10.dp).navigationBarsPadding(),
                    ) {
                        Column(Modifier.padding(20.dp)) { Content() }
                    }
                    InteractionHost(c.interaction)
                }
            }
        }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    /** Subclasses (NFC) sobrescrevem para extrair a tag do Intent. */
    protected open fun handle(intent: Intent) {
        val automationId = intent.getStringExtra(EXTRA_AUTOMATION_ID)
        val tagId = intent.getStringExtra(EXTRA_TAG_ID)
        lifecycleScope.launch {
            when {
                tagId != null -> {
                    val tag = appContainer.tags.get(tagId)
                    if (tag == null) state.value = RunUi.Message("❔", "Tag não encontrada", "O cadastro desta tag foi removido.")
                    else onTagResolved(TagResolution(tag, tag.uid, tag.id, "Leitura no app"))
                }
                automationId != null -> {
                    val a = appContainer.automations.get(automationId)
                    if (a == null) { state.value = RunUi.Message("❔", "Automação não encontrada", "Ela pode ter sido excluída."); return@launch }
                    if (!a.enabled) { state.value = RunUi.Message("⏸️", a.name, "Esta automação está desativada."); return@launch }
                    val trig = TriggerInfo(
                        intent.getStringExtra(EXTRA_TRIGGER_TYPE) ?: TriggerInfo.MANUAL,
                        intent.getStringExtra(EXTRA_TRIGGER_LABEL) ?: "Execução manual",
                    )
                    runList(listOf(a), trig)
                }
                intent.getStringExtra(EXTRA_UNKNOWN_UID) != null || intent.getStringExtra(EXTRA_UNKNOWN_NDEF) != null ->
                    onTagResolved(TagResolution(null, intent.getStringExtra(EXTRA_UNKNOWN_UID), intent.getStringExtra(EXTRA_UNKNOWN_NDEF), "Tag não cadastrada"))
                else -> finish()
            }
        }
    }

    protected suspend fun onTagResolved(res: TagResolution) {
        val tag = res.tag
        if (tag == null) { state.value = RunUi.Unknown(res); return }
        when (val d = appContainer.coordinator.decide(tag)) {
            is TagDecision.Debounced -> {
                state.value = RunUi.Message(tag.icon, tag.name, "Leitura repetida ignorada (intervalo mínimo entre execuções).")
                delay(1200); finish()
            }
            is TagDecision.NoAction -> state.value = RunUi.Message(tag.icon, tag.name, d.reason)
            is TagDecision.Menu -> state.value = RunUi.Menu(tag, d.automations)
            is TagDecision.Run -> runList(d.automations, TriggerInfo(TriggerInfo.NFC, "Tag ${tag.name}", tag.id, tag.name))
        }
    }

    protected fun runList(list: List<AutomationEntity>, trigger: TriggerInfo) {
        lifecycleScope.launch {
            val allowed = mutableListOf<AutomationEntity>()
            for (a in list) if (authorize(a)) allowed += a
            if (allowed.isEmpty()) { state.value = RunUi.Message("✋", "Nada executado", "A execução não foi autorizada."); return@launch }
            val title = if (allowed.size == 1) allowed[0].name else "${allowed.size} automações"
            state.value = RunUi.Running(title, emptyList(), allowed.size)
            if (allowed.size == 1) {
                when (val r = appContainer.coordinator.start(allowed[0], trigger)) {
                    is StartResult.Started -> state.value = RunUi.Running(title, listOf(r.executionId), 1)
                    is StartResult.Ignored -> state.value = RunUi.Message("⏳", allowed[0].name, r.reason)
                }
            } else {
                appContainer.coordinator.startSequence(allowed, trigger) { id ->
                    val cur = state.value
                    if (cur is RunUi.Running) state.value = cur.copy(executionIds = cur.executionIds + id)
                }
            }
        }
    }

    /** Confirmação e/ou biometria exigidas pela automação. */
    private suspend fun authorize(a: AutomationEntity): Boolean {
        if (a.requireConfirmation) {
            val d = CompletableDeferred<Boolean>()
            confirmDeferred = d
            state.value = RunUi.Confirm(a)
            if (!d.await()) return false
        }
        if (a.requireBiometric) return biometric(a.name)
        return true
    }

    private suspend fun biometric(title: String): Boolean {
        val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            state.value = RunUi.Message("🔒", title, "Esta automação exige biometria ou bloqueio de tela, mas nenhum está configurado no aparelho.")
            return false
        }
        return suspendCancellableCoroutine { cont ->
            val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { if (cont.isActive) cont.resume(true) }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { if (cont.isActive) cont.resume(false) }
            })
            prompt.authenticate(
                BiometricPrompt.PromptInfo.Builder().setTitle("Confirmar automação").setSubtitle(title).setAllowedAuthenticators(auth).build(),
            )
        }
    }

    @Composable
    private fun Content() {
        val ui by state.collectAsState()
        when (val s = ui) {
            RunUi.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.width(24.dp).height(24.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(14.dp)); Text("Identificando…")
            }
            is RunUi.Message -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.emoji, fontSize = 28.sp); Spacer(Modifier.width(12.dp))
                    Column { Text(s.title, style = MaterialTheme.typography.titleMedium); Text(s.text, style = MaterialTheme.typography.bodyMedium) }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = { finish() }) { Text("Fechar") } }
            }
            is RunUi.Unknown -> {
                Text("Tag não cadastrada", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    buildString {
                        append(s.res.summary)
                        s.res.uid?.let { append("\nUID: ").append(it) }
                        append("\nNenhuma ação foi executada: tags desconhecidas nunca disparam automações.")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { finish() }) { Text("Fechar") }
                    Button(onClick = {
                        startActivity(Intent(this@RunActivity, MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE, "register_tag").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    }) { Text("Cadastrar") }
                }
            }
            is RunUi.Menu -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EmojiBadge(s.tag.icon, s.tag.color, 36); Spacer(Modifier.width(10.dp))
                    Text(s.tag.name, style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(10.dp))
                Text("Qual automação executar?", style = MaterialTheme.typography.bodyMedium)
                s.automations.forEach { a ->
                    OutlinedButton(onClick = { runList(listOf(a), TriggerInfo(TriggerInfo.NFC, "Tag ${s.tag.name} (menu)", s.tag.id, s.tag.name)) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text("${a.icon}  ${a.name}")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = { finish() }) { Text("Cancelar") } }
            }
            is RunUi.Confirm -> {
                Text("Executar \"${s.automation.name}\"?", style = MaterialTheme.typography.titleMedium)
                if (s.automation.description.isNotBlank()) Text(s.automation.description, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { confirmDeferred?.complete(false) }) { Text("Cancelar") }
                    Button(onClick = { confirmDeferred?.complete(true) }) { Text("Executar") }
                }
            }
            is RunUi.Running -> RunningView(s)
        }
    }

    @Composable
    private fun RunningView(s: RunUi.Running) {
        val c = appContainer
        val lastId = s.executionIds.lastOrNull()
        val execFlow = remember(s.executionIds) {
            if (s.executionIds.isEmpty()) flowOf(emptyList<ExecutionEntity?>())
            else combine(s.executionIds.map { c.history.observe(it) }) { it.toList() }
        }
        val execs by execFlow.collectAsState(initial = emptyList())
        val logs by remember(lastId) { if (lastId == null) flowOf(emptyList<ExecutionLogEntity>()) else c.history.logs(lastId) }.collectAsState(initial = emptyList())
        val finished = execs.size == s.expected && execs.all { it?.status?.finished == true }
        val allOk = finished && execs.all { it?.status == ExecutionStatus.COMPLETED || it?.status == ExecutionStatus.SKIPPED }

        LaunchedEffect(finished, allOk) {
            if (finished && allOk && c.settingsCache.closeRunScreenOnSuccess) { delay(1600); finish() }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!finished) CircularProgressIndicator(Modifier.width(22.dp).height(22.dp), strokeWidth = 2.dp)
            else Text(if (allOk) "✅" else "⚠️", fontSize = 22.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.titleMedium)
                execs.lastOrNull()?.let { StatusPill(it.status) }
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(Modifier.heightIn(max = 260.dp)) {
            items(logs.takeLast(40)) { l ->
                val mark = when (l.kind) {
                    LogKind.VERIFIED -> "✓"; LogKind.REQUESTED -> "→"; LogKind.ERROR -> "✗"; LogKind.WARNING -> "!"; LogKind.SKIPPED -> "–"; else -> "·"
                }
                Text("$mark ${l.message}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (!finished) {
                TextButton(onClick = { s.executionIds.forEach { c.engine.cancel(it) } }) { Text("Parar", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = { finish() }) { Text("Ocultar") }
            } else {
                if (lastId != null) TextButton(onClick = {
                    startActivity(Intent(this@RunActivity, MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE, "history/$lastId").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    finish()
                }) { Text("Detalhes") }
                Button(onClick = { finish() }) { Text("Fechar") }
            }
        }
    }

    companion object {
        const val EXTRA_AUTOMATION_ID = "automation_id"
        const val EXTRA_TAG_ID = "tag_id"
        const val EXTRA_TRIGGER_TYPE = "trigger_type"
        const val EXTRA_TRIGGER_LABEL = "trigger_label"
        const val EXTRA_UNKNOWN_UID = "unknown_uid"
        const val EXTRA_UNKNOWN_NDEF = "unknown_ndef"
        const val ACTION_RUN = "br.vitoria.nfcautomations.RUN"

        fun manualIntent(context: Context, automationId: String, label: String, type: String = TriggerInfo.MANUAL): Intent =
            Intent(context, RunActivity::class.java)
                .setAction(ACTION_RUN)
                .putExtra(EXTRA_AUTOMATION_ID, automationId)
                .putExtra(EXTRA_TRIGGER_LABEL, label)
                .putExtra(EXTRA_TRIGGER_TYPE, type)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)

        fun tagIntent(context: Context, res: TagResolution): Intent {
            val i = Intent(context, RunActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (res.tag != null) i.putExtra(EXTRA_TAG_ID, res.tag.id)
            else {
                i.putExtra(EXTRA_UNKNOWN_UID, res.uid ?: "")
                res.ndefId?.let { i.putExtra(EXTRA_UNKNOWN_NDEF, it) }
            }
            return i
        }
    }
}

/**
 * Recebe tags NFC do sistema (app fechado ou em segundo plano).
 * Filtros: tipo externo "nfcautomations.vitoria.br:tag" (ACTION_NDEF_DISCOVERED) e,
 * opcionalmente, TECH_DISCOVERED pelo alias UidTagAlias (desativado por padrão).
 * O conteúdo da tag nunca é executado: apenas o identificador é usado para encontrar
 * uma tag cadastrada localmente.
 */
class NfcReceiverActivity : RunActivity() {
    override fun handle(intent: Intent) {
        val action = intent.action
        if (action != NfcAdapter.ACTION_NDEF_DISCOVERED && action != NfcAdapter.ACTION_TECH_DISCOVERED && action != NfcAdapter.ACTION_TAG_DISCOVERED) {
            finish(); return
        }
        val tag: Tag? = IntentCompat.getParcelableExtra(intent, NfcAdapter.EXTRA_TAG, Tag::class.java)
        if (tag == null) { finish(); return } // Intents sem tag real são ignorados.
        val raw = IntentCompat.getParcelableArrayExtra(intent, NfcAdapter.EXTRA_NDEF_MESSAGES, android.nfc.NdefMessage::class.java)
        val msg = NfcTools.messageFromIntentExtras(raw)
        lifecycleScope.launch {
            val res = appContainer.coordinator.resolve(tag, msg)
            if (res.tag == null && action == NfcAdapter.ACTION_TECH_DISCOVERED) {
                // UID não cadastrado: encerra discretamente (o alias intercepta tags genéricas).
                state.value = RunUi.Message("🏷️", "Tag não cadastrada", "UID ${res.uid ?: "?"}. Nenhuma ação executada.")
                delay(1500); finish(); return@launch
            }
            onTagResolved(res)
        }
    }
}
