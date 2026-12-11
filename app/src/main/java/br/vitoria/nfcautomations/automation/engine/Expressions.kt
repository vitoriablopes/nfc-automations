package br.vitoria.nfcautomations.automation.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Avaliador seguro de expressões matemáticas simples (sem eval):
 * números, + - * / %, parênteses, unário -, e funções min, max, abs, round, floor, ceil.
 */
object MathExpression {
    class ParseException(msg: String) : Exception(msg)

    fun evaluate(expr: String): Double {
        val p = Parser(fixDecimalCommas(expr))
        val v = p.parseExpression()
        p.skipWs()
        if (!p.atEnd()) throw ParseException("Símbolo inesperado na posição ${p.pos + 1}")
        if (v.isNaN() || v.isInfinite()) throw ParseException("Resultado inválido (divisão por zero?)")
        return v
    }

    /** Aceita "2,5" como decimal, mas mantém vírgulas que separam argumentos de funções. */
    private fun fixDecimalCommas(expr: String): String {
        val sb = StringBuilder()
        for (i in expr.indices) {
            val c = expr[i]
            if (c == ',' && i > 0 && i < expr.length - 1 && expr[i - 1].isDigit() && expr[i + 1].isDigit()) {
                // vírgula entre dígitos sem espaço: decimal brasileiro, exceto dentro de chamadas de função
                val depthFunc = insideFunctionCall(expr, i)
                sb.append(if (depthFunc) ',' else '.')
            } else sb.append(c)
        }
        return sb.toString()
    }

    private fun insideFunctionCall(expr: String, idx: Int): Boolean {
        var depth = 0
        var i = idx - 1
        while (i >= 0) {
            when (expr[i]) {
                ')' -> depth++
                '(' -> if (depth == 0) return i > 0 && expr[i - 1].isLetter() else depth--
            }
            i--
        }
        return false
    }

    fun format(v: Double): String {
        if (v == Math.rint(v) && kotlin.math.abs(v) < 1e15) return v.toLong().toString()
        return BigDecimal(v).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }

    private class Parser(val s: String) {
        var pos = 0
        private var depth = 0

        fun atEnd() = pos >= s.length
        fun skipWs() { while (pos < s.length && s[pos].isWhitespace()) pos++ }

        fun parseExpression(): Double {
            if (++depth > 64) throw ParseException("Expressão muito aninhada")
            var v = parseTerm()
            while (true) {
                skipWs()
                if (atEnd()) break
                when (s[pos]) {
                    '+' -> { pos++; v += parseTerm() }
                    '-' -> { pos++; v -= parseTerm() }
                    else -> break
                }
            }
            depth--
            return v
        }

        private fun parseTerm(): Double {
            var v = parseFactor()
            while (true) {
                skipWs()
                if (atEnd()) break
                when (s[pos]) {
                    '*' -> { pos++; v *= parseFactor() }
                    '/' -> { pos++; v /= parseFactor() }
                    '%' -> { pos++; v %= parseFactor() }
                    else -> break
                }
            }
            return v
        }

        private fun parseFactor(): Double {
            skipWs()
            if (atEnd()) throw ParseException("Expressão incompleta")
            val c = s[pos]
            if (c == '-') { pos++; return -parseFactor() }
            if (c == '+') { pos++; return parseFactor() }
            if (c == '(') {
                pos++
                val v = parseExpression()
                skipWs()
                if (atEnd() || s[pos] != ')') throw ParseException("Falta ')'")
                pos++
                return v
            }
            if (c.isDigit() || c == '.') {
                val start = pos
                while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
                return s.substring(start, pos).toDoubleOrNull() ?: throw ParseException("Número inválido")
            }
            if (c.isLetter()) {
                val start = pos
                while (pos < s.length && s[pos].isLetter()) pos++
                val name = s.substring(start, pos).lowercase()
                skipWs()
                if (atEnd() || s[pos] != '(') throw ParseException("Função '$name' sem parênteses")
                pos++
                val args = mutableListOf<Double>()
                skipWs()
                if (!atEnd() && s[pos] == ')') { pos++ } else {
                    while (true) {
                        args += parseExpression()
                        skipWs()
                        if (atEnd()) throw ParseException("Falta ')'")
                        if (s[pos] == ',') { pos++; continue }
                        if (s[pos] == ')') { pos++; break }
                        throw ParseException("Esperado ',' ou ')'")
                    }
                }
                return call(name, args)
            }
            throw ParseException("Símbolo inesperado '$c'")
        }

