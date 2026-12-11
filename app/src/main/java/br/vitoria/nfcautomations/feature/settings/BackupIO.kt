package br.vitoria.nfcautomations.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.core.database.AppJson
import br.vitoria.nfcautomations.core.database.AutomationEntity
import br.vitoria.nfcautomations.core.database.CategoryEntity
import br.vitoria.nfcautomations.core.database.TagEntity
import br.vitoria.nfcautomations.core.database.TriggerEntity
import br.vitoria.nfcautomations.core.database.TriggerType
import br.vitoria.nfcautomations.core.database.VariableEntity
import br.vitoria.nfcautomations.core.database.WebAppEntity
import br.vitoria.nfcautomations.core.model.allActionSteps
import br.vitoria.nfcautomations.core.model.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

@Serializable
data class BackupVariable(val name: String, val value: String)

/** Formato de exportação/backup (JSON versionado). Nunca contém segredos de credenciais. */
@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val appVersion: String = "",
    val exportedAt: Long = System.currentTimeMillis(),
    val automations: List<AutomationEntity> = emptyList(),
    val triggers: List<TriggerEntity> = emptyList(),
    val tags: List<TagEntity> = emptyList(),
    val webApps: List<WebAppEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val variables: List<BackupVariable> = emptyList(),
    /** Identificadores de credenciais referenciadas (os valores precisam ser recadastrados). */
    val credentialIds: List<String> = emptyList(),
) {
    companion object {
        const val FORMAT = "nfc-automations/backup"
        const val VERSION = 1
    }
}

data class ImportPreview(
    val file: BackupFile,
    val newAutomations: Int,
    val conflicts: Int,
    val tags: Int,
    val webApps: Int,
    val hosts: Set<String>,
    val packages: Set<String>,
    val permissions: Set<String>,
    val missingCredentials: List<String>,
    val warnings: List<String>,
)

object BackupIO {

    suspend fun build(context: Context, automationIds: List<String>?, full: Boolean): BackupFile {
        val c = context.appContainer
        val all = c.db.automations().all()
        val autos = if (automationIds == null) all else all.filter { it.id in automationIds }
        val ids = autos.map { it.id }.toSet()
        val triggers = autos.flatMap { c.db.triggers().forAutomation(it.id) }
        val tagIds = triggers.mapNotNull { it.tagId }.toSet()
        val tags = c.db.tags().all().filter { full || it.id in tagIds }
        val webIds = autos.flatMap { it.flow.steps.allActionSteps() }.mapNotNull { it.params["app"] }.toSet()
        val webApps = c.db.webApps().all().filter { full || it.id in webIds }
        val credIds = (autos.flatMap { it.flow.steps.allActionSteps() }.mapNotNull { it.params["credential"] } +
            webApps.flatMap { w -> w.commands.mapNotNull { it.credentialId } + listOfNotNull(w.defaultCredentialId) }).filter { it.isNotBlank() }.distinct()
        val vars = if (full) c.db.variables().all().filterNot { it.name.startsWith("__") }.map { BackupVariable(it.name, it.value) } else emptyList()
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
        return BackupFile(
            appVersion = version, automations = autos.map { it.copy(lastRunAt = null, lastStatus = null, lastMessage = null) },
            triggers = triggers.filter { it.automationId in ids }, tags = tags, webApps = webApps, variables = vars, credentialIds = credIds,
        )
    }

    fun encode(b: BackupFile): String = kotlinx.serialization.json.Json { prettyPrint = true; encodeDefaults = true }.encodeToString(BackupFile.serializer(), b)

