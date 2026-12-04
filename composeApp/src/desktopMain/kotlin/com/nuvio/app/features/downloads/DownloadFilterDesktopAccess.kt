package com.nuvio.app.features.downloads

/**
 * Public entry points for the desktop bridge module, which cannot see the shared module's
 * internal release-type helpers. Kept here so the files shared with NuvioMobileButBetter stay unchanged.
 */
object DownloadFilterDesktopAccess {
    /** The resolutions the Data use card previews: 1080p and 4K. */
    val previewResolutions: List<StreamResolutionTier> get() = previewTiers

    /** Where each release type (compact, streaming, Blu-ray encode, remux) typically ends at [tier], in kbps. */
    fun releaseBandsKbps(tier: StreamResolutionTier): List<Int> = ReleaseTypeBands.forTier(tier).upperKbps
}
