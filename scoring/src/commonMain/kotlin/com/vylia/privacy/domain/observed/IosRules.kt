package com.vylia.privacy.domain.observed

import com.vylia.privacy.domain.scoring.Grade
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * Règles de la note iOS (`rules/ios/vylia_rules_ios_v1.json`), tirées des règles Android par
 * `tools/ios/build_ios_rules.py`. Distinctes de `vylia_rules_v3.json` : la note iOS porte sur ce qu'une app a fait,
 * pas sur ce qu'elle peut faire, et les deux ne se comparent pas.
 */
@Serializable
data class IosRules(
    val version: String,
    val scoring: IosScoring,
    @SerialName("access_weights") val accessWeights: Map<String, Int>,
    @SerialName("tracker_rules") val trackerRules: IosTrackerRules,
    val coverage: CoverageRules,
    val categories: Map<String, IosCategory>,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): IosRules = json.decodeFromString(serializer(), text)
    }
}

@Serializable
data class IosScoring(
    val base: Int,
    @SerialName("access_cap") val accessCap: Int,
    @SerialName("tracker_cap") val trackerCap: Int,
    @SerialName("context_multipliers") val contextMultipliers: Map<String, Double>,
    val grades: List<Grade>,
    @SerialName("low_coverage_suffix") val lowCoverageSuffix: String,
)

@Serializable
data class IosTrackerRules(
    @SerialName("category_weights") val categoryWeights: Map<String, Int>,
    @SerialName("default_weight") val defaultWeight: Int,
    /** Catégories d'AdGuard companiesdb qui désignent un pistage, et leur équivalent Exodus ; les autres (CDN, …) non. */
    @SerialName("companiesdb_categories") val companiesdbCategories: Map<String, String> = emptyMap(),
)

@Serializable
data class CoverageRules(
    @SerialName("window_days") val windowDays: Int,
    @SerialName("min_report_days") val minReportDays: Int,
    @SerialName("min_active_days") val minActiveDays: Int,
)

@Serializable
data class IosCategory(
    @SerialName("display_name") val displayName: String = "",
    val allowed: Set<String> = emptySet(),
    val tolerated: Set<String> = emptySet(),
    val forbidden: Set<String> = emptySet(),
    /** Ressource → explication d'un choix de conversion (localisation précise ou approximative). */
    val notes: Map<String, String> = emptyMap(),
)

/** `rules/ios/ios_bundle_map.json` : identifiant de bundle → nom, catégorie VYLIA, paquet Android équivalent. */
@Serializable
data class BundleInfo(
    val name: String,
    val category: String,
    val android: String? = null,
    /** Domaines de l'éditeur : contactés par son app, ils ne sont pas des tiers. */
    @SerialName("publisher_domains") val publisherDomains: Set<String> = emptySet(),
)

object BundleMap {
    private val json = Json { ignoreUnknownKeys = true }
    fun parse(text: String): Map<String, BundleInfo> {
        val apps = json.parseToJsonElement(text).jsonObject["apps"] ?: return emptyMap()
        return json.decodeFromJsonElement(kotlinx.serialization.serializer<Map<String, BundleInfo>>(), apps)
    }
}
