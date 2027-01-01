package com.vylia.privacy.domain.act

import com.vylia.privacy.data.dns.PrivateDnsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PrivateDnsTest {
    private val bundled = PrivateDnsRepository.parse(File("src/main/assets/private_dns.json").readText())
    private val quad9 = bundled.resolvers.single { it.id == "quad9" }
    private val nextdns = bundled.resolvers.single { it.id == "nextdns" }
    private val apnn = bundled.resolvers.single { it.id == "apnn" }

    @Test
    fun `the bundled list recommends Quad9 and APNN first, then offers NextDNS, but not Quad9 in France`() {
        assertEquals(listOf("quad9", "apnn", "nextdns"), bundled.availableIn("BE").map { it.id })
        // Quad9 ne répond plus aux adresses françaises depuis le 24 novembre 2026 (décision de justice), outre-mer compris.
        // L'APNN, association française, le remplace en tête.
        assertEquals(listOf("apnn", "nextdns"), bundled.availableIn("FR").map { it.id })
        assertEquals(listOf("apnn", "nextdns"), bundled.availableIn("re").map { it.id })
        assertTrue(quad9.recommended)
        assertTrue(apnn.recommended)
        assertEquals("dns.quad9.net", quad9.hostnameFor())
        assertEquals("dns.apnn.fr", apnn.hostnameFor())
        assertTrue(bundled.resolvers.all { it.privacyPolicy.startsWith("https://") })
    }

    @Test
    fun `the bundled texts fit without being cut`() {
        // Le contrôle coupe le résumé à 300 caractères et chaque point à 200 : une phrase tronquée ne veut plus rien dire.
        val raw = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString<PrivateDnsCatalogue>(File("src/main/assets/private_dns.json").readText())
        assertEquals(raw.resolvers, bundled.resolvers)
    }

    @Test
    fun `NextDNS hostname is built from the pasted ID or full hostname`() {
        assertNull(nextdns.hostnameFor(""))
        assertEquals("abc123.dns.nextdns.io", nextdns.hostnameFor("abc123"))
        assertEquals("abc123.dns.nextdns.io", nextdns.hostnameFor("  ABC123.dns.nextdns.io "))
        assertNull(nextdns.hostnameFor("evil.example.com"))
        assertNull(nextdns.hostnameFor("abc12"))
    }

    @Test
    fun `a resolver can be hidden or unavailable in a country without an app update`() {
        val list = bundled.copy(
            resolvers = listOf(quad9.copy(unavailableCountries = listOf("de")), nextdns.copy(available = false)),
        )
        assertEquals(listOf("quad9"), list.availableIn("FR").map { it.id })
        assertEquals(emptyList<String>(), list.availableIn("DE").map { it.id })
    }

    @Test
    fun `a downloaded list with bad hostnames, links or patterns is cleaned or refused`() {
        val evil = bundled.copy(
            resolvers = listOf(
                quad9.copy(id = "a", hostname = "dns.quad9.net; rm -rf"),
                quad9.copy(id = "b", website = "http://insecure.example"),
                nextdns.copy(id = "c", idPattern = "(a+)+"),
                quad9.copy(id = "d", name = "Good‮"),
            ),
        )
        val cleaned = PrivateDnsValidator.validate(evil)
        assertEquals(listOf("d"), cleaned.resolvers.map { it.id })
        assertEquals("Good", cleaned.resolvers.single().name)
        assertThrows(IllegalArgumentException::class.java) { PrivateDnsValidator.validate(bundled.copy(format = "other")) }
        assertThrows(IllegalArgumentException::class.java) {
            PrivateDnsValidator.validate(bundled.copy(resolvers = listOf(quad9.copy(hostname = "not a host"))))
        }
    }
}
