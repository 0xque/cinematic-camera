package com.cinematic.camera.color

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StillLookRecipeTest {
    @Test fun adjacentBrightAndDarkPhotosGetIndependentRecipes() {
        val bright = checkNotNull(StillLookRecipe.fromSample(graySample(230)))
        val dark = checkNotNull(StillLookRecipe.fromSample(graySample(36)))

        assertEquals("Soft Portrait", bright.lookName)
        assertEquals("Moonlit", dark.lookName)
        assertTrue(bright.exposureEv < 0f)
        assertTrue(dark.exposureEv > 0f)
        assertEquals(bright, StillLookRecipe.fromSample(graySample(230)))
    }

    @Test fun renderingUsesSeparatePixelsAndKeepsExposureEndpoints() {
        val original = intArrayOf(0xff000000.toInt(), 0xff464646.toInt(), 0xffffffff.toInt())
        val recipe = checkNotNull(StillLookRecipe.fromSample(graySample(36)))
        val adjusted = recipe.render(original)
        val exposureOnly = recipe.copy(strength = 0f).render(original)

        assertArrayEquals(intArrayOf(0xff000000.toInt(), 0xff464646.toInt(), 0xffffffff.toInt()), original)
        assertNotEquals(original[1], adjusted[1])
        assertEquals(original[0], exposureOnly[0])
        assertTrue((exposureOnly[1] and 255) > 70)
        assertEquals(original[2], exposureOnly[2])
    }

    @Test fun nearBlackAndMalformedSamplesHaveNoRecipe() {
        assertNull(StillLookRecipe.fromSample(graySample(2)))
        assertNull(StillLookRecipe.fromSample(byteArrayOf(1, 2, 3)))
    }

    private fun graySample(value: Int) = ByteArray(64 * 36 * 4) { index ->
        if (index % 4 == 3) 255.toByte() else value.toByte()
    }
}
