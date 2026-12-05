package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DataUsePresetHighTest {
    private val defaults = DownloadFilterConfig.DEFAULT

    @Test
    fun highDoublesBalanced() {
        val high = defaults.withDataUse(DataUsePreset.HIGH)
        assertEquals(12_000, high.tierBitrateKbps(StreamResolutionTier.FHD_1080))
        assertEquals(54_000, high.tierBitrateKbps(StreamResolutionTier.UHD_4K))
        assertEquals(DataUsePreset.HIGH, high.dataUsePreset())
    }

    @Test
    fun oldHighLimitsAreRecognisedForMigration() {
        val oldHigh = defaults.copy(
            dataUse = DataUsePreset.HIGH,
            maxBitrateKbps = 8_400,
            bitrateOverridesKbps = mapOf(
                StreamResolutionTier.UHD_4K to 37_800,
                StreamResolutionTier.HD_720 to 3_400,
                StreamResolutionTier.SD to 2_900,
            ),
        )
        assertTrue(isLegacyHigh(oldHigh.dataUse, oldHigh::tierBitrateKbps, DownloadFilterConfig::defaultTierBitrateKbps))
        assertEquals(12_000, oldHigh.withDataUse(DataUsePreset.HIGH).tierBitrateKbps(StreamResolutionTier.FHD_1080))
    }

    @Test
    fun customAndNewHighAreLeftAlone() {
        val newHigh = defaults.withDataUse(DataUsePreset.HIGH)
        assertFalse(isLegacyHigh(newHigh.dataUse, newHigh::tierBitrateKbps, DownloadFilterConfig::defaultTierBitrateKbps))
        val custom = defaults.copy(dataUse = DataUsePreset.CUSTOM, maxBitrateKbps = 8_400)
        assertFalse(isLegacyHigh(custom.dataUse, custom::tierBitrateKbps, DownloadFilterConfig::defaultTierBitrateKbps))
    }
}
