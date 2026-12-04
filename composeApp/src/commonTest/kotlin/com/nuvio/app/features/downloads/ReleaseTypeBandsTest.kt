package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleaseTypeBandsTest {
    private val fhd = ReleaseTypeBands.forTier(StreamResolutionTier.FHD_1080)
    private val uhd = ReleaseTypeBands.forTier(StreamResolutionTier.UHD_4K)

    @Test
    fun positionGivesEachBandAnEqualQuarter() {
        assertEquals(0f, fhd.position(0.0))
        assertEquals(0.25f, fhd.position(4_000.0))
        assertEquals(0.375f, fhd.position(7_000.0))
        assertEquals(0.5f, fhd.position(10_000.0))
        assertEquals(1f, fhd.position(40_000.0))
        assertEquals(1f, fhd.position(90_000.0))
    }

    @Test
    fun balancedAt1080pCutsThroughStreaming() {
        val split = fhd.split(6_000.0)
        assertEquals(listOf(ReleaseType.COMPACT), split.kept)
        assertEquals(ReleaseType.STREAMING, split.partial)
        assertEquals(listOf(ReleaseType.BLURAY_ENCODE, ReleaseType.REMUX), split.skipped)
    }

    @Test
    fun limitOnABandEdgeKeepsThatBandWhole() {
        val split = fhd.split(10_000.0)
        assertEquals(listOf(ReleaseType.COMPACT, ReleaseType.STREAMING), split.kept)
        assertNull(split.partial)
        assertEquals(listOf(ReleaseType.BLURAY_ENCODE, ReleaseType.REMUX), split.skipped)
    }

    @Test
    fun limitAboveTheScaleKeepsEverything() {
        val split = fhd.split(50_000.0)
        assertEquals(ReleaseType.entries, split.kept)
        assertNull(split.partial)
        assertTrue(split.skipped.isEmpty())
    }

    @Test
    fun fourKPreviewDescribesHevcWhenTheAllowanceIsOn() {
        val config = DownloadFilterConfig.DEFAULT
        val limit = config.tierBitrateKbps(StreamResolutionTier.UHD_4K)
        assertTrue(config.describesHevc(StreamResolutionTier.UHD_4K))
        assertEquals(limit * StreamCodec.HEVC.bitrateFactor, config.typicalCeilingKbps(StreamResolutionTier.UHD_4K, limit))
        // Balanced 4K HEVC (about 16 Mbps) keeps compact and lighter streaming releases.
        assertEquals(ReleaseType.STREAMING, uhd.split(config.typicalCeilingKbps(StreamResolutionTier.UHD_4K, limit)).partial)
    }

    @Test
    fun previewDescribesH264Otherwise() {
        val config = DownloadFilterConfig.DEFAULT
        assertFalse(config.describesHevc(StreamResolutionTier.FHD_1080))
        val noAllowance = config.copy(scaleBitrateByCodec = false)
        assertFalse(noAllowance.describesHevc(StreamResolutionTier.UHD_4K))
        assertEquals(27_000.0, noAllowance.typicalCeilingKbps(StreamResolutionTier.UHD_4K, 27_000))
    }
}
