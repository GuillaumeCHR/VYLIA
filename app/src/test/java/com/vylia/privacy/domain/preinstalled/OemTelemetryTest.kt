package com.vylia.privacy.domain.preinstalled

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OemTelemetryTest {

    private val bundled = OemTelemetry.parse(File("src/main/assets/oem_telemetry.json").readText())

    @Test
    fun bundledFileCoversTheFiveBrandsWithAPrudentExtract() {
        assertEquals(listOf("samsung", "xiaomi", "huawei", "oppo", "vivo"), bundled.brands.map { it.id })
        val all = bundled.brands.flatMap { it.domains }
        assertTrue(bundled.brands.all { it.domains.isNotEmpty() })
        // Rien qui serve aux mises à jour, au compte, à la boutique, aux notifications ou aux publicités.
        val service = Regex("ota|update|upgrade|account|login|push|store|download|adlog|adnet|samsungdm")
        assertEquals(emptyList<String>(), all.filter { service.containsMatchIn(it) })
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
    fun parseDropsInvalidDomainsAndRefusesEmptyFiles() {
        val parsed = OemTelemetry.parse(
            """{"brands":[{"id":"x","name":"X","manufacturers":["X"],"domains":["Stat.X.com","pas un domaine","stat.x.com"]}]}""",
        )
        assertEquals(listOf("stat.x.com"), parsed.brands.single().domains)
        assertEquals(listOf("x"), parsed.brands.single().manufacturers)
        assertThrows(IllegalArgumentException::class.java) { OemTelemetry.parse("""{"brands":[]}""") }
    }
}
