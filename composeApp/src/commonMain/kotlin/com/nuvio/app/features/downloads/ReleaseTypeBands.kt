package com.nuvio.app.features.downloads

/** The kinds of release a download can be, from leanest to largest. */
enum class ReleaseType {
    COMPACT,
    STREAMING,
    BLURAY_ENCODE,
    REMUX,
}

/**
 * Typical bitrate ranges of each [ReleaseType] at one resolution. [upperKbps] holds where each
 * type ends, in [ReleaseType] order; the last one is where the scale ends. These are rough
 * ranges to explain the limit, not rules the filter applies.
 */
internal class ReleaseTypeBands(val upperKbps: List<Int>) {
    init {
        require(upperKbps.size == ReleaseType.entries.size)
    }

    fun lowerKbps(type: ReleaseType): Int = if (type.ordinal == 0) 0 else upperKbps[type.ordinal - 1]
    fun upperKbps(type: ReleaseType): Int = upperKbps[type.ordinal]

    /**
     * Where [kbps] sits on a scale of equal-width bands, 0 to 1: each band takes a quarter,
     * and the value is placed proportionally inside its band, so lean bands stay readable.
     */
    fun position(kbps: Double): Float {
        val bandWidth = 1f / ReleaseType.entries.size
        ReleaseType.entries.forEach { type ->
            val lower = lowerKbps(type)
            val upper = upperKbps(type)
            if (kbps <= upper) {
                val within = ((kbps - lower) / (upper - lower)).coerceIn(0.0, 1.0).toFloat()
                return bandWidth * (type.ordinal + within)
            }
        }
        return 1f
    }

    /** Which release types a limit of [limitKbps] keeps whole, cuts through, and skips. */
    fun split(limitKbps: Double): ReleaseTypeSplit {
        val kept = ReleaseType.entries.filter { upperKbps(it) <= limitKbps }
        val partial = ReleaseType.entries.firstOrNull { lowerKbps(it) < limitKbps && limitKbps < upperKbps(it) }
        val skipped = ReleaseType.entries.filter { it !in kept && it != partial }
        return ReleaseTypeSplit(kept = kept, partial = partial, skipped = skipped)
    }

    companion object {
        private val FHD = ReleaseTypeBands(listOf(4_000, 10_000, 20_000, 40_000))
        private val UHD = ReleaseTypeBands(listOf(10_000, 30_000, 50_000, 90_000))

        /** The bands for [tier]'s preview; only 1080p and 4K are previewed. */
        fun forTier(tier: StreamResolutionTier): ReleaseTypeBands =
            if (tier == StreamResolutionTier.UHD_4K) UHD else FHD
    }
}

/**
 * How a limit divides the release types: [kept] fit entirely, [partial] is the one the limit
 * cuts through (its lighter files fit), and [skipped] are above the limit.
 */
internal data class ReleaseTypeSplit(
    val kept: List<ReleaseType>,
    val partial: ReleaseType?,
    val skipped: List<ReleaseType>,
)

/** The resolutions the Data use card can preview. */
internal val previewTiers: List<StreamResolutionTier> =
    listOf(StreamResolutionTier.FHD_1080, StreamResolutionTier.UHD_4K)

/**
 * The limit that applies to most files of [tier]: 4K releases are nearly always HEVC, so with
 * the HEVC / AV1 allowance on, the 4K preview describes the HEVC limit.
 */
internal fun DownloadFilterConfig.typicalCeilingKbps(tier: StreamResolutionTier, limitKbps: Int): Double =
    if (describesHevc(tier)) limitKbps * StreamCodec.HEVC.bitrateFactor else limitKbps.toDouble()

/** Whether the [tier] preview describes HEVC files rather than H.264 ones. */
internal fun DownloadFilterConfig.describesHevc(tier: StreamResolutionTier): Boolean =
    scaleBitrateByCodec && tier == StreamResolutionTier.UHD_4K
