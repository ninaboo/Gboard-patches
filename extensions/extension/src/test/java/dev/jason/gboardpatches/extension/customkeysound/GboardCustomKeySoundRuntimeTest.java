package dev.jason.gboardpatches.extension.customkeysound;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.media.AudioManager;

import org.junit.Test;

import dev.jason.gboardpatches.extension.customkeysound.GboardCustomKeySoundSettings.Slot;

public final class GboardCustomKeySoundRuntimeTest {
    @Test
    public void keypressEffectsMapToSlots() {
        assertEquals(Slot.DEFAULT,
                GboardCustomKeySoundRuntime.slotForEffect(AudioManager.FX_KEY_CLICK));
        assertEquals(Slot.DEFAULT,
                GboardCustomKeySoundRuntime.slotForEffect(AudioManager.FX_KEYPRESS_STANDARD));
        assertEquals(Slot.SPACE,
                GboardCustomKeySoundRuntime.slotForEffect(AudioManager.FX_KEYPRESS_SPACEBAR));
        assertEquals(Slot.DELETE,
                GboardCustomKeySoundRuntime.slotForEffect(AudioManager.FX_KEYPRESS_DELETE));
        assertEquals(Slot.ENTER,
                GboardCustomKeySoundRuntime.slotForEffect(AudioManager.FX_KEYPRESS_RETURN));
    }

    @Test
    public void nonKeypressEffectsKeepStockPlayback() {
        assertNull(GboardCustomKeySoundRuntime.slotForEffect(AudioManager.FX_FOCUS_NAVIGATION_UP));
        assertNull(GboardCustomKeySoundRuntime.slotForEffect(AudioManager.FX_KEYPRESS_INVALID));
        assertNull(GboardCustomKeySoundRuntime.slotForEffect(-1));
    }

    @Test
    public void volumeIsClampedToPercentRange() {
        assertEquals(0, GboardCustomKeySoundSettings.clampVolume(-20));
        assertEquals(55, GboardCustomKeySoundSettings.clampVolume(55));
        assertEquals(100, GboardCustomKeySoundSettings.clampVolume(400));
    }
}
