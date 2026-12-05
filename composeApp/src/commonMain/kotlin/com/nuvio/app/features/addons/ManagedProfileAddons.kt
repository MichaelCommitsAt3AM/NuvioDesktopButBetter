package com.nuvio.app.features.addons

import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.kidsManifestUrl

/** Kids browsing is configured by profile policy, independently of copied stream providers. */
internal fun reconcileManagedProfileAddons(rows: List<AddonRow>, profile: NuvioProfile?): List<AddonRow> {
    val required = profile?.kidsManifestUrl() ?: return rows
    val existing = rows.indexOfFirst { ensureManifestSuffix(it.url) == required }
    return if (existing < 0) {
        rows + AddonRow(required, "KidsScreen · ${profile.kidsMaxRating}", enabled = true, sortOrder = (rows.maxOfOrNull { it.sortOrder } ?: -1) + 1)
    } else rows.mapIndexed { index, row -> if (index == existing) row.copy(enabled = true) else row }
}

private const val OPENSUBTITLES_PRO_BASE = "https://opensubtitlesv3-pro.dexter21767.com/"

/**
 * OpenSubtitles Pro declares `configurationRequired`: its bare manifest URL answers every
 * subtitle request with HTTP 500, so the default carries a configuration segment
 * (base64 of `{"langs":["english"],"source":"all","aiTranslated":false,"autoAdjustment":false}`).
 */
internal const val RECOMMENDED_SUBTITLES_URL =
    OPENSUBTITLES_PRO_BASE +
        "eyJsYW5ncyI6WyJlbmdsaXNoIl0sInNvdXJjZSI6ImFsbCIsImFpVHJhbnNsYXRlZCI6ZmFsc2UsImF1dG9BZGp1c3RtZW50IjpmYWxzZX0=" +
        "/manifest.json"

/** Former defaults that return no subtitles: OpenSubtitles v3 and the unconfigured Pro URL. */
private val LEGACY_SUBTITLES_URLS = setOf(
    "https://opensubtitles-v3.strem.io/manifest.json",
    "${OPENSUBTITLES_PRO_BASE}manifest.json",
)

private fun isLegacySubtitlesUrl(url: String): Boolean = ensureManifestSuffix(url) in LEGACY_SUBTITLES_URLS

/** A working OpenSubtitles Pro install, with the default configuration or the user's own. */
private fun isConfiguredOpenSubtitlesProUrl(url: String): Boolean =
    url.startsWith(OPENSUBTITLES_PRO_BASE) && !isLegacySubtitlesUrl(url)

/** Rows the app manages as the profile's subtitles add-on, so they are not offered for copying. */
internal fun isManagedSubtitlesUrl(url: String): Boolean =
    isConfiguredOpenSubtitlesProUrl(url) || isLegacySubtitlesUrl(url)

/**
 * Every profile carries a configured OpenSubtitles Pro. A missing row means a fresh default;
 * an explicitly disabled row is always preserved, and a Pro URL the user configured
 * themselves (other languages) is kept as is. A legacy row (OpenSubtitles v3 or the
 * unconfigured Pro URL) is replaced in place, keeping its position and enabled state,
 * or dropped when a configured Pro row already exists.
 */
internal fun withRecommendedSubtitles(rows: List<AddonRow>): List<AddonRow> {
    var hasPro = rows.any { isConfiguredOpenSubtitlesProUrl(it.url) }
    val migrated = rows.mapNotNull { row ->
        when {
            !isLegacySubtitlesUrl(row.url) -> row
            hasPro -> null
            else -> {
                hasPro = true
                row.copy(url = RECOMMENDED_SUBTITLES_URL, name = "OpenSubtitles Pro")
            }
        }
    }
    return if (hasPro) migrated else
        migrated + AddonRow(RECOMMENDED_SUBTITLES_URL, "OpenSubtitles Pro", sortOrder = (migrated.maxOfOrNull { it.sortOrder } ?: -1) + 1)
}

internal fun isKidsConflictingAddon(row: AddonRow): Boolean {
    val identity = "${row.name.orEmpty()} ${row.url}".lowercase()
    return "cinemeta" in identity || "aiometadata" in identity || "catalog.nuvio.tv" in identity
}

internal fun reconcileProfileAddons(rows: List<AddonRow>, profile: NuvioProfile?): List<AddonRow> =
    withRecommendedSubtitles(reconcileManagedProfileAddons(rows, profile))
