package com.vylia.privacy.domain.shield

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DomainNameTest {

    /** L'expression d'avant, qui fait foi. */
    private val reference = Regex("^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}$")

    private fun same(name: String) = assertEquals(name, reference.matches(name), DomainName.isValid(name))

    @Test
    fun `cas connus`() {
        listOf("app-measurement.com", "a.b.co", "x-1.y.fr", "1.2.io", "doubleclick.net").forEach { assertTrue(it, DomainName.isValid(it)) }
        listOf("", "a.b", "com", ".com", "a..com", "-a.com", "a-.com", "a.c0m", "A.com", "a.com.", "a_b.com", "a.com\n", "é.com", "a.c")
            .forEach { assertFalse(it, DomainName.isValid(it)) }
        listOf("a".repeat(63) + ".com", "a".repeat(64) + ".com", "a." + "b".repeat(63), "a." + "b".repeat(64),
            (List(60) { "abc" }.joinToString(".") + ".com").take(253), "ab." + "c".repeat(249), "ab." + "c".repeat(250))
            .forEach(::same)
    }

    @Test
    fun `meme resultat que l expression sur des noms au hasard`() {
        val random = Random(42)
        val alphabet = "abz09-.-.A_é\n "
        repeat(200_000) {
            val length = random.nextInt(0, 24)
            same(String(CharArray(length) { if (random.nextInt(6) == 0) alphabet[random.nextInt(alphabet.length)] else "abc0-."[random.nextInt(6)] }))
        }
        repeat(2_000) {
            val labels = List(random.nextInt(1, 6)) { "a".repeat(random.nextInt(0, 70)) + listOf("", "-", "0").random(random) }
            same(labels.joinToString(".") + "." + "z".repeat(random.nextInt(0, 66)))
        }
    }
}
