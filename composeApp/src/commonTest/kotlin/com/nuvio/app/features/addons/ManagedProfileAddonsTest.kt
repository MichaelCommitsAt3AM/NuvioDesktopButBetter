package com.nuvio.app.features.addons

import com.nuvio.app.features.profiles.NuvioProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ManagedProfileAddonsTest {
    private val kids = NuvioProfile(profileIndex = 5, kidsEnabled = true, kidsServiceUrl = "https://kids.example", kidsConfigId = "configured", kidsMaxRating = "PG")
    private val stream = AddonRow("https://stream.example/manifest.json", "My provider", enabled = false, sortOrder = 3)

    @Test fun missingManagedCatalogIsRecoveredWithoutReplacingProviders() {
        val result = reconcileManagedProfileAddons(listOf(stream), kids)
        assertEquals(stream, result.first())
        assertEquals("https://kids.example/configured/manifest.json", result.last().url)
        assertTrue(result.last().enabled)
        assertEquals(4, result.last().sortOrder)
        assertEquals(result, reconcileManagedProfileAddons(result, kids))
    }

    @Test fun managedCatalogRemainsEnabledAndKeepsItsPosition() {
        val catalog = AddonRow("https://kids.example/configured/manifest.json", "Kids", enabled = false)
        assertEquals(listOf(catalog.copy(enabled = true), stream), reconcileManagedProfileAddons(listOf(catalog, stream), kids))
    }

    @Test fun ordinaryAndUnconfiguredProfilesDoNotInventCatalogs() {
        for (profile in listOf(null, NuvioProfile(), kids.copy(kidsConfigId = null), kids.copy(kidsEnabled = false))) {
            assertEquals(listOf(stream), reconcileManagedProfileAddons(listOf(stream), profile))
        }
    }

    @Test fun recommendedSubtitlesAreAddedToEveryProfileWithoutReenablingAnOptOut() {
        for (profile in listOf(null, NuvioProfile(), kids)) {
            val rows = reconcileProfileAddons(listOf(stream), profile)
            assertEquals(1, rows.count { it.url == RECOMMENDED_SUBTITLES_URL })
            assertTrue(rows.single { it.url == RECOMMENDED_SUBTITLES_URL }.enabled)
            val disabled = rows.map { if (it.url == RECOMMENDED_SUBTITLES_URL) it.copy(enabled = false) else it }
            assertEquals(disabled, reconcileProfileAddons(disabled, profile))
        }
    }

    @Test fun legacyOpenSubtitlesV3IsReplacedKeepingItsEnabledState() {
        val legacy = AddonRow("https://opensubtitles-v3.strem.io/manifest.json", "OpenSubtitles v3", enabled = false, sortOrder = 3)
        val rows = withRecommendedSubtitles(listOf(stream, legacy))
        assertEquals(2, rows.size)
        assertEquals(false, rows.single { it.url == RECOMMENDED_SUBTITLES_URL }.enabled)
        assertEquals(1, withRecommendedSubtitles(listOf(legacy) + withRecommendedSubtitles(emptyList())).count { it.url == RECOMMENDED_SUBTITLES_URL })
        assertEquals(0, withRecommendedSubtitles(listOf(legacy) + withRecommendedSubtitles(emptyList())).count { it.url.contains("opensubtitles-v3") })
    }

    @Test fun recommendedSubtitlesUrlIsConfigured() {
        assertTrue(RECOMMENDED_SUBTITLES_URL != "https://opensubtitlesv3-pro.dexter21767.com/manifest.json")
        assertTrue(RECOMMENDED_SUBTITLES_URL.startsWith("https://opensubtitlesv3-pro.dexter21767.com/eyJ"))
    }

    @Test fun unconfiguredProIsReplacedInPlaceKeepingItsState() {
        val bare = AddonRow("https://opensubtitlesv3-pro.dexter21767.com/manifest.json", "opensubtitles PRO", enabled = false, sortOrder = 0)
        val rows = withRecommendedSubtitles(listOf(bare, stream))
        assertEquals(listOf(AddonRow(RECOMMENDED_SUBTITLES_URL, "OpenSubtitles Pro", enabled = false, sortOrder = 0), stream), rows)
        assertEquals(rows, withRecommendedSubtitles(rows))
    }

    @Test fun bothLegacyRowsCollapseIntoOneRecommendedRow() {
        val bare = AddonRow("https://opensubtitlesv3-pro.dexter21767.com/manifest.json", "opensubtitles PRO", sortOrder = 0)
        val v3 = AddonRow("https://opensubtitles-v3.strem.io/manifest.json", "OpenSubtitles v3", sortOrder = 1)
        val rows = withRecommendedSubtitles(listOf(bare, v3, stream))
        assertEquals(listOf(RECOMMENDED_SUBTITLES_URL, stream.url), rows.map { it.url })
    }

    @Test fun userConfiguredProIsKeptAndLegacyRowsAreDropped() {
        val custom = AddonRow("https://opensubtitlesv3-pro.dexter21767.com/eyJsYW5ncyI6WyJmcmVuY2giXX0=/manifest.json", "opensubtitles PRO", sortOrder = 2)
        val bare = AddonRow("https://opensubtitlesv3-pro.dexter21767.com/manifest.json", "opensubtitles PRO", sortOrder = 0)
        assertEquals(listOf(stream, custom), withRecommendedSubtitles(listOf(bare, stream, custom)))
        assertTrue(isManagedSubtitlesUrl(custom.url))
        assertTrue(isManagedSubtitlesUrl(bare.url))
        assertEquals(false, isManagedSubtitlesUrl(stream.url))
    }

    @Test fun kidsConflictsRecognizeConfiguredUrlsAndCustomNames() {
        assertTrue(isKidsConflictingAddon(AddonRow("https://v3-cinemeta.strem.io/manifest.json", "Renamed")))
        assertTrue(isKidsConflictingAddon(AddonRow("https://aiometadata.elfhosted.com/stremio/config/manifest.json", "Renamed")))
        assertTrue(isKidsConflictingAddon(AddonRow("https://custom.example/manifest.json", "AIOMetadata")))
        assertTrue(isKidsConflictingAddon(AddonRow("https://catalog.nuvio.tv/manifest.json", "Renamed")))
        assertEquals(false, isKidsConflictingAddon(stream))
        assertEquals(false, isKidsConflictingAddon(AddonRow(RECOMMENDED_SUBTITLES_URL, "OpenSubtitles Pro")))
    }
}
