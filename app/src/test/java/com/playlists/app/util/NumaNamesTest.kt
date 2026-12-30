package com.playlists.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NumaNamesTest {
    private fun bank(): ByteArray {
        val data = ByteArray(31220)
        "NC2X Factory Programs v1.00".toByteArray().copyInto(data)
        data[32] = 99
        for (i in 0..98) {
            val start = 33 + 315 * i
            "Sound ${i + 1}".toByteArray().copyInto(data, start)
            data[start + 10] = i.toByte()
        }
        return ByteArray(data.size) { data[it xor 1] }
    }

    @Test fun decodesBothRecordAlignments() {
        assertEquals((1..99).map { "Sound $it" }, readNumaNames(bank().inputStream()))
    }

    @Test fun rejectsIncompleteOrMisnumberedBanks() {
        assertThrows(java.io.EOFException::class.java) { readNumaNames(bank().copyOf(100).inputStream()) }
        val invalid = bank()
        invalid[43 xor 1] = 42
        assertThrows(IllegalArgumentException::class.java) { readNumaNames(invalid.inputStream()) }
    }
}
