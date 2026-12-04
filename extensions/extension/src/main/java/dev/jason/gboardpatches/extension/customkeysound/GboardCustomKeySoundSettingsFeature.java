package dev.jason.gboardpatches.extension.customkeysound;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import dev.jason.gboardpatches.extension.R;
import dev.jason.gboardpatches.extension.customkeysound.GboardCustomKeySoundSettings.Slot;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardSettingsText;

public final class GboardCustomKeySoundSettingsFeature
        implements GboardPatchesSettingsContract.Feature {
    private static final String TAG = "GboardPatches";
    private static final String[] AUDIO_MIME_TYPES = {"audio/*"};

    private static final String ACTION_IMPORT = "import";
    private static final String ACTION_PREVIEW = "preview";
    private static final String ACTION_REMOVE = "remove";

    private final Context context;
    private final String entryTitle;
    private final String entrySummary;
    private final String headerBadge;

    public GboardCustomKeySoundSettingsFeature(Context context) {
        this.context = context;
        this.entryTitle = text(R.string.gboard_patches_custom_key_sound_title, "Custom key sound");
        this.entrySummary = text(R.string.gboard_patches_custom_key_sound_summary,
                "Replace Gboard's keypress click with your own sounds.");
        this.headerBadge = text(R.string.gboard_patches_header_badge, "Gboard Patches");
    }

    @Override
    public String getEntryTitle() {
        return entryTitle;
    }

    @Override
    public String getEntrySummary() {
        return entrySummary;
    }

    @Override
    public boolean isAvailable(Context context) {
        return GboardPatchesFeatureAvailability.hasFeature(
                context, GboardPatchesFeatureAvailability.FEATURE_CUSTOM_KEY_SOUND);
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        try {
            Context hostContext = host == null ? null : host.getContext();
            if (hostContext == null) {
                return errorScreen();
            }
            SharedPreferences preferences = GboardPatchesSettings.preferences(hostContext);
            GboardCustomKeySoundSettings.ensureDefaults(preferences);
            boolean enabled = GboardCustomKeySoundSettings.readEnabled(preferences);
            int volume = GboardCustomKeySoundSettings.readVolumePercent(preferences);

            List<GboardPatchesSettingsContract.Row> behaviorRows = new ArrayList<>();
            behaviorRows.add(new GboardPatchesSettingsContract.ToggleRow(
                    entryTitle, entrySummary, true, enabled,
                    value -> runSafely("update enabled state", () -> {
                        GboardCustomKeySoundSettings.writeEnabled(hostContext, value);
                        GboardPatchesSettingsContract.refresh(host);
                    })).setMasterToggle(true));
            behaviorRows.add(new GboardPatchesSettingsContract.SliderRow(
                    text(R.string.gboard_patches_custom_key_sound_volume_title, "Custom sound volume"),
                    text(R.string.gboard_patches_custom_key_sound_volume_summary,
                            "Scales Gboard's own keypress volume."),
                    GboardCustomKeySoundSettings.MIN_VOLUME_PERCENT,
                    GboardCustomKeySoundSettings.MAX_VOLUME_PERCENT,
                    5, volume, enabled,
                    value -> value + "%",
                    value -> runSafely("update volume", () ->
                            GboardCustomKeySoundSettings.writeVolumePercent(hostContext, value))));
            behaviorRows.add(new GboardPatchesSettingsContract.InfoRow(
                    text(R.string.gboard_patches_custom_key_sound_requirement_title,
                            "Requires Sound on keypress"),
                    text(R.string.gboard_patches_custom_key_sound_requirement_summary,
                            "Turn on Preferences > Sound on keypress in Gboard. "
                                    + "Keys without a custom sound keep Gboard's click."),
                    true));

            List<GboardPatchesSettingsContract.Row> soundRows = new ArrayList<>();
            for (Slot slot : Slot.values()) {
                String name = GboardCustomKeySoundSettings.readSoundName(preferences, slot);
                boolean hasSound = !name.isEmpty()
                        && GboardCustomKeySoundSettings.soundFile(hostContext, slot).isFile();
                soundRows.add(new GboardPatchesSettingsContract.SelectorRow(
                        slotTitle(slot),
                        slotSummary(slot),
                        hasSound ? name : slot == Slot.DEFAULT
                                ? text(R.string.gboard_patches_custom_key_sound_not_set,
                                        "Gboard click")
                                : text(R.string.gboard_patches_custom_key_sound_same_as_all,
                                        "Same as all keys"),
                        enabled,
                        () -> runSafely("show sound actions",
                                () -> showSlotActions(host, hostContext, slot, hasSound, volume))));
            }

            return new GboardPatchesSettingsContract.Screen(
                    entryTitle, headerBadge, entryTitle, "", Collections.emptyList(),
                    Arrays.asList(
                            new GboardPatchesSettingsContract.Section(
                                    text(R.string.gboard_patches_custom_key_sound_section_behavior,
                                            "Behavior"),
                                    behaviorRows),
                            new GboardPatchesSettingsContract.Section(
                                    text(R.string.gboard_patches_custom_key_sound_section_sounds,
                                            "Sounds"),
                                    soundRows)),
                    GboardPatchesSettingsContract.RefreshPolicy.none(),
                    GboardPatchesSettingsContract.PanelStyle.FLAT);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to render custom key sound settings", throwable);
            return errorScreen();
        }
    }

    private void showSlotActions(GboardPatchesSettingsContract.FeatureHost host,
            Context hostContext, Slot slot, boolean hasSound, int volume) {
        if (!hasSound) {
            importSound(host, hostContext, slot);
            return;
        }
        String[] labels = {
                text(R.string.gboard_patches_custom_key_sound_replace, "Choose another sound"),
                text(R.string.gboard_patches_custom_key_sound_preview, "Preview"),
                text(R.string.gboard_patches_custom_key_sound_remove, "Remove"),
        };
        String[] values = {ACTION_IMPORT, ACTION_PREVIEW, ACTION_REMOVE};
        GboardPatchesSettingsContract.showChoiceDialog(host, slotTitle(slot), labels, values,
                null, null, null, value -> runSafely("run sound action", () -> {
                    if (ACTION_IMPORT.equals(value)) {
                        importSound(host, hostContext, slot);
                    } else if (ACTION_PREVIEW.equals(value)) {
                        GboardCustomKeySoundRuntime.preview(hostContext, slot, volume);
                    } else if (ACTION_REMOVE.equals(value)) {
                        GboardCustomKeySoundSettings.removeSound(hostContext, slot);
                        GboardPatchesSettingsContract.refresh(host);
                    }
                }));
    }

    private void importSound(GboardPatchesSettingsContract.FeatureHost host,
            Context hostContext, Slot slot) {
        GboardPatchesSettingsContract.openBinaryDocument(host, AUDIO_MIME_TYPES,
                GboardCustomKeySoundSettings.MAX_IMPORT_BYTES,
                document -> {
                    try {
                        GboardCustomKeySoundSettings.importSound(hostContext, slot,
                                document.getDisplayName(), document.getData());
                        GboardPatchesSettingsContract.showMessage(host,
                                text(R.string.gboard_patches_custom_key_sound_imported,
                                        "Sound imported."));
                        GboardPatchesSettingsContract.refresh(host);
                    } catch (Throwable failure) {
                        Log.w(TAG, "Failed to import custom key sound", failure);
                        GboardPatchesSettingsContract.showMessage(host,
                                text(R.string.gboard_patches_custom_key_sound_failed,
                                        "Could not use this file. Choose an audio clip "
                                                + "under 5 seconds and 2 MB."));
                    }
                });
    }

    private String slotTitle(Slot slot) {
        switch (slot) {
            case SPACE:
                return text(R.string.gboard_patches_custom_key_sound_slot_space, "Space key");
            case DELETE:
                return text(R.string.gboard_patches_custom_key_sound_slot_delete, "Delete key");
            case ENTER:
                return text(R.string.gboard_patches_custom_key_sound_slot_enter, "Enter key");
            case DEFAULT:
            default:
                return text(R.string.gboard_patches_custom_key_sound_slot_default, "All keys");
        }
    }

    private String slotSummary(Slot slot) {
        return slot == Slot.DEFAULT
                ? text(R.string.gboard_patches_custom_key_sound_slot_default_summary,
                        "Used for every key without its own sound.")
                : text(R.string.gboard_patches_custom_key_sound_slot_override_summary,
                        "Optional. Overrides the sound for this key.");
    }

    private GboardPatchesSettingsContract.Screen errorScreen() {
        return new GboardPatchesSettingsContract.Screen(
                entryTitle, headerBadge, entryTitle, "",
                Collections.singletonList(new GboardPatchesSettingsContract.StatusBlock(
                        text(R.string.gboard_patches_custom_key_sound_error_title,
                                "Custom key sound is unavailable"),
                        text(R.string.gboard_patches_custom_key_sound_error_summary,
                                "Settings could not be loaded. Try reopening this page."),
                        GboardPatchesSettingsContract.StatusTone.WARNING)),
                Collections.emptyList());
    }

    private String text(int resourceId, String fallback) {
        try {
            String value = GboardSettingsText.get(context, resourceId);
            return value == null || value.isEmpty() ? fallback : value;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static void runSafely(String operation, Runnable action) {
        if (action == null) {
            return;
        }
        try {
            action.run();
        } catch (Throwable throwable) {
            try {
                Log.w(TAG, "Failed to " + operation, throwable);
            } catch (Throwable ignored) {
                // Feature callbacks must not propagate into the settings host.
            }
        }
    }
}
