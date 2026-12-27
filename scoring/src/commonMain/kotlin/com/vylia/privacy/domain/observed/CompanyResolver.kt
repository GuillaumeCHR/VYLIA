package com.vylia.privacy.domain.observed

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** Domaine rattaché à une entreprise de pistage. [category] : catégorie au sens d'Exodus, `null` si inconnue. */
data class TrackerMatch(val company: String, val category: String?, val source: Source) {
    enum class Source { EXODUS, COMPANIESDB, APPLE }
}

/**
 * Domaine contacté → entreprise de pistage, ou `null` si rien ne le désigne comme tel.
 *
 * Ordre : signatures réseau d'Exodus (ODbL), puis AdGuard companiesdb (CC BY-SA, téléchargée par l'appareil), puis le
 * classement d'Apple (`domainType` = 1) seul, au poids par défaut. Le propriétaire donné par Apple (`domainOwner`)
 * nomme l'entreprise quand il existe : deux domaines d'une même entreprise ne comptent qu'une fois.
 */
class CompanyResolver(
    private val exodus: Map<String, ExodusTracker> = emptyMap(),
    private val companies: CompaniesDb? = null,
    private val companiesdbCategories: Map<String, String> = emptyMap(),
) {
    data class ExodusTracker(val name: String, val categories: List<String>)

    fun resolve(domain: String, owner: String?, domainType: Int?): TrackerMatch? {
        lookup(exodus, domain)?.let { tracker ->
            return TrackerMatch(owner ?: tracker.name, tracker.categories.firstOrNull(), TrackerMatch.Source.EXODUS)
        }
        companies?.let { db ->
            lookup(db.trackerDomains, domain)?.let { trackerId ->
                val tracker = db.trackers[trackerId]
                val category = tracker?.category?.let(companiesdbCategories::get)
                if (category != null || domainType == TRACKING_DOMAIN) {
                    return TrackerMatch(owner ?: tracker?.company ?: trackerId, category, TrackerMatch.Source.COMPANIESDB)
                }
            }
        }
        if (domainType == TRACKING_DOMAIN) return TrackerMatch(owner ?: registrableDomain(domain), null, TrackerMatch.Source.APPLE)
        return null
    }

    companion object {
        const val TRACKING_DOMAIN = 1

        /** Le domaine ou l'un de ses parents, au plus près. */
        fun <T> lookup(table: Map<String, T>, domain: String): T? {
            var current = domain
            while (true) {
                table[current]?.let { return it }
                val dot = current.indexOf('.')
                if (dot < 0 || dot == current.lastIndex) return null
                current = current.substring(dot + 1)
            }
        }

        private val TWO_LEVEL_SUFFIXES = setOf("co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au", "co.jp", "ne.jp", "co.nz", "com.br", "com.cn", "com.tr", "co.in", "co.kr", "com.mx", "co.za")

        /** `a.b.example.co.uk` → `example.co.uk` ; approximatif, sans la liste complète des suffixes publics. */
        fun registrableDomain(domain: String): String {
            val labels = domain.split('.')
            if (labels.size <= 2) return domain
            val lastTwo = labels.takeLast(2).joinToString(".")
            return if (lastTwo in TWO_LEVEL_SUFFIXES) labels.takeLast(3).joinToString(".") else lastTwo
        }

        /**
         * `network_signature` d'Exodus (`exodus_trackers.json` de l'app) : des alternatives de domaines écrites en regex
         * (`appsflyer\.com|onelink\.me`). Seules les alternatives littérales sont gardées.
         */
        fun exodusFromJson(text: String): Map<String, ExodusTracker> {
            val trackers = Json.parseToJsonElement(text).jsonObject["trackers"]?.jsonObject ?: return emptyMap()
            val table = HashMap<String, ExodusTracker>()
            for (value in trackers.values) {
                val obj = value as? JsonObject ?: continue
                val name = (obj["name"] as? JsonPrimitive)?.contentOrNull ?: continue
                val categories = obj["categories"]?.jsonArray?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                val signature = (obj["network_signature"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                for (alternative in signature.split('|')) {
                    val domain = alternative.replace("\\.", ".").replace("\\-", "-").lowercase()
                    if (domain.isEmpty() || domain.any { it !in DOMAIN_CHARS }) continue
                    if (domain !in table) table[domain] = ExodusTracker(name, categories)
                }
            }
            return table
        }

        private val DOMAIN_CHARS = ('a'..'z').toSet() + ('0'..'9') + setOf('.', '-', '_')
    }
}

/** `dist/trackers.json` d'AdGuard companiesdb : domaines → traqueur → catégorie et entreprise. */
class CompaniesDb(val trackers: Map<String, Tracker>, val trackerDomains: Map<String, String>) {
    data class Tracker(val name: String, val category: String?, val company: String?)

    companion object {
        fun parse(text: String): CompaniesDb {
            val root = Json.parseToJsonElement(text).jsonObject
            val categories = root["categories"]?.jsonObject.orEmpty().mapValues { (it.value as? JsonPrimitive)?.contentOrNull }
            val trackers = root["trackers"]?.jsonObject.orEmpty().mapValues { (_, value) ->
                val obj = value.jsonObject
                fun field(key: String) = (obj[key] as? JsonPrimitive)?.contentOrNull
                Tracker(field("name") ?: "", field("categoryId")?.let(categories::get), field("companyId"))
            }
            val domains = root["trackerDomains"]?.jsonObject.orEmpty().mapNotNull { (domain, id) ->
                (id as? JsonPrimitive)?.contentOrNull?.let { domain.lowercase() to it }
            }.toMap()
            return CompaniesDb(trackers, domains)
        }
    }
}
