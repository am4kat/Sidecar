package com.example.sidecar.core

/**
 * Reusable pure-Kotlin strict JSON parser enforcing:
 * - <= 1 MiB UTF-8 byte limit without BOM
 * - Unique object keys at every depth (DUPLICATE_KEY)
 * - Rejection of NaN / Infinity / -Infinity (JSON)
 * - Distinction between integer literals and fractional/exponent numbers
 */
internal sealed interface StrictJsonValue {
  data object NullValue : StrictJsonValue

  data class BoolValue(val value: Boolean) : StrictJsonValue

  data class IntValue(val value: Long) : StrictJsonValue

  data class DecimalValue(val raw: String) : StrictJsonValue

  data class StringValue(val value: String) : StrictJsonValue

  data class ArrayValue(val items: List<StrictJsonValue>) : StrictJsonValue

  data class ObjectValue(val entries: Map<String, StrictJsonValue>) : StrictJsonValue
}

internal object StrictJsonParser {
  const val MAX_JSON_BYTES = 1024 * 1024

  fun parseBytes(raw: ByteArray, docLabel: String): StrictJsonValue {
    if (raw.size > MAX_JSON_BYTES) {
      throw HoldException("TOO_LARGE", docLabel)
    }
    val text =
      try {
        val decoder = Charsets.UTF_8.newDecoder()
          .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
          .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        decoder.decode(java.nio.ByteBuffer.wrap(raw)).toString()
      } catch (_: CharacterCodingException) {
        throw HoldException("JSON", docLabel)
      }
    if (text.startsWith("\uFEFF")) {
      throw HoldException("JSON", docLabel)
    }
    return ParserState(text, docLabel).parseDocument()
  }

  private class ParserState(private val text: String, private val docLabel: String) {
    private var pos = 0

    fun parseDocument(): StrictJsonValue {
      skipWhitespace()
      if (pos >= text.length) {
        throw HoldException("JSON", docLabel)
      }
      val value = parseValue(depth = 0)
      skipWhitespace()
      if (pos != text.length) {
        throw HoldException("JSON", docLabel)
      }
      return value
    }

    private fun parseValue(depth: Int): StrictJsonValue {
      if (depth > 64) {
        throw HoldException("JSON", docLabel)
      }
      skipWhitespace()
      if (pos >= text.length) {
        throw HoldException("JSON", docLabel)
      }
      return when (val ch = text[pos]) {
        '{' -> parseObject(depth + 1)
        '[' -> parseArray(depth + 1)
        '"' -> StrictJsonValue.StringValue(parseString())
        't' -> {
          expectLiteral("true")
          StrictJsonValue.BoolValue(true)
        }
        'f' -> {
          expectLiteral("false")
          StrictJsonValue.BoolValue(false)
        }
        'n' -> {
          expectLiteral("null")
          StrictJsonValue.NullValue
        }
        '-', in '0'..'9' -> parseNumber()
        else -> throw HoldException("JSON", docLabel)
      }
    }

    private fun parseObject(depth: Int): StrictJsonValue.ObjectValue {
      pos++ // '{'
      skipWhitespace()
      val map = LinkedHashMap<String, StrictJsonValue>()
      if (pos < text.length && text[pos] == '}') {
        pos++
        return StrictJsonValue.ObjectValue(map)
      }
      while (true) {
        skipWhitespace()
        if (pos >= text.length || text[pos] != '"') {
          throw HoldException("JSON", docLabel)
        }
        val key = parseString()
        if (map.containsKey(key)) {
          throw HoldException("DUPLICATE_KEY", docLabel)
        }
        skipWhitespace()
        if (pos >= text.length || text[pos] != ':') {
          throw HoldException("JSON", docLabel)
        }
        pos++
        val value = parseValue(depth)
        map[key] = value
        skipWhitespace()
        if (pos >= text.length) {
          throw HoldException("JSON", docLabel)
        }
        when (text[pos]) {
          ',' -> pos++
          '}' -> {
            pos++
            return StrictJsonValue.ObjectValue(map)
          }
          else -> throw HoldException("JSON", docLabel)
        }
      }
    }

