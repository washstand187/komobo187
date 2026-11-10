package com.kokseen1.komobo

import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

object EventLog {
    private const val MAX_LINES = 300
    private val lines = ArrayDeque<String>()
    private val format = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun add(message: String) {
        if (lines.size >= MAX_LINES) lines.pollFirst()
        lines.addLast(format.format(Date()) + " " + message)
    }

    @Synchronized
    fun dump(): String = lines.joinToString("\n")
}
