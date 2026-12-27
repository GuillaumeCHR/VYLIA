package com.vylia.privacy.domain.observed

import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** Un import de rapport : sa période et son bilan. Le fichier brut, lui, n'est pas gardé. */
data class ImportRecord(val period: Period, val stats: ImportStats)

/** Une ressource utilisée par une app, tous imports confondus. */
data class AccessSummary(val resource: String, val keys: Set<String>, val firstSeen: Instant, val lastSeen: Instant, val days: Set<String>) {
    val count: Int get() = keys.size
}

/** Un domaine contacté par une app, tous imports confondus. */
data class DomainSummary(
    val domain: String,
    val domainType: Int?,
    val domainOwner: String?,
    val firstSeen: Instant,
    val lastSeen: Instant,
    /** Connexions du rapport le plus récent qui le mentionne : les périodes se chevauchent, on n'additionne pas. */
    val hits: Int,
    val days: Set<String>,
)

/** Couverture d'une note : sur combien de jours de rapport, et de jours d'activité de l'app, elle repose. */
data class Coverage(val reportDays: Int, val activeDays: Int, val imports: Int) {
    fun sufficient(minReportDays: Int, minActiveDays: Int): Boolean = reportDays >= minReportDays && activeDays >= minActiveDays
}

/** Ce que les rapports montrent d'une app sur la fenêtre retenue. */
data class AppObservations(
    val bundleId: String,
    val accesses: List<AccessSummary>,
    val domains: List<DomainSummary>,
    val coverage: Coverage,
    /** Navigateur : ses domaines ne sont jamais conservés, ils révéleraient les sites visités. */
    val browser: Boolean,
)

/**
 * Tous les rapports importés, fusionnés : accès dédoublonnés, domaines regroupés, jours d'activité. Immuable : chaque
 * import rend un nouvel état.
 *
 * Ne garde rien de ce qui révélerait la navigation : les connexions déclenchées par une page web sont écartées, et
 * aucun domaine n'est conservé pour un navigateur.
 */
data class ObservationStore(
    val imports: List<ImportRecord> = emptyList(),
    val accesses: Map<String, Map<String, AccessSummary>> = emptyMap(),
    val domains: Map<String, Map<String, DomainSummary>> = emptyMap(),
    val activeDays: Map<String, Set<String>> = emptyMap(),
) {
    val bundleIds: Set<String> get() = activeDays.keys

    /** [isBrowser] : identifiant de bundle → navigateur (table des apps, ou choix de l'utilisateur). */
    fun merge(report: ParsedReport, isBrowser: (String) -> Boolean): ObservationStore {
        val period = report.period ?: return copy(imports = imports + ImportRecord(Period(Instant.DISTANT_PAST, Instant.DISTANT_PAST), report.stats))
        val newAccesses = accesses.mapValues { it.value.toMutableMap() }.toMutableMap()
        val newDomains = domains.mapValues { it.value.toMutableMap() }.toMutableMap()
        val days = activeDays.mapValues { it.value.toMutableSet() }.toMutableMap()

        for (access in report.accesses) {
            val byResource = newAccesses.getOrPut(access.bundleId) { mutableMapOf() }
            val previous = byResource[access.resource]
            byResource[access.resource] = if (previous == null) {
                AccessSummary(access.resource, setOf(access.key), access.at, access.at, access.days)
            } else {
                previous.copy(
                    keys = previous.keys + access.key,
                    firstSeen = minOf(previous.firstSeen, access.at),
                    lastSeen = maxOf(previous.lastSeen, access.at),
                    days = previous.days + access.days,
                )
            }
            days.getOrPut(access.bundleId) { mutableSetOf() } += access.days
        }

        for (record in report.network) {
            days.getOrPut(record.bundleId) { mutableSetOf() } += record.days
            if (record.webInitiated || isBrowser(record.bundleId)) continue
            val byDomain = newDomains.getOrPut(record.bundleId) { mutableMapOf() }
            val previous = byDomain[record.domain]
            val first = record.first ?: record.last
            byDomain[record.domain] = if (previous == null) {
                DomainSummary(record.domain, record.domainType, record.domainOwner, first, record.last, record.hits, record.days)
            } else {
                val newer = record.last >= previous.lastSeen
                previous.copy(
                    domainType = (if (newer) record.domainType else null) ?: previous.domainType,
                    domainOwner = (if (newer) record.domainOwner else null) ?: previous.domainOwner,
                    firstSeen = minOf(previous.firstSeen, first),
                    lastSeen = maxOf(previous.lastSeen, record.last),
                    hits = if (newer) record.hits else previous.hits,
                    days = previous.days + record.days,
                )
            }
        }
        return ObservationStore(imports + ImportRecord(period, report.stats), newAccesses, newDomains, days)
    }

    /** Fin du rapport le plus récent : la fenêtre glissante se compte à partir de là. */
    val latestEnd: Instant? get() = imports.map { it.period.end }.filter { it != Instant.DISTANT_PAST }.maxOrNull()

    /** Observations des [windowDays] derniers jours de rapport, pour chaque app vue dans la fenêtre. */
    fun observations(windowDays: Int, isBrowser: (String) -> Boolean): List<AppObservations> {
        val end = latestEnd ?: return emptyList()
        val from = end - windowDays.days
        val periods = imports.map { it.period }.filter { it.end > from && it.start != Instant.DISTANT_PAST }
        val reportDays = coveredDays(periods.map { Period(maxOf(it.start, from), it.end) })
        val fromDay = from.toString().substring(0, 10)
        return bundleIds.mapNotNull { bundle ->
            val appAccesses = accesses[bundle].orEmpty().values.filter { it.lastSeen > from }
            val appDomains = domains[bundle].orEmpty().values.filter { it.lastSeen > from }
            val appDays = activeDays[bundle].orEmpty().filter { it >= fromDay }
            if (appDays.isEmpty() && appAccesses.isEmpty() && appDomains.isEmpty()) return@mapNotNull null
            AppObservations(bundle, appAccesses, appDomains, Coverage(reportDays, appDays.size, periods.size), isBrowser(bundle))
        }.sortedBy { it.bundleId }
    }

    private companion object {
        /** Durée totale couverte par des périodes qui peuvent se chevaucher, en jours entamés. */
        fun coveredDays(periods: List<Period>): Int {
            var total = kotlin.time.Duration.ZERO
            var current: Period? = null
            for (p in periods.sortedBy { it.start }) {
                val c = current
                current = when {
                    c == null -> p
                    p.start <= c.end -> Period(c.start, maxOf(c.end, p.end))
                    else -> { total += c.end - c.start; p }
                }
            }
            current?.let { total += it.end - it.start }
            val days = total.inWholeDays.toInt()
            return if (total > days.days) days + 1 else days
        }
    }
}
