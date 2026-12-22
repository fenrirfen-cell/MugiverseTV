package com.nuvio.tv.updater

/** MugiVerse: which test builds a test build may update to (both apps' files sit in the same "test-mugiverse-rN" release). */
internal object MugiTestBuilds {
    private val tag = Regex("^test-mugiverse-r(\\d+)$")

    fun number(tagName: String?): Int? = tagName?.let { tag.matchEntire(it.trim())?.groupValues?.get(1)?.toIntOrNull() }

    /** The Spanish app is a separate app: it must never get the main one's file, or the other way round. */
    fun isOwnFile(name: String, spanish: Boolean): Boolean = name.contains("Espanol", ignoreCase = true) == spanish
}
