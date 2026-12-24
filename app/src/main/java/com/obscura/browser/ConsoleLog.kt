package com.obscura.browser

/** Console messages and failed requests of the page shown in a tab. */
class ConsoleLog {

    private val lines = ArrayDeque<String>()

    val isEmpty: Boolean get() = lines.isEmpty()

    fun add(level: String, message: String, source: String = "") {
        if (lines.size == MAX_LINES) lines.removeFirst()
        val origin = if (source.isBlank()) "" else "\n    en $source"
        lines.addLast("[$level] ${message.take(MAX_LENGTH)}$origin")
    }

    fun clear() = lines.clear()

    fun text(): String = lines.joinToString("\n")

    fun report(url: String, userAgent: String): String = buildString {
        appendLine("Ayúdame a depurar esta página web. Estos son los mensajes de su consola:")
        appendLine()
        appendLine("Página: $url")
        appendLine("Navegador: $userAgent")
        appendLine()
        appendLine("```")
        appendLine(text())
        append("```")
    }

    private companion object {
        const val MAX_LINES = 200
        const val MAX_LENGTH = 2000
    }
}