    private fun parseArray(depth: Int): StrictJsonValue.ArrayValue {
      pos++ // '['
      skipWhitespace()
      val items = ArrayList<StrictJsonValue>()
      if (pos < text.length && text[pos] == ']') {
        pos++
        return StrictJsonValue.ArrayValue(items)
      }
      while (true) {
        items.add(parseValue(depth))
        skipWhitespace()
        if (pos >= text.length) {
          throw HoldException("JSON", docLabel)
        }
        when (text[pos]) {
          ',' -> pos++
          ']' -> {
            pos++
            return StrictJsonValue.ArrayValue(items)
          }
          else -> throw HoldException("JSON", docLabel)
        }
      }
    }

    private fun parseString(): String {
      pos++ // '"'
      val sb = StringBuilder()
      while (pos < text.length) {
        val ch = text[pos++]
        when {
          ch == '"' -> return sb.toString()
          ch == '\\' -> {
            if (pos >= text.length) throw HoldException("JSON", docLabel)
            when (val esc = text[pos++]) {
              '"' -> sb.append('"')
              '\\' -> sb.append('\\')
              '/' -> sb.append('/')
              'b' -> sb.append('\b')
              'f' -> sb.append('\u000C')
              'n' -> sb.append('\n')
              'r' -> sb.append('\r')
              't' -> sb.append('\t')
              'u' -> {
                if (pos + 4 > text.length) throw HoldException("JSON", docLabel)
                val hex = text.substring(pos, pos + 4)
                val code = hex.toIntOrNull(16) ?: throw HoldException("JSON", docLabel)
                sb.append(code.toChar())
                pos += 4
              }
              else -> throw HoldException("JSON", docLabel)
            }
          }
          ch.code < 0x20 -> throw HoldException("JSON", docLabel)
          else -> sb.append(ch)
        }
      }
      throw HoldException("JSON", docLabel)
    }

    private fun parseNumber(): StrictJsonValue {
      val start = pos
      if (text[pos] == '-') pos++
      if (pos >= text.length) throw HoldException("JSON", docLabel)
      if (text[pos] == '0') {
        pos++
        if (pos < text.length && text[pos] in '0'..'9') {
          throw HoldException("JSON", docLabel)
        }
      } else if (text[pos] in '1'..'9') {
        while (pos < text.length && text[pos] in '0'..'9') pos++
      } else {
        throw HoldException("JSON", docLabel)
      }

      var isDecimal = false
      if (pos < text.length && text[pos] == '.') {
        isDecimal = true
        pos++
        if (pos >= text.length || text[pos] !in '0'..'9') {
          throw HoldException("JSON", docLabel)
        }
        while (pos < text.length && text[pos] in '0'..'9') pos++
      }
      if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
        isDecimal = true
        pos++
        if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
        if (pos >= text.length || text[pos] !in '0'..'9') {
          throw HoldException("JSON", docLabel)
        }
        while (pos < text.length && text[pos] in '0'..'9') pos++
      }
      val raw = text.substring(start, pos)
      return if (isDecimal) {
        StrictJsonValue.DecimalValue(raw)
      } else {
        val parsed = raw.toLongOrNull() ?: throw HoldException("SCHEMA", docLabel)
        StrictJsonValue.IntValue(parsed)
      }
    }

    private fun expectLiteral(expected: String) {
      if (!text.startsWith(expected, pos)) {
        throw HoldException("JSON", docLabel)
      }
      pos += expected.length
    }

    private fun skipWhitespace() {
      while (pos < text.length && text[pos] in charArrayOf(' ', '\t', '\r', '\n')) {
        pos++
      }
    }
  }
}
