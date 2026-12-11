package br.vitoria.nfcautomations.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import br.vitoria.nfcautomations.integration.android.InteractionBroker
import br.vitoria.nfcautomations.integration.android.InteractionKind

/** Mostra, como diálogo, perguntas pendentes de automações em execução. */
@Composable
fun InteractionHost(broker: InteractionBroker) {
    val requests by broker.requests.collectAsState()
    val req = requests.firstOrNull() ?: return
    var text by remember(req.id) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(req.title) },
        text = {
            Column {
                if (req.message.isNotBlank() && req.kind != InteractionKind.INPUT) Text(req.message)
                when (req.kind) {
                    InteractionKind.INPUT -> OutlinedTextField(text, { text = it }, label = { Text(req.message.ifBlank { "Resposta" }) }, modifier = Modifier.fillMaxWidth())
                    InteractionKind.CHOICE -> req.options.forEachIndexed { i, o ->
                        Text(
                            o, style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable { broker.resolve(req.id, i.toString()) }.padding(vertical = 12.dp),
                        )
                    }
                    else -> Unit
                }
            }
        },
        confirmButton = {
            when (req.kind) {
                InteractionKind.INPUT -> TextButton(onClick = { broker.resolve(req.id, text) }) { Text("Enviar") }
                InteractionKind.CONFIRM -> TextButton(onClick = { broker.resolve(req.id, "0") }) { Text("Continuar") }
                InteractionKind.ERROR -> Column {
                    TextButton(onClick = { broker.resolve(req.id, "0") }) { Text("Tentar novamente") }
                    TextButton(onClick = { broker.resolve(req.id, "1") }) { Text("Continuar") }
                }
                InteractionKind.CHOICE -> Unit
            }
        },
        dismissButton = {
            TextButton(onClick = { broker.resolve(req.id, if (req.kind == InteractionKind.ERROR) "2" else null) }) {
                Text(if (req.kind == InteractionKind.ERROR) "Encerrar" else "Cancelar")
            }
        },
    )
}
