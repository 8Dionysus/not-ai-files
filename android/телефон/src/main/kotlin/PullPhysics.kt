package work.maister.polka.local

import kotlin.math.exp

internal enum class PullIntent { None, Refresh, Vault }

/** Raw travel is finger distance; displacement keeps the panel elastic and capped. */
internal object PullMath {
    fun threshold(visualGate: Float): Float = visualGate * 2f
    fun deepThreshold(visualGate: Float): Float = threshold(visualGate) * 2.75f
    fun intent(raw: Float, gate: Float, deep: Boolean): PullIntent = when {
        gate <= 0f -> PullIntent.None
        deep && raw >= deepThreshold(gate) -> PullIntent.Vault
        raw >= threshold(gate) -> PullIntent.Refresh
        else -> PullIntent.None
    }
    fun displacement(raw: Float, visualGate: Float, deep: Boolean): Float {
        if (visualGate <= 0f) return 0f
        val d = raw.coerceAtLeast(0f)
        val gate = threshold(visualGate)
        if (d <= gate) return d * .5f
        if (!deep) return visualGate + visualGate * .55f * (1f - exp(-(d - gate) / visualGate))
        val limit = deepThreshold(visualGate)
        val second = visualGate + (limit - gate) * .28f
        return if (d <= limit) visualGate + (d-gate)*.28f
        else second + visualGate*.5f*(1f-exp(-(d-limit)/visualGate))
    }
}
