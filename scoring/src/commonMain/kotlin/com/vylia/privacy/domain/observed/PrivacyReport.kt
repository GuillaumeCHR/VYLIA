package com.vylia.privacy.domain.observed

import kotlin.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Rapport de confidentialité des apps d'iOS (Réglages › Confidentialité et sécurité), exporté en NDJSON : une ligne
 * JSON par accès ou par connexion. Format : https://developer.apple.com/documentation/network/inspecting-app-activity-data
 *
 * Ce que le rapport ne dit pas, et que VYLIA ne doit jamais laisser croire : une app non utilisée n'y figure pas, une
 * absence ne prouve rien, ni le calendrier, ni la santé, ni le Bluetooth, ni le type de localisation n'y sont, et un
 * domaine contacté ne prouve pas un pistage.
 */
data class ParsedReport(
    val accesses: List<AccessInterval>,
    val network: List<NetworkRecord>,
    /** Premier et dernier horodatage lus ; `null` pour un rapport sans ligne exploitable. */
    val period: Period?,
    val stats: ImportStats,
)

data class Period(val start: Instant, val end: Instant)

/** Bilan de l'import, affiché à l'utilisateur. */
data class ImportStats(
    val lines: Int = 0,
    val accessLines: Int = 0,
    val networkLines: Int = 0,
    /** JSON illisible, ou ligne qui n'est pas un objet. */
    val invalidLines: Int = 0,
    /** Ligne ignorée faute d'un champ indispensable (app, ressource ou domaine). */
    val missingFields: Int = 0,
    /** Types de ligne inconnus (une version future du format), par type. */
    val unknownTypes: Map<String, Int> = emptyMap(),
    /** Ressources hors de [KNOWN_RESOURCES] : gardées, mais sans poids dans la note. */
    val unknownResources: Map<String, Int> = emptyMap(),
    /** Accès dont le début ou la fin manque : ils comptent quand même. */
    val incompletePairs: Int = 0,
)

/** Un accès d'une app à une ressource, reconstitué à partir de ses lignes `intervalBegin` et `intervalEnd`. */
data class AccessInterval(
    val bundleId: String,
    val resource: String,
    val begin: Instant?,
    val end: Instant?,
    /** Identifiant de l'accès dans le rapport ; sert à dédoublonner entre deux imports. */
    val id: String?,
    /** Jours (date locale du rapport, AAAA-MM-JJ) où l'accès a eu lieu. */
    val days: Set<String>,
) {
    val key: String get() = id ?: "$bundleId|$resource|$begin|$end"
    val at: Instant get() = begin ?: end!!
}

/**
 * Connexions d'une app à un domaine sur la période du rapport. Le `context` (page web à l'origin d'une connexion) n'est
 * jamais conservé : il peut révéler les sites visités. Seul compte le fait qu'il y en avait un.
 */
data class NetworkRecord(
    val bundleId: String,
    val domain: String,
    /** Classement d'Apple, non documenté ; observé : 1 = domaine pouvant suivre l'utilisateur, 2 = autre. */
    val domainType: Int?,
    val domainOwner: String?,
    /** Déclenchée par une page web (navigateur, vue web) et non par l'app elle-même. */
    val webInitiated: Boolean,
    /** Nombre de connexions sur la période du rapport : jamais additionné d'un rapport à l'autre. */
    val hits: Int,
    val first: Instant?,
    val last: Instant,
    val days: Set<String>,
)

/** Lecture en flux : le fichier n'est jamais chargé en entier, et une ligne fautive n'arrête pas l'import. */
object PrivacyReportParser {

