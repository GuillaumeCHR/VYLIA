package com.vylia.privacy.domain.observed

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rapports synthétiques : aucun vrai rapport n'est versionné. */
class ObservedTest {

    private fun access(bundle: String, category: String, kind: String, id: String?, at: String) =
        """{"accessor":{"identifier":"$bundle","identifierType":"bundleID"},"category":"$category","kind":"$kind",""" +
            (id?.let { """"identifier":"$it",""" } ?: "") + """"timeStamp":"$at","type":"access"}"""

    private fun net(bundle: String, domain: String, type: Int, hits: Int, first: String, last: String, owner: String? = null, web: Boolean = false, context: String? = null) =
        """{"bundleID":"$bundle","domain":"$domain","domainType":$type,""" + (owner?.let { """"domainOwner":"$it",""" } ?: "") +
            """"initiatedType":"${if (web) "NonAppInitiated" else "AppInitiated"}",""" + (context?.let { """"context":"$it",""" } ?: "") +
            """"hits":$hits,"firstTimeStamp":"$first","timeStamp":"$last","type":"networkActivity"}"""

    private fun day(d: Int, h: Int = 10) = "2026-12-%02dT%02d:00:00.000+01:00".format(d, h)

    private val rules = IosRules.parse(File("rules/ios/vylia_rules_ios_v1.json").readText())
    private val bundleMap = BundleMap.parse(File("rules/ios/ios_bundle_map.json").readText())
    private val resolver = CompanyResolver(
        exodus = CompanyResolver.exodusFromJson(File("app/src/main/assets/exodus_trackers.json").readText()),
        companies = CompaniesDb(
            trackers = mapOf("google_ads" to CompaniesDb.Tracker("Google Ads", "advertising", "google"), "akamai" to CompaniesDb.Tracker("Akamai", "cdn", "akamai")),
            trackerDomains = mapOf("doubleclick.net" to "google_ads", "akamaihd.net" to "akamai"),
        ),
        companiesdbCategories = rules.trackerRules.companiesdbCategories,
    )
    private val scorer = IosScorer(rules, resolver, bundleMap)
    private val isBrowser = { bundle: String -> bundleMap[bundle]?.category == "BROWSER" }

    private fun parse(vararg lines: String) = PrivacyReportParser.parse(lines.asSequence())
    private fun store(vararg reports: ParsedReport) = reports.fold(ObservationStore()) { s, r -> s.merge(r, isBrowser) }
    private fun scored(store: ObservationStore, bundle: String) =
        scorer.score(store.observations(rules.coverage.windowDays, isBrowser).single { it.bundleId == bundle }) as IosScore.Scored

    @Test
    fun `lignes invalides, champs absents, types et categories inconnus sont comptes sans arreter l import`() {
        val report = parse(
            "pas du json",
            "[1,2]",
            """{"type":"access","category":"camera","kind":"intervalBegin","timeStamp":"${day(1)}"}""",
            """{"type":"futureType"}""",
            access("com.example.app", "bluetooth", "intervalBegin", "x1", day(1)),
            access("com.example.app", "camera", "intervalBegin", "x2", day(1)),
            "",
        )
        with(report.stats) {
            assertEquals(6, lines)
            assertEquals(2, invalidLines)
            assertEquals(1, missingFields)
            assertEquals(mapOf("futureType" to 1), unknownTypes)
            assertEquals(mapOf("bluetooth" to 1), unknownResources)
            assertEquals(2, incompletePairs)
        }
        assertEquals(setOf("bluetooth", "camera"), report.accesses.map { it.resource }.toSet())
    }

    @Test
    fun `fichier vide`() {
        val report = parse()
        assertEquals(null, report.period)
        assertTrue(store(report).observations(30, isBrowser).isEmpty())
    }

    @Test
    fun `debut et fin apparies par identifiant, paire incomplete gardee`() {
        val report = parse(
            access("com.example.app", "microphone", "intervalBegin", "a", day(2, 9)),
            access("com.example.app", "microphone", "intervalEnd", "a", day(2, 10)),
            access("com.example.app", "contacts", "intervalEnd", "b", day(3)),
        )
        assertEquals(2, report.accesses.size)
        assertEquals(1, report.stats.incompletePairs)
    }

    @Test
    fun `imports qui se chevauchent - acces dedoublonnes, hits non additionnes`() {
        val week1 = parse(
            access("com.example.app", "camera", "intervalBegin", "c1", day(1)),
            access("com.example.app", "camera", "intervalEnd", "c1", day(1, 11)),
            net("com.example.app", "api.example.com", 2, 40, day(1), day(7)),
        )
        val week2 = parse(
            access("com.example.app", "camera", "intervalBegin", "c1", day(1)),
            access("com.example.app", "camera", "intervalEnd", "c1", day(1, 11)),
            access("com.example.app", "camera", "intervalBegin", "c2", day(9)),
            net("com.example.app", "api.example.com", 2, 45, day(1), day(9)),
        )
        val merged = store(week1, week2)
        assertEquals(2, merged.accesses.getValue("com.example.app").getValue("camera").count)
        assertEquals(45, merged.domains.getValue("com.example.app").getValue("api.example.com").hits)
        assertEquals(2, store(week1, week1).imports.size)
        assertEquals(1, store(week1, week1).accesses.getValue("com.example.app").getValue("camera").count)
    }

