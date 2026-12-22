package club.touchtech.openmemeband.update

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {
    private val hash = "ab".repeat(32)
    private val info = UpdateInfo(170L, "0.0.24",
        "${UpdatePolicy.REPO}/releases/download/v0.0.24/OpenMemeBand-0.0.24.apk",
        hash, 12345L, UpdatePolicy.PACKAGE, "cd".repeat(32))

    @Test fun acceptsOnlyTheExpectedForkAssetForThisStableVersion() {
        assertEquals(info, UpdatePolicy.validate(info))
        val badUrls = listOf(
            info.url.replace("ivan-s-2001", "touchtech"),
            info.url.replace("github.com", "github.com.evil.example"),
            info.url.replace("/download/v0.0.24/", "/download/v0.0.23/"),
            info.url.replace("https:", "http:"),
            info.url + "?other=1",
            info.url.replace("OpenMemeBand-0.0.24.apk", "../different.apk"),
        )
        badUrls.forEach { url -> assertThrows(IllegalArgumentException::class.java) { UpdatePolicy.validate(info.copy(url = url)) } }
        assertThrows(IllegalArgumentException::class.java) { UpdatePolicy.validate(info.copy(versionName = "0.0.24-alpha1")) }
    }

    @Test fun rejectsWrongPackageHashesAndBounds() {
        listOf(info.copy(packageName = "app.falseheat.openmemeband.debug"), info.copy(sha256 = "?".repeat(64)),
            info.copy(certificateSha256 = "x".repeat(64)), info.copy(size = 0),
            info.copy(size = UpdatePolicy.MAX_APK_BYTES + 1), info.copy(versionCode = -1),
            info.copy(versionCode = 2_100_000_000L)).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) { UpdatePolicy.validate(invalid) }
        }
    }

    @Test fun keepsFullAndNutritionFeedsStrictlySeparate() {
        val lite = info.copy(packageName = UpdatePolicy.NUTRITION_PACKAGE,
            url = "${UpdatePolicy.REPO}/releases/download/v0.0.24/OpenMemeBand-Nutrition-0.0.24.apk")
        assertEquals(lite, UpdatePolicy.validate(lite, UpdatePolicy.NUTRITION_PACKAGE))
        assertEquals("${UpdatePolicy.REPO}/releases/latest/download/update-nutrition.json",
            UpdatePolicy.manifestUrl(UpdatePolicy.NUTRITION_PACKAGE))
        assertEquals(UpdatePolicy.MANIFEST_URL, UpdatePolicy.manifestUrl(UpdatePolicy.PACKAGE))
        assertThrows(IllegalArgumentException::class.java) { UpdatePolicy.validate(lite, UpdatePolicy.PACKAGE) }
        assertThrows(IllegalArgumentException::class.java) { UpdatePolicy.validate(info, UpdatePolicy.NUTRITION_PACKAGE) }
        assertThrows(IllegalArgumentException::class.java) { UpdatePolicy.validate(lite.copy(url = info.url), UpdatePolicy.NUTRITION_PACKAGE) }
        assertThrows(IllegalArgumentException::class.java) { UpdatePolicy.validate(info.copy(url = lite.url), UpdatePolicy.PACKAGE) }
    }

    @Test fun nutritionSeparateRepositoryIsAllowedOnlyForExactEditionAndMirroredBytes() {
        val upstream = info.copy(packageName = UpdatePolicy.NUTRITION_PACKAGE,
            url = "${UpdatePolicy.REPO}/releases/download/v0.0.24/OpenMemeBand-Nutrition-0.0.24.apk")
        val mirrored = upstream.copy(url = upstream.url.replace(UpdatePolicy.REPO, UpdatePolicy.NUTRITION_MIRROR_REPO))
        assertEquals(mirrored, UpdatePolicy.validate(mirrored, UpdatePolicy.NUTRITION_PACKAGE))
        assertEquals(mirrored, UpdatePolicy.preferNutritionMirror(upstream, mirrored))
        assertEquals(upstream, UpdatePolicy.preferNutritionMirror(upstream, mirrored.copy(sha256 = "ff".repeat(32))))
        assertEquals(upstream, UpdatePolicy.preferNutritionMirror(upstream, mirrored.copy(versionCode = 169L)))
        assertEquals(upstream, UpdatePolicy.preferNutritionMirror(upstream, null))
        assertThrows(IllegalArgumentException::class.java) {
            UpdatePolicy.validate(info.copy(url = info.url.replace(UpdatePolicy.REPO, UpdatePolicy.NUTRITION_MIRROR_REPO)))
        }
    }

    @Test fun neverOffersDowngradesOrReinstalls() {
        assertTrue(UpdatePolicy.newer(info, 169L))
        assertFalse(UpdatePolicy.newer(info, 170L))
        assertFalse(UpdatePolicy.newer(info, 171L))
    }

    @Test fun permitsGithubReleaseRedirectsAndRejectsUnrelatedHosts() {
        assertTrue(UpdatePolicy.trustedRedirect(info.url))
        assertTrue(UpdatePolicy.trustedRedirect("https://release-assets.githubusercontent.com/path?token=short"))
        assertTrue(UpdatePolicy.trustedRedirect("https://objects.githubusercontent.com/path"))
        listOf("https://evil.example/asset", "https://github.com.evil.example/file", "http://github.com/file",
            "https://github.com@evil.example/path", "https://github.com:8080/path",
            "https://name@github.com/path", "https://github.com/file#ambiguous").forEach {
            assertFalse(UpdatePolicy.trustedRedirect(it))
        }
    }

    @Test fun checksExactLengthAndDigestAndRejectsOversizedManifest() {
        val contents = "abc".toByteArray()
        val calculated = ByteArrayInputStream(contents).use(UpdatePolicy::sha256)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", calculated)
        val fileInfo = info.copy(size = contents.size.toLong(), sha256 = calculated)
        assertTrue(UpdatePolicy.hashMatches(3, calculated, fileInfo))
        assertFalse(UpdatePolicy.hashMatches(2, calculated, fileInfo))
        assertFalse(UpdatePolicy.hashMatches(3, hash, fileInfo))
        assertEquals("{}", UpdatePolicy.readManifest(ByteArrayInputStream("{}".toByteArray())))
        assertThrows(IllegalArgumentException::class.java) {
            UpdatePolicy.readManifest(ByteArrayInputStream(ByteArray(UpdatePolicy.MAX_MANIFEST_BYTES + 1)))
        }
    }
}
