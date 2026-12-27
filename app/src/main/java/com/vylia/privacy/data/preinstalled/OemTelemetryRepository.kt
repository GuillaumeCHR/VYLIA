package com.vylia.privacy.data.preinstalled

import android.content.Context
import android.os.Build
import android.util.Log
import com.vylia.privacy.domain.databases.Fetch
import com.vylia.privacy.domain.databases.Outcome
import com.vylia.privacy.domain.databases.text
import com.vylia.privacy.domain.preinstalled.OemTelemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Télémétrie des constructeurs : la liste de l'app, ou sa dernière version téléchargée depuis le dépôt VYLIA
 * (Paramètres › Bases de données). Le choix de la bloquer est gardé dans les réglages ; le Bouclier lit
 * [blockedDomains] à chaque compilation de sa liste.
 */
class OemTelemetryRepository(private val context: Context, private val blocked: () -> Boolean) {

    private val downloaded = File(context.filesDir, DOWNLOADED_FILE)

    @Volatile
    private var loaded: OemTelemetry? = null

    val telemetry: OemTelemetry
        get() = loaded ?: load().also { loaded = it }

    /** La marque du téléphone, si une liste la couvre. */
    val phoneBrand: OemTelemetry.Brand?
        get() = telemetry.brandFor(Build.MANUFACTURER, Build.BRAND)

    val size: Int get() = telemetry.size

    /** Domaines à ajouter au Bouclier, avec le nom affiché à chaque blocage : vide si l'option est coupée. */
    fun blockedDomains(): Map<String, String> {
        if (!blocked()) return emptyMap()
        val brand = phoneBrand ?: return emptyMap()
        return brand.domains.associateWith { brand.name }
    }

    suspend fun update(fetch: Fetch): Outcome = withContext(Dispatchers.IO) {
        val text = fetch.text(REMOTE_URL, OemTelemetry.MAX_BYTES.toLong()) ?: return@withContext Outcome.Unchanged
        val fresh = OemTelemetry.parse(text)
        val tmp = File(context.filesDir, "$DOWNLOADED_FILE.tmp")
        tmp.writeText(text)
        check(tmp.renameTo(downloaded)) { "installation impossible" }
        loaded = fresh
        Outcome.Installed(fresh.size)
    }

    private fun load(): OemTelemetry {
        if (downloaded.exists()) {
            try {
                return OemTelemetry.parse(downloaded.readText())
            } catch (e: Exception) {
                Log.w(TAG, "Télémétrie des constructeurs téléchargée illisible, version de l'app utilisée", e)
            }
        }
        return OemTelemetry.parse(context.assets.open(ASSET).bufferedReader().use { it.readText() })
    }

    companion object {
        private const val TAG = "OemTelemetry"
        const val ASSET = "oem_telemetry.json"
        const val DOWNLOADED_FILE = "downloaded_oem_telemetry.json"
        const val REMOTE_URL = "https://raw.githubusercontent.com/GuillaumeCHR/VYLIA/main/app/src/main/assets/oem_telemetry.json"
    }
}
