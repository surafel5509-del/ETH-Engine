package nexus.core.serialization

/** Minimal JSON parser/writer with no external dependencies (works on any JVM and Android). */
sealed class JsonValue {
    object JsonNull : JsonValue()
    data class JsonBool(val value: Boolean) : JsonValue()
    data class JsonNumber(val value: Double) : JsonValue()
    data class JsonString(val value: String) : JsonValue()
    data class JsonArray(val items: MutableList<JsonValue> = mutableListOf()) : JsonValue()
    data class JsonObject(val entries: MutableMap<String, JsonValue> = mutableLinkedMapOf()) : JsonValue() {
        operator fun get(key: String): JsonValue? = entries[key]
        operator fun set(key: String, value: JsonValue) { entries[key] = value }
        fun put(key: String, value: Double) { entries[key] = JsonNumber(value) }
        fun put(key: String, value: Float) { entries[key] = JsonNumber(value.toDouble()) }
        fun put(key: String, value: Int) { entries[key] = JsonNumber(value.toDouble()) }
        fun put(key: String, value: Boolean) { entries[key] = JsonBool(value) }
        fun put(key: String, value: String?) { entries[key] = value?.let { JsonString(it) } ?: JsonNull }
        fun put(key: String, value: Long) { entries[key] = JsonNumber(value.toDouble()) }
        fun put(key: String, value: JsonValue?) { entries[key] = value ?: JsonNull }
    }

    fun asObject(): JsonObject = this as? JsonObject ?: JsonObject()
    fun asArray(): JsonArray = this as? JsonArray ?: JsonArray()
    fun asString(): String = (this as? JsonString)?.value ?: ""
    fun asDouble(): Double = (this as? JsonNumber)?.value ?: 0.0
    fun asInt(): Int = asDouble().toInt()
    fun asFloat(): Float = asDouble().toFloat()
    fun asBoolean(): Boolean = (this as? JsonBool)?.value ?: false
    fun asStringOrNull(): String? = (this as? JsonString)?.value

    companion object {
        fun of(value: String?): JsonValue = value?.let { JsonString(it) } ?: JsonNull
        fun parse(text: String): JsonValue = Parser(text).parse()
        fun write(value: JsonValue, pretty: Boolean = false): String = Writer(pretty).write(value)
    }
}

private fun mutableLinkedMapOf(): LinkedHashMap<String, JsonValue> = LinkedHashMap()

private class Parser(private val text: String) {
    private var pos = 0

    fun parse(): JsonValue {
        skipWs()
        val v = parseValue()
        skipWs()
        return v
    }

    private fun skipWs() { while (pos < text.length && text[pos].isWhitespace()) pos++ }
    private fun peek(): Char = text[pos]

    private fun parseValue(): JsonValue = when (peek()) {
        '{' -> parseObject()
        '[' -> parseArray()
        '"' -> JsonValue.JsonString(parseString())
        't' -> { expect("true"); JsonValue.JsonBool(true) }
        'f' -> { expect("false"); JsonValue.JsonBool(false) }
        'n' -> { expect("null"); JsonValue.JsonNull }
        else -> parseNumber()
    }

    private fun expect(s: String) {
        if (!text.regionMatches(pos, s, 0, s.length)) throw IllegalArgumentException("Expected '$s' at $pos in JSON")
        pos += s.length
    }

    private fun parseObject(): JsonValue.JsonObject {
        pos++ // {
        val obj = JsonValue.JsonObject()
        skipWs()
        if (peek() == '}') { pos++; return obj }
        while (true) {
            skipWs()
            val key = parseString()
            skipWs()
            if (peek() != ':') throw IllegalArgumentException("Expected ':' at $pos")
            pos++
            skipWs()
            obj.entries[key] = parseValue()
            skipWs()
            when (peek()) {
                ',' -> { pos++; continue }
                '}' -> { pos++; return obj }
                else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
            }
        }
    }

    private fun parseArray(): JsonValue.JsonArray {
        pos++ // [
        val arr = JsonValue.JsonArray()
        skipWs()
        if (peek() == ']') { pos++; return arr }
        while (true) {
            skipWs()
            arr.items.add(parseValue())
            skipWs()
            when (peek()) {
                ',' -> { pos++; continue }
                ']' -> { pos++; return arr }
                else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
            }
        }
    }

    private fun parseString(): String {
        if (peek() != '"') throw IllegalArgumentException("Expected string at $pos")
        pos++
        val sb = StringBuilder()
        while (pos < text.length) {
            val c = text[pos++]
            when (c) {
                '"' -> return sb.toString()
                '\\' -> {
                    when (val esc = text[pos++]) {
                        '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                        'b' -> sb.append('\b'); 'f' -> sb.append('\u000C'); 'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                        'u' -> { sb.append(text.substring(pos, pos + 4).toInt(16).toChar()); pos += 4 }
                        else -> throw IllegalArgumentException("Bad escape '\\$esc' at $pos")
                    }
                }
                else -> sb.append(c)
            }
        }
        throw IllegalArgumentException("Unterminated string")
    }

    private fun parseNumber(): JsonValue {
        val start = pos
        if (peek() == '-') pos++
        while (pos < text.length && (text[pos].isDigit() || text[pos] == '.' || text[pos] == 'e' || text[pos] == 'E' || text[pos] == '+' || text[pos] == '-')) pos++
        return JsonValue.JsonNumber(text.substring(start, pos).toDouble())
    }
}

private class Writer(private val pretty: Boolean) {
    private val sb = StringBuilder()
    private var indent = 0

    fun write(v: JsonValue): String {
        emit(v)
        return sb.toString()
    }

    private fun newline() { if (pretty) { sb.append('\n'); repeat(indent * 2) { sb.append(' ') } } }

    private fun emit(v: JsonValue) {
        when (v) {
            is JsonValue.JsonNull -> sb.append("null")
            is JsonValue.JsonBool -> sb.append(if (v.value) "true" else "false")
            is JsonValue.JsonNumber -> {
                val d = v.value
                if (d == d.toLong().toDouble() && d < 1e15) sb.append(d.toLong().toString()) else sb.append(d.toString())
            }
            is JsonValue.JsonString -> emitString(v.value)
            is JsonValue.JsonArray -> {
                sb.append('[')
                indent++
                v.items.forEachIndexed { i, item ->
                    if (i > 0) sb.append(',')
                    newline(); emit(item)
                }
                indent--
                if (v.items.isNotEmpty()) newline()
                sb.append(']')
            }
            is JsonValue.JsonObject -> {
                sb.append('{')
                indent++
                var first = true
                for ((k, value) in v.entries) {
                    if (!first) sb.append(',')
                    first = false
                    newline(); emitString(k); sb.append(':'); if (pretty) sb.append(' '); emit(value)
                }
                indent--
                if (v.entries.isNotEmpty()) newline()
                sb.append('}')
            }
        }
    }

    private fun emitString(s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\""); '\\' -> sb.append("\\\\"); '\n' -> sb.append("\\n"); '\r' -> sb.append("\\r"); '\t' -> sb.append("\\t"); '\b' -> sb.append("\\b")
                else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
            }
        }
        sb.append('"')
    }
}
