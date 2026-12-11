@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package br.vitoria.nfcautomations.feature.nfc

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavController
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.nfc.NdefCodec
import br.vitoria.nfcautomations.nfc.NfcTools
import br.vitoria.nfcautomations.nfc.RecordDraft
import br.vitoria.nfcautomations.nfc.RecordFactory
import br.vitoria.nfcautomations.nfc.RecordKind
import br.vitoria.nfcautomations.nfc.TagSnapshot
import br.vitoria.nfcautomations.ui.components.AppCard
import br.vitoria.nfcautomations.ui.components.ConfirmDialog
import br.vitoria.nfcautomations.ui.components.EmojiBadge
import br.vitoria.nfcautomations.ui.components.EmptyState
import br.vitoria.nfcautomations.ui.components.KeyValueRow
import br.vitoria.nfcautomations.ui.components.Pill
import br.vitoria.nfcautomations.ui.components.SectionTitle
import br.vitoria.nfcautomations.ui.theme.MonoStyle
import br.vitoria.nfcautomations.ui.util.relativeTime
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.launch

@Composable
fun rememberNfcVm(): NfcViewModel {
    val c = LocalContext.current.appContainer
    return viewModel(key = "nfc", factory = viewModelFactory { initializer { NfcViewModel(c) } })
}

@Composable
fun NfcScreen(nav: NavController, initialTab: Int = 0, showBack: Boolean = false) {
    var tab by remember { mutableIntStateOf(initialTab) }
    val vm = rememberNfcVm()
    val tabs = listOf("Minhas tags", "Ler", "Gravar", "Ferramentas")
    Scaffold(
        topBar = {
            TopAppBar(title = { Text("NFC") }, navigationIcon = {
                if (showBack) IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") }
            })
        },
        floatingActionButton = {
            if (tab == 0) ExtendedFloatingActionButton(onClick = { nav.navigate("register_tag") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Registrar tag") })
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) { tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { vm.cancel(); tab = i }, text = { Text(t, maxLines = 1) }) } }
            when (tab) {
                0 -> MyTags(nav)
                1 -> ReadTab(vm, nav)
                2 -> WriteTab(vm)
                else -> ToolsTab(vm)
            }
        }
    }
    NfcOpDialogs(vm)
}

