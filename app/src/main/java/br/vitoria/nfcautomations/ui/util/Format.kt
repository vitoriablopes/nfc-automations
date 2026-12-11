package br.vitoria.nfcautomations.ui.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ptBR = Locale("pt", "BR")

fun relativeTime(ts: Long, now: Long = System.currentTimeMillis()): String {
    val d = now - ts
    return when {
        d < 0 -> SimpleDateFormat("dd/MM HH:mm", ptBR).format(Date(ts))
        d < 60_000 -> "agora"
        d < 3_600_000 -> "há ${d / 60_000} min"
        d < 86_400_000 -> "há ${d / 3_600_000} h"
        d < 7 * 86_400_000L -> "há ${d / 86_400_000} d"
        else -> SimpleDateFormat("dd/MM/yyyy", ptBR).format(Date(ts))
    }
}

fun dateTime(ts: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", ptBR).format(Date(ts))
fun timeOnly(ts: Long): String = SimpleDateFormat("HH:mm:ss", ptBR).format(Date(ts))
