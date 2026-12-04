package dev.jason.gboardpatches.extension.customkeysound;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.util.Log;

import java.io.File;
import java.lang.reflect.Method;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import dev.jason.gboardpatches.extension.customkeysound.GboardCustomKeySoundSettings.Slot;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Replaces Gboard's keypress click with user-imported sounds.
 *
 * <p>The bytecode patch rewrites every {@code AudioManager.playSoundEffect} call in Gboard to
 * the static methods below. Keypress effects are played from a {@link SoundPool} when the
 * feature is enabled and a sound is ready; every other case, including any failure, falls
 * through to the original framework call so stock behavior is preserved.
 */
public final class GboardCustomKeySoundRuntime {
    private static final String TAG = "GboardPatches";
    private static final int MAX_STREAMS = 4;

    private static final Object LOCK = new Object();
    private static volatile Context applicationContext;

    private static SoundPool soundPool;
    private static long loadedRevision = Long.MIN_VALUE;
    private static final Map<Slot, Integer> soundIds = new EnumMap<>(Slot.class);
    private static final Set<Integer> readySoundIds = new HashSet<>();

    private GboardCustomKeySoundRuntime() {
    }

    // --- Patched call targets. Signatures are referenced from the bytecode patch. ---

    public static void playSoundEffect(AudioManager audioManager, int effectType) {
        if (!tryPlay(effectType, -1f)) {
            audioManager.playSoundEffect(effectType);
        }
    }

    public static void playSoundEffect(AudioManager audioManager, int effectType, float volume) {
        if (!tryPlay(effectType, volume)) {
            audioManager.playSoundEffect(effectType, volume);
        }
    }

    // --- Settings preview. ---

    /** Plays a slot's imported sound once, outside the keyboard, for the settings screen. */
    public static void preview(Context context, Slot slot, int volumePercent) {
        File file = GboardCustomKeySoundSettings.soundFile(context, slot);
        if (!file.isFile()) {
            return;
        }
        MediaPlayer player = new MediaPlayer();
        try {
            player.setAudioAttributes(sonificationAttributes());
            player.setDataSource(file.getAbsolutePath());
            float volume = GboardCustomKeySoundSettings.clampVolume(volumePercent) / 100f;
            player.setVolume(volume, volume);
            player.setOnCompletionListener(MediaPlayer::release);
            player.setOnErrorListener((mp, what, extra) -> {
                mp.release();
                return true;
            });
            player.prepare();
            player.start();
        } catch (Throwable failure) {
            player.release();
            Log.w(TAG, "Failed to preview custom key sound", failure);
        }
    }

    // --- Implementation. ---

    static Slot slotForEffect(int effectType) {
        switch (effectType) {
            case AudioManager.FX_KEY_CLICK:
            case AudioManager.FX_KEYPRESS_STANDARD:
                return Slot.DEFAULT;
            case AudioManager.FX_KEYPRESS_SPACEBAR:
                return Slot.SPACE;
            case AudioManager.FX_KEYPRESS_DELETE:
                return Slot.DELETE;
            case AudioManager.FX_KEYPRESS_RETURN:
                return Slot.ENTER;
            default:
                return null;
        }
    }

    /** Returns true when the custom sound handled this effect and stock playback must be skipped. */
    private static boolean tryPlay(int effectType, float gboardVolume) {
        try {
            Slot slot = slotForEffect(effectType);
            if (slot == null) {
                return false;
            }
            Context context = resolveContext();
            if (context == null) {
                return false;
            }
            SharedPreferences preferences = GboardPatchesSettings.preferencesOrNull(context);
            if (preferences == null || !preferences.getBoolean(
                    GboardCustomKeySoundSettings.PREF_KEY_ENABLED,
                    GboardCustomKeySoundSettings.DEFAULT_ENABLED)) {
                return false;
            }
            long revision = preferences.getLong(GboardCustomKeySoundSettings.PREF_KEY_REVISION, 0L);
            int volumePercent = GboardCustomKeySoundSettings.clampVolume(preferences.getInt(
                    GboardCustomKeySoundSettings.PREF_KEY_VOLUME_PERCENT,
                    GboardCustomKeySoundSettings.DEFAULT_VOLUME_PERCENT));

            synchronized (LOCK) {
                if (soundPool == null || revision != loadedRevision) {
                    reload(context, revision);
                }
                Integer soundId = soundIds.get(slot);
                if (soundId == null && slot != Slot.DEFAULT) {
                    soundId = soundIds.get(Slot.DEFAULT);
                }
                if (soundId == null) {
                    // No custom sound for this key: keep Gboard's own click.
                    return false;
                }
                if (!readySoundIds.contains(soundId)) {
                    // Still decoding right after an import or restart; stock click this once.
                    return false;
                }
                // Gboard passes -1 to mean "system default volume".
                float base = gboardVolume < 0f ? 1f : Math.min(1f, gboardVolume);
                float volume = base * (volumePercent / 100f);
                soundPool.play(soundId, volume, volume, 1, 0, 1f);
                return true;
            }
        } catch (Throwable failure) {
            try {
                Log.w(TAG, "Custom key sound failed; using stock click", failure);
            } catch (Throwable ignored) {
                // Never let a feedback failure reach Gboard's input path.
            }
            return false;
        }
    }

    private static void reload(Context context, long revision) {
        if (soundPool != null) {
            soundPool.release();
        }
        soundIds.clear();
        readySoundIds.clear();
        soundPool = new SoundPool.Builder()
                .setMaxStreams(MAX_STREAMS)
                .setAudioAttributes(sonificationAttributes())
                .build();
        final SoundPool pool = soundPool;
        pool.setOnLoadCompleteListener((loadedPool, sampleId, status) -> {
            synchronized (LOCK) {
                if (loadedPool == soundPool && status == 0) {
                    readySoundIds.add(sampleId);
                }
            }
        });
        for (Slot slot : Slot.values()) {
            File file = GboardCustomKeySoundSettings.soundFile(context, slot);
            if (file.isFile()) {
                int id = pool.load(file.getAbsolutePath(), 1);
                if (id != 0) {
                    soundIds.put(slot, id);
                }
            }
        }
        loadedRevision = revision;
    }

    private static AudioAttributes sonificationAttributes() {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
    }

    private static Context resolveContext() {
        Context cached = applicationContext;
        if (cached != null) {
            return cached;
        }
        Context reflected = reflectedApplicationContext(
                "android.app.ActivityThread", "currentApplication");
        if (reflected == null) {
            reflected = reflectedApplicationContext(
                    "android.app.AppGlobals", "getInitialApplication");
        }
        if (reflected != null) {
            applicationContext = reflected;
        }
        return reflected;
    }

    private static Context reflectedApplicationContext(String className, String methodName) {
        try {
            Method method = Class.forName(className).getDeclaredMethod(methodName);
            method.setAccessible(true);
            Object application = method.invoke(null);
            if (!(application instanceof Context context)) {
                return null;
            }
            Context resolved = context.getApplicationContext();
            return resolved == null ? context : resolved;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
