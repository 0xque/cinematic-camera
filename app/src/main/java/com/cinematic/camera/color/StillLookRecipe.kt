package com.cinematic.camera.color

import kotlin.math.pow
import kotlin.math.roundToInt

internal data class StillLookRecipe(val lookName: String, val strength: Float, val exposureEv: Float) {
    init {
        require(strength in 0f..1f && exposureEv in -0.45f..0.55f)
    }

    fun render(source: IntArray): IntArray {
        val cube = requireNotNull(originalLooks.firstOrNull { it.name == lookName }?.cube)
        val gain = 2f.pow(exposureEv)
        val ramp = FloatArray(256) { channel ->
            val encoded = channel / 255f
            val linear = if (encoded <= .04045f) encoded / 12.92f else ((encoded + .055f) / 1.055f).pow(2.4f)
            // Keep the endpoints fixed while lifting or lowering the midtones.
            val exposed = linear * gain / (1f + (gain - 1f) * linear)
            if (exposed <= .0031308f) exposed * 12.92f else 1.055f * exposed.pow(1f / 2.4f) - .055f
        }
        val mapped = FloatArray(3)
        fun blend(input: Float, output: Float) =
            ((input + (output - input) * strength).coerceIn(0f, 1f) * 255f).roundToInt()

        return IntArray(source.size) { i ->
            val rgb = source[i]
            val r = ramp[rgb shr 16 and 255]
            val g = ramp[rgb shr 8 and 255]
            val b = ramp[rgb and 255]
            cube.sampleInto(r, g, b, mapped)
            (255 shl 24) or (blend(r, mapped[0]) shl 16) or (blend(g, mapped[1]) shl 8) or blend(b, mapped[2])
        }
    }

    companion object {
        fun fromSample(rgba: ByteArray): StillLookRecipe? {
            val stats = SceneAutoLook.measure(rgba) ?: return null
            val choice = SceneAutoLook.recommend(stats) ?: return null
            val exposure = when {
                stats.brightness < .32f -> ((.32f - stats.brightness) * 2f).coerceAtMost(.55f)
                stats.brightness > .68f -> ((.68f - stats.brightness) * 2f).coerceAtLeast(-.45f)
                else -> 0f
            }
            val protectedExposure = if (stats.brightShare > .12f) exposure.coerceAtMost(.10f) else exposure
            return StillLookRecipe(choice.name, choice.strength, protectedExposure)
        }
    }
}