    /** Salva no cache e abre a folha de compartilhamento. */
    suspend fun share(context: Context, b: BackupFile, fileName: String) {
        val file = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            File(dir, fileName).apply { writeText(encode(b)) }
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val i = Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(i, "Exportar").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    suspend fun shareAutomations(context: Context, ids: List<String>) =
        share(context, build(context, ids, false), if (ids.size == 1) "automacao.json" else "automacoes.json")

    suspend fun readUri(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: throw IllegalArgumentException("Não foi possível ler o arquivo")
    }

    /** Valida a estrutura e monta a prévia (nada é gravado). */
    suspend fun preview(context: Context, text: String): ImportPreview {
        val c = context.appContainer
        val b = try { AppJson.decodeFromString(BackupFile.serializer(), text) } catch (e: Exception) {
            throw IllegalArgumentException("Arquivo inválido: não é um backup do NFC Automations")
        }
        require(b.format == BackupFile.FORMAT) { "Formato desconhecido: ${b.format}" }
        require(b.version <= BackupFile.VERSION) { "Arquivo de versão ${b.version} (mais nova que este app suporta: ${BackupFile.VERSION}). Atualize o app." }
        val existing = c.db.automations().all().map { it.id }.toSet()
        val steps = b.automations.flatMap { it.flow.steps.allActionSteps() }
        val hosts = steps.mapNotNull { s -> s.params["url"]?.toHttpUrlOrNull()?.host } .toSet() +
            b.webApps.flatMap { listOf(it.baseUrl, it.apiBaseUrl) }.mapNotNull { it.toHttpUrlOrNull()?.host }
        val pkgs = steps.mapNotNull { it.params["package"]?.takeIf { p -> p.isNotBlank() } }.toSet()
        val perms = steps.mapNotNull { c.catalog.definition(it.type) }.flatMap { it.permissions }.toSet()
        val creds = c.db.credentials().all().map { it.id }.toSet()
        val warnings = mutableListOf<String>()
        steps.filter { c.catalog.definition(it.type) == null }.forEach { warnings += "Ação desconhecida nesta versão: ${it.type}" }
        if (steps.any { it.type == "app.intent" }) warnings += "Contém Intents personalizados: revise antes de ativar."
        return ImportPreview(
            b, b.automations.count { it.id !in existing }, b.automations.count { it.id in existing }, b.tags.size, b.webApps.size,
            hosts.toSet(), pkgs, perms, b.credentialIds.filter { it !in creds }, warnings,
        )
    }

    /**
     * Importa: automações chegam DESATIVADAS (revisar permissões e destinos antes de ativar).
     * Identificadores duplicados recebem novos IDs (referências internas são atualizadas).
     */
    suspend fun apply(context: Context, p: ImportPreview): String {
        val c = context.appContainer
        val b = p.file
        val existingAutos = c.db.automations().all().map { it.id }.toSet()
        val existingTags = c.db.tags().all().map { it.id }.toSet()
        val remap = HashMap<String, String>()
        b.automations.forEach { if (it.id in existingAutos) remap[it.id] = newId() }
        val tagRemap = HashMap<String, String>()
        b.tags.forEach { if (it.id in existingTags) tagRemap[it.id] = newId() }
        val webRemap = HashMap<String, String>()
        val existingWeb = c.db.webApps().all().map { it.id }.toSet()
        b.webApps.forEach { if (it.id in existingWeb) webRemap[it.id] = newId() }

        fun remapJson(a: AutomationEntity): AutomationEntity {
            if (remap.isEmpty() && webRemap.isEmpty()) return a
            var json = AppJson.encodeToString(AutomationEntity.serializer(), a)
            (remap + webRemap).forEach { (old, new) -> json = json.replace(old, new) }
            return AppJson.decodeFromString(AutomationEntity.serializer(), json)
        }

        for (w in b.webApps) c.db.webApps().upsert(w.copy(id = webRemap[w.id] ?: w.id))
        // Tags importadas usam identificadores que já estão gravados nas tags físicas; se houver
        // conflito, o cadastro recebe outro ID e precisará ter o identificador regravado.
        for (t in b.tags) c.db.tags().upsert(t.copy(id = tagRemap[t.id] ?: t.id, cycleIndex = 0))
        for (a in b.automations) {
            val n = remapJson(a).copy(enabled = false, favorite = false, updatedAt = System.currentTimeMillis())
            val trig = b.triggers.filter { it.automationId == a.id }.map { t ->
                t.copy(
                    id = newId(), automationId = n.id, tagId = t.tagId?.let { tagRemap[it] ?: it },
                    config = t.config.mapValues { (k, v) -> if (k == "source") remap[v] ?: v else v },
                )
            }.filter { it.type != TriggerType.NFC_TAG || it.tagId != null }
            c.automations.save(n, trig)
        }
        for (v in b.variables) c.db.variables().upsert(VariableEntity(v.name, v.value))
        c.variables.ensureLoaded()
        c.schedules.rescheduleAll()
        return buildString {
            append("${b.automations.size} automação(ões) importada(s) DESATIVADA(S) — revise e ative cada uma.")
            if (remap.isNotEmpty()) append(" ${remap.size} receberam novos identificadores (já existiam).")
            if (tagRemap.isNotEmpty()) append(" ${tagRemap.size} tag(s) duplicada(s) precisam ter o identificador regravado.")
            if (p.missingCredentials.isNotEmpty()) append(" Cadastre as credenciais: ${p.missingCredentials.joinToString()}.")
        }
    }

    /** Usado pela lista de automações. */
    suspend fun importAutomationsFromUri(context: Context, uri: Uri): String = try {
        apply(context, preview(context, readUri(context, uri)))
    } catch (e: Exception) { e.message ?: "Falha ao importar" }
}
