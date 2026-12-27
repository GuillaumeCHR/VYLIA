package com.vylia.privacy.domain.databases

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BundledRefreshTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class MemoryStore(var meta: Map<String, DatabaseMeta>) : DatabaseMetaStore {
        override fun load() = meta
        override fun save(meta: Map<String, DatabaseMeta>) {
            this.meta = meta
        }
    }

    private val assets = mutableMapOf("rules.json" to "v1", "alt.json" to "a1")
    private val entries = listOf(
        BundledRefresh.Entry("rules", "rules.json", "downloaded_rules.json"),
        BundledRefresh.Entry("alternatives", "alt.json", "downloaded_alt.json"),
    )
    private val store = MemoryStore(
        mapOf(
            "rules" to DatabaseMeta(version = "r", validators = mapOf("u" to Validators(etag = "x"))),
            "alternatives" to DatabaseMeta(version = "a"),
            "exodus" to DatabaseMeta(version = "e"),
        ),
    )

    private fun refresh() = BundledRefresh(File(tmp.root, "record.json"), tmp.root, store) { assets.getValue(it).toByteArray() }
    private fun downloaded(name: String) = File(tmp.root, name).apply { writeText("download") }

    @Test
    fun firstRunWithoutRecordDropsDownloadedCopiesAndTheirState() {
        val rules = downloaded("downloaded_rules.json")
        assertEquals(listOf("rules"), refresh().run(1, entries))
        assertFalse(rules.exists())
        assertEquals(setOf("alternatives", "exodus"), store.meta.keys)
    }

    @Test
    fun sameInstallationChecksNothing() {
        refresh().run(1, entries)
        val rules = downloaded("downloaded_rules.json")
        assets["rules.json"] = "v2"
        assertEquals(emptyList<String>(), refresh().run(1, entries))
        assertTrue(rules.exists())
    }

    @Test
    fun updateKeepsTheDownloadWhenTheBundledFileDidNotChange() {
        refresh().run(1, entries)
        val rules = downloaded("downloaded_rules.json")
        val alt = downloaded("downloaded_alt.json")
        assets["alt.json"] = "a2"
        assertEquals(listOf("alternatives"), refresh().run(2, entries))
        assertTrue(rules.exists())
        assertFalse(alt.exists())
        assertEquals(setOf("rules", "exodus"), store.meta.keys)
    }

    @Test
    fun unreadableRecordCountsAsNoRecord() {
        File(tmp.root, "record.json").writeText("{")
        val rules = downloaded("downloaded_rules.json")
        assertEquals(listOf("rules"), refresh().run(1, entries))
        assertFalse(rules.exists())
    }
}