        private fun call(name: String, a: List<Double>): Double = when (name) {
            "min" -> a.minOrNull() ?: throw ParseException("min() sem argumentos")
            "max" -> a.maxOrNull() ?: throw ParseException("max() sem argumentos")
            "abs" -> kotlin.math.abs(a.single1())
            "round" -> Math.round(a.single1()).toDouble()
            "floor" -> kotlin.math.floor(a.single1())
            "ceil" -> kotlin.math.ceil(a.single1())
            else -> throw ParseException("Função desconhecida: $name")
        }

        private fun List<Double>.single1(): Double = if (size == 1) this[0] else throw ParseException("A função espera 1 argumento")
    }
}

/** Comparação de valores usada pelas condições. */
object Compare {
    val operators = listOf(
        "eq" to "é igual a", "ne" to "é diferente de",
        "gt" to "maior que", "ge" to "maior ou igual a",
        "lt" to "menor que", "le" to "menor ou igual a",
        "contains" to "contém", "not_contains" to "não contém",
        "starts" to "começa com", "ends" to "termina com",
        "empty" to "está vazio", "not_empty" to "não está vazio",
    )

    fun compare(left: String?, op: String, right: String?): Boolean {
        val l = left ?: ""
        val r = right ?: ""
        val ln = l.trim().replace(',', '.').toDoubleOrNull()
        val rn = r.trim().replace(',', '.').toDoubleOrNull()
        val numeric = ln != null && rn != null
        return when (op) {
            "eq" -> if (numeric) ln == rn else l.equals(r, ignoreCase = true)
            "ne" -> if (numeric) ln != rn else !l.equals(r, ignoreCase = true)
            "gt" -> if (numeric) ln!! > rn!! else l > r
            "ge" -> if (numeric) ln!! >= rn!! else l >= r
            "lt" -> if (numeric) ln!! < rn!! else l < r
            "le" -> if (numeric) ln!! <= rn!! else l <= r
            "contains" -> l.contains(r, ignoreCase = true)
            "not_contains" -> !l.contains(r, ignoreCase = true)
            "starts" -> l.startsWith(r, ignoreCase = true)
            "ends" -> l.endsWith(r, ignoreCase = true)
            "empty" -> l.isBlank()
            "not_empty" -> l.isNotBlank()
            else -> false
        }
    }
}

/**
 * Extração de propriedades JSON com caminhos simples: "data.items[0].name", "[2]", "a.b".
 */
object JsonPath {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): JsonElement? = try { json.parseToJsonElement(text) } catch (_: Exception) { null }

    fun extract(text: String, path: String): String? {
        val root = parse(text) ?: return null
        return select(root, path)?.let { stringify(it) }
    }

    fun select(root: JsonElement, path: String): JsonElement? {
        var cur: JsonElement? = root
        val tokens = tokenize(path.trim().removePrefix("$").removePrefix("."))
        for (t in tokens) {
            cur = when {
                cur == null -> return null
                t.startsWith("[") -> {
                    val idx = t.removeSurrounding("[", "]").toIntOrNull() ?: return null
                    val arr = cur as? JsonArray ?: return null
                    arr.getOrNull(if (idx < 0) arr.size + idx else idx)
                }
                else -> (cur as? JsonObject)?.get(t)
            }
        }
        return cur
    }

    private fun tokenize(path: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < path.length) {
            val c = path[i]
            when (c) {
                '.' -> { if (sb.isNotEmpty()) { out += sb.toString(); sb.clear() } }
                '[' -> {
                    if (sb.isNotEmpty()) { out += sb.toString(); sb.clear() }
                    val end = path.indexOf(']', i)
                    if (end < 0) return out
                    val inner = path.substring(i + 1, end).trim().removeSurrounding("\"").removeSurrounding("'")
                    out += if (inner.toIntOrNull() != null) "[$inner]" else inner
                    i = end
                }
                else -> sb.append(c)
            }
            i++
        }
        if (sb.isNotEmpty()) out += sb.toString()
        return out
    }

    fun stringify(e: JsonElement): String = when (e) {
        is JsonNull -> ""
        is JsonPrimitive -> e.content
        else -> e.toString()
    }
}
