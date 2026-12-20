package com.vylia.privacy.domain.learn

import com.vylia.privacy.domain.scoring.TestFixtures
import org.junit.Assert.assertEquals
import org.junit.Test

class GradeBandsTest {

    private val bands = GradeBands.from(TestFixtures.rules.scoring).associateBy { it.grade }

    @Test
    fun `tranches contigues de 100 a 0`() {
        assertEquals(listOf("A" to (85..100), "B" to (70..84), "C" to (50..69), "D" to (30..49), "E" to (0..29)),
            GradeBands.from(TestFixtures.rules.scoring).map { it.grade to (it.min..it.max) })
    }

    @Test
    fun `au-dessus de 30 aucune exigence, une seule source peut y mener`() {
        // D : pénalité > 50,5, sous le plafond de 60 des permissions comme des traqueurs.
        listOf("A", "B", "C", "D").forEach {
            assertEquals(it, null, bands.getValue(it).permissionPenaltyAbove)
            assertEquals(it, null, bands.getValue(it).trackerPenaltyAbove)
        }
    }

    @Test
    fun `sous 30 les deux se cumulent, a parts egales`() {
        // E : pénalité > 70,5 → plus de 10,5 de chaque source, l'autre étant plafonnée à 60.
        assertEquals(10, bands.getValue("E").permissionPenaltyAbove)
        assertEquals(10, bands.getValue("E").trackerPenaltyAbove)
    }
}
