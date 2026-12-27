package com.vylia.privacy.domain.observed

import com.vylia.privacy.domain.scoring.Context
import com.vylia.privacy.domain.scoring.ScoreMath
import kotlin.math.min

data class AccessFinding(val resource: String, val context: Context, val count: Int, val penalty: Double, val note: String?)

data class CompanyFinding(val company: String, val category: String?, val domains: Set<String>, val penalty: Int, val source: TrackerMatch.Source)

/** Note iOS d'une app, ou son absence. */
sealed interface IosScore {
    val bundleId: String

    /** Vue dans les rapports, mais sans rien qui permette de la noter (pas encore observée). */
    data class NotObserved(override val bundleId: String) : IosScore

    data class Scored(
        override val bundleId: String,
        val category: String,
        val score: Int,
        /** Lettre, suivie de « ? » quand la couverture est insuffisante. */
        val grade: String,
        val coverage: Coverage,
        val sufficientCoverage: Boolean,
        val accessFindings: List<AccessFinding>,
        val companyFindings: List<CompanyFinding>,
        val accessPenalty: Double,
        val trackerPenalty: Double,
        /** Domaines de l'éditeur de l'app : affichés à part, jamais comptés comme tiers. */
        val publisherDomains: Set<String>,
        /** Domaines contactés sans rapport avec une entreprise de pistage connue. */
        val otherDomains: Set<String>,
        val browser: Boolean,
    ) : IosScore {
        /** Les causes, de la plus lourde à la plus légère. */
        val causes: List<Pair<String, Double>>
            get() = (accessFindings.filter { it.penalty > 0 }.map { "access:${it.resource}" to it.penalty } +
                companyFindings.map { "company:${it.company}" to it.penalty.toDouble() }).sortedByDescending { it.second }
    }
}

/**
 * Note iOS : base 100, moins les accès observés (poids × contexte de la catégorie, chaque ressource une fois) et les
 * entreprises de pistage contactées (une fois par entreprise, au poids de sa catégorie), chacun plafonné. Même
 * structure que la note Android, mais elle mesure ce que l'app a fait pendant la période des rapports.
 */
