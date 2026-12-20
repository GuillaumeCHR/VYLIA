package com.vylia.privacy.data.trackers

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoredZipEntriesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val first = ByteArray(5000) { (it * 7).toByte() }
    private val second = ByteArray(300) { (it * 3).toByte() }

    private fun archive(comment: String? = null): File = folder.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            fun stored(name: String, data: ByteArray, padding: Int) {
                zip.putNextEntry(
                    ZipEntry(name).apply {
                        method = ZipEntry.STORED
                        size = data.size.toLong()
                        crc = CRC32().apply { update(data) }.value
                        if (padding > 0) extra = byteArrayOf(0x35, 0xD9.toByte(), padding.toByte(), 0) + ByteArray(padding)
                    },
                )
                zip.write(data)
                zip.closeEntry()
            }
            stored("classes.dex", first, padding = 13)
            zip.putNextEntry(ZipEntry("classes2.dex"))
            zip.write(first)
            zip.closeEntry()
            stored("classes3.dex", second, padding = 0)
            comment?.let(zip::setComment)
        }
    }

    private fun offsets(file: File) = RandomAccessFile(file, "r").use { StoredZipEntries.dataOffsets(it.channel) }

    @Test
    fun `situe les entrees non compressees et ignore les autres`() {
        for (file in listOf(archive(), archive(comment = "fin"))) {
            val offsets = offsets(file)
            assertEquals(setOf("classes.dex", "classes3.dex"), offsets.keys)
            val bytes = file.readBytes()
            for ((name, data) in listOf("classes.dex" to first, "classes3.dex" to second)) {
                val start = offsets.getValue(name).toInt()
                assertArrayEquals(name, data, bytes.copyOfRange(start, start + data.size))
            }
        }
    }

    @Test
    fun `fichier vide, tronque ou quelconque - table vide`() {
        val truncated = folder.newFile().apply { writeBytes(archive().readBytes().dropLast(30).toByteArray()) }
        for (file in listOf(folder.newFile(), truncated, folder.newFile().apply { writeBytes(first) })) {
            assertTrue(offsets(file).isEmpty())
        }
    }
}
