package com.vylia.privacy.data.trackers

import com.vylia.privacy.domain.model.InstalledApp
import com.vylia.privacy.domain.model.Tracker
import com.vylia.privacy.domain.repository.TrackerAnalyzer
import com.vylia.privacy.domain.repository.TrackerSignatureRepository
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Méthode Exodus, exécutée localement : on liste les classes de chaque `classes*.dex` des APK
 * de l'app (base + splits), puis on y cherche les signatures de code des traqueurs.
 *
 * Un DEX rangé sans compression est mappé directement dans l'APK : seules les pages utiles sont lues. Un DEX compressé
 * est décompressé dans un tampon réutilisé d'un DEX à l'autre ; au-delà de [MAX_IN_MEMORY], il passe par un fichier
 * temporaire mappé, pour ménager le tas Java (plusieurs apps sont lues en parallèle). Les noms de classes sont passés
 * au [TrackerMatcher] au fil de l'eau, sans être accumulés.
 */
class DexTrackerAnalyzer(
    private val signatureRepository: TrackerSignatureRepository,
    private val cache: TrackerScanCache,
    private val tempDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TrackerAnalyzer {

    override suspend fun isAvailable(): Boolean = signatureRepository.getSignatures().isNotEmpty()

    override suspend fun findTrackers(app: InstalledApp): List<Tracker> {
        val matcher = signatureRepository.getMatcher()
        cache.get(app, matcher.version)?.let { return matcher.trackersById(it) }

        val trackers = withContext(ioDispatcher) { scan(app.apkPaths, matcher) }
        cache.put(app, matcher.version, trackers.map { it.id })
        return trackers
    }

    private suspend fun scan(apkPaths: List<String>, matcher: TrackerMatcher): List<Tracker> {
        val scan = matcher.newScan()
        var inflated = ByteArray(0)
        for (path in apkPaths) {
            RandomAccessFile(path, "r").use { apk ->
                ZipFile(path).use { zip ->
                    val storedOffsets by lazy(LazyThreadSafetyMode.NONE) { StoredZipEntries.dataOffsets(apk.channel) }
                    for (entry in zip.entries()) {
                        if (!isDexEntry(entry.name)) continue
                        currentCoroutineContext().ensureActive()
                        val storedOffset = if (entry.method == ZipEntry.STORED) storedOffsets[entry.name] else null
                        val dex = when {
                            storedOffset != null -> apk.channel.map(FileChannel.MapMode.READ_ONLY, storedOffset, entry.size)
                            entry.size in 0..MAX_IN_MEMORY -> {
                                if (inflated.size < entry.size) inflated = ByteArray(entry.size.toInt())
                                ByteBuffer.wrap(inflated, 0, zip.readInto(entry, inflated))
                            }
                            else -> zip.mapThroughTempFile(entry)
                        }
                        DexClassNameReader.forEachClassName(dex, scan::accept)
                    }
                }
            }
        }
        return scan.result()
    }

    /** Décompresse [entry] au début de [target] et rend le nombre d'octets écrits. */
    private fun ZipFile.readInto(entry: ZipEntry, target: ByteArray): Int = getInputStream(entry).use { input ->
        val size = entry.size.toInt()
        var length = 0
        while (length < size) {
            val read = input.read(target, length, size - length)
            if (read < 0) break
            length += read
        }
        length
    }

    /** Le fichier peut être supprimé aussitôt : la projection en mémoire le garde lisible. */
    private fun ZipFile.mapThroughTempFile(entry: ZipEntry): ByteBuffer {
        val tmp = File.createTempFile("dex", ".tmp", tempDir)
        try {
            getInputStream(entry).use { input -> tmp.outputStream().use { input.copyTo(it, COPY_BUFFER) } }
            return RandomAccessFile(tmp, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
        } finally {
            tmp.delete()
        }
    }

    internal companion object {
        /**
         * `classes.dex`, `classes2.dex`… Comparaison simple plutôt qu'une expression : elle est faite pour chaque
         * fichier de chaque APK, soit des centaines de milliers par analyse, et l'expression coûtait un dixième du
         * processeur de l'analyse.
         */
        fun isDexEntry(name: String): Boolean {
            if (!name.startsWith("classes") || !name.endsWith(".dex")) return false
            for (i in 7 until name.length - 4) if (name[i] !in '0'..'9') return false
            return name.length >= 11
        }
        private const val MAX_IN_MEMORY = 16L * 1024 * 1024
        private const val COPY_BUFFER = 64 * 1024
    }
}
