package com.vylia.privacy.ui.act

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vylia.privacy.VyliaApplication
import com.vylia.privacy.data.alternatives.AlternativesRepository
import com.vylia.privacy.data.apps.UsageStatsReader
import com.vylia.privacy.data.dns.PrivateDnsRepository
import com.vylia.privacy.data.dns.PrivateDnsStatus
import com.vylia.privacy.data.shield.ShieldController
import com.vylia.privacy.domain.shield.ShieldFilter
import com.vylia.privacy.domain.shield.ShieldState
import com.vylia.privacy.domain.act.AlternativeCatalogue
import com.vylia.privacy.domain.act.PrivateDnsCatalogue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Accès aux données d'utilisation et dernière utilisation de chaque app (`null` tant qu'il n'est pas accordé). */
data class UsageState(val hasAccess: Boolean = false, val lastUsed: Map<String, Long>? = null)

/** Données propres à l'onglet Agir ; les apps, les règles et les récompenses viennent de ScanViewModel. */
/** Résultat de « Mettre à jour la liste » des services DNS. */
enum class DnsListUpdate { RUNNING, UPDATED, UNCHANGED, FAILED }

class ActViewModel(
    private val usageStatsReader: UsageStatsReader,
    private val alternatives: AlternativesRepository,
    private val privateDns: PrivateDnsRepository,
    private val shieldController: ShieldController,
    private val databases: com.vylia.privacy.data.databases.DatabaseCenter,
    private val companies: com.vylia.privacy.data.databases.CompaniesRepository,
    private val lighterVariants: com.vylia.privacy.data.alternatives.LighterVariantsRepository,
    private val hagezi: com.vylia.privacy.data.hagezi.HageziRepository,
    private val settings: com.vylia.privacy.data.preferences.SettingsRepository,
) : ViewModel() {

    /** Entreprise derrière un domaine bloqué (AdGuard companiesdb), si la base a été téléchargée. */
    fun company(domain: String): com.vylia.privacy.domain.databases.Company? = companies.lookup(domain)

    val shield: StateFlow<ShieldState> = shieldController.state

    /** Domaines de la liste de blocage (`null` le temps de la lire). */
    private val _blocklistSize = MutableStateFlow<Int?>(null)
    val blocklistSize: StateFlow<Int?> = _blocklistSize.asStateFlow()

    private val _otherVpn = MutableStateFlow(false)
    val otherVpn: StateFlow<Boolean> = _otherVpn.asStateFlow()

    init {
        // Lecture anticipée : le bouclier démarre ensuite sans attendre la liste.
        viewModelScope.launch { _blocklistSize.value = withContext(Dispatchers.IO) { runCatching { shieldController.domainCount() }.getOrNull() } }
    }

    /** Marque du téléphone dont le Bouclier peut bloquer la télémétrie ; `null` si aucune liste ne la couvre. */
    val oemBrand: com.vylia.privacy.domain.hagezi.HageziExtract.Brand? get() = hagezi.phoneBrand

    val blockOemTelemetry: StateFlow<Boolean> = settings.blockOemTelemetry

    /** Ajoute ou retire la télémétrie du constructeur de la liste du Bouclier, puis la recompile. */
    fun setBlockOemTelemetry(enabled: Boolean) {
        settings.setBlockOemTelemetry(enabled)
        rebuildShield()
    }

    /** Nombre de serveurs de DNS chiffré que le Bouclier peut bloquer. */
    val dohCount: Int get() = hagezi.extract.doh.size

    val blockDnsBypass: StateFlow<Boolean> = settings.blockDnsBypass

    fun setBlockDnsBypass(enabled: Boolean) {
        settings.setBlockDnsBypass(enabled)
        rebuildShield()
    }

    /** Apps installées dont le Bouclier peut bloquer le pistage intégré. */
    private val _trackedApps = MutableStateFlow<List<com.vylia.privacy.domain.hagezi.HageziExtract.App>>(emptyList())
    val trackedApps: StateFlow<List<com.vylia.privacy.domain.hagezi.HageziExtract.App>> = _trackedApps.asStateFlow()

    val blockAppTrackers: StateFlow<Set<String>> = settings.blockAppTrackers

    fun setBlockAppTrackers(id: String, enabled: Boolean) {
        settings.setBlockAppTrackers(id, enabled)
        rebuildShield()
    }

    /** Serveur DNS privé lors de la dernière compilation : s'il change, le serveur épargné change aussi. */
    private var compiledPrivateDns: String? = privateDns.configuredHostname()

    private fun rebuildShield() {
        compiledPrivateDns = privateDns.configuredHostname()
        viewModelScope.launch {
            runCatching { databases.rebuildShield() }
            _blocklistSize.value = withContext(Dispatchers.IO) { runCatching { shieldController.domainCount() }.getOrNull() }
        }
    }

    /** Intention d'accord VPN à lancer avant [startShield], ou `null` si l'accord est déjà donné. */
    fun shieldConsentIntent() = shieldController.consentIntent()

    fun startShield() = shieldController.start()

    fun stopShield() = shieldController.stop()

    fun pauseShield() = shieldController.pause()

    fun resumeShield() = shieldController.resume()

    fun setShieldPauseMinutes(minutes: Int) = shieldController.setPauseMinutes(minutes)

    fun addShieldException(domain: String) = shieldController.addException(domain)

    fun removeShieldException(domain: String) = shieldController.removeException(domain)

    fun setShieldFilter(filter: ShieldFilter, enabled: Boolean) = shieldController.setFilter(filter, enabled)

    fun refreshShieldContext() {
        _otherVpn.value = shieldController.otherVpnActive()
        viewModelScope.launch { _trackedApps.value = withContext(Dispatchers.IO) { runCatching { hagezi.installedApps() }.getOrDefault(emptyList()) } }
        // Au retour des réglages, le DNS privé a pu changer : son serveur ne doit jamais rester bloqué.
        if (settings.blockDnsBypass.value && privateDns.configuredHostname() != compiledPrivateDns) rebuildShield()
    }

    val dnsCatalogue: StateFlow<PrivateDnsCatalogue> = privateDns.catalogue

    private val _dnsStatus = MutableStateFlow<PrivateDnsStatus>(PrivateDnsStatus.NoNetwork)
    val dnsStatus: StateFlow<PrivateDnsStatus> = _dnsStatus.asStateFlow()

    private val _dnsListUpdate = MutableStateFlow<DnsListUpdate?>(null)
    val dnsListUpdate: StateFlow<DnsListUpdate?> = _dnsListUpdate.asStateFlow()

    /** Au retour des réglages Android : le DNS privé vient peut-être d'être activé ou désactivé. */
    fun refreshDnsStatus() {
        _dnsStatus.value = privateDns.status()
    }

    fun updateDnsList() {
        if (_dnsListUpdate.value == DnsListUpdate.RUNNING) return
        viewModelScope.launch {
            _dnsListUpdate.value = DnsListUpdate.RUNNING
            val summary = databases.updateOne("private_dns")
            _dnsListUpdate.value = when {
                summary.failed.isNotEmpty() -> DnsListUpdate.FAILED
                summary.updated.isNotEmpty() -> DnsListUpdate.UPDATED
                else -> DnsListUpdate.UNCHANGED
            }
        }
    }

    private val _usage = MutableStateFlow(UsageState())
    val usage: StateFlow<UsageState> = _usage.asStateFlow()

    val catalogue: AlternativeCatalogue get() = alternatives.catalogue

    /** Versions allégées mieux notées (Gérer › Alternatives). */
    val lighter: com.vylia.privacy.domain.act.LighterVariants get() = lighterVariants.variants

    /** À chaque retour sur l'écran : l'utilisateur vient peut-être d'accorder l'accès dans les réglages. */
    fun refreshUsage() {
        viewModelScope.launch {
            _usage.value = withContext(Dispatchers.IO) {
                val lastUsed = usageStatsReader.lastUsed()
                UsageState(hasAccess = lastUsed != null, lastUsed = lastUsed)
            }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as VyliaApplication).container
                ActViewModel(
                    container.usageStatsReader,
                    container.alternativesRepository,
                    container.privateDnsRepository,
                    container.shieldController,
                    container.databaseCenter,
                    container.companiesRepository,
                    container.lighterVariantsRepository,
                    container.hageziRepository,
                    container.settingsRepository,
                )
            }
        }
    }
}
