package app.familytv.rdplus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whether Family TV+ (RD+) is on for this TV. Every build carries the RD+ code, and it stays dormant until the portal
 * says `plus: true` for the paired profile, in its device config or heartbeat. While this is off:
 *  - no RD+ screen or chooser is composed,
 *  - the native library is never loaded (nothing touches `NativeResolver`; the resolver service is never bound),
 *  - and no RD+ request (portal key, metadata, provider) is made.
 * It starts off, goes off on any unpaired, failed or `plus`-less answer, and only a paired answer with `plus: true`
 * turns it on. [RdplusPolicy.entitled] repeats the check on the portal's fresh answer at every resolver boundary.
 */
object PlusGate {
    var enabled by mutableStateOf(false)
        private set

    /** The portal's latest answer for this TV: [paired] and the profile's [plus] switch (missing counts as off). */
    fun apply(paired: Boolean, plus: Boolean?) {
        enabled = RdplusPolicy.entitled(paired, plus)
    }

    /** Off at once: unpaired, token rejected, or the portal forgot this TV. */
    fun off() {
        enabled = false
    }
}
