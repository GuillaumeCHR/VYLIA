package com.vylia.privacy.domain.observed

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Tourne sur toutes les cibles, iOS compris (intégration continue macOS) : lecture du rapport, fusion et note avec des
 * règles minimales écrites ici. Les cas détaillés, qui lisent les vrais fichiers de règles, sont dans jvmTest.
 */
class ObservedCommonTest {

    private val rules = IosRules.parse(
        """
        {"version":"test","scoring":{"base":100,"access_cap":60,"tracker_cap":60,
          "context_multipliers":{"allowed":0.0,"tolerated":0.4,"unexpected":1.0,"forbidden":1.6},
          "grades":[{"min":85,"grade":"A"},{"min":70,"grade":"B"},{"min":50,"grade":"C"},{"min":30,"grade":"D"},{"min":0,"grade":"E"}],
          "low_coverage_suffix":"?"},
         "access_weights":{"microphone":10,"location":8},
         "tracker_rules":{"category_weights":{"Advertisement":12},"default_weight":5},
         "coverage":{"window_days":30,"min_report_days":5,"min_active_days":3},
         "categories":{"DEFAULT":{},"WEATHER":{"allowed":["location"],"forbidden":["microphone"]}}}
        """.trimIndent(),
    )

    @Test
    fun rapport_lu_fusionne_et_note() {
        val lines = listOf(
            """{"accessor":{"identifier":"com.example.weather"},"category":"location","kind":"intervalBegin","identifier":"a","timeStamp":"2026-12-01T10:00:00.000+01:00","type":"access"}""",
            """{"accessor":{"identifier":"com.example.weather"},"category":"microphone","kind":"intervalBegin","identifier":"b","timeStamp":"2026-12-02T10:00:00.000+01:00","type":"access"}""",
            """{"bundleID":"com.example.weather","domain":"ads.tracker.example","domainType":1,"domainOwner":"Tracker Inc","initiatedType":"AppInitiated","hits":3,"firstTimeStamp":"2026-12-01T09:00:00.000+01:00","timeStamp":"2026-12-07T09:00:00.000+01:00","type":"networkActivity"}""",
            "ligne cassée",
        )
        val report = PrivacyReportParser.parse(lines.asSequence())
        assertEquals(1, report.stats.invalidLines)
        val store = ObservationStore().merge(report) { false }
        val scorer = IosScorer(rules, CompanyResolver(), mapOf("com.example.weather" to BundleInfo("Météo", "WEATHER")))
        val score = scorer.score(store.observations(30) { false }.single()) as IosScore.Scored
        // Localisation autorisée (0), micro interdit (10 × 1,6), entreprise inconnue au poids par défaut (5).
        assertEquals(100 - 16 - 5, score.score)
        assertEquals(listOf("Tracker Inc"), score.companyFindings.map { it.company })
        // Active les 1er, 2 et 7 décembre, sur un rapport de 7 jours : couverture suffisante, lettre sans « ? ».
        assertEquals(3, score.coverage.activeDays)
        assertEquals("B", score.grade)
    }
}
