package com.vylia.privacy.data.trackers

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Position, dans une archive ZIP, des données des entrées rangées sans compression. [java.util.zip.ZipFile] ne la donne
 * pas, or elle permet de mapper un DEX directement dans l'APK, sans le copier.
 *
 * Toute structure inattendue (archive abîmée, ZIP64) donne une table vide ou incomplète : l'appelant relit alors
 * l'entrée par [java.util.zip.ZipFile].
 */
internal object StoredZipEntries {

    private const val END_SIZE = 22
    private const val END_SIGNATURE = 0x06054b50
    private const val MAX_COMMENT = 0xFFFF
    private const val CENTRAL_SIZE = 46
    private const val CENTRAL_SIGNATURE = 0x02014b50
    private const val LOCAL_SIZE = 30
    private const val LOCAL_SIGNATURE = 0x04034b50

    fun dataOffsets(channel: FileChannel): Map<String, Long> {
        val offsets = HashMap<String, Long>()
        val directory = centralDirectory(channel) ?: return offsets
        var position = 0
        while (position + CENTRAL_SIZE <= directory.limit() && directory.getInt(position) == CENTRAL_SIGNATURE) {
            val method = directory.unsignedShort(position + 10)
            val size = directory.unsignedInt(position + 24)
            val nameLength = directory.unsignedShort(position + 28)
            val end = position + CENTRAL_SIZE + nameLength +
                directory.unsignedShort(position + 30) + directory.unsignedShort(position + 32)
            if (end > directory.limit()) break
            if (method == 0) {
                val name = ByteArray(nameLength) { directory.get(position + CENTRAL_SIZE + it) }.decodeToString()
                dataOffset(channel, directory.unsignedInt(position + 42), size)?.let { offsets[name] = it }
            }
            position = end
        }
        return offsets
    }

    /** L'en-tête local a ses propres longueurs de nom et de complément (alignement) : il faut le lire. */
    private fun dataOffset(channel: FileChannel, headerOffset: Long, size: Long): Long? {
        val header = channel.readAt(headerOffset, LOCAL_SIZE) ?: return null
        if (header.getInt(0) != LOCAL_SIGNATURE) return null
        val offset = headerOffset + LOCAL_SIZE + header.unsignedShort(26) + header.unsignedShort(28)
        return offset.takeIf { it + size <= channel.size() }
    }

    private fun centralDirectory(channel: FileChannel): ByteBuffer? {
        val tailSize = minOf(channel.size(), (END_SIZE + MAX_COMMENT).toLong()).toInt()
        val tail = channel.readAt(channel.size() - tailSize, tailSize) ?: return null
        val end = (tailSize - END_SIZE downTo 0).firstOrNull {
            tail.getInt(it) == END_SIGNATURE && it + END_SIZE + tail.unsignedShort(it + 20) == tailSize
        } ?: return null
        val size = tail.unsignedInt(end + 12)
        val offset = tail.unsignedInt(end + 16)
        if (offset + size > channel.size() || size > Int.MAX_VALUE) return null
        return channel.map(FileChannel.MapMode.READ_ONLY, offset, size).order(ByteOrder.LITTLE_ENDIAN)
    }

    private fun FileChannel.readAt(offset: Long, size: Int): ByteBuffer? {
        if (offset < 0 || offset + size > size()) return null
        val buffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        while (buffer.hasRemaining()) if (read(buffer, offset + buffer.position()) < 0) return null
        return buffer
    }

    private fun ByteBuffer.unsignedShort(index: Int): Int = getShort(index).toInt() and 0xFFFF
    private fun ByteBuffer.unsignedInt(index: Int): Long = getInt(index).toLong() and 0xFFFFFFFFL
}