class IosScorer(
    private val rules: IosRules,
    private val resolver: CompanyResolver,
    private val bundleMap: Map<String, BundleInfo> = emptyMap(),
    /** Catégories corrigées par l'utilisateur. */
    private val userCategories: Map<String, String> = emptyMap(),
) {
    fun categoryOf(bundleId: String): String? = userCategories[bundleId] ?: bundleMap[bundleId]?.category

    fun score(app: AppObservations): IosScore {
        if (app.accesses.isEmpty() && app.domains.isEmpty()) return IosScore.NotObserved(app.bundleId)
        val categoryId = categoryOf(app.bundleId)?.takeIf { it in rules.categories } ?: DEFAULT
        val category = rules.categories.getValue(categoryId)

        val accessFindings = app.accesses.mapNotNull { access ->
            val weight = rules.accessWeights[access.resource] ?: return@mapNotNull null
            val context = when (access.resource) {
                in category.allowed -> Context.ALLOWED
                in category.forbidden -> Context.FORBIDDEN
                in category.tolerated -> Context.TOLERATED
                else -> Context.UNEXPECTED
            }
            val multiplier = rules.scoring.contextMultipliers.getValue(context.name.lowercase())
            AccessFinding(access.resource, context, access.count, weight * multiplier, category.notes[access.resource])
        }.sortedByDescending { it.penalty }
        val accessPenalty = min(rules.scoring.accessCap.toDouble(), accessFindings.sumOf { it.penalty })

        val publisher = HashSet<String>()
        val other = HashSet<String>()
        val byCompany = LinkedHashMap<String, MutableList<Pair<DomainSummary, TrackerMatch>>>()
        for (domain in app.domains) {
            if (isPublisher(app.bundleId, domain)) {
                publisher += domain.domain
                continue
            }
            val match = resolver.resolve(domain.domain, domain.domainOwner, domain.domainType)
            if (match == null) other += domain.domain else byCompany.getOrPut(match.company) { mutableListOf() } += domain to match
        }
        val companyFindings = byCompany.map { (company, matches) ->
            val categories = matches.mapNotNull { it.second.category }
            val weight = categories.mapNotNull { rules.trackerRules.categoryWeights[it] }.maxOrNull() ?: rules.trackerRules.defaultWeight
            CompanyFinding(company, categories.maxByOrNull { rules.trackerRules.categoryWeights[it] ?: 0 }, matches.mapTo(HashSet()) { it.first.domain }, weight, matches.first().second.source)
        }.sortedByDescending { it.penalty }
        val trackerPenalty = min(rules.scoring.trackerCap, companyFindings.sumOf { it.penalty }).toDouble()

        val score = ScoreMath.total(rules.scoring.base, accessPenalty, trackerPenalty)
        val sufficient = app.coverage.sufficient(rules.coverage.minReportDays, rules.coverage.minActiveDays)
        val letter = ScoreMath.letter(score, rules.scoring.grades)
        return IosScore.Scored(
            bundleId = app.bundleId,
            category = categoryId,
            score = score,
            grade = if (sufficient) letter else letter + rules.scoring.lowCoverageSuffix,
            coverage = app.coverage,
            sufficientCoverage = sufficient,
            accessFindings = accessFindings,
            companyFindings = companyFindings,
            accessPenalty = accessPenalty,
            trackerPenalty = trackerPenalty,
            publisherDomains = publisher,
            otherDomains = other,
            browser = app.browser,
        )
    }

    /**
     * Domaine de l'éditeur : listé dans la table des apps, ou dont le nom reprend celui du bundle
     * (`com.spotify.client` → `spclient.wg.spotify.com`).
     */
    fun isPublisher(bundleId: String, domain: DomainSummary): Boolean {
        bundleMap[bundleId]?.publisherDomains?.let { if (CompanyResolver.lookup(it.associateWith { true }, domain.domain) == true) return true }
        val label = CompanyResolver.registrableDomain(domain.domain).substringBefore('.')
        val parts = bundleId.lowercase().split('.')
        return label.length >= 3 && parts.size >= 2 && label == parts[1]
    }

    companion object {
        const val DEFAULT = "DEFAULT"
    }
}

/** Phrase qui explique une note par ses deux causes principales. */
object IosExplanation {
    private val RESOURCES = mapOf(
        "contacts" to "aux contacts", "microphone" to "au micro", "location" to "à la localisation", "camera" to "à l'appareil photo",
        "photos" to "aux photos", "mediaLibrary" to "à la médiathèque", "screenRecording" to "à l'enregistrement de l'écran",
    )
    private val CONTEXTS = mapOf(Context.TOLERATED to "toléré", Context.UNEXPECTED to "inattendu", Context.FORBIDDEN to "contraire à sa finalité")

    fun sentence(score: IosScore.Scored): String {
        val top = score.causes.take(2)
        if (top.isEmpty()) return "Aucun accès pénalisant ni entreprise de pistage observés pendant la période."
        val parts = top.map { (id, penalty) ->
            val points = "−${penalty.toInt()}"
            if (id.startsWith("access:")) {
                val finding = score.accessFindings.first { "access:${it.resource}" == id }
                "accès ${RESOURCES[finding.resource] ?: finding.resource} ${CONTEXTS[finding.context] ?: ""} ($points)"
            } else {
                val finding = score.companyFindings.first { "company:${it.company}" == id }
                "${finding.company}${finding.category?.let { " ($it)" } ?: ""} contactée ($points)"
            }
        }
        return "Pénalisée surtout par : " + parts.joinToString(" et ") + "."
    }

    /** Part de la pénalité totale expliquée par les deux causes principales (point de décision du lot 0). */
    fun topTwoShare(score: IosScore.Scored): Double {
        val all = score.causes.sumOf { it.second }
        return if (all == 0.0) 1.0 else score.causes.take(2).sumOf { it.second } / all
    }
}
