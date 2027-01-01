package uz.pult.engine.tv

import java.io.IOException

/** JSON as plain maps, lists, texts, numbers (Double), Booleans and null. */
object Json {
    fun write(value: Any?): String = StringBuilder().also { put(it, value) }.toString()

    private fun put(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) out.append(',')
                    first = false
                    quote(out, k.toString())
                    out.append(':')
                    put(out, v)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                value.forEachIndexed { i, v ->
                    if (i > 0) out.append(',')
                    put(out, v)
                }
                out.append(']')
            }
            is Double -> if (value % 1.0 == 0.0 && kotlin.math.abs(value) < 1e15) out.append(value.toLong()) else out.append(value)
            is Number, is Boolean -> out.append(value)
            else -> quote(out, value.toString())
        }
    }

    private fun quote(out: StringBuilder, text: String) {
        out.append('"')
        for (c in text) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u%04x".format(c.code))
                else -> out.append(c)
            }
        }
        out.append('"')
    }

    /** Throws [IOException] when [text] is not JSON. */
    fun parse(text: String): Any? = Reader(text).document()

    /** The object in [text]; an empty one when it is something else or broken. */
    @Suppress("UNCHECKED_CAST")
    fun obj(text: String): Map<String, Any?> = try {
        parse(text) as? Map<String, Any?> ?: emptyMap()
    } catch (e: IOException) {
        emptyMap()
    }

    private class Reader(private val s: String) {
        private var at = 0

        fun document(): Any? {
            val value = value(0)
            space()
            if (at != s.length) throw IOException("Text after the end")
            return value
        }

        private fun space() {
            while (at < s.length && s[at].isWhitespace()) at++
        }

        private fun peek(): Char = if (at < s.length) s[at] else throw IOException("Unexpected end")

        private fun take(c: Char) {
            if (peek() != c) throw IOException("Expected $c")
            at++
        }

        private fun value(depth: Int): Any? {
            if (depth > 60) throw IOException("Too deep")
            space()
            return when (peek()) {
                '{' -> {
                    at++
                    val map = LinkedHashMap<String, Any?>()
                    space()
                    if (peek() == '}') {
                        at++
                        return map
                    }
                    while (true) {
                        space()
                        val key = text()
                        space()
                        take(':')
                        map[key] = value(depth + 1)
                        space()
                        if (peek() == ',') at++ else break
                    }
                    take('}')
                    map
                }
                '[' -> {
                    at++
                    val list = ArrayList<Any?>()
                    space()
                    if (peek() == ']') {
                        at++
                        return list
                    }
                    while (true) {
                        list.add(value(depth + 1))
                        space()
                        if (peek() == ',') at++ else break
                    }
                    take(']')
                    list
                }
                '"' -> text()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> number()
            }
        }

        private fun word(word: String, value: Any?): Any? {
            if (!s.startsWith(word, at)) throw IOException("Unknown word")
            at += word.length
            return value
        }

        private fun number(): Double {
            val start = at
            while (at < s.length && (s[at].isDigit() || s[at] in "+-.eE")) at++
            return s.substring(start, at).toDoubleOrNull() ?: throw IOException("Not a number")
        }

        private fun text(): String {
            take('"')
            val out = StringBuilder()
            while (true) {
                val c = peek()
                at++
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        val e = peek()
                        at++
                        when (e) {
                            'n' -> out.append('\n')
                            't' -> out.append('\t')
                            'r' -> out.append('\r')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'u' -> {
                                if (at + 4 > s.length) throw IOException("Unexpected end")
                                out.append((s.substring(at, at + 4).toIntOrNull(16) ?: throw IOException("Broken character")).toChar())
                                at += 4
                            }
                            else -> out.append(e)
                        }
                    }
                    else -> out.append(c)
                }
            }
        }
    }
}

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.obj(key: String): Map<String, Any?> = this[key] as? Map<String, Any?> ?: emptyMap()

internal fun Map<String, Any?>.text(key: String): String = (this[key] as? String).orEmpty()

internal fun Map<String, Any?>.int(key: String): Int? = (this[key] as? Double)?.toInt()

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.objects(key: String): List<Map<String, Any?>> = (this[key] as? List<Any?>).orEmpty().filterIsInstance<Map<String, Any?>>()
