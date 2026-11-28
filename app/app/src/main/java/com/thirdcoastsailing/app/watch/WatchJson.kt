package com.thirdcoastsailing.app.watch

/*
 * Garmin watch link, Gadgetbridge route: the little JSON the watch messages need (objects, arrays, whole numbers,
 * booleans, null, short strings), and the size of a value in Garmin's own encoding, which limits a push. Plain Kotlin,
 * free of Android (org.json isn't available in unit tests), so it is unit tested.
 */
object WatchJson {

    /** Parse JSON: objects become Map<String, Any?>, arrays List<Any?>, whole numbers Int (Long if too big), others Double. */
    fun parse(s: String): Any? {
        val p = Parser(s)
        val v = p.value()
        p.space()
        require(p.i == s.length) { "text after the JSON value" }
        return v
    }

    /** Write a value as compact JSON: Map, List, Number, Boolean, String or null. */
    fun write(v: Any?): String = StringBuilder().also { put(v, it) }.toString()

    private fun put(v: Any?, b: StringBuilder) {
        when (v) {
            null -> b.append("null")
            is Boolean -> b.append(v)
            is Int, is Long, is Short, is Byte -> b.append(v)
            is Double -> b.append(if (v.isFinite()) Math.round(v).toString() else "null")   // no floats on the wire
            is Float -> put(v.toDouble(), b)
            is String -> str(v, b)
            is Map<*, *> -> {
                b.append('{')
                var first = true
                for ((k, x) in v) { if (!first) b.append(','); first = false; str(k.toString(), b); b.append(':'); put(x, b) }
                b.append('}')
            }
            is List<*> -> { b.append('['); v.forEachIndexed { i, x -> if (i > 0) b.append(','); put(x, b) }; b.append(']') }
            is IntArray -> put(v.toList(), b)
            else -> str(v.toString(), b)
        }
    }

    private fun str(s: String, b: StringBuilder) {
        b.append('"')
        for (c in s) when {
            c == '"' -> b.append("\\\"")
            c == '\\' -> b.append("\\\\")
            c == '\n' -> b.append("\\n")
            c == '\r' -> b.append("\\r")
            c == '\t' -> b.append("\\t")
            c < ' ' -> b.append("\\u%04x".format(c.code))
            else -> b.append(c)
        }
        b.append('"')
    }

    private class Parser(val s: String) {
        var i = 0
        fun space() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            space()
            require(i < s.length) { "unexpected end" }
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> number()
            }
        }
        fun word(w: String, v: Any?): Any? { require(s.startsWith(w, i)) { "bad word at $i" }; i += w.length; return v }
        fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++; space()
            if (i < s.length && s[i] == '}') { i++; return m }
            while (true) {
                space(); require(i < s.length && s[i] == '"') { "key expected at $i" }
                val k = string(); space()
                require(i < s.length && s[i] == ':') { "':' expected at $i" }; i++
                m[k] = value(); space()
                require(i < s.length) { "unexpected end" }
                if (s[i] == ',') { i++; continue }
                require(s[i] == '}') { "',' or '}' expected at $i" }; i++
                return m
            }
        }
        fun arr(): List<Any?> {
            val a = ArrayList<Any?>()
            i++; space()
            if (i < s.length && s[i] == ']') { i++; return a }
            while (true) {
                a += value(); space()
                require(i < s.length) { "unexpected end" }
                if (s[i] == ',') { i++; continue }
                require(s[i] == ']') { "',' or ']' expected at $i" }; i++
                return a
            }
        }
        fun string(): String {
            val b = StringBuilder()
            i++
            while (true) {
                require(i < s.length) { "unterminated string" }
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> {
                        require(i < s.length) { "unterminated string" }
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> b.append(e)
                            'b' -> b.append('\b')
                            'f' -> b.append('\u000C')
                            'n' -> b.append('\n')
                            'r' -> b.append('\r')
                            't' -> b.append('\t')
                            'u' -> { require(i + 4 <= s.length) { "bad \\u escape" }; b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> throw IllegalArgumentException("bad escape \\$e")
                        }
                    }
                    else -> b.append(c)
                }
            }
        }
        fun number(): Any {
            val start = i
            if (i < s.length && s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            val t = s.substring(start, i)
            require(t.isNotEmpty() && t != "-") { "bad value at $start" }
            if (t.any { it in ".eE" }) return t.toDouble()
            val l = t.toLong()
            return if (l in Int.MIN_VALUE..Int.MAX_VALUE) l.toInt() else l
        }
    }

    /**
     * About how many bytes `v` takes in Garmin's encoding, as Gadgetbridge sends a watch-app message (a 16-byte header,
     * 5 bytes per number or container, strings in a table). Errs on the large side.
     */
    fun garminSize(v: Any?): Int {
        val strings = LinkedHashSet<String>()
        fun data(x: Any?): Int = when (x) {
            null -> 1
            is Boolean -> 2
            is Long, is Double -> 9
            is Number -> 5
            is String -> { strings += x; 5 }
            is Map<*, *> -> 5 + x.entries.sumOf { (k, y) -> data(k.toString()) + data(y) }
            is List<*> -> 5 + x.sumOf { data(it) }
            else -> data(x.toString())
        }
        val d = data(v)
        return 16 + d + strings.sumOf { 3 + it.toByteArray(Charsets.UTF_8).size }
    }
}
