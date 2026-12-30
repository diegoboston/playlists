package com.playlists.app.util

import android.content.Context
import android.net.Uri
import java.io.InputStream

// Full Numa Compact 2x Manager v1.00 export. Adjacent bytes are swapped
// across the entire file, including record boundaries.
internal fun readNumaNames(input: InputStream): List<String> {
    val bytes = input.buffered().use { it.readBytesBounded(31_220) }
    fun byte(index: Int) = bytes[index xor 1].toInt() and 255
    fun text(start: Int, size: Int) = (start until start + size)
        .map { byte(it).toChar() }.takeWhile { it != '\u0000' }.joinToString("").trim()

    require(text(0, 32) == "NC2X Factory Programs v1.00" && byte(32) == 99)
    return List(99) { slot ->
        val offset = 33 + slot * 315
        require(byte(offset + 10) == slot)
        text(offset, 10).also { name -> require(name.all { it in ' '..'~' }) }
    }
}

private fun InputStream.readBytesBounded(size: Int): ByteArray {
    val bytes = ByteArray(size)
    java.io.DataInputStream(this).readFully(bytes)
    require(read() == -1)
    return bytes
}

internal object NumaNames {
    private fun prefs(context: Context) = context.getSharedPreferences("numa", Context.MODE_PRIVATE)

    fun load(context: Context): List<String> {
        val labels = prefs(context).getString("names", null) ?: runCatching {
            context.assets.open("numa-names.txt").bufferedReader().use { it.readText() }
        }.getOrNull()
        return labels?.split('\n')?.takeIf { it.size == 99 }.orEmpty()
    }

    fun canRestore(context: Context) = prefs(context).contains("names") &&
        runCatching { context.assets.open("numa-names.txt").use { true } }.getOrDefault(false)

    fun useSnapshot(context: Context): List<String> {
        prefs(context).edit().remove("names").apply()
        return load(context)
    }

    fun importBank(context: Context, uri: Uri): List<String> {
        val input = requireNotNull(context.contentResolver.openInputStream(uri))
        val names = readNumaNames(input)
        prefs(context).edit().putString("names", names.joinToString("\n")).apply()
        return names
    }
}
