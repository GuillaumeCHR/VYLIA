package com.vylia.privacy.data.hagezi

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.vylia.privacy.domain.databases.Fetch
import com.vylia.privacy.domain.databases.Outcome
import com.vylia.privacy.domain.databases.text
import com.vylia.privacy.domain.hagezi.HageziExtract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Ce que l'utilisateur a choisi de bloquer en plus, lu à chaque compilation de la liste du Bouclier. */
data class HageziChoices(
    val oemTelemetry: Boolean = false,
    val dnsBypass: Boolean = false,
    /** Identifiants des apps ([HageziExtract.App.id]) dont le pistage intégré est bloqué. */
    val apps: Set<String> = emptySet(),
)

/**
 * L'extrait HaGeZi : la liste de l'app, ou sa dernière version téléchargée depuis le dépôt VYLIA (Paramètres › Bases
 * de données). Les choix sont gardés dans les réglages ; le Bouclier lit [blockedDomains] à chaque compilation.
 */
class HageziRepository(
    private val context: Context,
    private val choices: () -> HageziChoices,
    /** Serveur DNS privé réglé sur le téléphone, jamais bloqué. */
    private val privateDnsHost: () -> String? = { null },
    /** Nom affiché dans les derniers blocages pour un serveur de DNS chiffré. */
    private val dohName: () -> String = { "DNS" },
) {

    private val downloaded = File(context.filesDir, DOWNLOADED_FILE)

    @Volatile
    private var loaded: HageziExtract? = null

    val extract: HageziExtract
        get() = loaded ?: load().also { loaded = it }

    /** La marque du téléphone, si une liste la couvre. */
    val phoneBrand: HageziExtract.Brand?
        get() = extract.brandFor(Build.MANUFACTURER, Build.BRAND)

    /** Les apps couvertes installées sur le téléphone. */
    fun installedApps(): List<HageziExtract.App> = extract.appsAmong(::isInstalled)

    val size: Int get() = extract.size

    /** Domaines à ajouter au Bouclier, avec le nom affiché à chaque blocage : vide si aucune option n'est active. */
    fun blockedDomains(): Map<String, String> {
        val chosen = choices()
        val out = LinkedHashMap<String, String>()
        if (chosen.dnsBypass) {
            val name = dohName()
            extract.dohExcept(privateDnsHost()).forEach { out[it] = name }
        }
        if (chosen.apps.isNotEmpty()) {
            installedApps().filter { it.id in chosen.apps }.forEach { app -> app.domains.forEach { out[it] = app.name } }
        }
        if (chosen.oemTelemetry) {
            phoneBrand?.let { brand -> brand.domains.forEach { out[it] = brand.name } }
        }
        return out
    }

    suspend fun update(fetch: Fetch): Outcome = withContext(Dispatchers.IO) {
        val text = fetch.text(REMOTE_URL, HageziExtract.MAX_BYTES.toLong()) ?: return@withContext Outcome.Unchanged
        val fresh = HageziExtract.parse(text)
        val tmp = File(context.filesDir, "$DOWNLOADED_FILE.tmp")
        tmp.writeText(text)
        check(tmp.renameTo(downloaded)) { "installation impossible" }
        loaded = fresh
        Outcome.Installed(fresh.size)
    }

    private fun isInstalled(packageName: String): Boolean = try {
        context.packageManager.getApplicationInfo(packageName, 0).enabled
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun load(): HageziExtract {
        if (downloaded.exists()) {
            try {
                return HageziExtract.parse(downloaded.readText())
            } catch (e: Exception) {
                Log.w(TAG, "Extrait HaGeZi téléchargé illisible, version de l'app utilisée", e)
            }
        }
        return HageziExtract.parse(context.assets.open(ASSET).bufferedReader().use { it.readText() })
    }

    companion object {
        private const val TAG = "Hagezi"
        const val ASSET = "hagezi_extract.json"
        const val DOWNLOADED_FILE = "downloaded_hagezi_extract.json"
        const val REMOTE_URL = "https://raw.githubusercontent.com/GuillaumeCHR/VYLIA/main/app/src/main/assets/hagezi_extract.json"
    }
}
