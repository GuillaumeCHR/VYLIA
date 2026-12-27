package com.vylia.privacy.domain.databases

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Bases publiées dans le dépôt VYLIA : la copie téléchargée l'emporte sur celle livrée avec l'app. Après une mise à jour
 * de l'app, une copie téléchargée avant elle masquerait les données, plus récentes, de la nouvelle version.
 *
 * À chaque installation (nouvelle date d'installation), on compare l'empreinte de chaque fichier livré à celle relevée
 * la fois précédente. S'il a changé, ou si rien n'a été relevé (première version avec ce contrôle), la copie
 * téléchargée est supprimée et l'état de la base est oublié : la prochaine mise à jour des bases retélécharge la
 * version du dépôt, sans requête conditionnelle qui répondrait « inchangé ». Si le fichier livré n'a pas changé, la
 * copie téléchargée, au moins aussi récente, est gardée.
 */
class BundledRefresh(
    private val record: File,
    private val downloadedDir: File,
    private val metaStore: DatabaseMetaStore,
    private val bundled: (asset: String) -> ByteArray,
) {
    /** [sourceId] : identifiant de la base dans [DatabaseUpdater] ; [downloaded] : nom du fichier téléchargé. */
    data class Entry(val sourceId: String, val asset: String, val downloaded: String)

    @Serializable
    private data class Record(val installed: Long = 0, val assets: Map<String, String> = emptyMap())

    /** Renvoie les bases dont la copie téléchargée a été retirée. */
    fun run(installed: Long, entries: List<Entry>): List<String> {
        val previous = read()
        if (previous != null && previous.installed == installed) return emptyList()
        val hashes = entries.associate { it.asset to sha256(bundled(it.asset)) }
        val dropped = entries.filter { entry ->
            val file = File(downloadedDir, entry.downloaded)
            previous?.assets?.get(entry.asset) != hashes.getValue(entry.asset) && file.exists() && file.delete()
        }.map { it.sourceId }
        if (dropped.isNotEmpty()) metaStore.save(metaStore.load() - dropped.toSet())
        write(Record(installed, hashes))
        return dropped
    }

    private fun read(): Record? = try {
        if (record.exists()) json.decodeFromString<Record>(record.readText()) else null
    } catch (_: Exception) {
        null
    }

    private fun write(value: Record) {
        val tmp = File(record.parentFile, "${record.name}.tmp")
        tmp.writeText(json.encodeToString(value))
        if (!tmp.renameTo(record)) tmp.delete()
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
