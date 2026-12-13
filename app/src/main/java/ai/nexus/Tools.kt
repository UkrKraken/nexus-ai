package ai.nexus

import kotlin.math.*
import org.json.JSONObject

class Calculator(private val raw: String) {
    private val s = raw.lowercase().replace(',', '.').replace("×", "*").replace("÷", "/")
    private var at = 0
    private fun spaces() { while (s.getOrNull(at)?.isWhitespace() == true) at++ }
    private fun match(c: Char): Boolean {
        spaces()
        if (s.getOrNull(at) != c) return false
        at++
        return true
    }
    fun value(): Double {
        require(s.length in 1..200)
        val result = sum()
        spaces()
        require(at == s.length && result.isFinite()) { "Ошибка выражения" }
        return result
    }
    private fun sum(): Double {
        var v = product()
        while (true) when {
            match('+') -> v += product()
            match('-') -> v -= product()
            else -> return v
        }
    }
    private fun product(): Double {
        var v = unary()
        while (true) when {
            match('*') -> v *= unary()
            match('/') -> v /= unary()
            else -> return v
        }
    }
    private fun unary(): Double {
        if (match('-')) return -unary()
        if (match('+')) return unary()
        val base = atom()
        return if (match('^')) base.pow(unary()) else base
    }
    private fun atom(): Double {
        spaces()
        val start = at
        while (s.getOrNull(at)?.isLetter() == true) at++
        val name = s.substring(start, at)
        if (name in listOf("pi", "π")) return PI
        if (match('(')) {
            val n = sum()
            require(match(')'))
            return when (name) {
                "" -> n
                "sin" -> sin(n)
                "cos" -> cos(n)
                "tan" -> tan(n)
                "sqrt" -> sqrt(n)
                "ln" -> ln(n)
                "abs" -> abs(n)
                "deg" -> Math.toRadians(n)
                else -> error("Неизвестная функция")
            }
        }
        while (at < s.length && (s[at].isDigit() || s[at] == '.')) at++
        return s.substring(start, at).toDouble()
    }
    companion object {
        private val units = mapOf("km" to 1000.0, "m" to 1.0, "cm" to .01, "mm" to .001,
            "kg" to 1.0, "g" to .001, "h" to 3600.0, "min" to 60.0, "s" to 1.0)
        fun calculate(input: String): String {
            require(input.length in 1..256)
            val parts = Regex("(.+) ([a-z]+) (?:to|→) ([a-z]+)").matchEntire(input.trim())
            if (parts == null) return Calculator(input).value().toString()
            val (exp, from, to) = parts.destructured
            require(listOf(setOf("km","m","cm","mm"), setOf("kg","g"), setOf("s","min","h")).any { from in it && to in it })
            val n = Calculator(exp).value() * units.getValue(from) / units.getValue(to)
            require(n.isFinite())
            return "$n $to"
        }
    }
}

data class Call(val name: String, val arg: String = "")
interface ToolRegistry { fun parse(input: String): Call? }
object Tools : ToolRegistry {
    private val empty = setOf("local_time", "location", "route", "file_export")
    private val withText = setOf("calculator", "memory_search", "knowledge_search", "address_search", "reminder")
    fun validate(call: Call): Call {
        require((call.name in empty && call.arg.isEmpty()) ||
            (call.name in withText && call.arg.isNotBlank() && call.arg.length <= 256))
        return call
    }
    override fun parse(input: String): Call? {
        val text = input.trim().trimEnd('?', '!')
        val low = text.lowercase().trimEnd('.')
        if (text.startsWith("{") && text.contains("\"tool\"")) {
            require(text.length <= 512)
            val obj = JSONObject(text)
            require(obj.keys().asSequence().all { it in listOf("tool","arg") })
            return validate(Call(obj.get("tool") as String, if (obj.has("arg")) obj.get("arg") as String else ""))
        }
        val tool = when (low) {
            "который час", "сколько времени", "яка година", "what time is it", "/time" -> "local_time"
            "где я", "де я", "where am i", "/gps" -> "location"
            "построй пеший маршрут", "построй пеший маршрут до выбранной точки", "побудуй маршрут", "walking route", "/route" -> "route"
            "/export" -> "file_export"
            else -> null
        }
        if (tool != null) return Call(tool)
        mapOf("calculator" to listOf("=", "/calc ", "посчитай ", "обчисли ", "calculate "),
            "knowledge_search" to listOf("/find ", "найди в библиотеке "),
            "memory_search" to listOf("/memory ", "вспомни "),
            "address_search" to listOf("/address ", "найди адрес ", "знайди адресу ", "find address "),
            "reminder" to listOf("/remind ", "напомни ", "нагадай ", "remind me ")).forEach { (key, prefixes) ->
            prefixes.firstOrNull { low.startsWith(it) }?.let { return validate(Call(key, text.drop(it.length).trim())) }
        }
        return null
    }
}