    @Test
    fun `trafic d une page web et domaines des navigateurs jamais conserves`() {
        val merged = store(
            parse(
                net("com.example.app", "ads.example-tracker.com", 1, 3, day(1), day(2), web = true, context = "news.example.org"),
                net("com.google.chrome.ios", "www.example.org", 2, 9, day(1), day(2)),
                net("com.google.chrome.ios", "doubleclick.net", 1, 9, day(1), day(2)),
            ),
        )
        assertTrue(merged.domains["com.example.app"].isNullOrEmpty())
        assertTrue(merged.domains["com.google.chrome.ios"].isNullOrEmpty())
        assertTrue("navigateur toujours vu actif", "com.google.chrome.ios" in merged.bundleIds)
    }

    @Test
    fun `plusieurs domaines d une entreprise comptes une fois, domaine de l editeur exclu`() {
        val merged = store(
            parse(
                net("com.spotify.client", "spclient.wg.spotify.com", 2, 50, day(1), day(7)),
                net("com.spotify.client", "app-measurement.com", 1, 5, day(1), day(7), owner = "Google LLC"),
                net("com.spotify.client", "firebaselogging-pa.googleapis.com", 1, 5, day(1), day(7), owner = "Google LLC"),
                net("com.spotify.client", "ad.doubleclick.net", 1, 5, day(2), day(7), owner = "Google LLC"),
                net("com.spotify.client", "cdn.akamaihd.net", 2, 5, day(2), day(7)),
                net("com.spotify.client", "x.unknowntracker.io", 1, 1, day(3), day(7)),
                access("com.spotify.client", "microphone", "intervalBegin", "m", day(3)),
                access("com.spotify.client", "location", "intervalBegin", "l", day(5)),
            ),
        )
        val score = scored(merged, "com.spotify.client")
        assertEquals(setOf("spclient.wg.spotify.com"), score.publisherDomains)
        assertEquals(listOf("Google LLC", "unknowntracker.io"), score.companyFindings.map { it.company })
        assertEquals(12, score.companyFindings.first().penalty) // publicité
        assertEquals(rules.trackerRules.defaultWeight, score.companyFindings.last().penalty)
        assertEquals(setOf("cdn.akamaihd.net"), score.otherDomains) // CDN : pas un pistage
        // Lecteur multimédia : micro toléré (×0,4), localisation tolérée (approximative, la plus clémente).
        assertEquals(10 * 0.4 + 8 * 0.4, score.accessPenalty, 1e-9)
        assertEquals(100 - 7 - 17, score.score)
        assertTrue(IosExplanation.sentence(score).startsWith("Pénalisée surtout par : Google LLC (Advertisement) contactée (−12)"))
    }

    @Test
    fun `couverture insuffisante donne le suffixe interrogation, suffisante la lettre seule`() {
        val short = store(parse(access("com.example.app", "camera", "intervalBegin", "c", day(1)), net("com.example.app", "api.example.com", 2, 1, day(1), day(2))))
        assertTrue(scored(short, "com.example.app").grade.endsWith("?"))

        val week = store(
            parse(
                access("com.example.app", "camera", "intervalBegin", "c1", day(1)),
                access("com.example.app", "camera", "intervalBegin", "c2", day(3)),
                access("com.example.app", "camera", "intervalBegin", "c3", day(6)),
                net("com.other.app", "api.other.com", 2, 1, day(1), day(8)),
            ),
        )
        val score = scored(week, "com.example.app")
        assertEquals(3, score.coverage.activeDays)
        assertTrue(score.coverage.reportDays >= 7)
        assertFalse(score.grade.endsWith("?"))
    }

    @Test
    fun `app vue sans acces ni domaine - pas encore observee, sans note`() {
        val merged = store(parse(net("com.google.chrome.ios", "www.example.org", 2, 9, day(1), day(2))))
        val chrome = merged.observations(30, isBrowser).single()
        assertTrue(scorer.score(chrome) is IosScore.NotObserved)
    }

    @Test
    fun `gros fichier lu en flux`() {
        val lines = generateSequence(0) { it + 1 }.take(300_000).map { i ->
            if (i % 2 == 0) access("com.example.app${i % 50}", "camera", "intervalBegin", "id$i", day(1 + i % 7))
            else net("com.example.app${i % 50}", "api$i.example.com", 2, 1, day(1), day(7))
        }
        val report = PrivacyReportParser.parse(lines)
        assertEquals(300_000, report.stats.lines)
        assertEquals(50, store(report).bundleIds.size)
    }

    @Test
    fun `regles iOS - toutes les categories Android, poids et conversion de la localisation`() {
        val android = com.vylia.privacy.domain.scoring.RulesLoader::class.java.let {
            kotlinx.serialization.json.Json.parseToJsonElement(File("app/src/main/assets/vylia_rules_v3.json").readText())
        }
        val androidCategories = (android as kotlinx.serialization.json.JsonObject)["categories"]!!.let { (it as kotlinx.serialization.json.JsonObject).keys }
        assertEquals(androidCategories, rules.categories.keys)
        assertEquals(10, rules.accessWeights["screenRecording"])
        assertTrue("location" in rules.categories.getValue("WEATHER").allowed)
        assertTrue("location" in rules.categories.getValue("NAVIGATION").allowed)
        assertTrue(rules.categories.getValue("WEATHER").notes.containsKey("location"))
    }
}
