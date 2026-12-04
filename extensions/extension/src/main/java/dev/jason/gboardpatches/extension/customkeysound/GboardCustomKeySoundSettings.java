package dev.jason.gboardpatches.extension.customkeysound;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Map;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Preferences and imported sound files for the Custom Key Sound feature.
 *
 * <p>Imported audio is copied into Gboard's private files directory so playback never depends
 * on the original document staying available. Every change bumps {@link #PREF_KEY_REVISION},
 * which tells the keyboard runtime to reload its sound pool.
 */
public final class GboardCustomKeySoundSettings {
    public static final String PREF_KEY_ENABLED = "pref_custom_key_sound_enabled";
    public static final String PREF_KEY_VOLUME_PERCENT = "pref_custom_key_sound_volume_percent";
    public static final String PREF_KEY_REVISION = "pref_custom_key_sound_revision";
    private static final String PREF_KEY_NAME_PREFIX = "pref_custom_key_sound_name_";

    public static final boolean DEFAULT_ENABLED = false;
    public static final int DEFAULT_VOLUME_PERCENT = 100;
    public static final int MIN_VOLUME_PERCENT = 0;
    public static final int MAX_VOLUME_PERCENT = 100;

    /** Imported documents larger than this are rejected before they are copied. */
    public static final int MAX_IMPORT_BYTES = 2 * 1024 * 1024;
    /** SoundPool decodes the whole clip into memory; keep clips short. */
    public static final long MAX_DURATION_US = 5_000_000L;

    static final String SOUND_DIRECTORY = "custom_key_sounds";

    /** Which keys a sound applies to. DEFAULT covers every key without its own sound. */
    public enum Slot {
        DEFAULT("default"),
        SPACE("space"),
        DELETE("delete"),
        ENTER("enter");

        public final String id;

        Slot(String id) {
            this.id = id;
        }
    }

    private GboardCustomKeySoundSettings() {
    }

    public static void ensureDefaults(SharedPreferences preferences) {
        if (preferences == null) {
            return;
        }
        SharedPreferences.Editor editor = null;
        if (!preferences.contains(PREF_KEY_ENABLED)) {
            editor = preferences.edit().putBoolean(PREF_KEY_ENABLED, DEFAULT_ENABLED);
        }
        if (!preferences.contains(PREF_KEY_VOLUME_PERCENT)) {
            editor = (editor != null ? editor : preferences.edit())
                    .putInt(PREF_KEY_VOLUME_PERCENT, DEFAULT_VOLUME_PERCENT);
        }
        if (editor != null) {
            editor.commit();
        }
    }

    public static boolean readEnabled(SharedPreferences preferences) {
        if (preferences == null) {
            return false;
        }
        Object raw = rawValue(preferences, PREF_KEY_ENABLED);
        if (raw instanceof Boolean value) {
            return value;
        }
        if (raw instanceof String value) {
            return "true".equalsIgnoreCase(value);
        }
        return DEFAULT_ENABLED;
    }

    public static int readVolumePercent(SharedPreferences preferences) {
        if (preferences == null) {
            return DEFAULT_VOLUME_PERCENT;
        }
        Object raw = rawValue(preferences, PREF_KEY_VOLUME_PERCENT);
        int value = DEFAULT_VOLUME_PERCENT;
        if (raw instanceof Integer integer) {
            value = integer;
        } else if (raw instanceof String text) {
            try {
                value = Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                value = DEFAULT_VOLUME_PERCENT;
            }
        }
        return clampVolume(value);
    }

    public static long readRevision(SharedPreferences preferences) {
        if (preferences == null) {
            return 0L;
        }
        Object raw = rawValue(preferences, PREF_KEY_REVISION);
        return raw instanceof Long value ? value : 0L;
    }

    /** Display name of the imported file, or an empty string when the slot has no sound. */
    public static String readSoundName(SharedPreferences preferences, Slot slot) {
        if (preferences == null || slot == null) {
            return "";
        }
        Object raw = rawValue(preferences, PREF_KEY_NAME_PREFIX + slot.id);
        return raw instanceof String value ? value : "";
    }

    public static boolean writeEnabled(Context context, boolean enabled) {
        SharedPreferences preferences = GboardPatchesSettings.preferences(context);
        return preferences.edit()
                .putBoolean(PREF_KEY_ENABLED, enabled)
                .putLong(PREF_KEY_REVISION, nextRevision(preferences))
                .commit();
    }

    public static boolean writeVolumePercent(Context context, int percent) {
        SharedPreferences preferences = GboardPatchesSettings.preferences(context);
        return preferences.edit()
                .putInt(PREF_KEY_VOLUME_PERCENT, clampVolume(percent))
                .commit();
    }

    /**
     * Validates the audio, copies it into private storage and records its display name.
     *
     * @throws IOException if the data is not a short, readable audio clip
     */
    public static void importSound(Context context, Slot slot, String displayName, byte[] data)
            throws IOException {
        if (context == null || slot == null) {
            throw new IOException("Missing context or slot");
        }
        if (data == null || data.length == 0) {
            throw new IOException("Empty sound file");
        }
        if (data.length > MAX_IMPORT_BYTES) {
            throw new IOException("Sound file is larger than " + MAX_IMPORT_BYTES + " bytes");
        }
        File directory = soundDirectory(context);
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create " + directory);
        }
        File staging = new File(directory, slot.id + ".part");
        try (FileOutputStream output = new FileOutputStream(staging)) {
            output.write(data);
            output.getFD().sync();
        }
        try {
            validateAudio(staging);
            File destination = soundFile(context, slot);
            if (!staging.renameTo(destination)) {
                throw new IOException("Could not move sound into place");
            }
        } finally {
            //noinspection ResultOfMethodCallIgnored
            staging.delete();
        }
        SharedPreferences preferences = GboardPatchesSettings.preferences(context);
        String name = displayName == null || displayName.trim().isEmpty()
                ? slot.id : displayName.trim();
        if (!preferences.edit()
                .putString(PREF_KEY_NAME_PREFIX + slot.id, name)
                .putLong(PREF_KEY_REVISION, nextRevision(preferences))
                .commit()) {
            throw new IOException("Sound setting could not be saved");
        }
    }

    public static boolean removeSound(Context context, Slot slot) {
        if (context == null || slot == null) {
            return false;
        }
        File file = soundFile(context, slot);
        //noinspection ResultOfMethodCallIgnored
        file.delete();
        SharedPreferences preferences = GboardPatchesSettings.preferences(context);
        return preferences.edit()
                .remove(PREF_KEY_NAME_PREFIX + slot.id)
                .putLong(PREF_KEY_REVISION, nextRevision(preferences))
                .commit();
    }

    /** The private copy of a slot's sound; it may not exist. */
    public static File soundFile(Context context, Slot slot) {
        return new File(soundDirectory(context), slot.id + ".snd");
    }

    static File soundDirectory(Context context) {
        Context applicationContext = context.getApplicationContext();
        Context lookup = applicationContext != null ? applicationContext : context;
        return new File(lookup.getFilesDir(), SOUND_DIRECTORY);
    }

    static int clampVolume(int percent) {
        return Math.max(MIN_VOLUME_PERCENT, Math.min(MAX_VOLUME_PERCENT, percent));
    }

    private static void validateAudio(File file) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(file.getAbsolutePath());
            for (int track = 0; track < extractor.getTrackCount(); track++) {
                MediaFormat format = extractor.getTrackFormat(track);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("audio/")) {
                    continue;
                }
                if (format.containsKey(MediaFormat.KEY_DURATION)
                        && format.getLong(MediaFormat.KEY_DURATION) > MAX_DURATION_US) {
                    throw new IOException("Sound is longer than 5 seconds");
                }
                return;
            }
            throw new IOException("No audio track found");
        } catch (IOException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new IOException("Unreadable audio", failure);
        } finally {
            extractor.release();
        }
    }

    private static long nextRevision(SharedPreferences preferences) {
        return Math.max(System.currentTimeMillis(), readRevision(preferences) + 1L);
    }

    private static Object rawValue(SharedPreferences preferences, String key) {
        Map<String, ?> values = preferences.getAll();
        return values == null ? null : values.get(key);
    }
}
