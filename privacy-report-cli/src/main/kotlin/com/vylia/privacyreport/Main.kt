package com.vylia.privacyreport

import com.vylia.privacy.domain.observed.BundleMap
import com.vylia.privacy.domain.observed.CompaniesDb
import com.vylia.privacy.domain.observed.CompanyResolver
import com.vylia.privacy.domain.observed.IosExplanation
import com.vylia.privacy.domain.observed.IosRules
import com.vylia.privacy.domain.observed.IosScore
import com.vylia.privacy.domain.observed.IosScorer
import com.vylia.privacy.domain.observed.ObservationStore
import com.vylia.privacy.domain.observed.ParsedReport
import com.vylia.privacy.domain.observed.PrivacyReportParser
import java.io.File
import kotlin.math.abs
import kotlin.system.exitProcess

private const val USAGE = """Usage : ./gradlew :privacy-report-cli:run --args="[options] rapport1.ndjson [rapport2.ndjson …]"

Options :
  --companies FICHIER   dist/trackers.json d'AdGuard companiesdb (CC BY-SA 4.0), téléchargé à part
  --rules FICHIER       règles iOS (défaut : rules/ios/vylia_rules_ios_v1.json)
  --bundle-map FICHIER  table des apps (défaut : rules/ios/ios_bundle_map.json)
  --exodus FICHIER      signatures Exodus (défaut : app/src/main/assets/exodus_trackers.json)
  --details             causes de chaque note

Les rapports sont importés dans l'ordre de leur période. Avec plusieurs rapports, la stabilité est mesurée en notant
chaque rapport seul et en comparant deux rapports consécutifs."""

