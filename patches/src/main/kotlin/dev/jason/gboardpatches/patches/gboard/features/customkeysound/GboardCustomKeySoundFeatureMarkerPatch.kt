package dev.jason.gboardpatches.patches.gboard.features.customkeysound

import app.morphe.patcher.patch.resourcePatch
import dev.jason.gboardpatches.patches.gboard.features.featureflags.applyFeatureMarker
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

internal val gboardCustomKeySoundFeatureMarkerPatch = resourcePatch(
    description = "標記 Custom Key Sound feature 已被打入 target APK。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    finalize {
        applyFeatureMarker(CUSTOM_KEY_SOUND_FEATURE_MARKER)
    }
}

internal const val CUSTOM_KEY_SOUND_FEATURE_MARKER =
    "dev.jason.gboardpatches.feature.custom_key_sound"
