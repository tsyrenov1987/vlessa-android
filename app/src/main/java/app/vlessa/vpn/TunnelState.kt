package app.vlessa.vpn

import app.vlessa.core.Proof
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface TunnelState {
    data object Off : TunnelState

    /** Fetching the catalogue and starting the switchboard. */
    data object Loading : TunnelState

    /** Waiting for the first delivery proof; [attempt] > 1 after failed proofs, with the last [error]. */
    data class Proving(val attempt: Int, val error: String = "") : TunnelState

    /** Traffic is routed; [proof] is what made it so. */
    data class On(val proof: Proof, val sinceMs: Long, val fromSaved: Boolean) : TunnelState

    data class Failed(val reason: Reason, val detail: String = "") : TunnelState

    enum class Reason { NO_CATALOGUE, CATALOGUE, PERMISSION, ESTABLISH, TUNNEL }
}

/** Shared by the service and the UI (same process). */
object Tunnel {
    val state = MutableStateFlow<TunnelState>(TunnelState.Off)
}
