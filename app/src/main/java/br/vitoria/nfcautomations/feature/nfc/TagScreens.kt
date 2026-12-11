@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package br.vitoria.nfcautomations.feature.nfc

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.automation.engine.TagBehavior
import br.vitoria.nfcautomations.core.database.RecognitionMode
import br.vitoria.nfcautomations.core.database.TagEntity
import br.vitoria.nfcautomations.core.model.ChoiceOption
import br.vitoria.nfcautomations.core.model.newId
import br.vitoria.nfcautomations.nfc.NfcTools
import br.vitoria.nfcautomations.nfc.RecordFactory
import br.vitoria.nfcautomations.nfc.TagSnapshot
import br.vitoria.nfcautomations.service.RunActivity
import br.vitoria.nfcautomations.automation.triggers.TagResolution
import br.vitoria.nfcautomations.ui.components.AppCard
import br.vitoria.nfcautomations.ui.components.ChoiceField
import br.vitoria.nfcautomations.ui.components.ColorPicker
import br.vitoria.nfcautomations.ui.components.ConfirmDialog
import br.vitoria.nfcautomations.ui.components.EmojiBadge
import br.vitoria.nfcautomations.ui.components.EmojiPicker
import br.vitoria.nfcautomations.ui.components.Expandable
import br.vitoria.nfcautomations.ui.components.KeyValueRow
import br.vitoria.nfcautomations.ui.components.SectionTitle
import br.vitoria.nfcautomations.ui.components.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Mensagem com o identificador do app em primeiro lugar (para o despacho NFC do Android). */
fun messageWithId(tagId: String, existing: NdefMessage?, keepExisting: Boolean, withAar: Boolean, pkg: String): NdefMessage {
    val ours = RecordFactory.automationRecord(tagId)
    val others = if (keepExisting) existing?.records?.filter { r ->
        r.tnf != NdefRecord.TNF_EMPTY && NfcTools.findAutomationId(NdefMessage(r)) == null &&
            !(r.tnf == NdefRecord.TNF_EXTERNAL_TYPE && String(r.type) == "android.com:pkg")
    }.orEmpty() else emptyList()
    val aar = if (withAar) listOf(NdefRecord.createApplicationRecord(pkg)) else emptyList()
    return NdefMessage((listOf(ours) + others + aar).toTypedArray())
}

