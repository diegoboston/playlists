package com.playlists.app.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NumaOutputTest {
    @Test fun sendsOneCommonChannelProgramChange() {
        for (slot in 1..99) {
            assertArrayEquals(byteArrayOf(-49, (slot - 1).toByte()), numaChange(slot))
        }
    }

    @Test fun rejectsOutOfRangeSlots() {
        for (slot in listOf(-1, 0, 100, 128)) {
            assertThrows(IllegalArgumentException::class.java) { numaChange(slot) }
        }
    }
}