@Composable
private fun MyTags(nav: NavController) {
    val c = LocalContext.current.appContainer
    val tags by c.tags.all.collectAsState(initial = emptyList())
    val triggers by c.db.triggers().observeAll().collectAsState(initial = emptyList())
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp)) {
        if (tags.isEmpty()) item {
            EmptyState("🏷️", "Nenhuma tag registrada", "Registre uma tag para usá-la como gatilho. Isso pode ser feito sem apagar o conteúdo dela (modo UID).") {
                Button(onClick = { nav.navigate("register_tag") }) { Text("Registrar tag") }
            }
        }
        items(tags, key = { it.id }) { t ->
            val n = triggers.count { it.tagId == t.id }
            AppCard(Modifier.padding(bottom = 10.dp), onClick = { nav.navigate("tag/${t.id}") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EmojiBadge(t.icon, t.color)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.name, style = MaterialTheme.typography.titleSmall)
                        if (t.location.isNotBlank()) Text(t.location, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                            Pill(if (t.recognition.name == "UID") "UID" else "Identificador gravado")
                            Pill("$n automação(ões)")
                            if (n > 1) Pill(t.behavior.label)
                            if (!t.enabled) Pill("desativada", color = MaterialTheme.colorScheme.errorContainer, textColor = MaterialTheme.colorScheme.error)
                        }
                        t.lastSeenAt?.let { Text("Última leitura: ${relativeTime(it)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadTab(vm: NfcViewModel, nav: NavController) {
    val op by vm.op.collectAsState()
    val c = LocalContext.current.appContainer
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Lê qualquer tag compatível e mostra UID, tipo, capacidade, registros e memória. Nada é executado.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = { vm.read(true) }, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) { Text("Ler tag") }
        val snap = (op as? NfcOp.Read)?.snapshot ?: (op as? NfcOp.Done)?.snapshot
        if (snap != null) {
            var registered by remember(snap) { mutableStateOf<String?>(null) }
            androidx.compose.runtime.LaunchedEffect(snap) {
                registered = snap.automationTagId?.let { c.tags.get(it)?.name } ?: snap.uidHex?.let { c.tags.findAnyByUid(it)?.name }
            }
            SnapshotView(snap)
            Spacer(Modifier.height(8.dp))
            if (registered != null) Text("✓ Cadastrada como \"$registered\"", color = MaterialTheme.colorScheme.tertiary)
            else OutlinedButton(onClick = { nav.navigate("register_tag") }) { Text("Registrar esta tag") }
        }
    }
}

@Composable
fun SnapshotView(s: TagSnapshot) {
    val clip = LocalClipboardManager.current
    val ctx = LocalContext.current
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Informações da tag", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { clip.setText(AnnotatedString(s.asText())); Toast.makeText(ctx, "Copiado", Toast.LENGTH_SHORT).show() }) { Text("Copiar tudo") }
        }
        KeyValueRow("UID", s.uidHex ?: "indisponível", copyable = true)
        KeyValueRow("Tipo", s.typeLabel)
        KeyValueRow("Tecnologias", s.techs.joinToString())
        if (s.isNdef) {
            KeyValueRow("NDEF", s.ndefType ?: "-")
            KeyValueRow("Capacidade", "${s.maxSize} bytes")
            KeyValueRow("Usado / livre", "${s.usedSize} / ${s.freeSize} bytes")
            KeyValueRow("Gravável", if (s.writable) "Sim" else "Não (protegida)")
            KeyValueRow("Pode bloquear", if (s.canMakeReadOnly) "Sim" else "Não")
        } else KeyValueRow("NDEF", if (s.isFormatable) "Não formatada (pode ser formatada)" else "Não suportado")
        s.readError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Text("O UID não é garantidamente único nem permanente; não serve como autenticação.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }
    if (s.records.isNotEmpty()) {
        SectionTitle("Registros (${s.records.size})")
        s.records.forEach { r ->
            AppCard(Modifier.padding(bottom = 8.dp)) {
                Text("${r.index + 1}. ${r.summary}", style = MaterialTheme.typography.bodyMedium)
                Text("TNF ${r.tnf} · tipo \"${r.type}\" · ${r.payloadSize} bytes" + if (r.id.isNotEmpty()) " · id ${r.id}" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (r.payloadHex.isNotEmpty()) Text(r.payloadHex.take(600), style = MaterialTheme.typography.bodySmall.merge(MonoStyle), modifier = Modifier.padding(top = 4.dp).clickable {
                    clip.setText(AnnotatedString(r.payloadHex)); Toast.makeText(ctx, "Hex copiado", Toast.LENGTH_SHORT).show()
                })
            }
        }
    }
    s.hexDump?.let { dump ->
        SectionTitle("Memória acessível (hex)")
        AppCard {
            Text(dump, style = MonoStyle, modifier = Modifier.horizontalScroll(rememberScrollState()))
        }
    }
}

@Composable
private fun WriteTab(vm: NfcViewModel) {
    val drafts = remember { mutableStateListOf<RecordDraft>() }
    var addMenu by remember { mutableStateOf(false) }
    val built = remember(drafts.toList()) { runCatching { RecordFactory.message(drafts.toList()) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Grave conteúdo padrão que outros celulares leem mesmo sem este app. Vários registros podem ser combinados.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        drafts.forEachIndexed { i, d ->
            RecordEditor(
                d,
                onChange = { drafts[i] = it },
                onRemove = { drafts.removeAt(i) },
                onDuplicate = { drafts.add(i + 1, d) },
                onMove = { delta -> val j = i + delta; if (j in drafts.indices) { val x = drafts.removeAt(i); drafts.add(j, x) } },
            )
        }
        Box {
            OutlinedButton(onClick = { addMenu = true }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) { Icon(Icons.Default.Add, null); Text(" Adicionar registro") }
            DropdownMenu(addMenu, { addMenu = false }) {
                RecordKind.entries.filter { it != RecordKind.AUTOMATION_ID }.forEach { k ->
                    DropdownMenuItem(text = { Text("${k.icon}  ${k.label}") }, onClick = {
                        addMenu = false
                        drafts.add(RecordDraft(k, if (k == RecordKind.TEXT) mapOf("lang" to "pt") else if (k == RecordKind.WIFI) mapOf("auth" to "WPA2") else emptyMap()))
                    })
                }
            }
        }
        if (drafts.isNotEmpty()) {
            val m = built.getOrNull()
            if (m != null) Text("Tamanho total: ${m.byteArrayLength} bytes (NTAG213: 137 · NTAG215: 496 · NTAG216: 868 utilizáveis)", style = MaterialTheme.typography.bodySmall)
            built.exceptionOrNull()?.let { Text(it.message ?: "Conteúdo inválido", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(onClick = { m?.let { vm.prepareWrite(it) } }, enabled = m != null, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Gravar na tag") }
        }
        drafts.firstOrNull { it.kind == RecordKind.WIFI && it.f("ssid").isNotBlank() }?.let { w ->
            SectionTitle("QR Code da rede Wi-Fi")
            Text("Alternativa compatível com mais aparelhos (inclusive iPhone).", style = MaterialTheme.typography.bodySmall)
            val auth = runCatching { NdefCodec.WifiAuth.valueOf(w.f("auth").ifBlank { "WPA2" }.uppercase()) }.getOrDefault(NdefCodec.WifiAuth.WPA2)
            QrCode(NdefCodec.wifiQrText(w.f("ssid"), w.f("password"), auth))
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
fun QrCode(text: String, sizePx: Int = 600) {
    val bmp = remember(text) {
        runCatching {
            val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx)
            val b = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
            for (x in 0 until m.width) for (y in 0 until m.height) b.setPixel(x, y, if (m[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            b
        }.getOrNull()
    }
    if (bmp != null) Image(bmp.asImageBitmap(), "QR Code", modifier = Modifier.size(220.dp).background(Color.White).padding(8.dp))
}

@Composable
private fun RecordEditor(d: RecordDraft, onChange: (RecordDraft) -> Unit, onRemove: () -> Unit, onDuplicate: () -> Unit, onMove: (Int) -> Unit) {
    AppCard(Modifier.padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${d.kind.icon} ${d.kind.label}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = { onMove(-1) }) { Icon(Icons.Default.KeyboardArrowUp, "Subir") }
            IconButton(onClick = { onMove(1) }) { Icon(Icons.Default.KeyboardArrowDown, "Descer") }
            TextButton(onClick = onDuplicate) { Text("Duplicar") }
            IconButton(onClick = onRemove) { Icon(Icons.Default.Close, "Remover") }
        }
        RecordFactory.fieldsFor(d.kind).forEach { (k, label, multi) ->
            if (d.kind == RecordKind.WIFI && k == "auth") {
                br.vitoria.nfcautomations.ui.components.ChoiceField(label, d.f(k).ifBlank { "WPA2" },
                    NdefCodec.WifiAuth.entries.map { br.vitoria.nfcautomations.core.model.ChoiceOption(it.name, it.label) }) { onChange(d.copy(fields = d.fields + (k to it))) }
            } else OutlinedTextField(d.f(k), { onChange(d.copy(fields = d.fields + (k to it))) }, label = { Text(label) }, singleLine = !multi, minLines = if (multi) 2 else 1, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        Text("Compatibilidade: ${d.kind.compatibility}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun ToolsTab(vm: NfcViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingExport by remember { mutableStateOf<String?>(null) }
    var confirmLockAsk by remember { mutableStateOf(false) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val text = pendingExport
        if (uri != null && text != null) scope.launch {
            runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }
                .onSuccess { Toast.makeText(ctx, "Conteúdo exportado", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(ctx, "Falha ao salvar: ${it.message}", Toast.LENGTH_LONG).show() }
        }
        pendingExport = null
    }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val msg = runCatching { ctx.contentResolver.openInputStream(uri)?.use { RecordFactory.import(it.readBytes().decodeToString()) } }
            msg.getOrNull()?.let { vm.prepareWrite(it, "Gravar conteúdo importado") }
                ?: Toast.makeText(ctx, "Arquivo inválido: ${msg.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item { Tool("🧹", "Apagar conteúdo NDEF", "Grava uma mensagem vazia (com confirmação).") { vm.erase() } }
        item { Tool("🧱", "Formatar para NDEF", "Prepara tags novas/não formatadas.") { vm.format() } }
        item { Tool("📋", "Copiar de uma tag", "Lê o conteúdo NDEF da tag de origem.") { vm.copySource() } }
        item { Tool("📥", "Colar na tag de destino", if (vm.clipboard != null) "Conteúdo copiado pronto para gravar." else "Copie uma tag antes.") { vm.pasteToTarget() } }
        item { Tool("💾", "Exportar conteúdo", "Salva os registros da tag em um arquivo JSON.") {
            vm.readForExport { m -> pendingExport = RecordFactory.export(m); saver.launch("tag-nfc.json") }
        } }
        item { Tool("📂", "Importar conteúdo", "Grava registros de um arquivo exportado.") { opener.launch(arrayOf("application/json", "*/*")) } }
        item { Tool("🔒", "Tornar somente leitura", "IRREVERSÍVEL na maioria das tags.") { confirmLockAsk = true } }
        item {
            Text(
                "Por segurança, o app não clona UIDs, cartões bancários, crachás de acesso ou dados criptografados (MIFARE Classic protegido, DESFire etc.).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
    if (confirmLockAsk) ConfirmDialog(
        "Bloquear permanentemente?",
        "A tag ficará somente leitura e não poderá mais ser gravada, apagada nem receber um identificador do app. Na maioria das tags isso não pode ser desfeito.",
        confirmLabel = "Entendi, continuar", destructive = true,
        onConfirm = { confirmLockAsk = false; vm.prepareLock() }, onDismiss = { confirmLockAsk = false },
    )
}

@Composable
private fun Tool(icon: String, title: String, desc: String, onClick: () -> Unit) {
    AppCard(Modifier.padding(bottom = 8.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(icon, fontSize = 22.sp); Spacer(Modifier.width(12.dp))
            Column { Text(title, style = MaterialTheme.typography.titleSmall); Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** Diálogos comuns das operações NFC (aguardando tag, confirmação antes de gravar, resultado). */
@Composable
fun NfcOpDialogs(vm: NfcViewModel) {
    val op by vm.op.collectAsState()
    var lockText by remember { mutableStateOf("") }
    when (val o = op) {
        is NfcOp.Waiting -> AlertDialog(
            onDismissRequest = { vm.cancel() },
            title = { Text("Aproxime a tag") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(28.dp)); Spacer(Modifier.width(16.dp)); Text(o.prompt)
                }
            },
            confirmButton = { TextButton(onClick = { vm.cancel() }) { Text("Cancelar") } },
        )
        is NfcOp.Busy -> AlertDialog(onDismissRequest = {}, title = { Text(o.text) }, text = { Text("Mantenha o celular parado sobre a tag.") }, confirmButton = {})
        is NfcOp.ConfirmWrite -> AlertDialog(
            onDismissRequest = { vm.reset() },
            title = { Text(o.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Conteúdo atual:", style = MaterialTheme.typography.labelLarge)
                    if (o.current.records.isEmpty()) Text("(vazio)", style = MaterialTheme.typography.bodySmall)
                    o.current.records.forEach { Text("• ${it.summary}", style = MaterialTheme.typography.bodySmall) }
                    if (!o.lock) {
                        Spacer(Modifier.height(8.dp))
                        Text("Novo conteúdo:", style = MaterialTheme.typography.labelLarge)
                        o.message.records.forEachIndexed { i, r -> Text("• ${NfcTools.describeRecord(r, i).summary}", style = MaterialTheme.typography.bodySmall) }
                        Spacer(Modifier.height(8.dp))
                        val need = o.message.byteArrayLength
                        Text("Espaço necessário: $need bytes · capacidade: ${if (o.current.isNdef) "${o.current.maxSize} bytes" else "tag não formatada (será formatada)"}", style = MaterialTheme.typography.bodySmall)
                        if (o.current.isNdef && need > o.current.maxSize) Text("Não cabe nesta tag.", color = MaterialTheme.colorScheme.error)
                        if (o.current.isNdef && !o.current.writable) Text("Esta tag está protegida contra gravação.", color = MaterialTheme.colorScheme.error)
                        if (o.current.records.isNotEmpty()) Text("⚠️ O conteúdo atual será substituído.", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
                    } else {
                        Spacer(Modifier.height(8.dp))
                        Text("Digite BLOQUEAR para confirmar:", style = MaterialTheme.typography.labelLarge)
                        OutlinedTextField(lockText, { lockText = it }, singleLine = true)
                        if (!o.current.canMakeReadOnly) Text("Esta tag informa que não pode ser bloqueada.", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                val fits = !o.current.isNdef || (o.message.byteArrayLength <= o.current.maxSize && o.current.writable)
                TextButton(
                    enabled = if (o.lock) lockText.trim().equals("BLOQUEAR", true) && o.current.canMakeReadOnly else fits,
                    onClick = { lockText = ""; if (o.lock) vm.confirmLock(o.current.uidHex) else vm.confirmWrite(o.current.uidHex, o.message) },
                ) { Text(if (o.lock) "Bloquear" else "Gravar", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { lockText = ""; vm.reset() }) { Text("Cancelar") } },
        )
        is NfcOp.Done -> AlertDialog(
            onDismissRequest = { if (o.snapshot == null) vm.reset() },
            title = { Text((if (o.ok) "✓ " else "✗ ") + o.title) },
            text = { Text(o.message) },
            confirmButton = { TextButton(onClick = { vm.reset() }) { Text("OK") } },
        )
        else -> Unit
    }
}
