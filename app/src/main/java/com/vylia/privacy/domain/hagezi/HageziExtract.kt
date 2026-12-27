package com.vylia.privacy.domain.hagezi

import com.vylia.privacy.domain.shield.DomainName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Ce que le Bouclier peut bloquer en option, tiré des listes HaGeZi (`hagezi_extract.json`, produit par
 * tools/update_hagezi_extract.py), chaque partie désactivée d'office :
 *  - [brands] : la télémétrie des constructeurs, un extrait prudent sans mises à jour, comptes, boutiques ni
 *    publicités ; seule la marque du téléphone est proposée (Gérer › Préinstallées) ;
 *  - [apps] : le pistage intégré de quelques apps, proposé quand l'une d'elles est installée (Filtrer) ;
 *  - [doh] : les serveurs de DNS chiffré par lesquels une app contourne le Bouclier (Filtrer).
 */
@Serializable
data class HageziExtract(
    val source: String = "",
    val license: String = "",
    val version: String = "",
    val brands: List<Brand> = emptyList(),
    val apps: List<App> = emptyList(),
    val doh: List<String> = emptyList(),
) {
    @Serializable
    data class Brand(val id: String, val name: String, val manufacturers: List<String>, val domains: List<String>)

    @Serializable
    data class App(val id: String, val name: String, val packages: List<String>, val domains: List<String>)

    /** Nombre de domaines, toutes parties confondues. */
    val size: Int get() = brands.sumOf { it.domains.size } + apps.sumOf { it.domains.size } + doh.size

    /** La marque du téléphone, d'après `Build.MANUFACTURER` puis `Build.BRAND` ; `null` si aucune liste ne la couvre. */
    fun brandFor(manufacturer: String?, brand: String?): Brand? {
        val names = listOfNotNull(manufacturer, brand).map { it.trim().lowercase() }
        return names.firstNotNullOfOrNull { name -> brands.firstOrNull { name in it.manufacturers } }
    }

    /** Les apps dont au moins un paquet est installé. */
    fun appsAmong(installed: (String) -> Boolean): List<App> = apps.filter { app -> app.packages.any(installed) }

    /**
     * Serveurs DNS chiffrés à bloquer, sauf ceux qui servent le DNS privé réglé sur le téléphone : le bloquer
     * couperait toute résolution de noms.
     */
    fun dohExcept(privateDnsHost: String?): List<String> {
        val host = privateDnsHost?.trim()?.lowercase()?.trimEnd('.')?.takeIf { it.isNotEmpty() } ?: return doh
        return doh.filterNot { host == it || host.endsWith(".$it") }
    }

    companion object {
        const val MAX_BYTES = 1024 * 1024
        /** Au-delà, ce n'est plus un extrait prudent : le fichier est refusé. */
        private const val MAX_DOMAINS_PER_ENTRY = 1_000
        private const val MAX_DOH = 10_000
        private val json = Json { ignoreUnknownKeys = true }

        private fun clean(domains: List<String>) = domains.map { it.lowercase() }.filter(DomainName::isValid).distinct()

        /** Lit et vérifie le fichier : marques et apps identifiées, domaines valides, tailles plausibles. */
        fun parse(text: String): HageziExtract {
            val raw = json.decodeFromString<HageziExtract>(text.removePrefix("\uFEFF"))
            require(raw.brands.isNotEmpty()) { "aucune marque" }
            require(raw.doh.size <= MAX_DOH) { "doh : trop de domaines" }
            val brands = raw.brands.map { brand ->
                require(brand.id.isNotBlank() && brand.name.isNotBlank() && brand.manufacturers.isNotEmpty()) { "marque incomplète" }
                require(brand.domains.size <= MAX_DOMAINS_PER_ENTRY) { "${brand.id} : trop de domaines" }
                brand.copy(manufacturers = brand.manufacturers.map { it.lowercase() }, domains = clean(brand.domains))
            }
            val apps = raw.apps.map { app ->
                require(app.id.isNotBlank() && app.name.isNotBlank() && app.packages.isNotEmpty()) { "app incomplète" }
                require(app.domains.size <= MAX_DOMAINS_PER_ENTRY) { "${app.id} : trop de domaines" }
                app.copy(domains = clean(app.domains))
            }
            return raw.copy(brands = brands, apps = apps, doh = clean(raw.doh))
        }
    }
}
