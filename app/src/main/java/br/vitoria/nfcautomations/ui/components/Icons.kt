package br.vitoria.nfcautomations.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Ícones próprios (o conjunto básico do Material não inclui NFC nem "integração"). */
val NfcIcon: ImageVector = ImageVector.Builder("Nfc", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
        moveTo(6f, 4f); lineTo(14f, 4f); quadTo(17f, 4f, 17f, 7f); lineTo(17f, 17f); quadTo(17f, 20f, 14f, 20f)
        lineTo(6f, 20f); quadTo(3f, 20f, 3f, 17f); lineTo(3f, 7f); quadTo(3f, 4f, 6f, 4f); close()
    }
    path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
        moveTo(19.5f, 8.5f); quadTo(21.5f, 12f, 19.5f, 15.5f)
    }
    path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
        moveTo(7f, 15f); lineTo(7f, 9f); lineTo(13f, 15f); lineTo(13f, 9f)
    }
}.build()

val PlugIcon: ImageVector = ImageVector.Builder("Plug", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
        moveTo(9f, 3f); lineTo(9f, 7f); moveTo(15f, 3f); lineTo(15f, 7f)
        moveTo(6f, 7f); lineTo(18f, 7f); lineTo(18f, 11f); quadTo(18f, 16f, 12f, 16f); quadTo(6f, 16f, 6f, 11f); close()
        moveTo(12f, 16f); lineTo(12f, 21f)
    }
}.build()
