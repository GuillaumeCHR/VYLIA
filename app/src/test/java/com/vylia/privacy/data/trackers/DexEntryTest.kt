package com.vylia.privacy.data.trackers

import org.junit.Assert.assertEquals
import org.junit.Test

class DexEntryTest {
    private val reference = Regex("classes\\d*\\.dex")

    @Test
    fun `meme choix des fichiers que l expression d avant`() {
        listOf(
            "classes.dex", "classes2.dex", "classes10.dex", "classes0.dex", "classes.dex.bak", "lib/classes.dex", "classesA.dex",
            "classes2dex", "classes", ".dex", "classes..dex", "Classes.dex", "res/raw/classes3.dex", "classes3.dex2", "classes.dex ",
            "AndroidManifest.xml", "resources.arsc", "assets/classes.dex",
        ).forEach { assertEquals(it, reference.matches(it), DexTrackerAnalyzer.isDexEntry(it)) }
    }
}