    val KNOWN_RESOURCES = setOf("camera", "contacts", "location", "mediaLibrary", "microphone", "photos", "screenRecording")

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(lines: Sequence<String>): ParsedReport {
        var stats = ImportStats()
        val unknownTypes = HashMap<String, Int>()
        val unknownResources = HashMap<String, Int>()
        // Accès en cours de reconstitution, par identifiant.
        val open = LinkedHashMap<String, PendingAccess>()
        val unpaired = ArrayList<AccessInterval>()
        val network = ArrayList<NetworkRecord>()
        var start: Instant? = null
        var end: Instant? = null
        fun seen(at: Instant) {
            if (start == null || at < start!!) start = at
            if (end == null || at > end!!) end = at
        }

        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            stats = stats.copy(lines = stats.lines + 1)
            val obj = try {
                json.parseToJsonElement(line).jsonObject
            } catch (_: Exception) {
                stats = stats.copy(invalidLines = stats.invalidLines + 1)
                continue
            }
            when (val type = obj.string("type")) {
                "access" -> {
                    stats = stats.copy(accessLines = stats.accessLines + 1)
                    val bundle = (obj["accessor"] as? JsonObject)?.string("identifier")
                    val resource = obj.string("category")
                    val at = obj.instant("timeStamp")
                    if (bundle == null || resource == null || at == null) {
                        stats = stats.copy(missingFields = stats.missingFields + 1)
                        continue
                    }
                    seen(at)
                    if (resource !in KNOWN_RESOURCES) unknownResources.increment(resource)
                    val day = obj.day("timeStamp")!!
                    val kind = obj.string("kind")
                    val id = obj.string("identifier")
                    if (id == null) {
                        // Sans identifiant, rien à apparier : un accès d'un instant.
                        unpaired += AccessInterval(bundle, resource, at.takeIf { kind != "intervalEnd" }, at.takeIf { kind == "intervalEnd" }, null, setOf(day))
                        continue
                    }
                    val pending = open.getOrPut(id) { PendingAccess(bundle, resource, id) }
                    when (kind) {
                        "intervalEnd" -> pending.end = at
                        else -> pending.begin = at
                    }
                    pending.days += day
                }
                "networkActivity" -> {
                    stats = stats.copy(networkLines = stats.networkLines + 1)
                    val bundle = obj.string("bundleID")
                    val domain = obj.string("domain")?.lowercase()?.trimEnd('.')
                    val last = obj.instant("timeStamp")
                    if (bundle == null || domain.isNullOrEmpty() || last == null) {
                        stats = stats.copy(missingFields = stats.missingFields + 1)
                        continue
                    }
                    val first = obj.instant("firstTimeStamp")
                    seen(last)
                    first?.let(::seen)
                    network += NetworkRecord(
                        bundleId = bundle,
                        domain = domain,
                        domainType = (obj["domainType"] as? JsonPrimitive)?.intOrNull,
                        domainOwner = obj.string("domainOwner")?.takeIf { it.isNotBlank() },
                        webInitiated = obj.string("initiatedType") == "NonAppInitiated" || !obj.string("context").isNullOrBlank(),
                        hits = (obj["hits"] as? JsonPrimitive)?.intOrNull ?: 0,
                        first = first,
                        last = last,
                        days = setOfNotNull(obj.day("firstTimeStamp"), obj.day("timeStamp")),
                    )
                }
                else -> unknownTypes.increment(type ?: "(absent)")
            }
        }

        val accesses = open.values.map { it.toInterval() } + unpaired
        stats = stats.copy(
            unknownTypes = unknownTypes,
            unknownResources = unknownResources,
            incompletePairs = open.values.count { it.begin == null || it.end == null } + unpaired.size,
        )
        return ParsedReport(accesses, network, start?.let { Period(it, end!!) }, stats)
    }

    private fun MutableMap<String, Int>.increment(key: String) { this[key] = (this[key] ?: 0) + 1 }

    private class PendingAccess(val bundle: String, val resource: String, val id: String) {
        var begin: Instant? = null
        var end: Instant? = null
        val days = HashSet<String>()
        fun toInterval() = AccessInterval(bundle, resource, begin, end, id, days)
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.instant(key: String): Instant? = string(key)?.let { runCatching { Instant.parse(it) }.getOrNull() }

    /** Date locale de l'horodatage, telle qu'écrite par le téléphone : le jour vécu par l'utilisateur. */
    private fun JsonObject.day(key: String): String? = string(key)?.takeIf { it.length >= 10 && instant(key) != null }?.substring(0, 10)
}
