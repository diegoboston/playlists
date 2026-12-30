package com.playlists.app.util

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.playlists.app.R
import java.io.Closeable

// The Numa Compact 2x receives whole-program changes on COMMON (channel 16).
internal fun numaChange(program: Int): ByteArray {
    require(program in 1..99)
    return byteArrayOf(0xCF.toByte(), (program - 1).toByte())
}

// Owned by the Play screen. Only the latest tap matters while USB is opening.
internal class NumaOutput(private val context: Context) : Closeable {
    private val manager = context.getSystemService(MidiManager::class.java)
    private var device: MidiDevice? = null
    private var port: MidiInputPort? = null
    private var opening: Int? = null
    private var generation = 0
    private var pending: (() -> Unit)? = null

    @Suppress("DEPRECATION") // MIDI 1.0 byte streams, including Android 8–12.
    fun send(program: Int, sent: () -> Unit) {
        val outputs = manager?.devices.orEmpty().filter {
            it.type == MidiDeviceInfo.TYPE_USB && it.inputPortCount > 0
        }
        val target = outputs.filter {
            listOf(MidiDeviceInfo.PROPERTY_NAME, MidiDeviceInfo.PROPERTY_PRODUCT).any { key ->
                it.properties.getString(key).orEmpty().contains("Numa", ignoreCase = true)
            }
        }.singleOrNull() ?: outputs.singleOrNull()
        if (target == null) {
            close()
            Toast.makeText(context, R.string.numa_missing, Toast.LENGTH_SHORT).show()
            return
        }
        if (target.id != (device?.info?.id ?: opening)) close()
        pending = {
            val bytes = numaChange(program)
            runCatching { checkNotNull(port).send(bytes, 0, bytes.size) }
                .onSuccess { sent() }
                .onFailure { failed() }
        }
        if (port != null) {
            flushPending()
        } else if (opening == null) {
            opening = target.id
            val token = generation
            runCatching {
                checkNotNull(manager).openDevice(target, { opened ->
                    if (token != generation) {
                        runCatching { opened?.close() }
                    } else {
                        opening = null
                        device = opened
                        port = runCatching { opened?.openInputPort(0) }.getOrNull()
                        if (port == null) failed() else flushPending()
                    }
                }, Handler(Looper.getMainLooper()))
            }.onFailure { failed() }
        }
    }

    private fun flushPending() {
        val action = pending
        pending = null
        action?.invoke()
    }

    private fun failed() {
        close()
        Toast.makeText(context, R.string.numa_failed, Toast.LENGTH_SHORT).show()
    }

    override fun close() {
        generation++
        opening = null
        pending = null
        runCatching { port?.close() }
        runCatching { device?.close() }
        port = null
        device = null
    }
}
