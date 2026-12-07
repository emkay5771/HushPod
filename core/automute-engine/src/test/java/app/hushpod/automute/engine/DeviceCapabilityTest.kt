package app.hushpod.automute.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCapabilityTest {
    @Test
    fun flagshipWithMpc34AndI8mmRecommendsBalancedAndUnlocksBestAccuracy() {
        val p = DeviceCapability.classify(
            totalRamBytes = 11_500_000_000L,
            isLowRamDevice = false,
            mediaPerformanceClass = 35,
            hasDotProd = true,
            hasI8mm = true
        )
        assertEquals(DeviceClass.FLAGSHIP, p.deviceClass)
        assertEquals(WhisperModelTier.BALANCED, p.recommendedTier)
        assertTrue(p.bestAccuracySupported)
        assertTrue(p.isTierSupported(WhisperModelTier.BEST_ACCURACY))
    }

    @Test
    fun uncertified8GbI8mmPhoneQualifiesAsFlagshipViaRamFallback() {
        val p = DeviceCapability.classify(
            totalRamBytes = 7_400_000_000L,
            isLowRamDevice = false,
            mediaPerformanceClass = 0,
            hasDotProd = true,
            hasI8mm = true
        )
        assertEquals(DeviceClass.FLAGSHIP, p.deviceClass)
        assertEquals(WhisperModelTier.BALANCED, p.recommendedTier)
        assertTrue(p.bestAccuracySupported)
    }

    @Test
    fun midRangePhoneWithoutI8mmRecommendsBalancedAndDisablesBestAccuracy() {
        val p = DeviceCapability.classify(
            totalRamBytes = 7_600_000_000L,
            isLowRamDevice = false,
            mediaPerformanceClass = 34,
            hasDotProd = true,
            hasI8mm = false
        )
        assertEquals(DeviceClass.EVERYDAY, p.deviceClass)
        assertEquals(WhisperModelTier.BALANCED, p.recommendedTier)
        assertFalse(p.bestAccuracySupported)
        assertFalse(p.isTierSupported(WhisperModelTier.BEST_ACCURACY))
    }

    @Test
    fun sixGbPhoneWithDotProdRecommendsBalancedAndDisablesBestAccuracy() {
        val p = DeviceCapability.classify(
            totalRamBytes = 5_500_000_000L,
            isLowRamDevice = false,
            mediaPerformanceClass = 31,
            hasDotProd = true,
            hasI8mm = true
        )
        assertEquals(DeviceClass.EVERYDAY, p.deviceClass)
        assertEquals(WhisperModelTier.BALANCED, p.recommendedTier)
        assertFalse(p.bestAccuracySupported)
    }

    @Test
    fun fourGbOrLowRamOrNoDotProdPhoneRecommendsFastAndDisablesBestAccuracy() {
        val lowRam = DeviceCapability.classify(
            totalRamBytes = 3_800_000_000L,
            isLowRamDevice = false,
            mediaPerformanceClass = 0,
            hasDotProd = true,
            hasI8mm = false
        )
        assertEquals(DeviceClass.ENTRY, lowRam.deviceClass)
        assertEquals(WhisperModelTier.FAST, lowRam.recommendedTier)
        assertFalse(lowRam.bestAccuracySupported)

        val baselineCpu = DeviceCapability.classify(
            totalRamBytes = 8_000_000_000L,
            isLowRamDevice = false,
            mediaPerformanceClass = 0,
            hasDotProd = false,
            hasI8mm = false
        )
        assertEquals(DeviceClass.ENTRY, baselineCpu.deviceClass)
        assertEquals(WhisperModelTier.FAST, baselineCpu.recommendedTier)
        assertFalse(baselineCpu.bestAccuracySupported)
    }
}
