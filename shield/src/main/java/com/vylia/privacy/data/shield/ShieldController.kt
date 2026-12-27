package com.vylia.privacy.data.shield

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.Process
import com.vylia.privacy.domain.shield.BlockMatch
import com.vylia.privacy.domain.shield.BlockedRequest
import com.vylia.privacy.domain.shield.ExodusNetworkTracker
import com.vylia.privacy.domain.shield.Blocklist
import com.vylia.privacy.domain.shield.ShieldBypass
import com.vylia.privacy.domain.shield.ShieldExceptions
import com.vylia.privacy.domain.shield.ShieldFilter
import com.vylia.privacy.domain.shield.ShieldIndicator
import com.vylia.privacy.domain.shield.ShieldState
import com.vylia.privacy.domain.shield.ShieldStatus
import com.vylia.privacy.domain.shield.ShieldTapEffect
import com.vylia.privacy.domain.shield.TrackerCoverage
import com.vylia.privacy.domain.shield.TrackerCoverages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/** Résultat d'un appui sur le contrôle du bouclier, pour l'écran ou la tuile qui l'a reçu. */
sealed interface ShieldTapResult {
    /** Rien d'autre à faire : le bouclier démarre, s'arrête, ou l'appui est sans effet (activation en cours). */
    data object Done : ShieldTapResult

    /** Lancer cette intention (accord VPN d'Android), puis appeler [ShieldController.start] si elle est acceptée. */
    data class NeedsConsent(val intent: Intent) : ShieldTapResult

    /** Afficher le motif du contournement et le geste qui y répond. */
    data class ShowBypass(val bypass: ShieldBypass) : ShieldTapResult
}

/** Résultat de [ShieldController.restore]. */
enum class ShieldRestore {
    /** Éteint par l'utilisateur, ou jamais allumé : rien à faire. */
    NOT_WANTED,

    /** Déjà allumé ou en cours d'allumage. */
    RUNNING,

    /** Rallumé. */
    STARTED,

    /** À rallumer, mais il faut l'utilisateur : accord VPN, autre VPN, ou démarrage refusé en arrière-plan. */
    NEEDS_USER,
}

/**
 * Point d'entrée du Bouclier VYLIA pour l'interface et pour [ShieldVpnService] (même processus) : état en direct,
 * compteur de requêtes bloquées, liste de blocage chargée une seule fois.
 *
 * Seul le total de requêtes bloquées est écrit sur le disque ; les domaines bloqués ne restent qu'en mémoire.
 */
