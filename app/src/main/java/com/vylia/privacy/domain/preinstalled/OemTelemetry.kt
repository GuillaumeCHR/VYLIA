package com.vylia.privacy.domain.preinstalled

import com.vylia.privacy.domain.shield.DomainName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Télémétrie des constructeurs que le Bouclier peut bloquer (`oem_telemetry.json`, produit par
 * tools/update_oem_telemetry.py) : un extrait prudent des listes « native » de HaGeZi, sans mises à jour, comptes,
 * boutiques ni publicités. Une marque par fabricant ; seule celle du téléphone est proposée.
 */
@Serializable
data class OemTelemetry(
    val source: String = "",
    val license: String = "",
    val version: String = "",
    val brands: List<Brand> = emptyList(),
) {
    @Serializable
    data class Brand(val id: String, val name: String, val manufacturers: List<String>, val domains: List<String>)

    /** Nombre de domaines, toutes marques confondues. */
    val size: Int get() = brands.sumOf { it.domains.size }

    /** La marque du téléphone, d'après `Build.MANUFACTURER` puis `Build.BRAND` ; `null` si aucune liste ne la couvre. */
    fun brandFor(manufacturer: String?, brand: String?): Brand? {
        val names = listOfNotNull(manufacturer, brand).map { it.trim().lowercase() }
        return names.firstNotNullOfOrNull { name -> brands.firstOrNull { name in it.manufacturers } }
    }

    companion object {
        const val MAX_BYTES = 512 * 1024
        /** Au-delà, ce n'est plus un extrait prudent : le fichier est refusé. */
        private const val MAX_DOMAINS_PER_BRAND = 1_000
        private val json = Json { ignoreUnknownKeys = true }

        /** Lit et vérifie le fichier : marques identifiées, domaines valides, taille plausible. */
        fun parse(text: String): OemTelemetry {
            val raw = json.decodeFromString<OemTelemetry>(text.removePrefix("\uFEFF"))
            require(raw.brands.isNotEmpty()) { "aucune marque" }
            val brands = raw.brands.map { brand ->
                require(brand.id.isNotBlank() && brand.name.isNotBlank() && brand.manufacturers.isNotEmpty()) { "marque incomplète" }
                require(brand.domains.size <= MAX_DOMAINS_PER_BRAND) { "${brand.id} : trop de domaines" }
                brand.copy(
                    manufacturers = brand.manufacturers.map { it.lowercase() },
                    domains = brand.domains.map { it.lowercase() }.filter(DomainName::isValid).distinct(),
                )
            }
            return raw.copy(brands = brands)
        }
    }
}
