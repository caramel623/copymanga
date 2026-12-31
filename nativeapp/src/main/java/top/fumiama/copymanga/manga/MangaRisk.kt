package top.fumiama.copymanga.manga

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

enum class MangaTransport { WIFI, CELLULAR, OTHER }

data class MangaNetworkState(
    val transport: MangaTransport,
    val networkKey: String?,
    val cellularAvailable: Boolean
)

enum class MangaRiskAction { RETRY_CELLULAR, WIFI_COOLDOWN, ROTATE_RETRY, FAIL }

object MangaRiskPolicy {
    val DEFAULT_BACKOFF_MS = longArrayOf(5 * 60_000L, 15 * 60_000L, 30 * 60_000L, 60 * 60_000L)

    fun cooldownMs(strikes: Int, waitSeconds: Int?): Long {
        val serverWait = waitSeconds?.takeIf { it > 0 }?.let { it * 1000L }
        if (serverWait != null) return serverWait
        val index = (strikes.coerceAtLeast(1) - 1).coerceAtMost(DEFAULT_BACKOFF_MS.lastIndex)
        return DEFAULT_BACKOFF_MS[index]
    }

    fun remainingMs(untilMs: Long, nowMs: Long): Long = (untilMs - nowMs).coerceAtLeast(0L)

    fun action(
        transport: MangaTransport,
        allowCellularRetry: Boolean,
        cellularAvailable: Boolean,
        alreadyRetriedCellular: Boolean,
        alreadyRetriedOther: Boolean
    ): MangaRiskAction = when {
        transport == MangaTransport.WIFI &&
            allowCellularRetry && cellularAvailable && !alreadyRetriedCellular -> MangaRiskAction.RETRY_CELLULAR
        transport == MangaTransport.WIFI -> MangaRiskAction.WIFI_COOLDOWN
        !alreadyRetriedOther -> MangaRiskAction.ROTATE_RETRY
        else -> MangaRiskAction.FAIL
    }
}

class MangaRiskStore(
    context: Context,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("manga_risk", Context.MODE_PRIVATE)
    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)

    fun networkState(): MangaNetworkState {
        val cm = connectivity ?: return MangaNetworkState(MangaTransport.OTHER, null, false)
        val active = cm.activeNetwork
        val caps = active?.let { cm.getNetworkCapabilities(it) }
        val all = cm.allNetworks ?: emptyArray()
        fun capsOf(network: Network?) = network?.let { cm.getNetworkCapabilities(it) }

        val isVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val underlying = if (isVpn) {
            all.firstOrNull { network ->
                val c = capsOf(network) ?: return@firstOrNull false
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } ?: all.firstOrNull { network ->
                val c = capsOf(network) ?: return@firstOrNull false
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        } else null

        val transport = when {
            caps == null -> MangaTransport.OTHER
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> MangaTransport.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> MangaTransport.CELLULAR
            isVpn && underlying != null &&
                capsOf(underlying)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> MangaTransport.WIFI
            isVpn && underlying != null &&
                capsOf(underlying)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> MangaTransport.CELLULAR
            else -> MangaTransport.OTHER
        }

        val cellular = all.firstOrNull { network ->
            val c = capsOf(network) ?: return@firstOrNull false
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        val keyNetwork = if (isVpn) underlying ?: active else active
        return MangaNetworkState(transport, keyNetwork?.toString(), cellular != null)
    }

    fun cellularNetwork(): Network? {
        val cm = connectivity ?: return null
        return (cm.allNetworks ?: emptyArray()).firstOrNull { network ->
            val c = cm.getNetworkCapabilities(network) ?: return@firstOrNull false
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }

    fun cooldownRemainingMs(): Long {
        val state = networkState()
        if (state.transport != MangaTransport.WIFI) return 0L
        val savedKey = prefs.getString(KEY_NETWORK, null)
        if (savedKey != state.networkKey) {
            clearWifiRisk()
            return 0L
        }
        return MangaRiskPolicy.remainingMs(prefs.getLong(KEY_UNTIL, 0L), now())
    }

    fun registerWifiRisk(waitSeconds: Int?): Long {
        val state = networkState()
        if (state.transport != MangaTransport.WIFI) return 0L
        val sameNetwork = prefs.getString(KEY_NETWORK, null) == state.networkKey
        val strikes = if (sameNetwork) prefs.getInt(KEY_STRIKES, 0) + 1 else 1
        val duration = MangaRiskPolicy.cooldownMs(strikes, waitSeconds)
        prefs.edit()
            .putString(KEY_NETWORK, state.networkKey)
            .putInt(KEY_STRIKES, strikes)
            .putLong(KEY_UNTIL, now() + duration)
            .apply()
        return duration
    }

    fun clearWifiRisk() {
        prefs.edit().remove(KEY_NETWORK).remove(KEY_STRIKES).remove(KEY_UNTIL).apply()
    }

    fun reset() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_NETWORK = "wifi_network_key"
        const val KEY_STRIKES = "wifi_strikes"
        const val KEY_UNTIL = "wifi_cooldown_until"
    }
}

class MangaRequestPacer(
    private val now: () -> Long = System::currentTimeMillis,
    private val sleep: (Long) -> Unit = { if (it > 0) Thread.sleep(it) }
) {
    private var lastRequestAt: Long? = null

    @Synchronized
    fun await(transport: MangaTransport) {
        val minInterval = if (transport == MangaTransport.WIFI) 500L else 200L
        val last = lastRequestAt
        if (last != null) {
            val wait = minInterval - (now() - last)
            if (wait > 0) {
                sleep(wait)
                lastRequestAt = now()
                return
            }
        }
        lastRequestAt = now()
    }

    companion object {
        val shared = MangaRequestPacer()
    }
}
