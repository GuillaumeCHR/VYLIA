package com.vylia.privacy.domain.act

import android.graphics.drawable.Drawable
import com.vylia.privacy.domain.model.AuditedApp
import com.vylia.privacy.domain.model.InstalledApp
import com.vylia.privacy.domain.model.Tracker
import com.vylia.privacy.domain.model.TrackerAnalysis
import com.vylia.privacy.domain.scoring.PrivacyScorer
import com.vylia.privacy.domain.scoring.TestFixtures
import com.vylia.privacy.domain.usecase.scoreApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LighterVariantsTest {

    private val scorer = PrivacyScorer(TestFixtures.rules)
    private val embedded = LighterVariants.parse(File("src/main/assets/lighter_variants.json").readText())

    private fun app(pkg: String, trackers: Int, permissions: Set<String> = emptySet()): AuditedApp = scorer.scoreApp(
        InstalledApp(
            label = pkg.substringAfterLast('.'),
            packageName = pkg,
            icon = object : Drawable() {
                override fun draw(canvas: android.graphics.Canvas) = Unit
                override fun setAlpha(alpha: Int) = Unit
                override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit
                @Deprecated("Deprecated in Java")
                override fun getOpacity() = 0
            },
            isSystemApp = false,
            category = null,
            apkPaths = emptyList(),
            lastUpdateTime = 0L,
            targetSdk = 35,
            appInfoCategory = "SOCIAL",
            declaredPermissions = permissions,
            grantedPermissions = permissions,
            requestedPermissions = emptyList(),
            permissions = emptyList(),
        ),
        TrackerAnalysis.Analyzed(
            List(trackers) { i ->
                val name = listOf("Google AdMob", "Criteo", "Facebook Ads")[i % 3]
                Tracker(i, name, null, TestFixtures.exodusCategories.getValue(name).toList())
            },
        ),
    )

    @Test
    fun `liste embarquee - aucune entree ecartee par la validation`() {
        val raw = Regex("\"package\"").findAll(File("src/main/assets/lighter_variants.json").readText()).count()
        assertEquals(raw, embedded.variants.size)
        assertTrue("com.facebook.lite" in embedded.variants.map { it.packageName })
        assertTrue(embedded.variants.all { it.loss.containsKey("en") && it.loss.containsKey("fr") })
    }

    @Test
    fun `proposee pour l app d origine mal notee, la plus mal notee d abord`() {
        // Les traqueurs seuls s'arrêtent à 60 points, soit 40 : la note de Facebook Lite. Les permissions font la différence.
        val facebook = app(
            "com.facebook.katana",
            trackers = 8,
            permissions = setOf("ACCESS_FINE_LOCATION", "READ_CONTACTS"),
        )
        val tiktok = app("com.ss.android.ugc.trill", trackers = 3)
        val suggestions = embedded.suggestions(listOf(tiktok, facebook, app("org.example.other", 5)))
        assertEquals(listOf("com.facebook.katana", "com.ss.android.ugc.trill"), suggestions.map { it.app.app.packageName })
        assertEquals("com.facebook.lite", suggestions.first().variant.packageName)
    }

    @Test
    fun `pas proposee si deja installee ou si l app est deja mieux notee`() {
        val facebook = app("com.facebook.katana", trackers = 8)
        assertTrue(embedded.suggestions(listOf(facebook, app("com.facebook.lite", 0))).isEmpty())
        // Sans traqueur ni permission, l'app d'origine vaut 100 : mieux que Facebook Lite (40).
        assertTrue(embedded.suggestions(listOf(app("com.facebook.katana", trackers = 0))).isEmpty())
    }

    @Test
    fun `entrees mal formees ecartees`() {
        val parsed = LighterVariants.parse(
            """
            {"variants":[
              {"replaces":["a.b"],"package":"a.b.lite","name":"Ok‮","grade":"B","score":70,"trackers":1,"exodus_report":1,"exodus_date":"2026-01-01","loss":{"en":"x"}},
              {"replaces":["a.b"],"package":"a.b.lite","name":"Note","grade":"F","score":70,"trackers":1,"exodus_report":1,"exodus_date":"2026-01-01","loss":{"en":"x"}},
              {"replaces":["a.b"],"package":"a.b.lite","name":"Score","grade":"B","score":170,"trackers":1,"exodus_report":1,"exodus_date":"2026-01-01","loss":{"en":"x"}},
              {"replaces":["a.b"],"package":"a.b.lite","name":"Date","grade":"B","score":70,"trackers":1,"exodus_report":1,"exodus_date":"hier","loss":{"en":"x"}},
              {"replaces":["a b"],"package":"a.b.lite","name":"Paquet","grade":"B","score":70,"trackers":1,"exodus_report":1,"exodus_date":"2026-01-01","loss":{"en":"x"}},
              {"replaces":["a.b"],"package":"a.b","name":"Lui-meme","grade":"B","score":70,"trackers":1,"exodus_report":1,"exodus_date":"2026-01-01","loss":{"en":"x"}}
            ]}
            """,
        )
        assertEquals(listOf("Ok"), parsed.variants.map { it.name })
    }
}
