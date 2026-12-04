package dev.jason.gboardpatches.patches.gboard.features.customkeysound

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.mutableClassOrNull
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

/**
 * Routes Gboard's keypress click through the Custom Key Sound runtime.
 *
 * Gboard plays its click with the public framework API `AudioManager.playSoundEffect`, whose
 * name and signature are never obfuscated. Each call site is rewritten from
 * `invoke-virtual {am, effect[, volume]}, AudioManager->playSoundEffect(...)` to
 * `invoke-static {am, effect[, volume]}, Runtime->playSoundEffect(AudioManager, ...)`, keeping
 * the same registers. The runtime calls the original API whenever the feature is off, so this
 * patch does not depend on version-specific Gboard bindings.
 */
internal val gboardCustomKeySoundBytecodePatch = bytecodePatch(
    description = "將 Gboard 的按鍵音效呼叫導向自訂按鍵音效 runtime。",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        checkNotNull(mutableClassOrNull(CUSTOM_KEY_SOUND_RUNTIME_CLASS)) {
            "Custom key sound runtime $CUSTOM_KEY_SOUND_RUNTIME_CLASS is missing from the extension"
        }

        val ownerTypes = linkedSetOf<String>()
        classDefForEach { classDef ->
            if (classDef.isRewriteCandidate()) {
                ownerTypes.add(classDef.type)
            }
        }

        var rewritten = 0
        ownerTypes.forEach { type ->
            mutableClass(type).methods.forEach { method ->
                rewritten += method.redirectPlaySoundEffectCalls()
            }
        }

        check(rewritten > 0) {
            "Found no AudioManager.playSoundEffect calls to redirect; " +
                "this Gboard build plays keypress sounds some other way"
        }
    }
}

private fun ClassDef.isRewriteCandidate(): Boolean =
    !type.startsWith(EXTENSION_PACKAGE_PREFIX) &&
        methods.any { method ->
            method.implementation?.instructions?.any { it.playSoundEffectTarget() != null } == true
        }

/** Rewrites every matching call in this method and returns how many were changed. */
internal fun MutableMethod.redirectPlaySoundEffectCalls(): Int {
    val instructions = implementation?.instructions ?: return 0
    val matches = instructions.mapIndexedNotNull { index, instruction ->
        instruction.playSoundEffectTarget()?.let { target -> Triple(index, instruction, target) }
    }
    matches.forEach { (index, instruction, target) ->
        replaceInstruction(index, instruction.staticRedirectSmali(target))
    }
    return matches.size
}

private fun Instruction.playSoundEffectTarget(): String? {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return null
    val reference = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return null
    if (reference.definingClass != AUDIO_MANAGER || reference.name != PLAY_SOUND_EFFECT) return null
    if (reference.returnType != "V") return null
    val parameters = reference.parameterTypes.joinToString("") { it.toString() }
    return REDIRECT_TARGETS[parameters]
}

private fun Instruction.staticRedirectSmali(target: String): String = when (this) {
    is RegisterRangeInstruction -> {
        val last = startRegister + registerCount - 1
        "invoke-static/range {v$startRegister .. v$last}, $target"
    }
    is FiveRegisterInstruction -> {
        val registers = listOf(registerC, registerD, registerE, registerF, registerG)
            .take(registerCount)
            .joinToString(", ") { "v$it" }
        "invoke-static {$registers}, $target"
    }
    else -> error("Unexpected invoke format ${opcode.name} for $PLAY_SOUND_EFFECT")
}

internal const val CUSTOM_KEY_SOUND_RUNTIME_CLASS =
    "Ldev/jason/gboardpatches/extension/customkeysound/GboardCustomKeySoundRuntime;"
private const val EXTENSION_PACKAGE_PREFIX = "Ldev/jason/gboardpatches/"
private const val AUDIO_MANAGER = "Landroid/media/AudioManager;"
private const val PLAY_SOUND_EFFECT = "playSoundEffect"

/** Framework overload parameters -> static runtime replacement. */
private val REDIRECT_TARGETS = mapOf(
    "I" to "$CUSTOM_KEY_SOUND_RUNTIME_CLASS->playSoundEffect(${AUDIO_MANAGER}I)V",
    "IF" to "$CUSTOM_KEY_SOUND_RUNTIME_CLASS->playSoundEffect(${AUDIO_MANAGER}IF)V",
)