class ShieldController(
    private val context: Context,
    /** Appelé à la première requête bloquée de chaque session (badge « Bouclier actif » côté app). */
    private val onFirstBlock: () -> Unit = {},
) {
    private val prefs = context.getSharedPreferences("vylia_shield", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        ShieldState(
            blockedTotal = prefs.getLong(KEY_TOTAL, 0),
            blockedToday = prefs.getLong(KEY_TODAY, 0),
            blockedDay = prefs.getLong(KEY_DAY, -1),
            filters = ShieldFilter.AVAILABLE.filterTo(HashSet()) { prefs.getBoolean(KEY_FILTER + it.name, true) }
                .ifEmpty { ShieldFilter.AVAILABLE },
            pauseMinutes = prefs.getInt(KEY_PAUSE_MINUTES, ShieldState.PAUSE_STEPS.first())
                .takeIf { it in ShieldState.PAUSE_STEPS } ?: ShieldState.PAUSE_STEPS.first(),
            exceptions = ShieldExceptions.of(prefs.getStringSet(KEY_EXCEPTIONS, null).orEmpty()),
        ),
    )
    val state: StateFlow<ShieldState> = _state.asStateFlow()

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Un DNS privé est réglé sur un service (nom d'hôte) sur le réseau par défaut de VYLIA, suivi en direct. */
    private val privateDnsHostname = MutableStateFlow(false)

    /**
     * VPN présents, avec l'app qui les possède : l'UID de VYLIA pour le bouclier, un autre UID ou [Process.INVALID_UID]
     * pour une autre app (Android masque ce détail aux autres apps). `null` avant Android 11, qui ne le dit pas.
     */
    private val vpnOwners = MutableStateFlow<Map<Network, Int?>>(emptyMap())

    /**
     * État affiché du bouclier, le même pour tous les écrans et la tuile : dérivé en direct du service, du DNS privé et
     * des autres VPN. Un autre VPN qui évince le bouclier ([ShieldVpnService.onRevoke]) le fait passer aussitôt à
     * contourné.
     */
    val indicator: StateFlow<ShieldIndicator> = combine(
        _state.map { it.status }.distinctUntilChanged(),
        privateDnsHostname,
        vpnOwners,
    ) { status, dns, owners -> ShieldIndicator.derive(status, dns, otherVpn(status, owners)) }
        .stateIn(scope, SharingStarted.Eagerly, ShieldIndicator.INACTIVE)

    @Volatile
    private var blocklist: Blocklist? = null

    private val _listVersion = MutableStateFlow(0)

    /** Change à chaque recompilation de la liste : ce que le bouclier bloque de chaque traqueur est à recalculer. */
    val listVersion: StateFlow<Int> = _listVersion.asStateFlow()
    private var unsaved = 0

    init {
        watchVpns()
        watchPrivateDns()
    }

    /** Suit les réseaux VPN, ceux du bouclier compris (distingués par leur propriétaire). */
    private fun watchVpns() {
        @Suppress("DEPRECATION") // Lecture immédiate : les rappels ne partent qu'un peu plus tard.
        vpnOwners.value = connectivity.allNetworks
            .mapNotNull { network -> connectivity.getNetworkCapabilities(network)?.let { network to it } }
            .filter { (_, caps) -> caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
            .associate { (network, caps) -> network to caps.owner() }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        connectivity.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                vpnOwners.update { it + (network to caps.owner()) }
            }

            override fun onLost(network: Network) {
                vpnOwners.update { it - network }
            }
        })
    }

    /**
     * VYLIA est exclue du tunnel : son réseau par défaut est le vrai réseau (Wi-Fi, données mobiles), celui dont Android
     * applique le réglage de DNS privé, réglage global au téléphone.
     */
    private fun watchPrivateDns() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
                privateDnsHostname.value = link.privateDnsServerName != null
            }

            override fun onLost(network: Network) {
                privateDnsHostname.value = false
            }
        })
    }

    private fun NetworkCapabilities.owner(): Int? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ownerUid else null

    /** Avant Android 11, le propriétaire est inconnu : un VPN présent quand le bouclier ne tourne pas est celui d'une autre app. */
    private fun otherVpn(status: ShieldStatus, owners: Map<Network, Int?>): Boolean = owners.values.any { uid ->
        if (uid != null) uid != Process.myUid() else status != ShieldStatus.ON && status != ShieldStatus.STARTING
    }

    /**
     * Appui sur le contrôle du bouclier : le même effet sur tous les écrans et dans la tuile (voir
     * [ShieldIndicator.tapEffect]).
     */
    fun tap(): ShieldTapResult {
        val current = indicator.value
        return when (current.tapEffect) {
            ShieldTapEffect.DEACTIVATE -> {
                stop()
                ShieldTapResult.Done
            }
            ShieldTapEffect.ACTIVATE -> activate()
            ShieldTapEffect.SHOW_BYPASS -> current.bypass?.let(ShieldTapResult::ShowBypass) ?: ShieldTapResult.Done
            ShieldTapEffect.NONE -> ShieldTapResult.Done
        }
    }

    /** Active le bouclier, ou renvoie l'accord à demander d'abord. Sert aussi à reprendre la main sur un autre VPN. */
    fun activate(): ShieldTapResult = consentIntent()?.let(ShieldTapResult::NeedsConsent) ?: run {
        start()
        ShieldTapResult.Done
    }

    /** Listes téléchargées depuis l'app (Paramètres › Bases de données) et leur compilation. */
    val lists = ShieldListStore(context).also {
        // Listes retirées de l'app : la liste compilée avec elles est effacée, la liste embarquée la remplace.
        if (it.dropRetired()) prefs.edit().remove(KEY_SIZE).apply()
    }

    /** Listes actives : celles de base, sauf retirées, et les listes proposées que l'utilisateur a ajoutées. */
    fun enabledLists(): List<ShieldList> =
        ShieldListStore.LISTS.filter { prefs.getBoolean(KEY_LIST + it.id, !it.proposed) }

    fun isListEnabled(list: ShieldList): Boolean = prefs.getBoolean(KEY_LIST + list.id, !list.proposed)

    /** Ajoute ou retire une liste ; la liste du bouclier est à recompiler ensuite ([rebuild]). */
    fun setListEnabled(list: ShieldList, enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LIST + list.id, enabled).apply()
        if (!enabled && list.proposed) lists.remove(list.id)
    }

    /**
     * Liste du bouclier, chargée au démarrage du VPN : la liste compilée depuis les listes téléchargées, sinon la liste
     * embarquée, avec les domaines de logiciels espions mis à jour depuis l'app s'il y en a ([setSpywareDomains]).
     * Appel bloquant. Elle est libérée à l'arrêt du bouclier.
     */
    @Synchronized
    fun blocklist(): Blocklist = blocklist ?: base().also { blocklist = it }

    private fun base(): Blocklist {
        val base = lists.loadCompiled() ?: embedded()
        return spywareDomains?.let(base::withSpyware) ?: base
    }

    /** Liste en vigueur pour une requête : celle déjà chargée, sans attendre ni verrou. */
    internal fun activeBlocklist(): Blocklist? = blocklist

    @Volatile
    private var spywareDomains: Map<String, String>? = null

    /**
     * Domaines que l'app ajoute à la liste, avec le nom affiché à chaque blocage (télémétrie du constructeur, si
     * l'utilisateur l'a demandé). Lus à chaque [rebuild] : changer le choix demande une recompilation.
     */
    @Volatile
    var extraDomains: () -> Map<String, String> = { emptyMap() }

    /**
     * Domaines de logiciels espions téléchargés par l'app (indicateurs MVT), à la place de ceux de la liste embarquée ;
     * `null` revient à la liste embarquée. Pris en compte tout de suite, même bouclier actif.
     */
    @Synchronized
    fun setSpywareDomains(domains: Map<String, String>?) {
        spywareDomains = domains
        if (blocklist != null) blocklist = base()
    }

    /**
     * Recompile la liste après une mise à jour des listes. Si le bouclier tourne, il passe à la nouvelle liste à la
     * requête suivante, sans couper le tunnel. [exodus] : la base Exodus téléchargée par l'app, d'où viennent les
     * traqueurs nommés ; `null` garde ceux de la liste embarquée. Renvoie le nombre de domaines. Appel bloquant.
     */
    fun rebuild(exodus: List<com.vylia.privacy.domain.shield.ExodusNetworkTracker>? = null): Int {
        val result = lists.compile(enabledLists(), { embeddedSnapshot() }, exodus, extraDomains())
        val size = result.web + result.mobile
        prefs.edit().putInt(KEY_SIZE, size).apply()
        synchronized(this) { if (blocklist != null) blocklist = base() }
        _listVersion.update { it + 1 }
        return size
    }

    /**
     * Ce que la liste en vigueur bloque de chaque traqueur, avec les filtrages actifs ([TrackerCoverages]). Ne garde
     * pas la liste en mémoire si le bouclier ne tourne pas. Appel bloquant.
     */
    fun coverage(trackers: List<ExodusNetworkTracker>): Map<String, TrackerCoverage> =
        TrackerCoverages.of(trackers, blocklist ?: base(), filters(), exceptions())

    /** Nombre de domaines de la liste en vigueur, sans la garder en mémoire si le bouclier ne tourne pas. */
    fun domainCount(): Int {
        prefs.getInt(KEY_SIZE, 0).takeIf { it > 0 }?.let { return it }
        return (blocklist ?: base()).size
    }

    private fun assetText(): String = context.assets.open(ASSET).bufferedReader().use { it.readText() }

    private fun embedded(): Blocklist = Blocklist.parse(assetText())

    private fun embeddedSnapshot(): Blocklist.Snapshot = Blocklist.snapshot(assetText())

    /** Intention à lancer pour obtenir l'accord de l'utilisateur, ou `null` s'il est déjà donné. */
    fun consentIntent(): Intent? = VpnService.prepare(context)

    /** Un VPN d'une autre app est actif : activer le bouclier le remplacera. */
    fun otherVpnActive(): Boolean {
        val status = _state.value.status
        if (status == ShieldStatus.ON || status == ShieldStatus.STARTING) return false
        return otherVpn(status, vpnOwners.value)
    }

    fun start() {
        _state.update { it.copy(status = ShieldStatus.STARTING) }
        context.startService(Intent(context, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_START))
    }

    /** Arrêt demandé par l'utilisateur : le bouclier ne sera plus rallumé de lui-même. */
    fun stop() {
        setWanted(false)
        context.startService(Intent(context, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_STOP))
    }

    /**
     * Met le bouclier en pause pour la durée choisie : le VPN reste en place mais laisse tout passer, puis le filtrage
     * reprend seul à l'heure dite, sans rien relancer (Android limite les démarrages en arrière-plan).
     */
    fun pause(now: Long = System.currentTimeMillis()) {
        _state.update { if (it.status == ShieldStatus.ON) it.copy(pausedUntil = now + it.pauseMinutes * 60_000L) else it }
    }

    /** Durée de la prochaine pause (mémorisée) ; une pause en cours est prolongée ou raccourcie d'autant. */
    fun setPauseMinutes(minutes: Int) {
        if (minutes !in ShieldState.PAUSE_STEPS) return
        _state.update { s ->
            val until = s.pausedUntil?.let { it + (minutes - s.pauseMinutes) * 60_000L }
            s.copy(pauseMinutes = minutes, pausedUntil = until)
        }
        prefs.edit().putInt(KEY_PAUSE_MINUTES, minutes).apply()
    }

    /** Active ou coupe un filtrage ; le dernier actif ne peut pas être coupé (c'est le rôle de l'interrupteur). */
    fun setFilter(filter: ShieldFilter, enabled: Boolean) {
        if (filter !in ShieldFilter.AVAILABLE) return
        val next = _state.updateAndGet { s ->
            val filters = if (enabled) s.filters + filter else s.filters - filter
            if (filters.isEmpty()) s else s.copy(filters = filters)
        }
        prefs.edit().putBoolean(KEY_FILTER + filter.name, filter in next.filters).apply()
    }

    /** Filtrages appliqués par le VPN, lus à chaque requête. */
    internal fun filters(): Set<ShieldFilter> = _state.value.filters

    /** Exceptions de l'utilisateur, lues par le VPN à chaque requête bloquée. */
    internal fun exceptions(): ShieldExceptions = _state.value.exceptions

    /**
     * « Ne plus bloquer » : [domain] et ses sous-domaines passent dès la requête suivante, même bouclier actif, et
     * sortent des derniers blocages. La couverture des traqueurs (score avec le bouclier) est recalculée.
     */
    fun addException(domain: String) = setExceptions { it + domain }

    /** « Bloquer de nouveau ». */
    fun removeException(domain: String) = setExceptions { it - domain }

    private fun setExceptions(change: (ShieldExceptions) -> ShieldExceptions) {
        val next = _state.updateAndGet { s ->
            val exceptions = change(s.exceptions)
            s.copy(exceptions = exceptions, recent = s.recent.filterNot { !it.spyware && exceptions.covers(it.domain) })
        }
        prefs.edit().putStringSet(KEY_EXCEPTIONS, HashSet(next.exceptions.domains)).apply()
        _listVersion.update { it + 1 }
    }

    fun resume() {
        _state.update { it.copy(pausedUntil = null) }
    }

    /** Lu par le VPN à chaque requête. */
    internal fun isPaused(): Boolean = _state.value.isPaused(System.currentTimeMillis())

    /**
     * Rallume le bouclier s'il était allumé et qu'il s'est arrêté sans que l'utilisateur le coupe : mise à jour de
     * VYLIA (Android arrête l'app sans prévenir le service), ou app arrêtée par Android. Un autre VPN qui a pris la place
     * ou un arrêt demandé l'en empêchent.
     */
    fun restore(): ShieldRestore {
        if (!prefs.getBoolean(KEY_WANTED, false)) return ShieldRestore.NOT_WANTED
        val status = _state.value.status
        if (status == ShieldStatus.ON || status == ShieldStatus.STARTING) return ShieldRestore.RUNNING
        if (consentIntent() != null || otherVpnActive()) return ShieldRestore.NEEDS_USER
        return try {
            start()
            ShieldRestore.STARTED
        } catch (_: IllegalStateException) {
            // Android refuse parfois de démarrer un service depuis l'arrière-plan.
            _state.update { it.copy(status = status) }
            ShieldRestore.NEEDS_USER
        }
    }

    private fun setWanted(wanted: Boolean) {
        if (prefs.getBoolean(KEY_WANTED, false) != wanted) prefs.edit().putBoolean(KEY_WANTED, wanted).apply()
    }

    internal fun onStatus(status: ShieldStatus) {
        // Allumé : à rallumer après une mise à jour. Évincé par un autre VPN, ou coupé dans les réglages d'Android : non.
        when (status) {
            ShieldStatus.ON -> setWanted(true)
            ShieldStatus.REVOKED -> setWanted(false)
            else -> Unit
        }
        _state.update {
            when {
                status == ShieldStatus.ON && it.status != ShieldStatus.ON -> it.copy(status = status, blockedSession = 0, pausedUntil = null)
                status != ShieldStatus.ON -> it.copy(status = status, pausedUntil = null)
                else -> it.copy(status = status)
            }
        }
        if (status != ShieldStatus.ON && status != ShieldStatus.STARTING) {
            flush()
            // Bouclier arrêté : la liste (environ 2 Mo) n'a plus à rester en mémoire.
            synchronized(this) { blocklist = null }
        }
    }

    /** Appelé par le fil de lecture du VPN, un seul à la fois. */
    internal fun onBlocked(domain: String, match: BlockMatch) {
        val now = System.currentTimeMillis()
        val next = _state.updateAndGet { it.onBlocked(BlockedRequest(domain, match.trackerName, now, spyware = match.filter == null), today()) }
        if (next.blockedSession == 1L) onFirstBlock()
        if (++unsaved >= SAVE_EVERY) flush()
    }

    /** Supprimer mes données : le total repart de zéro (l'état en cours du bouclier est gardé). */
    fun clear() {
        _state.update { it.copy(blockedSession = 0, blockedTotal = 0, blockedToday = 0, recent = emptyList()) }
        flush()
    }

    @Synchronized
    private fun flush() {
        unsaved = 0
        val state = _state.value
        prefs.edit()
            .putLong(KEY_TOTAL, state.blockedTotal)
            .putLong(KEY_TODAY, state.blockedToday)
            .putLong(KEY_DAY, state.blockedDay)
            .apply()
    }

    /** Requêtes bloquées aujourd'hui (jour local). */
    fun blockedToday(): Long = _state.value.blockedOn(today())

    companion object {
        const val ASSET = "shield_blocklist.json"
        private const val KEY_TOTAL = "blocked_total"
        private const val KEY_TODAY = "blocked_today"
        private const val KEY_DAY = "blocked_day"

        /** Jour local, au sens de `LocalDate.toEpochDay`. */
        fun today(): Long = java.time.LocalDate.now().toEpochDay()
        private const val KEY_FILTER = "filter_"
        private const val KEY_PAUSE_MINUTES = "pause_minutes"
        private const val KEY_LIST = "list_"
        private const val KEY_EXCEPTIONS = "exceptions"
        private const val KEY_SIZE = "domain_count"
        private const val KEY_WANTED = "wanted_on"
        /** Le total est écrit toutes les [SAVE_EVERY] requêtes bloquées, et à l'arrêt du bouclier. */
        private const val SAVE_EVERY = 25
    }
}
