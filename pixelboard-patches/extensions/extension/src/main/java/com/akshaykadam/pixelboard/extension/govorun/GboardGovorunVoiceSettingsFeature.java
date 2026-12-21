package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;

import com.akshaykadam.pixelboard.extension.R;
import com.akshaykadam.pixelboard.extension.settings.GboardPatchesFeatureAvailability;
import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettingsContract;
import com.akshaykadam.pixelboard.extension.settings.GboardSettingsText;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * PixelBoard settings screen for optional offline voice input via Govorun Recognition API.
 */
public final class GboardGovorunVoiceSettingsFeature
        implements GboardPatchesSettingsContract.Feature {

    private final String headerBadge;

    public GboardGovorunVoiceSettingsFeature(Context context) {
        headerBadge = GboardSettingsText.get(context, R.string.gboard_patches_header_badge);
    }

    @Override
    public String getEntryTitle() {
        return "Govorun (Offline via Recognition API)";
    }

    @Override
    public String getEntrySummary() {
        return "Local GigaAM v4 voice input through installed Govorun app.";
    }

    @Override
    public boolean isAvailable(Context context) {
        return GboardPatchesFeatureAvailability.hasFeature(
                context,
                GboardPatchesFeatureAvailability.FEATURE_ADVANCED_VOICE_TYPING);
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            final GboardPatchesSettingsContract.FeatureHost host) {
        if (host == null || host.getContext() == null) {
            return new GboardPatchesSettingsContract.Screen(
                    getEntryTitle(), headerBadge, getEntryTitle(), "", Collections.emptyList());
        }
        final Context context = host.getContext();
        boolean installed = GboardGovorunSettings.isGovorunInstalled(context);
        boolean enabled = GboardGovorunSettings.isEnabled(context);

        List<GboardPatchesSettingsContract.Row> rows =
                new ArrayList<GboardPatchesSettingsContract.Row>();

        rows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Enable Govorun Offline Voice",
                installed
                        ? "Adds a pinnable Govorun button to the keyboard toolbar. Standard and Rambler voice typing stay available."
                        : "Govorun (com.govorun.lite) is not installed on this device.",
                installed,
                enabled && installed,
                new GboardPatchesSettingsContract.ToggleAction() {
                    @Override
                    public void accept(boolean value) {
                        GboardGovorunSettings.writeEnabled(context, value);
                        if (value) {
                            GboardGovorunAccessPointRuntime.syncAccessPoint(context, false);
                        }
                        host.submit(GboardPatchesSettingsContract.Host::refresh);
                    }
                }));

        rows.add(new GboardPatchesSettingsContract.ActionRow(
                "Authorize PixelBoard in Govorun",
                "Check Recognition API access and open Govorun's permission prompt if needed.",
                installed,
                new Runnable() {
                    @Override
                    public void run() {
                        GboardGovorunRuntime.requestAuthorizationFromSettings(context, new Runnable() {
                            @Override
                            public void run() {
                                host.submit(GboardPatchesSettingsContract.Host::refresh);
                            }
                        });
                    }
                }));

        rows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Smooth 2D Trackpad & 2-Finger Select",
                "Adds velocity-based acceleration to spacebar trackpad plus 2-finger hold/double-tap text selection.",
                true,
                GboardTrackpadRuntime.isSmoothTrackpadEnabled(context),
                new GboardPatchesSettingsContract.ToggleAction() {
                    @Override
                    public void accept(boolean value) {
                        GboardTrackpadRuntime.setSmoothTrackpadEnabled(context, value);
                        host.submit(GboardPatchesSettingsContract.Host::refresh);
                    }
                }));

        rows.add(new GboardPatchesSettingsContract.ToggleRow(
                "3-Finger Swipe = Undo / Redo",
                "Swipe left with 3 fingers to undo, or swipe right to redo the last edit.",
                true,
                GboardTrackpadRuntime.isThreeFingerUndoEnabled(context),
                new GboardPatchesSettingsContract.ToggleAction() {
                    @Override
                    public void accept(boolean value) {
                        GboardTrackpadRuntime.setThreeFingerUndoEnabled(context, value);
                        host.submit(GboardPatchesSettingsContract.Host::refresh);
                    }
                }));

        rows.add(new GboardPatchesSettingsContract.InfoRow(
                "How to use on keyboard",
                "Open keyboard -> tap the 4-squares menu -> drag 'Govorun' onto the top bar. Tap once to dictate offline, tap again to stop.",
                true));

        return new GboardPatchesSettingsContract.Screen(
                getEntryTitle(),
                headerBadge,
                getEntryTitle(),
                "Optional offline RU/EN dictation powered by Govorun Recognition API (AIDL).",
                Collections.emptyList(),
                Collections.singletonList(
                        new GboardPatchesSettingsContract.Section(
                                "Govorun Recognition API",
                                rows)),
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }
}
