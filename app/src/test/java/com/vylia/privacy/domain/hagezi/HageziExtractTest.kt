package com.vylia.privacy.domain.hagezi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HageziExtractTest {

    private val bundled = HageziExtract.parse(File("src/main/assets/hagezi_extract.json").readText())

    /** Rien qui serve aux mises à jour, au compte, à la boutique, aux notifications, à la configuration ou aux pubs. */
    private val service = Regex("ota|update|upgrade|account|login|push|store|download|adlog|adnet|samsungdm|tnc|frontier|adsystem|advertis")

    @Test
    fun bundledBrandsArePrudentExtracts() {
        assertEquals(listOf("samsung", "xiaomi", "huawei", "oppo", "vivo"), bundled.brands.map { it.id })
        assertTrue(bundled.brands.all { it.domains.isNotEmpty() })
        assertEquals(emptyList<String>(), bundled.brands.flatMap { it.domains }.filter { service.containsMatchIn(it) })
    }

    @Test
    fun bundledAppsKeepOnlyThePublishersOwnTrackingDomains() {
        assertEquals(listOf("bytedance", "amazon"), bundled.apps.map { it.id })
        val all = bundled.apps.flatMap { it.domains }
        assertEquals(emptyList<String>(), all.filter { service.containsMatchIn(it) })
        // Les alias CNAME des CDN ne sont jamais demandés par le téléphone : écartés.
        assertEquals(emptyList<String>(), all.filter { Regex("edgesuite|edgekey|akadns|ttdns").containsMatchIn(it) })
        assertTrue("log.tiktokv.com" in bundled.apps[0].domains)
        assertTrue("unagi.amazon.fr" in bundled.apps[1].domains)
    }

    @Test
    fun bundledDohSparesTheRecommendedPrivateDnsAndAddsFirefoxCanary() {
        assertTrue(bundled.doh.size > 1_000)
        assertTrue("dns.google" in bundled.doh)
        assertTrue("use-application-dns.net" in bundled.doh)
        assertFalse(bundled.doh.any { it == "dns.quad9.net" || "dns.quad9.net".endsWith(".$it") })
    }

    @Test
    fun dohNeverBlocksThePhonesPrivateDnsServer() {
        val extract = HageziExtract(brands = bundled.brands, doh = listOf("dns.nextdns.io", "dns.google", "cloudflare-dns.com"))
        assertEquals(listOf("dns.google", "cloudflare-dns.com"), extract.dohExcept("ab12cd.dns.nextdns.io."))
        assertEquals(listOf("dns.nextdns.io", "dns.google"), extract.dohExcept("Cloudflare-DNS.com"))
        assertEquals(3, extract.dohExcept(null).size)
        assertEquals(3, extract.dohExcept(" ").size)
    }

    @Test
    fun brandFromManufacturerThenBrand() {
        assertEquals("samsung", bundled.brandFor("samsung", "samsung")?.id)
        assertEquals("xiaomi", bundled.brandFor("Xiaomi", "Redmi")?.id)
        assertEquals("xiaomi", bundled.brandFor("unknown", "POCO")?.id)
        assertEquals("oppo", bundled.brandFor("OnePlus", "OnePlus")?.id)
        assertNull(bundled.brandFor("Fairphone", "Fairphone"))
        assertNull(bundled.brandFor(null, null))
    }

    @Test
    fun appsOfferedOnlyWhenInstalled() {
        assertEquals(listOf("bytedance"), bundled.appsAmong { it == "com.lemon.lvoverseas" }.map { it.id })
        assertEquals(emptyList<String>(), bundled.appsAmong { false }.map { it.id })
    }

    @Test
    fun parseDropsInvalidDomainsAndRefusesIncompleteFiles() {
        val parsed = HageziExtract.parse(
            """{"brands":[{"id":"x","name":"X","manufacturers":["X"],"domains":["Stat.X.com","pas un domaine","stat.x.com"]}],
               "apps":[{"id":"a","name":"A","packages":["com.a"],"domains":["log.a.com","log.a.com"]}],"doh":["DNS.Example.org","x"]}""",
        )
        assertEquals(listOf("stat.x.com"), parsed.brands.single().domains)
        assertEquals(listOf("x"), parsed.brands.single().manufacturers)
        assertEquals(listOf("log.a.com"), parsed.apps.single().domains)
        assertEquals(listOf("dns.example.org"), parsed.doh)
        assertThrows(IllegalArgumentException::class.java) { HageziExtract.parse("""{"brands":[]}""") }
        assertThrows(IllegalArgumentException::class.java) {
            HageziExtract.parse("""{"brands":[{"id":"x","name":"X","manufacturers":["x"],"domains":[]}],"apps":[{"id":"a","name":"A","packages":[],"domains":[]}]}""")
        }
    }
}
