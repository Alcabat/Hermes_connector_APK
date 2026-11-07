package com.alcabat.hermesconnector.vpn

import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.alcabat.hermesconnector.data.Profile
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

sealed interface VpnState {
    data object Down : VpnState
    data object Connecting : VpnState
    data class Up(val profileId: String, val profileName: String) : VpnState
    data class Error(val message: String) : VpnState
}

/**
 * Tunnel WireGuard intégré à l'application (bibliothèque officielle com.wireguard.android:tunnel,
 * implémentation userspace wireguard-go). Un seul tunnel actif à la fois.
 */
class WireGuardManager(private val context: Context) {
    private val backend by lazy { GoBackend(context.applicationContext) }
    private val mutex = Mutex()
    private var current: AppTunnel? = null

    private val _state = MutableStateFlow<VpnState>(VpnState.Down)
    val state: StateFlow<VpnState> = _state.asStateFlow()

    private inner class AppTunnel(val profileId: String, val label: String) : Tunnel {
        override fun getName(): String = "hermes"
        override fun onStateChange(newState: Tunnel.State) {
            if (newState == Tunnel.State.DOWN && current === this) {
                current = null
                _state.value = VpnState.Down
            }
        }
    }

    /** Intent d'autorisation VPN à lancer si l'utilisateur n'a pas encore accepté (null sinon). */
    fun permissionIntent(): Intent? = VpnService.prepare(context)

    fun validate(config: String): String? = try {
        Config.parse(ByteArrayInputStream(config.toByteArray()))
        null
    } catch (e: Exception) {
        e.message ?: "Configuration WireGuard invalide"
    }

    suspend fun connect(profile: Profile): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (current?.profileId == profile.id && _state.value is VpnState.Up) return@withLock true
            _state.value = VpnState.Connecting
            try {
                current?.let { backend.setState(it, Tunnel.State.DOWN, null) }
                current = null
                val config = Config.parse(ByteArrayInputStream(profile.wireGuardConfig.toByteArray()))
                val tunnel = AppTunnel(profile.id, profile.name)
                backend.setState(tunnel, Tunnel.State.UP, config)
                current = tunnel
                _state.value = VpnState.Up(profile.id, profile.name)
                true
            } catch (e: Exception) {
                current = null
                _state.value = VpnState.Error(e.message ?: e.javaClass.simpleName)
                false
            }
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                current?.let { backend.setState(it, Tunnel.State.DOWN, null) }
            } catch (_: Exception) {
            }
            current = null
            _state.value = VpnState.Down
        }
    }
}
