package dev.jason.gboardpatches.patches.gboard.features.customkeysound

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GboardCustomKeySoundPatchSourceTest {
    @Test
    fun patchRedirectsOnlyFrameworkSoundCallsAndStaysVersionNeutral() {
        val source = readSource("GboardCustomKeySoundBytecodePatch.kt")

        assertTrue(source.contains("dependsOn(gboardPatchesExtensionCarrierPatch)"))
        assertTrue(source.contains("\"Landroid/media/AudioManager;\""))
        assertTrue(source.contains("Opcode.INVOKE_VIRTUAL_RANGE"))
        // Extension classes call the real API as their fallback and must never be rewritten.
        assertTrue(source.contains("!type.startsWith(EXTENSION_PACKAGE_PREFIX)"))
        // A build without call sites must fail loudly instead of shipping a no-op patch.
        assertTrue(source.contains("check(rewritten > 0)"))
        // No obfuscated Gboard classes: the patch must survive Gboard updates.
        assertFalse(Regex("\"L[a-z]{2,4};\"").containsMatchIn(source))
        assertFalse(source.contains("GboardVersionBindings"))
    }

    @Test
    fun runtimeTargetMatchesTheExtensionClass() {
        assertEquals(
            "Ldev/jason/gboardpatches/extension/customkeysound/GboardCustomKeySoundRuntime;",
            CUSTOM_KEY_SOUND_RUNTIME_CLASS,
        )
        assertTrue(
            Files.isRegularFile(
                Path.of(
                    "../extensions/extension/src/main/java/dev/jason/gboardpatches/extension/" +
                        "customkeysound/GboardCustomKeySoundRuntime.java",
                ),
            ),
        )
    }

    @Test
    fun markerMatchesSettingsAvailabilityKey() {
        assertEquals(
            "dev.jason.gboardpatches.feature.custom_key_sound",
            CUSTOM_KEY_SOUND_FEATURE_MARKER,
        )
    }

    private fun readSource(fileName: String): String = String(
        Files.readAllBytes(
            Path.of(
                "src/main/kotlin/dev/jason/gboardpatches/patches/gboard/features/" +
                    "customkeysound/$fileName",
            ),
        ),
        StandardCharsets.UTF_8,
    )
}
