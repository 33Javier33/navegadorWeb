package com.obscura.browser

import android.content.Context
import kotlin.concurrent.thread

/** Blocks requests to known advertising hosts and removes ads that pages load by themselves. */
object AdBlocker {

    @Volatile
    private var hosts: LongArray = LongArray(0)
    private var script: String? = null

    /** Reads the host list in the background; nothing is blocked until it is ready. */
    fun load(context: Context) {
        if (hosts.isNotEmpty()) return
        val assets = context.applicationContext.assets
        thread {
            hosts = assets.open("adblock/hosts.txt").bufferedReader().useLines { lines ->
                lines.filter { it.isNotBlank() }.map { hash(it.trim()) }.toList().toLongArray()
            }.apply { sort() }
        }
    }

    fun script(context: Context): String = script
        ?: context.assets.open("adblock/adblock.js").bufferedReader().use { it.readText() }
            .also { script = it }

    /** Matches the host and its parent domains. */
    fun isAd(host: String?): Boolean {
        val list = hosts
        var name = host?.lowercase() ?: return false
        while (name.contains('.')) {
            if (list.binarySearch(hash(name)) >= 0) return true
            name = name.substringAfter('.')
        }
        return false
    }

    // FNV-1a de 64 bits: ocupa mucha menos memoria que guardar 42 000 textos.
    private fun hash(text: String): Long {
        var value = -3750763034362895579L
        for (char in text) value = (value xor char.code.toLong()) * 1099511628211L
        return value
    }
}
