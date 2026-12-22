package com.nuvio.tv.fenrir

import com.nuvio.tv.updater.MugiTestBuilds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MugiTestBuildsTest {
    @Test
    fun onlyTestBuildsHaveANumber() {
        assertEquals(27, MugiTestBuilds.number("test-mugiverse-r27"))
        listOf("fenrirtv-1.2.0-beta.9-r13", "mugiversetv-es-1.2.0-beta.9-r13", "tv", "test-fenrirtv-1.2.0-beta.3-r10", null).forEach { assertNull(MugiTestBuilds.number(it)) }
    }

    @Test
    fun eachAppGetsItsOwnFile() {
        val files = listOf("MugiVerseTV-TEST-armeabi-v7a.apk", "MugiVerseTV-Espanol-TEST-armeabi-v7a.apk")
        assertEquals(listOf(files[0]), files.filter { MugiTestBuilds.isOwnFile(it, spanish = false) })
        assertEquals(listOf(files[1]), files.filter { MugiTestBuilds.isOwnFile(it, spanish = true) })
    }
}