fun main(args: Array<String>) {
    var rulesPath = "rules/ios/vylia_rules_ios_v1.json"
    var mapPath = "rules/ios/ios_bundle_map.json"
    var exodusPath = "app/src/main/assets/exodus_trackers.json"
    var companiesPath: String? = null
    var details = false
    val reports = mutableListOf<File>()
    val it = args.iterator()
    while (it.hasNext()) {
        when (val arg = it.next()) {
            "--rules" -> rulesPath = it.next()
            "--bundle-map" -> mapPath = it.next()
            "--exodus" -> exodusPath = it.next()
            "--companies" -> companiesPath = it.next()
            "--details" -> details = true
            "-h", "--help" -> { println(USAGE); return }
            else -> reports += File(arg)
        }
    }
    if (reports.isEmpty()) { System.err.println(USAGE); exitProcess(2) }
    reports.firstOrNull { !it.isFile }?.let { System.err.println("Rapport introuvable : $it"); exitProcess(2) }

    val rules = IosRules.parse(File(rulesPath).readText())
    val bundleMap = BundleMap.parse(File(mapPath).readText())
    val companies = companiesPath?.let { CompaniesDb.parse(File(it).readText()) }
    val resolver = CompanyResolver(CompanyResolver.exodusFromJson(File(exodusPath).readText()), companies, rules.trackerRules.companiesdbCategories)
    val scorer = IosScorer(rules, resolver, bundleMap)
    val isBrowser = { bundle: String -> bundleMap[bundle]?.category == "BROWSER" }

    // Lecture en flux, puis import dans l'ordre chronologique.
    val parsed = reports.map { file -> file to file.useLines { PrivacyReportParser.parse(it) } }
        .sortedBy { it.second.period?.start }
    println("== Imports")
    for ((file, report) in parsed) {
        val s = report.stats
        println("${file.name} : ${report.period?.let { "${it.start} → ${it.end}" } ?: "aucune période"} · ${s.lines} lignes " +
            "(${s.accessLines} accès, ${s.networkLines} connexions), ${s.invalidLines} illisibles, ${s.missingFields} incomplètes, " +
            "${s.incompletePairs} accès sans début ou fin" +
            (if (s.unknownTypes.isNotEmpty()) ", types inconnus ${s.unknownTypes}" else "") +
            (if (s.unknownResources.isNotEmpty()) ", ressources inconnues ${s.unknownResources}" else ""))
    }

    val store = parsed.fold(ObservationStore()) { acc, (_, report) -> acc.merge(report, isBrowser) }
    val scores = store.observations(rules.coverage.windowDays, isBrowser).map(scorer::score)
    val scored = scores.filterIsInstance<IosScore.Scored>()

    println("\n== Notes (${scored.size} apps notées, ${scores.size - scored.size} pas encore observées)")
    for (s in scored.sortedBy { it.score }) {
        val name = bundleMap[s.bundleId]?.name ?: s.bundleId
        val trackers = s.companyFindings.joinToString(", ") { it.company }
        println("%3d %-3s %-28s %-18s %s".format(s.score, s.grade, name.take(28), s.category, IosExplanation.sentence(s)) +
            if (details) "\n      accès ${s.accessFindings.map { "${it.resource}:${it.context}:${it.penalty}" }} · entreprises [$trackers] · " +
                "éditeur ${s.publisherDomains.size} · autres ${s.otherDomains.size} · couverture ${s.coverage}" else "")
    }

    println("\n== Point de décision")
    val letters = scored.groupingBy { it.grade.take(1) }.eachCount()
    val total = scored.size.coerceAtLeast(1)
    val shares = rules.scoring.grades.map { it.grade }.associateWith { 100.0 * (letters[it] ?: 0) / total }
    println("Distribution : " + shares.entries.joinToString("  ") { "${it.key} %.0f %%".format(it.value) })
    val discriminates = shares.values.all { it <= 60 } && shares.values.count { it >= 10 } >= 3
    println("Discrimination (aucune lettre > 60 %, au moins 3 lettres ≥ 10 %) : ${verdict(discriminates)}")

    val explained = scored.count { IosExplanation.topTwoShare(it) >= 0.8 }
    println("Explication (2 causes ≥ 80 %% de la pénalité pour ≥ 90 %% des apps) : %.0f %% → %s".format(100.0 * explained / total, verdict(explained >= 0.9 * total)))

    val trackingDomains = store.domains.values.flatMap { it.values }.filter { it.domainType == CompanyResolver.TRACKING_DOMAIN }
    val attached = trackingDomains.count { d -> resolver.resolve(d.domain, d.domainOwner, d.domainType)?.category != null }
    println("Rattachement (domaines domainType=1 avec entreprise et catégorie ≥ 70 %%) : %d/%d = %.0f %% → %s".format(
        attached, trackingDomains.size, if (trackingDomains.isEmpty()) 0.0 else 100.0 * attached / trackingDomains.size,
        verdict(trackingDomains.isNotEmpty() && attached >= 0.7 * trackingDomains.size)))
    val owned = trackingDomains.count { it.domainOwner != null }
    println("  dont propriétaire donné par Apple : $owned/${trackingDomains.size}")

    val uncategorized = scored.filter { scorer.categoryOf(it.bundleId) == null }
    println("Apps sans catégorie (${uncategorized.size}, notées comme « non catégorisées ») : " +
        uncategorized.joinToString(", ") { it.bundleId }.ifEmpty { "aucune" })
    println("Couverture insuffisante (« ? ») : ${scored.count { !it.sufficientCoverage }} sur ${scored.size}")

    if (parsed.size >= 2) stability(parsed.map { it.second }, scorer, rules, isBrowser)
}

/** Chaque rapport noté seul, puis comparaison de deux rapports consécutifs, sur les apps notées dans les deux. */
private fun stability(reports: List<ParsedReport>, scorer: IosScorer, rules: IosRules, isBrowser: (String) -> Boolean) {
    println("\n== Stabilité (chaque rapport noté seul)")
    val perReport = reports.map { report ->
        ObservationStore().merge(report, isBrowser).observations(rules.coverage.windowDays, isBrowser)
            .map(scorer::score).filterIsInstance<IosScore.Scored>().associateBy { it.bundleId }
    }
    for (i in 1 until perReport.size) {
        val a = perReport[i - 1]
        val b = perReport[i]
        val common = a.keys intersect b.keys
        if (common.isEmpty()) { println("Rapports ${i} et ${i + 1} : aucune app en commun"); continue }
        val same = common.count { a.getValue(it).grade.take(1) == b.getValue(it).grade.take(1) }
        val diffs = common.map { abs(a.getValue(it).score - b.getValue(it).score) }.sorted()
        val median = diffs[diffs.size / 2]
        val ok = same >= 0.8 * common.size && median <= 5
        println("Rapports $i → ${i + 1} : ${common.size} apps, même lettre %.0f %%, écart médian %d points → %s".format(100.0 * same / common.size, median, verdict(ok)))
    }
}

private fun verdict(ok: Boolean) = if (ok) "atteint" else "NON atteint"