@Composable
fun RegisterTagScreen(nav: NavController) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val scope = rememberCoroutineScope()
    var snap by remember { mutableStateOf<TagSnapshot?>(null) }
    var waiting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val tagId = remember { newId() }
    var name by remember { mutableStateOf("") }
    var icon by remember { mutableStateOf("🏷️") }
    var color by remember { mutableStateOf(0xFF3B82F6) }
    var location by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(RecognitionMode.NDEF_ID) }
    var keepExisting by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf(listOf<String>()) }
    var behavior by remember { mutableStateOf(TagBehavior.ALL_IN_ORDER) }
    val autos by c.automations.all.collectAsState(initial = emptyList())

    fun scan() {
        waiting = true; error = null
        scope.launch {
            try {
                val t = c.nfcSession.awaitTag()
                val s = withContext(Dispatchers.IO) { NfcTools.inspect(t, true) }
                val existing = s.automationTagId?.let { c.tags.get(it) } ?: s.uidHex?.let { c.tags.findAnyByUid(it) }
                if (existing != null) error = "Esta tag já está cadastrada como \"${existing.name}\"."
                snap = s
                mode = if (s.isNdef && s.writable || s.isFormatable) RecognitionMode.NDEF_ID else RecognitionMode.UID
            } catch (_: Exception) { } finally { waiting = false }
        }
    }

    LaunchedEffect(Unit) { scan() }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Registrar nova tag") },
            navigationIcon = { IconButton(onClick = { c.nfcSession.cancelAwait(); nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
        )
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            val s = snap
            if (s == null) {
                Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (waiting) CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text("1. Aproxime a tag do celular", style = MaterialTheme.typography.titleMedium)
                    Text("O conteúdo dela ainda não será alterado.", style = MaterialTheme.typography.bodySmall)
                    if (!waiting) Button(onClick = { scan() }, modifier = Modifier.padding(top = 12.dp)) { Text("Tentar de novo") }
                }
                return@Column
            }
            AppCard {
                Text("Tag detectada", style = MaterialTheme.typography.titleSmall)
                KeyValueRow("Tipo", s.typeLabel)
                KeyValueRow("UID", s.uidHex ?: "indisponível")
                KeyValueRow("NDEF", if (s.isNdef) "${s.usedSize}/${s.maxSize} bytes · ${if (s.writable) "gravável" else "protegida"}" else if (s.isFormatable) "não formatada" else "não suportado")
                if (s.records.isNotEmpty()) Text("Conteúdo atual: " + s.records.joinToString("; ") { it.summary }, style = MaterialTheme.typography.bodySmall)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }

            SectionTitle("2. Identificação")
            OutlinedTextField(name, { name = it }, label = { Text("Nome *") }, placeholder = { Text("Ex.: Mesa de estudos") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(location, { location = it }, label = { Text("Local (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            OutlinedTextField(description, { description = it }, label = { Text("Descrição (opcional)") }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            Expandable("Ícone e cor") {
                EmojiPicker(icon) { icon = it }
                Spacer(Modifier.height(8.dp))
                ColorPicker(color) { color = it }
            }

            SectionTitle("3. Como reconhecer a tag")
            val canWrite = (s.isNdef && s.writable) || s.isFormatable
            Row(Modifier.fillMaxWidth().clickable(enabled = canWrite) { mode = RecognitionMode.NDEF_ID }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(mode == RecognitionMode.NDEF_ID, { mode = RecognitionMode.NDEF_ID }, enabled = canWrite)
                Column {
                    Text("Gravar identificador do app (recomendado)")
                    Text("Funciona com o app fechado. Grava um registro NDEF próprio com um UUID (nenhum comando fica na tag).", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (mode == RecognitionMode.NDEF_ID && s.records.isNotEmpty()) {
                SwitchRow("Manter os registros existentes", "O identificador vai como 1º registro. Atenção: outros celulares passarão a ignorar o conteúdo antigo (ex.: URL), pois o Android usa o 1º registro.", keepExisting) { keepExisting = it }
            }
            Row(Modifier.fillMaxWidth().clickable(enabled = s.uidHex != null) { mode = RecognitionMode.UID }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(mode == RecognitionMode.UID, { mode = RecognitionMode.UID }, enabled = s.uidHex != null)
                Column {
                    Text("Usar o UID (não altera a tag)")
                    Text("Reconhecida com o app aberto. Com o app fechado, só se \"Reconhecer por UID em segundo plano\" estiver ativo nas configurações e nenhum outro app capturar a tag.", style = MaterialTheme.typography.bodySmall)
                }
            }

            SectionTitle("4. Automações associadas")
            if (autos.isEmpty()) Text("Nenhuma automação ainda. Você pode associar depois.", style = MaterialTheme.typography.bodySmall)
            autos.filter { !it.archived }.forEach { a ->
                Row(Modifier.fillMaxWidth().clickable { selected = if (a.id in selected) selected - a.id else selected + a.id }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(a.id in selected, { selected = if (a.id in selected) selected - a.id else selected + a.id })
                    Text("${a.icon} ${a.name}")
                }
            }
            if (selected.size > 1) ChoiceField("Com várias automações", behavior.name, TagBehavior.entries.map { ChoiceOption(it.name, it.label) }) { behavior = TagBehavior.valueOf(it) }

            Spacer(Modifier.height(16.dp))
            busy?.let { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.width(20.dp).height(20.dp)); Spacer(Modifier.width(10.dp)); Text(it) } }
            Button(
                enabled = name.isNotBlank() && busy == null,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    scope.launch {
                        val entity = TagEntity(
                            id = tagId, name = name.trim(), icon = icon, color = color, location = location, description = description,
                            recognition = mode, uid = s.uidHex, tagType = s.typeLabel, techList = s.techs.joinToString(), capacityBytes = s.maxSize, behavior = behavior,
                        )
                        if (mode == RecognitionMode.NDEF_ID) {
                            val msg = messageWithId(tagId, s.message, keepExisting, c.settingsCache.writeAarRecord, ctx.packageName)
                            if (s.isNdef && msg.byteArrayLength > s.maxSize) { error = "O identificador não cabe na tag (${msg.byteArrayLength} > ${s.maxSize} bytes). Desmarque \"manter registros\" ou use o UID."; return@launch }
                            busy = "Aproxime a mesma tag para gravar o identificador…"
                            try {
                                val t = c.nfcSession.awaitTag()
                                if (s.uidHex != null && NfcTools.uidHex(t) != s.uidHex) { error = "Foi aproximada outra tag. Nada foi gravado."; busy = null; return@launch }
                                busy = "Gravando…"
                                when (val r = withContext(Dispatchers.IO) { NfcTools.write(t, msg) }) {
                                    is NfcTools.WriteResult.Error -> { error = r.message; busy = null; return@launch }
                                    is NfcTools.WriteResult.Ok -> if (!r.verified) Toast.makeText(ctx, r.message, Toast.LENGTH_LONG).show()
                                }
                            } catch (_: Exception) { busy = null; return@launch }
                        }
                        c.tags.save(entity)
                        c.tags.setLinks(tagId, selected)
                        busy = null
                        Toast.makeText(ctx, "Tag registrada", Toast.LENGTH_SHORT).show()
                        nav.popBackStack()
                        nav.navigate("tag/$tagId")
                    }
                },
            ) { Text(if (mode == RecognitionMode.NDEF_ID) "Salvar e gravar identificador" else "Salvar") }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
fun TagDetailScreen(nav: NavController, id: String) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val scope = rememberCoroutineScope()
    val tagState by remember(id) { c.tags.observe(id) }.collectAsState(initial = null)
    val autos by c.automations.all.collectAsState(initial = emptyList())
    var links by remember { mutableStateOf<List<String>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var addOpen by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id) { links = c.tags.links(id).map { it.automationId } }
    val t = tagState
    fun save(n: TagEntity) = scope.launch { c.tags.save(n) }
    fun saveLinks(l: List<String>) { links = l; scope.launch { c.tags.setLinks(id, l) } }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(t?.name ?: "Tag") },
            navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
        )
    }) { pad ->
        if (t == null) return@Scaffold
        var name by remember(t.id) { mutableStateOf(t.name) }
        var location by remember(t.id) { mutableStateOf(t.location) }
        var description by remember(t.id) { mutableStateOf(t.description) }
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EmojiBadge(t.icon, t.color, 52); Spacer(Modifier.width(12.dp))
                OutlinedTextField(name, { name = it; if (it.isNotBlank()) save(t.copy(name = it)) }, label = { Text("Nome") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            OutlinedTextField(location, { location = it; save(t.copy(location = it)) }, label = { Text("Local") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            OutlinedTextField(description, { description = it; save(t.copy(description = it)) }, label = { Text("Descrição") }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            Expandable("Ícone e cor") {
                EmojiPicker(t.icon) { save(t.copy(icon = it)) }
                Spacer(Modifier.height(8.dp))
                ColorPicker(t.color) { save(t.copy(color = it)) }
            }
            SwitchRow("Tag ativa", "Desativada, a tag é reconhecida mas não executa nada", t.enabled) { save(t.copy(enabled = it)) }

            SectionTitle("Automações (em ordem)") { TextButton(onClick = { addOpen = true }) { Text("＋ Associar") } }
            val l = links.orEmpty()
            if (l.isEmpty()) Text("Nenhuma automação associada.", style = MaterialTheme.typography.bodySmall)
            l.forEachIndexed { i, aid ->
                val a = autos.firstOrNull { it.id == aid }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("${i + 1}. ${a?.let { "${it.icon} ${it.name}" + if (!it.enabled) " (desativada)" else "" } ?: "(removida)"}", modifier = Modifier.weight(1f).clickable { a?.let { nav.navigate("editor/${it.id}") } })
                    IconButton(onClick = { if (i > 0) saveLinks(l.toMutableList().apply { add(i - 1, removeAt(i)) }) }) { Icon(Icons.Default.KeyboardArrowUp, "Subir") }
                    IconButton(onClick = { if (i < l.lastIndex) saveLinks(l.toMutableList().apply { add(i + 1, removeAt(i)) }) }) { Icon(Icons.Default.KeyboardArrowDown, "Descer") }
                    IconButton(onClick = { saveLinks(l - aid) }) { Icon(Icons.Default.Close, "Remover") }
                }
            }
            OutlinedButton(onClick = { nav.navigate("editor/new?tag=$id") }, modifier = Modifier.padding(top = 4.dp)) { Text("Criar automação para esta tag") }
            if (l.size > 1) {
                ChoiceField("Com várias automações", t.behavior.name, TagBehavior.entries.map { ChoiceOption(it.name, it.label) }) { save(t.copy(behavior = TagBehavior.valueOf(it))) }
                Text(t.behavior.description, style = MaterialTheme.typography.bodySmall)
                if (t.behavior == TagBehavior.ALTERNATE) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Próxima leitura executa: ${(t.cycleIndex % l.size) + 1}ª", modifier = Modifier.weight(1f))
                        TextButton(onClick = { scope.launch { c.tags.setCycle(id, 0) } }) { Text("Reiniciar") }
                        TextButton(onClick = { scope.launch { c.tags.setCycle(id, (t.cycleIndex + 1) % l.size) } }) { Text("Avançar") }
                    }
                }
            }

            SectionTitle("Reconhecimento")
            KeyValueRow("Modo", t.recognition.label)
            KeyValueRow("UID", t.uid ?: "—")
            KeyValueRow("Identificador", t.id, copyable = true)
            KeyValueRow("Tipo", t.tagType.ifBlank { "—" })
            Expandable("Prevenção de execuções repetidas") {
                OutlinedTextField((t.debounceMs?.div(1000))?.toString() ?: "", { v -> save(t.copy(debounceMs = v.toLongOrNull()?.times(1000))) },
                    label = { Text("Intervalo mínimo (s) — vazio = padrão") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(if (t.maxPerMinute == 0) "" else t.maxPerMinute.toString(), { v -> save(t.copy(maxPerMinute = v.toIntOrNull() ?: 0)) },
                    label = { Text("Máximo de execuções por minuto (vazio = sem limite)") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                Text("Enquanto a tag permanece encostada, o Android não a lê de novo: uma nova execução exige afastar e aproximar.", style = MaterialTheme.typography.bodySmall)
            }

            SectionTitle("Ferramentas")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    ctx.startActivity(RunActivity.tagIntent(ctx, TagResolution(t, t.uid, t.id, "Simulação no app")))
                }) { Text("Simular leitura") }
                if (t.recognition == RecognitionMode.NDEF_ID) OutlinedButton(onClick = {
                    message = "Aproxime a tag para regravar o identificador…"
                    scope.launch {
                        try {
                            val tg = c.nfcSession.awaitTag()
                            val snap = withContext(Dispatchers.IO) { NfcTools.inspect(tg, false) }
                            val msg = messageWithId(t.id, snap.message, true, c.settingsCache.writeAarRecord, ctx.packageName)
                            message = when (val r = withContext(Dispatchers.IO) { NfcTools.write(tg, msg) }) {
                                is NfcTools.WriteResult.Ok -> r.message
                                is NfcTools.WriteResult.Error -> r.message
                            }
                        } catch (_: Exception) { message = null }
                    }
                }) { Text("Regravar identificador") }
            }
            Text("\"Simular leitura\" é um modo de teste interno: executa como se a tag tivesse sido lida, sem expor nenhuma interface externa.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.padding(top = 12.dp)) { Text("Excluir cadastro da tag", color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.height(40.dp))
        }
    }

    if (addOpen) AlertDialog(
        onDismissRequest = { addOpen = false },
        title = { Text("Associar automação") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                autos.filter { !it.archived && it.id !in links.orEmpty() }.forEach { a ->
                    Text("${a.icon} ${a.name}", Modifier.fillMaxWidth().clickable { addOpen = false; saveLinks(links.orEmpty() + a.id) }.padding(vertical = 10.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = { addOpen = false }) { Text("Fechar") } },
    )
    message?.let { m -> AlertDialog(onDismissRequest = { message = null; c.nfcSession.cancelAwait() }, text = { Text(m) }, confirmButton = { TextButton(onClick = { message = null; c.nfcSession.cancelAwait() }) { Text("OK") } }) }
    if (confirmDelete) ConfirmDialog(
        "Excluir cadastro?", "As associações serão removidas. O conteúdo gravado na tag física não é apagado (use NFC › Ferramentas para isso).",
        confirmLabel = "Excluir", destructive = true,
        onConfirm = { confirmDelete = false; scope.launch { c.tags.delete(id); nav.popBackStack() } },
        onDismiss = { confirmDelete = false },
    )
}
