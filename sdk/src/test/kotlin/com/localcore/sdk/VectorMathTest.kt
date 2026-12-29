package com.localcore.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VectorMathTest {
    @Test
    fun normalizesAndComputesCosineSimilarity() {
        val a = VectorMath.l2Normalize(floatArrayOf(3f, 4f, 0f))
        assertEquals(0.6f, a[0], 1e-5f)
        assertEquals(0.8f, a[1], 1e-5f)
        assertEquals(1.0f, VectorMath.cosineSimilarity(a, a), 1e-5f)

        val ortho = floatArrayOf(0f, 0f, 1f)
        assertEquals(0.0f, VectorMath.cosineSimilarity(a, ortho), 1e-5f)
        assertTrue(VectorMath.cosineSimilarity(a, floatArrayOf(1f, 1f, 0f)) > 0.9f)
    }

    @Test
    fun mapsFeatureStatusCodes() {
        assertEquals(FeatureStatus.AVAILABLE, FeatureStatus.fromCode(0))
        assertEquals(FeatureStatus.PENDING_APPROVAL, FeatureStatus.fromCode(5))
        assertEquals(FeatureStatus.UNAVAILABLE, FeatureStatus.fromCode(999))
    }
}
