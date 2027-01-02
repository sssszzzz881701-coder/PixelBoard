/**
 * PixelBoard - Gboard Enhancement Mod
 *
 * Maintained and customized by Akshay Kadam (@Akshayykadam)
 * Repository: https://github.com/Akshayykadam/PixelBoard
 * Licensed under the GNU General Public License v3.0 (GPLv3)
 */
package com.akshaykadam.pixelboard.extension.settings;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import com.akshaykadam.pixelboard.extension.govorun.GboardGovorunAccessPointRuntime;
import com.akshaykadam.pixelboard.extension.govorun.GboardGovorunRuntime;
import com.akshaykadam.pixelboard.extension.govorun.GboardGovorunSettings;
import com.akshaykadam.pixelboard.extension.govorun.GboardTrackpadRuntime;
import com.akshaykadam.pixelboard.extension.govorun.ReikoBackspace2dController;
import com.akshaykadam.pixelboard.extension.govorun.ReikoGigaAmManager;
import com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceRouter;
import com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine;
import com.akshaykadam.pixelboard.extension.keyboard.GboardExpressiveLookRuntime;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.provider.Settings;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowInsetsController;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.LinearInterpolator;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.VideoView;
import com.akshaykadam.pixelboard.extension.advancedvoice.GboardAdvancedVoiceSettings;
import com.akshaykadam.pixelboard.extension.rambler.GboardRamblerSettings;
import com.akshaykadam.pixelboard.extension.translate.GboardTranslateClipboardRuntime;
import com.akshaykadam.pixelboard.extension.writingtools.GboardAiWritingToolsSettings;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.Set;
import java.lang.reflect.Proxy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import com.akshaykadam.pixelboard.extension.R;
import com.akshaykadam.pixelboard.extension.BuildConfig;
import com.akshaykadam.pixelboard.extension.settings.keyboardpreview.GboardKeyboardPreviewController;
import com.akshaykadam.pixelboard.extension.updater.PixelBoardUpdateFeature;
import com.akshaykadam.pixelboard.extension.updater.PixelBoardUpdateManager;

public final class GboardPatchesSettingsActivity extends Activity
        implements GboardPatchesSettingsContract.Host {
    private static final String TAG = "GboardPatches";
    public static final String EXTRA_NAVIGATION_PATH =
            "com.akshaykadam.pixelboard.extension.extra.PATCHES_NAVIGATION_PATH";
    private static final String ENTER_PREF_HEADER_EXTRA = "ENTER_PREF_HEADER";
    private static final String GBOARD_SETTINGS_ACTIVITY_CLASS =
            "com.google.android.apps.inputmethod.latin.preference.SettingsActivity";
    private static final String SUPPORTED_DEVELOPER_OPTIONS_TARGET_VERSION =
            "18.0.3.954559732-release-arm64-v8a";
    private static final String GBOARD_PACKAGE_STABLE =
            "com.google.android.inputmethod.latin";
    private static final String GBOARD_PACKAGE_REVERSED_DEV =
            "com.rpixlboard.keyboard.prebeta";
    private static final String LIVE_TRANSCRIBE_PACKAGE_NAME =
            "com.google.audio.hearing.visualization.accessibility.scribe";
    private static final String SPEECH_SERVICES_PACKAGE_NAME =
            "com.google.android.tts";
    private static final String SPEECH_SERVICES_RECOGNITION_SERVICE_CLASS_NAME =
            "com.google.android.apps.speech.tts.googletts.service."
                    + "GoogleTTSRecognitionService";
    private static final String SPEECH_SERVICES_PLAY_STORE_URL =
            "https://play.google.com/store/apps/details?id=com.google.android.tts";
    private static final String LIVE_TRANSCRIBE_PLAY_STORE_URL =
            "https://play.google.com/store/apps/details?id=com.google.audio.hearing.visualization.accessibility.scribe";
    private static final String PLAY_STORE_PACKAGE_NAME = "com.android.vending";
    private static final long OFFLINE_SPEECH_LANGUAGE_QUERY_TIMEOUT_MS = 10_000L;
    private static final long RESTART_ICON_ROTATION_DURATION_MS = 700L;
    private static final long RESTART_DELAY_MS = 500L;
    private static final long RESTART_CRASH_RECOVERY_RESTORE_DELAY_MS = 2000L;
    private static final int REQUEST_CREATE_TEXT_DOCUMENT = 0x4742;
    private static final int REQUEST_OPEN_TEXT_DOCUMENT = 0x4743;
    private static final int REQUEST_OPEN_DOCUMENT_TREE = 0x4746;
    private static final int REQUEST_RUNTIME_PERMISSION = 0x4747;
    private static final int REQUEST_CREATE_BINARY_DOCUMENT = 0x4748;
    private static final int REQUEST_OPEN_BINARY_DOCUMENT = 0x4749;
    private static final int TOOLBAR_HEIGHT_DP = 56;
    private static final int NO_SCROLL_POSITION_REQUESTED = -1;
    private static final String TOOLBAR_TITLE_PATCHES = "Патчи";
    private static final String ABOUT_AUTHOR_URL = "https://github.com/Akshayykadam";
    private static final String ABOUT_PATCH_REPOSITORY_URL =
            "https://github.com/Akshayykadam/PixelBoard";
    private static final String DOCUMENT_TYPE_FALLBACK = "text/plain";
    private static final String DOCUMENT_PICKER_FAILED = "Не удалось открыть выбор файла.";
    private static final String DOCUMENT_WRITE_FAILED = "Не удалось экспортировать файл.";
    private static final String DOCUMENT_READ_FAILED = "Не удалось импортировать файл.";
    public static final String ACTION_UPDATES =
            "com.akshaykadam.pixelboard.action.UPDATES";
    public static final String ACTION_SHARE =
            "com.akshaykadam.pixelboard.action.SHARE";
    private boolean standaloneFeatureMode;
    private Palette palette;
    private FrameLayout toolbarView;
    private TextView toolbarTitleView;
    private View restartButton;
    private ObjectAnimator restartButtonAnimator;
    private TextView headerBadgeView;
    private TextView headerTitleView;
    private TextView headerSummaryView;
    private LinearLayout panelContainer;
    private FrameLayout tabRibbonHost;
    private View tabRibbonDivider;
    private ScrollView contentScrollView;
    private LinearLayout contentColumn;
    private LinearLayout screenActionContainer;
    private TextView footerVersionView;
    private GboardKeyboardPreviewController keyboardPreviewController;
    private List<GboardPatchesSettingsContract.Feature> features;
    private final GboardPatchesSettingsOrchestrator<GboardPatchesSettingsContract.Feature,
            GboardPatchesSettingsContract.Intent>
            settingsOrchestrator =
            new GboardPatchesSettingsOrchestrator<GboardPatchesSettingsContract.Feature,
                    GboardPatchesSettingsContract.Intent>();
    private final GboardPatchesSettingsScrollState scrollState =
            new GboardPatchesSettingsScrollState();
    // Every screen apply rebuilds all rows, which drops TalkBack's focus. Rows report when
    // TalkBack focuses them, so the same row (by title) can get focus back after the rebuild,
    // and after returning from a sub-page.
    private final Map<String, View> rowViewsByAccessibilityKey = new HashMap<String, View>();
    private final Map<Integer, String> accessibilityFocusKeyByDepth = new HashMap<Integer, String>();
    private final Map<View, ObjectAnimator> rowIconAnimators = new WeakHashMap<>();
    private String accessibilityFocusedRowKey;
    private int appliedScreenDepth = -1;
    private boolean featuresInitialized;
    private Object backInvokedCallback;
    private final Handler screenRefreshHandler = new Handler(Looper.getMainLooper());
    private final Runnable screenRefreshRunnable = this::refresh;
    private final Runnable deferredRenderRunnable = this::initializeFeaturesAndRenderSafely;
    private final ExecutorService screenBuildExecutor =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "GboardPatchesScreenBuild");
                thread.setDaemon(true);
                return thread;
            });
    private final ExecutorService backgroundStateExecutor =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "GboardPatchesBackgroundState");
                thread.setDaemon(true);
                return thread;
            });
    private final Object screenBuildLock = new Object();
    private int requestedScrollYOnNextScreenApply = 0;
    private boolean initialFeatureFromIntentHandled;
    private PendingTextDocumentWrite pendingTextDocumentWrite;
    private GboardPatchesSettingsContract.StringValueConsumer pendingTextDocumentReader;
    private PendingBinaryDocumentWrite pendingBinaryDocumentWrite;
    private GboardPatchesSettingsContract.BinaryDocumentConsumer pendingBinaryDocumentReader;
    private GboardPatchesSettingsContract.StringValueConsumer pendingDocumentTreeConsumer;
    private GboardPatchesSettingsContract.Feature lifecycleVisibleFeature;
    private boolean featureLifecycleEnabled;
    private GboardPatchesSettingsContract.BooleanValueConsumer pendingPermissionConsumer;
    private volatile GboardPatchesSettingsContract.OfflineSpeechLanguages offlineSpeechLanguages =
            GboardPatchesSettingsContract.OfflineSpeechLanguages.loading();
    private SpeechRecognizer offlineSpeechRecognizer;
    private int offlineSpeechLanguageQueryGeneration;
    private Runnable offlineSpeechLanguageQueryTimeoutRunnable;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(GboardSettingsLocaleManager.wrapContext(newBase));
    }

    public static final String EXTRA_REQUEST_AUDIO_PERMISSION = "reiko_request_audio_perm";
    private static final int REQUEST_AUTO_AUDIO_PERMISSION = 9291;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Intent launchIntent = getIntent();
        if (launchIntent != null && launchIntent.getBooleanExtra(EXTRA_REQUEST_AUDIO_PERMISSION, false)) {
            setTheme(android.R.style.Theme_Translucent_NoTitleBar);
            super.onCreate(savedInstanceState);
            if (Build.VERSION.SDK_INT < 23
                    || checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                            == PackageManager.PERMISSION_GRANTED) {
                ReikoVoiceRouter.onAudioPermissionResult(getApplicationContext(), true);
                finish();
                overridePendingTransition(0, 0);
                return;
            }
            requestPermissions(new String[] { android.Manifest.permission.RECORD_AUDIO },
                    REQUEST_AUTO_AUDIO_PERMISSION);
            return;
        }
        String targetVer = targetPackageVersionName(getPackageName());
        boolean useLegacyThemeResources = targetVer != null
                && !"18.8.3.1022711984-release-arm64-v8a".equals(targetVer);
        setTheme(resolveActivityTheme(useLegacyThemeResources));
        try {
            int dynamicAttr = getResources().getIdentifier("dynamicColorThemeOverlay", "attr", getPackageName());
            if (dynamicAttr != 0) {
                TypedValue tv = new TypedValue();
                if (getTheme().resolveAttribute(dynamicAttr, tv, true) && tv.data != 0) {
                    getTheme().applyStyle(tv.data, true);
                }
            }
        } catch (Throwable ignored) {
        }
        if (useLegacyThemeResources) {
            try {
                int settingsOverlay = getResources().getIdentifier("style_0x7f1504f7", "style", getPackageName());
                if (settingsOverlay != 0) {
                    getTheme().applyStyle(settingsOverlay, true);
                }
            } catch (Throwable ignored) {
            }
        }
        super.onCreate(savedInstanceState);
        try {
            scheduleRestartCrashRecoveryGuardRestore();
            palette = Palette.forContext(this, getResources().getConfiguration());
            features = Collections.emptyList();
            featuresInitialized = false;
            configureWindow();
            View contentView = buildContentView();
            setContentView(contentView);
            installWindowInsetsHandling(contentView);
            registerBackCallback();
        } catch (Throwable throwable) {
            showFatalFallbackScreen("Failed to initialize patches settings activity", throwable);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        setRestartButtonPending(false);
        initialFeatureFromIntentHandled = false;
        scheduleDeferredRender();
    }

    @Override
    protected void onResume() {
        super.onResume();
        featureLifecycleEnabled = true;
        applyOrchestration(settingsOrchestrator.accept(
                GboardPatchesSettingsOrchestrator.Event.resume()));
    }

    @Override
    protected void onPause() {
        featureLifecycleEnabled = false;
        applyOrchestration(settingsOrchestrator.accept(
                GboardPatchesSettingsOrchestrator.Event.pause()));
        cancelDeferredRender();
        cancelOfflineSpeechLanguageQuery();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        featureLifecycleEnabled = false;
        applyOrchestration(settingsOrchestrator.accept(
                GboardPatchesSettingsOrchestrator.Event.pause()));
        setRestartButtonPending(false);
        stopRowIconAnimations();
        cancelDeferredRender();
        cancelOfflineSpeechLanguageQuery();
        unregisterBackCallback();
        detachKeyboardPreviewSafely();
        screenBuildExecutor.shutdownNow();
        backgroundStateExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    @SuppressLint("GestureBackNavigation")
    public void onBackPressed() {
        if (!navigateBack()) {
            return;
        }
        super.onBackPressed();
    }

    @Override
    public Context getContext() {
        return this;
    }

    @Override
    public void submit(GboardPatchesSettingsContract.Intent intent) {
        applyOrchestration(settingsOrchestrator.accept(
                GboardPatchesSettingsOrchestrator.Event.featureIntent(intent)));
    }

    @Override
    public GboardPatchesSettingsContract.OfflineSpeechLanguages getOfflineSpeechLanguages() {
        return offlineSpeechLanguages;
    }

    @Override
    public void refresh() {
        initializeFeaturesAndRenderSafely();
    }

    public void onManagedDialogShown() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(this::onManagedDialogShown);
            return;
        }
        applyOrchestration(settingsOrchestrator.accept(
                GboardPatchesSettingsOrchestrator.Event.modalShown()));
    }

    public void onManagedDialogDismissed() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(this::onManagedDialogDismissed);
            return;
        }
        applyOrchestration(settingsOrchestrator.accept(
                GboardPatchesSettingsOrchestrator.Event.modalDismissed()));
    }

    @Override
    public void openFeature(GboardPatchesSettingsContract.Feature feature) {
        if (feature == null) {
            return;
        }
        GboardPatchesSettingsOrchestrator.State<GboardPatchesSettingsContract.Feature> state =
                settingsOrchestrator.snapshot();
        scrollState.enterFeature(state.getCurrent() == null, currentScrollY());
        requestScrollPositionOnNextScreenApply(0);
        applyOrchestration(settingsOrchestrator.accept(
                GboardPatchesSettingsOrchestrator.Event.open(feature)));
    }

    @Override
    public void openTargetSettingsHeader(int headerKeyResourceId) {
        if (headerKeyResourceId == 0) {
            return;
        }
        String currentPackage = getPackageName();
        if (!isSupportedTargetPackage(currentPackage)) {
            showUnsupportedDeveloperOptionsPackageDialog(currentPackage, headerKeyResourceId);
            return;
        }
        if (tryLaunchTargetSettingsHeader(currentPackage, headerKeyResourceId, false)) {
            return;
        }
        throw new ActivityNotFoundException(
                "No supported Gboard Developer options entry is available");
    }

    private boolean tryLaunchTargetSettingsHeader(String packageName, int headerKeyResourceId) {
        return tryLaunchTargetSettingsHeader(packageName, headerKeyResourceId, false);
    }

    private boolean tryLaunchTargetSettingsHeader(String packageName, int headerKeyResourceId,
            boolean allowUnknownVersion) {
        String targetVersionName = targetPackageVersionName(packageName);
        if (!allowUnknownVersion
                && !isSupportedDeveloperOptionsTargetVersion(targetVersionName)) {
            return false;
        }

        Intent intent = new Intent();
        intent.setComponent(new ComponentName(packageName, GBOARD_SETTINGS_ACTIVITY_CLASS));
        intent.putExtra(ENTER_PREF_HEADER_EXTRA, headerKeyResourceId);
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException exception) {
            return false;
        }
    }

    private void showUnsupportedDeveloperOptionsPackageDialog(String packageName,
            int headerKeyResourceId) {
        String safePackageName = packageName == null ? "" : packageName;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.gboard_patches_developer_options_package_warning_title)
                .setMessage(GboardSettingsText.format(
                        this,
                        R.string.gboard_patches_developer_options_package_warning_message,
                        safePackageName))
                .setNegativeButton(R.string.gboard_patches_dialog_close, null)
                .setPositiveButton(R.string.gboard_patches_developer_options_try_anyway,
                        (ignored, which) -> tryLaunchUnverifiedDeveloperOptions(
                                safePackageName,
                                headerKeyResourceId))
                .create();
        dialog.setOnDismissListener(ignored -> onManagedDialogDismissed());
        try {
            dialog.show();
            onManagedDialogShown();
            tintDialogButtons(dialog);
        } catch (Throwable throwable) {
            Log.w(TAG, "Unable to show unsupported Gboard package warning", throwable);
            showDeveloperOptionsLaunchFailure(safePackageName);
        }
    }

    private void tryLaunchUnverifiedDeveloperOptions(String packageName,
            int headerKeyResourceId) {
        try {
            if (!tryLaunchTargetSettingsHeader(packageName, headerKeyResourceId, true)) {
                showDeveloperOptionsLaunchFailure(packageName);
            }
        } catch (Throwable throwable) {
            Log.w(TAG, "Unable to open Developer options for " + packageName, throwable);
            showDeveloperOptionsLaunchFailure(packageName);
        }
    }

    private void showDeveloperOptionsLaunchFailure(String packageName) {
        Toast.makeText(
                this,
                GboardSettingsText.format(
                        this,
                        R.string.gboard_patches_developer_options_launch_failed,
                        packageName),
                Toast.LENGTH_LONG)
                .show();
    }

    private String targetPackageVersionName(String packageName) {
        try {
            PackageInfo packageInfo = getPackageManager().getPackageInfo(packageName, 0);
            return packageInfo.versionName;
        } catch (PackageManager.NameNotFoundException | SecurityException exception) {
            return null;
        }
    }

    private List<String> targetSettingsPackages() {
        Set<String> packageNames = new LinkedHashSet<String>();
        String currentPackage = getPackageName();
        if (currentPackage != null && !currentPackage.isEmpty()) {
            packageNames.add(currentPackage);
        }
        packageNames.add(GBOARD_PACKAGE_STABLE);
        packageNames.add(GBOARD_PACKAGE_REVERSED_DEV);
        return new ArrayList<String>(packageNames);
    }

    static boolean isSupportedDeveloperOptionsTargetVersion(String versionName) {
        return SUPPORTED_DEVELOPER_OPTIONS_TARGET_VERSION.equals(versionName)
                || "18.3.1.977415014-release-arm64-v8a".equals(versionName)
                || "18.4.1.985164140-release-arm64-v8a".equals(versionName)
                || "18.5.3.993608717-release-arm64-v8a".equals(versionName);
    }

    private static boolean isSupportedTargetPackage(String packageName) {
        return GBOARD_PACKAGE_STABLE.equals(packageName)
                || GBOARD_PACKAGE_REVERSED_DEV.equals(packageName)
                || (packageName != null && packageName.startsWith(GBOARD_PACKAGE_REVERSED_DEV));
    }

    @Override
    public void showChoiceDialog(String title, String[] labels, String[] values,
            String currentValue, String customValue, Runnable customAction,
            GboardPatchesSettingsContract.StringValueConsumer valueConsumer) {
        int checkedIndex = resolveCheckedIndex(values, currentValue);
        final Runnable[] pendingSelectionAction = new Runnable[1];
        ListAdapter adapter = new ArrayAdapter<String>(this, 0, labels) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                AccessibleRow row;
                RadioButton radio;
                TextView label;
                if (convertView instanceof AccessibleRow) {
                    row = (AccessibleRow) convertView;
                    radio = (RadioButton) row.getChildAt(0);
                    label = (TextView) row.getChildAt(1);
                } else {
                    row = new AccessibleRow(getContext());
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(20), dp(12), dp(20), dp(12));
                    row.setMinimumHeight(dp(48));

                    radio = new RadioButton(getContext());
                    radio.setClickable(false);
                    radio.setFocusable(false);
                    row.describeAs(radio, RadioButton.class);
                    ColorStateList radioTint = new ColorStateList(
                            new int[][] {
                                    new int[] { android.R.attr.state_checked },
                                    new int[] { -android.R.attr.state_checked }
                            },
                            new int[] {
                                    palette.accent,
                                    blendAlpha(palette.textSecondary, 0.6f)
                            });
                    radio.setButtonTintList(radioTint);
                    row.addView(radio, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));

                    label = new TextView(getContext());
                    label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
                    label.setTextColor(palette.textPrimary);
                    label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                        label.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
                    }
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1f);
                    lp.leftMargin = dp(16);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                        lp.setMarginStart(dp(16));
                    }
                    label.setLayoutParams(lp);
                    row.addView(label);
                }
                label.setText(getItem(position));
                radio.setChecked(position == checkedIndex);
                return row;
            }
        };
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(adapter, checkedIndex, (dialogInterface, which) -> {
                    if (which < 0 || which >= values.length) {
                        return;
                    }
                    String selectedValue = values[which];
                    pendingSelectionAction[0] = () -> runSafely(
                            "handle choice dialog selection",
                            () -> {
                                if (customValue != null
                                        && customAction != null
                                        && customValue.equals(selectedValue)) {
                                    customAction.run();
                                } else {
                                    valueConsumer.accept(selectedValue);
                                    renderCurrentScreenSafely();
                                }
                            });
                    dialogInterface.dismiss();
                })
                .setNegativeButton(text(R.string.gboard_patches_dialog_cancel), null)
                .create();
        dialog.setOnDismissListener(ignored -> {
            Runnable action = pendingSelectionAction[0];
            pendingSelectionAction[0] = null;
            onManagedDialogDismissed();
            if (action == null) {
                return;
            }
            postToDecorView(action);
        });
        try {
            dialog.show();
            onManagedDialogShown();
            tintDialogButtons(dialog);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to show choice dialog", throwable);
        }
    }

    @Override
    public void showMultiChoiceDialog(String title, String[] labels, String[] values,
            boolean[] initiallySelected,
            String positiveLabel,
            GboardPatchesSettingsContract.StringListConsumer valueConsumer) {
        if (labels == null || values == null || initiallySelected == null
                || labels.length != values.length
                || labels.length != initiallySelected.length
                || valueConsumer == null) {
            return;
        }
        boolean[] selected = initiallySelected.clone();
        final Runnable[] pendingAction = new Runnable[1];
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMultiChoiceItems(labels, selected,
                        (ignored, which, checked) -> {
                            if (which >= 0 && which < selected.length) {
                                selected[which] = checked;
                            }
                        })
                .setPositiveButton(positiveLabel, null)
                .setNegativeButton(text(R.string.gboard_patches_dialog_cancel), null);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            tintDialogButtons(dialog);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                List<String> chosen = new ArrayList<String>();
                for (int index = 0; index < values.length; index++) {
                    if (selected[index]) {
                        chosen.add(values[index]);
                    }
                }
                if (chosen.isEmpty()) {
                    return;
                }
                pendingAction[0] = () -> runSafely(
                        "handle multi-choice dialog selection",
                        () -> valueConsumer.accept(chosen));
                dialog.dismiss();
            });
        });
        dialog.setOnDismissListener(ignored -> {
            Runnable action = pendingAction[0];
            pendingAction[0] = null;
            onManagedDialogDismissed();
            if (action != null) {
                postToDecorView(action);
            }
        });
        try {
            dialog.show();
            onManagedDialogShown();
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to show multi-choice dialog", throwable);
        }
    }

    @Override
    public void showPositiveIntegerDialog(String title, String hint, int initialValue,
            GboardPatchesSettingsContract.PositiveIntegerConsumer consumer) {
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint(hint);
        input.setText(Integer.toString(initialValue));
        input.setSelectAllOnFocus(true);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(24), dp(8), dp(24), 0);
        container.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(container)
                .setPositiveButton(text(R.string.gboard_patches_dialog_save), null)
                .setNegativeButton(
                        text(R.string.gboard_patches_dialog_cancel),
                        null)
                .create();
        dialog.setOnShowListener(ignored -> {
            tintDialogButtons(dialog);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                int value = parsePositiveInteger(input.getText().toString());
                if (value <= 0) {
                    input.setError(text(R.string.gboard_patches_dialog_error_positive));
                    return;
                }
                try {
                    consumer.accept(value);
                    dialog.dismiss();
                    renderCurrentScreenSafely();
                } catch (IllegalArgumentException exception) {
                    input.setError(exception.getMessage());
                } catch (Throwable throwable) {
                    Log.w(TAG, "Failed to persist positive integer setting", throwable);
                    input.setError(text(R.string.gboard_patches_dialog_error_save_failed));
                }
            });
        });
        dialog.setOnDismissListener(ignored -> onManagedDialogDismissed());
        try {
            dialog.show();
            onManagedDialogShown();
            input.requestFocus();
            input.setSelection(input.getText().length());
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to show positive integer dialog", throwable);
        }
    }

    @Override
    public void showTextInputDialog(String title, String hint, String initialValue,
            GboardPatchesSettingsContract.TextValueConsumer consumer) {
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setHint(hint);
        input.setText(initialValue == null ? "" : initialValue);
        input.setSelectAllOnFocus(true);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(24), dp(8), dp(24), 0);
        container.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(container)
                .setPositiveButton(text(R.string.gboard_patches_dialog_save), null)
                .setNegativeButton(
                        text(R.string.gboard_patches_dialog_cancel),
                        null)
                .create();
        dialog.setOnShowListener(ignored -> {
            tintDialogButtons(dialog);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                try {
                    consumer.accept(input.getText() == null ? "" : input.getText().toString());
                    dialog.dismiss();
                    renderCurrentScreenSafely();
                } catch (IllegalArgumentException exception) {
                    input.setError(exception.getMessage());
                } catch (Throwable throwable) {
                    Log.w(TAG, "Failed to persist text setting", throwable);
                    input.setError(text(R.string.gboard_patches_dialog_error_save_failed));
                }
            });
        });
        dialog.setOnDismissListener(ignored -> onManagedDialogDismissed());
        try {
            dialog.show();
            onManagedDialogShown();
            input.requestFocus();
            input.setSelection(input.getText().length());
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to show text input dialog", throwable);
        }
    }

    @Override
    public void showPreviewDialog(GboardPatchesSettingsContract.PreviewSpec previewSpec) {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(24), dp(8), dp(24), 0);
        container.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        String message = previewSpec.getMessage();
        if (message != null && !message.isEmpty()) {
            TextView messageView = new TextView(this);
            messageView.setText(message);
            messageView.setTextColor(palette.textSecondary);
            messageView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            messageView.setLineSpacing(0f, 1.1f);
            messageView.setGravity(Gravity.START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                messageView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            }
            container.addView(messageView);
        }

        List<GboardPatchesSettingsContract.PreviewMedia> previewMedia =
                previewSpec.getMediaItems();
        List<VideoView> previewVideoViews = new ArrayList<VideoView>();
        boolean sideBySide = previewSpec.getLayout()
                == GboardPatchesSettingsContract.PreviewLayout.SIDE_BY_SIDE;
        if (!sideBySide || previewMedia.size() <= 1) {
            boolean firstImage = true;
            for (GboardPatchesSettingsContract.PreviewMedia previewItem : previewMedia) {
                View imageCard = buildPreviewMediaCard(
                        previewSpec.getTitle(),
                        previewItem,
                        false,
                        previewVideoViews);
                LinearLayout.LayoutParams imageCardParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                imageCardParams.topMargin = firstImage ? dp(16) : dp(12);
                imageCard.setLayoutParams(imageCardParams);
                container.addView(imageCard);
                firstImage = false;
            }
        } else {
            for (int index = 0; index < previewMedia.size(); index += 2) {
                LinearLayout previewRow = new LinearLayout(this);
                previewRow.setOrientation(LinearLayout.HORIZONTAL);
                previewRow.setBaselineAligned(false);
                LinearLayout.LayoutParams previewRowParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                previewRowParams.topMargin = index == 0 ? dp(16) : dp(12);
                previewRow.setLayoutParams(previewRowParams);

                View leftCard = buildPreviewMediaCard(
                        previewSpec.getTitle(),
                        previewMedia.get(index),
                        true,
                        previewVideoViews);
                LinearLayout.LayoutParams leftParams = new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f);
                leftParams.rightMargin = dp(6);
                previewRow.addView(leftCard, leftParams);

                if (index + 1 < previewMedia.size()) {
                    View rightCard = buildPreviewMediaCard(
                            previewSpec.getTitle(),
                            previewMedia.get(index + 1),
                            true,
                            previewVideoViews);
                    LinearLayout.LayoutParams rightParams = new LinearLayout.LayoutParams(
                            0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1f);
                    rightParams.leftMargin = dp(6);
                    previewRow.addView(rightCard, rightParams);
                } else {
                    View spacer = new View(this);
                    previewRow.addView(spacer, new LinearLayout.LayoutParams(
                            0,
                            0,
                            1f));
                }

                container.addView(previewRow);
            }
        }
        scrollView.addView(container);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(previewSpec.getTitle())
                .setView(scrollView)
                .setPositiveButton(text(R.string.gboard_patches_dialog_close), null)
                .create();
        dialog.setOnDismissListener(ignored -> {
            for (VideoView previewVideoView : previewVideoViews) {
                try {
                    previewVideoView.stopPlayback();
                } catch (Throwable throwable) {
                    Log.w(TAG, "Failed to stop preview video playback", throwable);
                }
            }
            onManagedDialogDismissed();
        });
        try {
            dialog.show();
            onManagedDialogShown();
            tintDialogButtons(dialog);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to show preview dialog", throwable);
        }
    }

    @Override
    public void showManagedDialog(GboardPatchesSettingsContract.ManagedDialogAction action) {
        if (action == null) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(() -> showManagedDialog(action));
            return;
        }
        Throwable throwable = GboardManagedDialogRunner.run(
                action,
                this::onManagedDialogShown,
                this::onManagedDialogDismissed);
        if (throwable != null) {
            Log.w(TAG, "Failed to show managed settings dialog", throwable);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void createTextDocument(String fileName, String mimeType, String text,
            Runnable completionAction) {
        pendingTextDocumentWrite = new PendingTextDocumentWrite(
                text != null ? text : "",
                completionAction);
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        intent.setType(normalizeMimeType(mimeType));
        if (fileName != null && !fileName.trim().isEmpty()) {
            intent.putExtra(Intent.EXTRA_TITLE, fileName.trim());
        }
        try {
            startActivityForResult(intent, REQUEST_CREATE_TEXT_DOCUMENT);
        } catch (ActivityNotFoundException ignored) {
            pendingTextDocumentWrite = null;
            Toast.makeText(this, DOCUMENT_PICKER_FAILED, Toast.LENGTH_SHORT).show();
        } catch (Throwable throwable) {
            pendingTextDocumentWrite = null;
            Log.w(TAG, "Failed to launch document create picker", throwable);
            Toast.makeText(this, DOCUMENT_PICKER_FAILED, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void openTextDocument(String[] mimeTypes,
            GboardPatchesSettingsContract.StringValueConsumer valueConsumer) {
        if (valueConsumer == null) {
            return;
        }
        pendingTextDocumentReader = valueConsumer;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false);
        String[] normalizedMimeTypes = normalizeMimeTypes(mimeTypes);
        intent.setType(normalizedMimeTypes.length == 1
                ? normalizedMimeTypes[0]
                : "*/*");
        if (normalizedMimeTypes.length > 1) {
            intent.putExtra(Intent.EXTRA_MIME_TYPES, normalizedMimeTypes);
        }
        try {
            startActivityForResult(intent, REQUEST_OPEN_TEXT_DOCUMENT);
        } catch (ActivityNotFoundException ignored) {
            pendingTextDocumentReader = null;
            Toast.makeText(this, DOCUMENT_PICKER_FAILED, Toast.LENGTH_SHORT).show();
        } catch (Throwable throwable) {
            pendingTextDocumentReader = null;
            Log.w(TAG, "Failed to launch document open picker", throwable);
            Toast.makeText(this, DOCUMENT_PICKER_FAILED, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void createBinaryDocument(String fileName, String mimeType, byte[] data,
            Runnable completionAction) {
        pendingBinaryDocumentWrite = new PendingBinaryDocumentWrite(
                data == null ? new byte[0] : data.clone(), completionAction);
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                .setType(normalizeMimeType(mimeType));
        if (fileName != null && !fileName.isBlank()) {
            intent.putExtra(Intent.EXTRA_TITLE, fileName.trim());
        }
        try {
            startActivityForResult(intent, REQUEST_CREATE_BINARY_DOCUMENT);
        } catch (Throwable throwable) {
            pendingBinaryDocumentWrite = null;
            Log.w(TAG, "Failed to launch binary document create picker", throwable);
            Toast.makeText(this, DOCUMENT_PICKER_FAILED, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void openBinaryDocument(String[] mimeTypes,
            GboardPatchesSettingsContract.BinaryDocumentConsumer documentConsumer) {
        if (documentConsumer == null) {
            return;
        }
        pendingBinaryDocumentReader = documentConsumer;
        String[] normalizedMimeTypes = normalizeMimeTypes(mimeTypes);
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
                .setType(normalizedMimeTypes.length == 1 ? normalizedMimeTypes[0] : "*/*");
        if (normalizedMimeTypes.length > 1) {
            intent.putExtra(Intent.EXTRA_MIME_TYPES, normalizedMimeTypes);
        }
        try {
            startActivityForResult(intent, REQUEST_OPEN_BINARY_DOCUMENT);
        } catch (Throwable throwable) {
            pendingBinaryDocumentReader = null;
            Log.w(TAG, "Failed to launch binary document open picker", throwable);
            Toast.makeText(this, DOCUMENT_PICKER_FAILED, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void requestTargetRestart() {
        requestGboardRestart();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void openDocumentTree(String initialTreeUri,
            GboardPatchesSettingsContract.StringValueConsumer valueConsumer) {
        if (valueConsumer == null) {
            return;
        }
        pendingDocumentTreeConsumer = valueConsumer;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && initialTreeUri != null && initialTreeUri.startsWith("content://")) {
            try {
                intent.putExtra("android.provider.extra.INITIAL_URI", Uri.parse(initialTreeUri));
            } catch (Throwable ignored) {
                // The picker can still open without an initial location.
            }
        }
        try {
            startActivityForResult(intent, REQUEST_OPEN_DOCUMENT_TREE);
        } catch (ActivityNotFoundException ignored) {
            pendingDocumentTreeConsumer = null;
            Toast.makeText(this, DOCUMENT_PICKER_FAILED, Toast.LENGTH_SHORT).show();
        } catch (Throwable throwable) {
            pendingDocumentTreeConsumer = null;
            Log.w(TAG, "Failed to launch document tree picker", throwable);
            Toast.makeText(this, DOCUMENT_PICKER_FAILED, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void requestRuntimePermission(String permission,
            GboardPatchesSettingsContract.BooleanValueConsumer resultConsumer) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(() -> requestRuntimePermission(permission, resultConsumer));
            return;
        }
        if (permission == null || permission.isBlank() || resultConsumer == null) {
            return;
        }
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            resultConsumer.accept(true);
            return;
        }
        if (pendingPermissionConsumer != null) {
            resultConsumer.accept(false);
            return;
        }
        pendingPermissionConsumer = resultConsumer;
        try {
            requestPermissions(new String[]{permission}, REQUEST_RUNTIME_PERMISSION);
        } catch (Throwable throwable) {
            pendingPermissionConsumer = null;
            Log.w(TAG, "Failed to request runtime permission " + permission, throwable);
            resultConsumer.accept(false);
        }
    }

    @Override
    public void openAllFilesAccessSettings(String unavailableMessage) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(() -> openAllFilesAccessSettings(unavailableMessage));
            return;
        }
        Intent appIntent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                .setData(Uri.parse("package:" + getPackageName()));
        try {
            startActivity(appIntent);
        } catch (ActivityNotFoundException ignored) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Throwable throwable) {
                Log.w(TAG, "Failed to launch all files access settings", throwable);
                Toast.makeText(this, unavailableMessage == null ? "" : unavailableMessage,
                        Toast.LENGTH_LONG).show();
            }
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to launch app all files access settings", throwable);
            Toast.makeText(this, unavailableMessage == null ? "" : unavailableMessage,
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void openBatteryOptimizationSettings(String unavailableMessage) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(() -> openBatteryOptimizationSettings(unavailableMessage));
            return;
        }
        Intent appIntent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(Uri.parse("package:" + getPackageName()));
        try {
            startActivity(appIntent);
        } catch (ActivityNotFoundException ignored) {
            openBatteryOptimizationSettingsFallback(unavailableMessage);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to launch app battery optimization settings", throwable);
            openBatteryOptimizationSettingsFallback(unavailableMessage);
        }
    }

    private void openBatteryOptimizationSettingsFallback(String unavailableMessage) {
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to launch battery optimization settings", throwable);
            Toast.makeText(this, unavailableMessage == null ? "" : unavailableMessage,
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void showMessage(String message) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread(() -> showMessage(message));
            return;
        }
        Toast.makeText(this, message == null ? "" : message, Toast.LENGTH_LONG).show();
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CREATE_TEXT_DOCUMENT) {
            handleCreateTextDocumentResult(resultCode, data);
            return;
        }
        if (requestCode == REQUEST_OPEN_TEXT_DOCUMENT) {
            handleOpenTextDocumentResult(resultCode, data);
            return;
        }
        if (requestCode == REQUEST_OPEN_DOCUMENT_TREE) {
            handleOpenDocumentTreeResult(resultCode, data);
            return;
        }
        if (requestCode == REQUEST_CREATE_BINARY_DOCUMENT) {
            handleCreateBinaryDocumentResult(resultCode, data);
            return;
        }
        if (requestCode == REQUEST_OPEN_BINARY_DOCUMENT) {
            handleOpenBinaryDocumentResult(resultCode, data);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
            int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_AUTO_AUDIO_PERMISSION) {
            boolean granted = grantResults != null
                    && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            ReikoVoiceRouter.onAudioPermissionResult(getApplicationContext(), granted);
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        if (requestCode != REQUEST_RUNTIME_PERMISSION) {
            return;
        }
        GboardPatchesSettingsContract.BooleanValueConsumer consumer = pendingPermissionConsumer;
        pendingPermissionConsumer = null;
        if (consumer != null) {
            consumer.accept(grantResults != null
                    && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED);
        }
    }

    private View buildPreviewMediaCard(String dialogTitle,
            GboardPatchesSettingsContract.PreviewMedia previewMedia, boolean compact,
            List<VideoView> previewVideoViews) {
        LinearLayout imageCard = new LinearLayout(this);
        imageCard.setOrientation(LinearLayout.VERTICAL);
        imageCard.setGravity(Gravity.CENTER_HORIZONTAL);
        imageCard.setBackground(buildCardDrawable(
                palette.surfaceAlt,
                palette.surfaceStroke,
                dp(24)));
        imageCard.setPadding(
                compact ? dp(10) : dp(16),
                compact ? dp(12) : dp(16),
                compact ? dp(10) : dp(16),
                compact ? dp(12) : dp(16));

        View previewContent = null;
        if (previewMedia instanceof GboardPatchesSettingsContract.PreviewImage previewImage) {
            previewContent = buildPreviewImageView(dialogTitle, previewImage, compact);
        } else if (previewMedia instanceof GboardPatchesSettingsContract.PreviewVideo previewVideo) {
            previewContent = buildPreviewVideoView(
                    dialogTitle,
                    previewVideo,
                    compact,
                    previewVideoViews);
        }

        if (previewContent != null) {
            ViewGroup.LayoutParams previewLayoutParams = previewContent.getLayoutParams();
            if (previewLayoutParams != null) {
                imageCard.addView(previewContent, previewLayoutParams);
            } else {
                imageCard.addView(previewContent, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        } else {
            TextView errorView = new TextView(this);
            errorView.setText(text(R.string.gboard_patches_preview_load_failed));
            errorView.setTextColor(palette.textSecondary);
            errorView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            imageCard.addView(errorView);
        }

        String caption = previewMedia.getCaption();
        if (caption != null && !caption.isEmpty()) {
            TextView captionView = new TextView(this);
            captionView.setText(caption);
            captionView.setTextColor(palette.textPrimary);
            captionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 12f : 13f);
            captionView.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams captionParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            captionParams.topMargin = compact ? dp(8) : dp(12);
            captionView.setLayoutParams(captionParams);
            captionView.setGravity(Gravity.CENTER_HORIZONTAL);
            imageCard.addView(captionView);
        }

        return imageCard;
    }

    private View buildPreviewImageView(String dialogTitle,
            GboardPatchesSettingsContract.PreviewImage previewImage, boolean compact) {
        Bitmap bitmap = decodePreviewBitmap(previewImage.getAssetPath());
        if (bitmap == null) {
            return null;
        }
        ImageView imageView = new ImageView(this);
        imageView.setAdjustViewBounds(true);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageView.setMaxHeight(compact ? dp(220) : dp(420));
        imageView.setImageBitmap(bitmap);
        imageView.setContentDescription(dialogTitle);
        return imageView;
    }

    private View buildPreviewVideoView(String dialogTitle,
            GboardPatchesSettingsContract.PreviewVideo previewVideo, boolean compact,
            List<VideoView> previewVideoViews) {
        Uri videoUri = resolvePreviewVideoUri(previewVideo);
        if (videoUri == null) {
            return null;
        }
        FrameLayout videoContainer = new FrameLayout(this);
        videoContainer.setForegroundGravity(Gravity.CENTER);
        videoContainer.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                compact ? dp(220) : dp(420)));

        VideoView videoView = new VideoView(this);
        videoView.setVideoURI(videoUri);
        videoView.setContentDescription(dialogTitle);
        videoView.setOnPreparedListener(mediaPlayer ->
                preparePreviewVideo(mediaPlayer, videoView, videoContainer, compact));
        videoView.setOnErrorListener((mediaPlayer, what, extra) -> {
            Log.w(TAG, "Failed to prepare preview video asset: " + previewVideo.getAssetPath()
                    + ", what=" + what + ", extra=" + extra);
            videoContainer.post(() -> showPreviewVideoLoadError(videoContainer));
            return true;
        });
        videoContainer.addView(videoView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        previewVideoViews.add(videoView);
        return videoContainer;
    }

    private void preparePreviewVideo(MediaPlayer mediaPlayer, VideoView videoView,
            FrameLayout videoContainer, boolean compact) {
        try {
            mediaPlayer.setVolume(0f, 0f);
            mediaPlayer.setLooping(true);
            updatePreviewVideoContainerHeight(
                    videoContainer,
                    mediaPlayer.getVideoWidth(),
                    mediaPlayer.getVideoHeight(),
                    compact);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to configure preview video playback", throwable);
        }
        try {
            videoView.start();
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to start preview video playback", throwable);
        }
    }

    private void updatePreviewVideoContainerHeight(FrameLayout videoContainer, int videoWidth,
            int videoHeight, boolean compact) {
        if (videoContainer == null || videoWidth <= 0 || videoHeight <= 0) {
            return;
        }
        int maxHeight = compact ? dp(220) : dp(420);
        int minHeight = compact ? dp(96) : dp(140);
        videoContainer.post(() -> {
            int containerWidth = videoContainer.getWidth();
            if (containerWidth <= 0) {
                return;
            }
            int targetHeight = Math.round(
                    (float) containerWidth * ((float) videoHeight / (float) videoWidth));
            targetHeight = Math.max(minHeight, Math.min(maxHeight, targetHeight));
            ViewGroup.LayoutParams layoutParams = videoContainer.getLayoutParams();
            if (layoutParams == null || layoutParams.height == targetHeight) {
                return;
            }
            layoutParams.height = targetHeight;
            videoContainer.setLayoutParams(layoutParams);
        });
    }

    private Bitmap decodePreviewBitmap(String assetPath) {
        try (InputStream inputStream = getAssets().open(assetPath)) {
            return BitmapFactory.decodeStream(inputStream);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to load preview asset: " + assetPath, throwable);
            return null;
        }
    }

    private Uri resolvePreviewVideoUri(GboardPatchesSettingsContract.PreviewVideo previewVideo) {
        if (previewVideo == null) {
            return null;
        }
        return resolvePreviewVideoAssetUri(previewVideo.getAssetPath());
    }

    private Uri resolvePreviewVideoAssetUri(String assetPath) {
        if (assetPath == null || assetPath.isEmpty()) {
            return null;
        }
        File cacheFile = materializePreviewVideoAsset(assetPath);
        if (cacheFile == null) {
            return null;
        }
        return Uri.fromFile(cacheFile);
    }

    private File materializePreviewVideoAsset(String assetPath) {
        try (InputStream inputStream = getAssets().open(assetPath)) {
            File cacheDirectory = new File(getCacheDir(), "preview-videos");
            if (!cacheDirectory.exists() && !cacheDirectory.mkdirs()) {
                Log.w(TAG, "Failed to create preview video cache directory: "
                        + cacheDirectory.getAbsolutePath());
                return null;
            }
            File outputFile = new File(cacheDirectory, sanitizePreviewAssetFileName(assetPath));
            try (FileOutputStream outputStream = new FileOutputStream(outputFile, false)) {
                byte[] buffer = new byte[8192];
                while (true) {
                    int read = inputStream.read(buffer);
                    if (read < 0) {
                        break;
                    }
                    outputStream.write(buffer, 0, read);
                }
                outputStream.flush();
            }
            return outputFile;
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to materialize preview video asset: " + assetPath, throwable);
            return null;
        }
    }

    private static String sanitizePreviewAssetFileName(String assetPath) {
        String normalized = assetPath.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String fileName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        if (fileName.isEmpty()) {
            return "preview-video.mp4";
        }
        return fileName;
    }

    private void showPreviewVideoLoadError(FrameLayout videoContainer) {
        if (videoContainer == null) {
            return;
        }
        videoContainer.removeAllViews();

        TextView errorView = new TextView(this);
        errorView.setText(text(R.string.gboard_patches_preview_load_failed));
        errorView.setTextColor(palette.textSecondary);
        errorView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        errorView.setGravity(Gravity.CENTER);

        videoContainer.addView(errorView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
    }

    private void handleCreateTextDocumentResult(int resultCode, Intent data) {
        PendingTextDocumentWrite pendingWrite = pendingTextDocumentWrite;
        pendingTextDocumentWrite = null;
        if (resultCode != RESULT_OK || data == null || data.getData() == null
                || pendingWrite == null) {
            return;
        }
        try {
            writeTextDocument(data.getData(), pendingWrite.text);
            if (pendingWrite.completionAction != null) {
                pendingWrite.completionAction.run();
            }
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to write selected document", throwable);
            Toast.makeText(this, DOCUMENT_WRITE_FAILED, Toast.LENGTH_SHORT).show();
        }
    }

    private void handleOpenTextDocumentResult(int resultCode, Intent data) {
        GboardPatchesSettingsContract.StringValueConsumer reader = pendingTextDocumentReader;
        pendingTextDocumentReader = null;
        Uri uri = selectedDocumentUri(data);
        if (resultCode != RESULT_OK || uri == null || reader == null) {
            return;
        }
        try {
            reader.accept(readTextDocument(uri));
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to read selected document", throwable);
            Toast.makeText(this, DOCUMENT_READ_FAILED, Toast.LENGTH_SHORT).show();
        }
    }

    private void handleCreateBinaryDocumentResult(int resultCode, Intent data) {
        PendingBinaryDocumentWrite pendingWrite = pendingBinaryDocumentWrite;
        pendingBinaryDocumentWrite = null;
        if (resultCode != RESULT_OK || data == null || data.getData() == null
                || pendingWrite == null) {
            return;
        }
        try (OutputStream output = getContentResolver().openOutputStream(data.getData(), "wt")) {
            if (output == null) {
                throw new java.io.IOException("Content resolver returned null output stream");
            }
            output.write(pendingWrite.data);
            output.flush();
            if (pendingWrite.completionAction != null) {
                pendingWrite.completionAction.run();
            }
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to write selected binary document", throwable);
            Toast.makeText(this, DOCUMENT_WRITE_FAILED, Toast.LENGTH_SHORT).show();
        }
    }

    private void handleOpenBinaryDocumentResult(int resultCode, Intent data) {
        GboardPatchesSettingsContract.BinaryDocumentConsumer reader =
                pendingBinaryDocumentReader;
        pendingBinaryDocumentReader = null;
        Uri uri = selectedDocumentUri(data);
        if (resultCode != RESULT_OK || uri == null || reader == null) {
            return;
        }
        try {
            reader.accept(new GboardPatchesSettingsContract.BinaryDocument(
                    queryDisplayName(uri), getContentResolver().getType(uri),
                    readBinaryDocument(uri)));
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to read selected binary document", throwable);
            Toast.makeText(this, DOCUMENT_READ_FAILED, Toast.LENGTH_SHORT).show();
        }
    }

    private static Uri selectedDocumentUri(Intent data) {
        if (data == null) {
            return null;
        }
        Uri direct = data.getData();
        if (direct != null) {
            return direct;
        }
        ClipData clipData = data.getClipData();
        if (clipData == null || clipData.getItemCount() == 0) {
            return null;
        }
        ClipData.Item first = clipData.getItemAt(0);
        return first == null ? null : first.getUri();
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    return cursor.getString(index);
                }
            }
        } catch (Throwable ignored) {
            // Fall back to the URI path below.
        }
        return uri.getLastPathSegment();
    }

    private byte[] readBinaryDocument(Uri uri) throws java.io.IOException {
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) {
                throw new java.io.IOException("Content resolver returned null input stream");
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    private void handleOpenDocumentTreeResult(int resultCode, Intent data) {
        GboardPatchesSettingsContract.StringValueConsumer consumer = pendingDocumentTreeConsumer;
        pendingDocumentTreeConsumer = null;
        if (resultCode != RESULT_OK || data == null || data.getData() == null
                || consumer == null) {
            return;
        }
        Uri treeUri = data.getData();
        int grantFlags = data.getFlags()
                & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if ((grantFlags & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) {
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(treeUri, grantFlags);
            consumer.accept(treeUri.toString());
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to persist selected document tree", throwable);
            Toast.makeText(this, DOCUMENT_PICKER_FAILED, Toast.LENGTH_SHORT).show();
        }
    }

    private void writeTextDocument(Uri uri, String text) throws java.io.IOException {
        try (OutputStream outputStream = getContentResolver().openOutputStream(uri, "wt")) {
            if (outputStream == null) {
                throw new java.io.IOException("Content resolver returned null output stream.");
            }
            outputStream.write((text != null ? text : "").getBytes(StandardCharsets.UTF_8));
            outputStream.flush();
        }
    }

    private String readTextDocument(Uri uri) throws java.io.IOException {
        try (InputStream inputStream = getContentResolver().openInputStream(uri)) {
            if (inputStream == null) {
                throw new java.io.IOException("Content resolver returned null input stream.");
            }
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = inputStream.read(buffer)) >= 0) {
                outputStream.write(buffer, 0, read);
            }
            return outputStream.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static String normalizeMimeType(String mimeType) {
        return mimeType != null && !mimeType.trim().isEmpty()
                ? mimeType.trim()
                : DOCUMENT_TYPE_FALLBACK;
    }

    private static String[] normalizeMimeTypes(String[] mimeTypes) {
        if (mimeTypes == null || mimeTypes.length == 0) {
            return new String[] { DOCUMENT_TYPE_FALLBACK };
        }
        List<String> normalized = new ArrayList<String>();
        for (String mimeType : mimeTypes) {
            if (mimeType != null && !mimeType.trim().isEmpty()) {
                normalized.add(mimeType.trim());
            }
        }
        if (normalized.isEmpty()) {
            normalized.add(DOCUMENT_TYPE_FALLBACK);
        }
        return normalized.toArray(new String[0]);
    }

    private void configureWindow() {
        if (getActionBar() != null) {
            getActionBar().hide();
        }
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(palette.windowBackground));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                // Reiko settings screen always uses dark dusty-rose (#1A1618) -> always light status bar icons
                controller.setSystemBarsAppearance(
                        0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && Build.VERSION.SDK_INT < 35) {
            window.setStatusBarColor(palette.windowBackground);
            window.setNavigationBarColor(palette.windowBackground);
        }
    }

    private int resolveActivityTheme(boolean useLegacyThemeResources) {
        if (useLegacyThemeResources) {
            try {
                int expressiveTheme = getResources().getIdentifier(
                        Build.VERSION.SDK_INT >= 36 ? "style_0x7f150337" : "style_0x7f150336",
                        "style", getPackageName());
                if (expressiveTheme == 0) {
                    expressiveTheme = getResources().getIdentifier("style_0x7f150336", "style", getPackageName());
                }
                if (expressiveTheme == 0) {
                    expressiveTheme = getResources().getIdentifier("style_0x7f150337", "style", getPackageName());
                }
                if (expressiveTheme != 0) {
                    return expressiveTheme;
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            ActivityInfo info = getPackageManager().getActivityInfo(
                    new ComponentName(this, "com.google.android.apps.inputmethod.latin.preference.SettingsActivity"),
                    0);
            if (info.theme != 0) {
                return info.theme;
            }
        } catch (Throwable ignored) {
        }
        try {
            ActivityInfo myInfo = getPackageManager().getActivityInfo(getComponentName(), 0);
            if (myInfo.theme != 0) {
                return myInfo.theme;
            }
        } catch (Throwable ignored) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return android.R.style.Theme_DeviceDefault_DayNight;
        }
        boolean nightMode = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        return nightMode
                ? android.R.style.Theme_DeviceDefault_NoActionBar
                : android.R.style.Theme_DeviceDefault_Light_NoActionBar;
    }

    private View buildContentView() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(palette.windowBackground);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(shell);

        // 29.70: Edge-to-edge ScrollView inside FrameLayout root so content glides under translucent glass top & bottom capsules (zero solid chins).
        tabRibbonHost = new FrameLayout(this);
        tabRibbonHost.setBackgroundColor(0x00000000);
        tabRibbonHost.setVisibility(View.GONE);

        tabRibbonDivider = new View(this);
        tabRibbonDivider.setBackgroundColor(palette.surfaceStroke);
        tabRibbonDivider.setAlpha(0f);
        tabRibbonDivider.setVisibility(View.GONE);

        contentScrollView = new ScrollView(this);
        contentScrollView.setClipToPadding(false);
        contentScrollView.setFillViewport(true);
        contentScrollView.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        contentScrollView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f));

        contentColumn = new LinearLayout(this);
        contentColumn.setOrientation(LinearLayout.VERTICAL);
        contentColumn.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            contentColumn.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        contentColumn.setPadding(0, dp(TOOLBAR_HEIGHT_DP + 14), 0, dp(128));
        contentColumn.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        contentColumn.addView(buildHeaderCard());
        contentColumn.addView(buildPanelCard());

        footerVersionView = new TextView(this);
        footerVersionView.setText("Рэйко β · 270102-1815-29.70-PREBETA");
        footerVersionView.setSingleLine(true);
        footerVersionView.setEllipsize(TextUtils.TruncateAt.END);
        footerVersionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        footerVersionView.setTextColor(palette.textSecondary);
        footerVersionView.setGravity(Gravity.CENTER);
        footerVersionView.setPadding(0, dp(18), 0, dp(24));
        contentColumn.addView(footerVersionView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        contentScrollView.addView(contentColumn);
        shell.addView(contentScrollView);

        screenActionContainer = new LinearLayout(this);
        screenActionContainer.setOrientation(LinearLayout.VERTICAL);
        screenActionContainer.setPadding(dp(16), dp(8), dp(16), dp(16));
        screenActionContainer.setVisibility(View.GONE);
        shell.addView(screenActionContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // Subtle top fade scrim behind the floating glass header capsule.
        View topScrim = new View(this);
        GradientDrawable topFade = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { 0xE6141116, 0x99141116, 0x00141116 });
        topScrim.setBackground(topFade);
        root.addView(topScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(TOOLBAR_HEIGHT_DP + 44),
                Gravity.TOP));

        // Floating translucent glass top toolbar mounted over the ScrollView.
        View floatingToolbar = buildToolbar();
        root.addView(floatingToolbar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(TOOLBAR_HEIGHT_DP),
                Gravity.TOP));

        // Subtle bottom fade scrim behind the floating tab capsule.
        View bottomScrim = new View(this);
        GradientDrawable bottomFade = new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[] { 0xFA141116, 0xD8141116, 0x00141116 });
        bottomScrim.setBackground(bottomFade);
        root.addView(bottomScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(128),
                Gravity.BOTTOM));
        keyboardPreviewController = new GboardKeyboardPreviewController(
                this,
                this::targetSettingsPackages,
                this::onManagedDialogShown,
                this::onManagedDialogDismissed,
                palette.accent,
                palette.windowBackground);
        FrameLayout.LayoutParams tabLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tabLp.bottomMargin = dp(18);
        root.addView(tabRibbonHost, tabLp);
        keyboardPreviewController.attachTo(root);
        return root;
    }

    private String resolvePatchVersion() {
        try {
            if (BuildConfig.PATCH_VERSION != null && !BuildConfig.PATCH_VERSION.trim().isEmpty()) {
                return BuildConfig.PATCH_VERSION.trim();
            }
        } catch (Throwable ignored) {
        }
        try {
            PackageInfo packageInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (packageInfo != null && packageInfo.versionName != null) {
                return packageInfo.versionName;
            }
        } catch (Throwable ignored) {
        }
        return "270102-1815-29.70-PREBETA";
    }

    private View buildToolbar() {
        toolbarView = new FrameLayout(this);
        toolbarView.setBackgroundColor(0x00000000);
        toolbarView.setPadding(dp(10), 0, dp(10), 0);
        toolbarView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(TOOLBAR_HEIGHT_DP)));

        View backButton = buildBackButton();
        FrameLayout.LayoutParams backParams = new FrameLayout.LayoutParams(
                dp(48),
                dp(48),
                Gravity.START | Gravity.CENTER_VERTICAL);
        backParams.leftMargin = dp(4);
        backParams.setMarginStart(dp(4));

        toolbarTitleView = new TextView(this);
        toolbarTitleView.setTextColor(palette.textPrimary);
        toolbarTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        toolbarTitleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        toolbarTitleView.setSingleLine(true);
        toolbarTitleView.setEllipsize(TextUtils.TruncateAt.END);
        toolbarTitleView.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            toolbarTitleView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            toolbarTitleView.setAccessibilityHeading(true);
        }
        FrameLayout.LayoutParams titleParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        titleParams.leftMargin = dp(56);
        titleParams.rightMargin = dp(56);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            titleParams.setMarginStart(dp(56));
            titleParams.setMarginEnd(dp(56));
        }
        toolbarTitleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        toolbarTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        toolbarTitleView.setGravity(Gravity.CENTER);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            toolbarTitleView.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        }
        GradientDrawable titlePillBg = new GradientDrawable();
        titlePillBg.setCornerRadius(dp(22));
        titlePillBg.setColor(0xD91A161D);
        titlePillBg.setStroke(Math.max(1, dp(1)), 0x28FFFFFF);
        toolbarTitleView.setBackground(titlePillBg);
        toolbarTitleView.setPadding(dp(16), dp(8), dp(16), dp(8));
        toolbarTitleView.setLayoutParams(titleParams);

        GradientDrawable btnPillBg = new GradientDrawable();
        btnPillBg.setShape(GradientDrawable.OVAL);
        btnPillBg.setColor(0xD91A161D);
        btnPillBg.setStroke(Math.max(1, dp(1)), 0x28FFFFFF);
        backButton.setBackground(btnPillBg);

        View restart = buildRestartButton();
        GradientDrawable rBtnPillBg = new GradientDrawable();
        rBtnPillBg.setShape(GradientDrawable.OVAL);
        rBtnPillBg.setColor(0xD91A161D);
        rBtnPillBg.setStroke(Math.max(1, dp(1)), 0x28FFFFFF);
        restart.setBackground(rBtnPillBg);
        FrameLayout.LayoutParams restartParams = new FrameLayout.LayoutParams(
                dp(44),
                dp(44),
                Gravity.END | Gravity.CENTER_VERTICAL);
        restartParams.rightMargin = dp(4);
        restartParams.setMarginEnd(dp(4));

        toolbarView.addView(toolbarTitleView);
        toolbarView.addView(backButton, backParams);
        toolbarView.addView(restart, restartParams);
        return toolbarView;
    }

    private View buildRestartButton() {
        String restartLabel = text(R.string.gboard_patches_restart_action);
        restartButton = new View(this) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();

            {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStrokeWidth(getResources().getDisplayMetrics().density * 1.8f);
            }

            @Override
            protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                float density = getResources().getDisplayMetrics().density;
                float iconSize = density * 24f;
                float left = (getWidth() - iconSize) / 2f;
                float top = (getHeight() - iconSize) / 2f;
                float scale = iconSize / 24f;

                paint.setColor(palette.accent);
                path.reset();
                path.moveTo(left + (4.48f * scale), top + (14.5f * scale));
                path.cubicTo(
                        left + (5.6f * scale), top + (17.7f * scale),
                        left + (8.65f * scale), top + (20f * scale),
                        left + (12.25f * scale), top + (20f * scale));
                path.cubicTo(
                        left + (16.8f * scale), top + (20f * scale),
                        left + (20.5f * scale), top + (16.3f * scale),
                        left + (20.5f * scale), top + (11.75f * scale));
                path.cubicTo(
                        left + (20.5f * scale), top + (7.2f * scale),
                        left + (16.8f * scale), top + (3.5f * scale),
                        left + (12.25f * scale), top + (3.5f * scale));
                path.cubicTo(
                        left + (8.55f * scale), top + (3.5f * scale),
                        left + (5.55f * scale), top + (5.95f * scale),
                        left + (4.5f * scale), top + (9.5f * scale));
                canvas.drawPath(path, paint);

                path.reset();
                path.moveTo(left + (4.5f * scale), top + (4.5f * scale));
                path.lineTo(left + (4.5f * scale), top + (9.5f * scale));
                path.lineTo(left + (9.5f * scale), top + (9.5f * scale));
                canvas.drawPath(path, paint);
            }

            @Override
            public CharSequence getAccessibilityClassName() {
                return Button.class.getName();
            }
        };
        restartButton.setContentDescription(restartLabel);
        restartButton.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        restartButton.setBackground(buildRippleDrawable(dp(24)));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            restartButton.setTooltipText(restartLabel);
        } else {
            restartButton.setOnLongClickListener(view -> {
                showSafeToast(R.string.gboard_patches_restart_action);
                return true;
            });
        }
        restartButton.setOnClickListener(view -> requestGboardRestart());
        return restartButton;
    }

    private void scheduleRestartCrashRecoveryGuardRestore() {
        try {
            Context applicationContext = getApplicationContext();
            Context restoreContext = applicationContext != null ? applicationContext : this;
            boolean scheduled = screenRefreshHandler.postDelayed(
                    () -> restoreRestartCrashRecoveryGuard(restoreContext),
                    RESTART_CRASH_RECOVERY_RESTORE_DELAY_MS);
            if (!scheduled) {
                Log.w(TAG, "Failed to schedule Gboard crash recovery cleanup restoration");
            }
        } catch (Throwable throwable) {
            try {
                Log.w(TAG, "Failed to defer Gboard crash recovery cleanup restoration", throwable);
            } catch (Throwable ignored) {
                // The restart guard must never escape into the host app.
            }
        }
    }

    private void restoreRestartCrashRecoveryGuard(Context context) {
        try {
            if (!GboardRestartCrashRecoveryGuard.restoreIfPending(context)) {
                Log.w(TAG, "Failed to restore Gboard crash recovery cleanup setting");
            }
        } catch (Throwable throwable) {
            try {
                Log.w(TAG, "Failed to run Gboard crash recovery cleanup restoration", throwable);
            } catch (Throwable ignored) {
                // The restart guard must never escape into the host app.
            }
        }
    }

    private void requestGboardRestart() {
        try {
            GboardPatchesSettingsOrchestrator.State<GboardPatchesSettingsContract.Feature> state =
                    settingsOrchestrator.snapshot();
            ArrayList<String> navigationPath = GboardPatchesNavigationPath.capture(
                    state.getBackStack(), state.getCurrent());

            Context applicationContext = getApplicationContext();
            Context restartContext = applicationContext != null ? applicationContext : this;
            if (!GboardRestartCrashRecoveryGuard.prepare(restartContext)) {
                handleRestartFailure("Failed to prepare safe Gboard restart", null);
                return;
            }
            setRestartButtonPending(true);
            boolean scheduled = screenRefreshHandler.postDelayed(
                    () -> coldRestartGboard(restartContext, navigationPath),
                    RESTART_DELAY_MS);
            if (!scheduled) {
                handleRestartFailure("Failed to schedule Gboard restart", null);
            }
        } catch (Throwable throwable) {
            handleRestartFailure("Failed to request Gboard restart", throwable);
        }
    }

    private void coldRestartGboard(Context context, ArrayList<String> navigationPath) {
        try {
            ComponentName patchesComponent =
                    new ComponentName(context, GboardPatchesSettingsActivity.class);
            Intent restartIntent = Intent.makeRestartActivityTask(patchesComponent);
            restartIntent.putStringArrayListExtra(EXTRA_NAVIGATION_PATH, navigationPath);
            restartIntent.setPackage(context.getPackageName());
            context.startActivity(restartIntent);
            System.exit(0);
        } catch (Throwable throwable) {
            handleRestartFailure("Failed to cold restart Gboard", throwable);
        }
    }

    private void setRestartButtonPending(boolean pending) {
        try {
            if (!pending) {
                stopRestartButtonAnimation();
            }
            if (restartButton == null) {
                return;
            }
            restartButton.setEnabled(!pending);
            restartButton.setAlpha(1f);
            String restartingLabel = pending ? text(R.string.gboard_patches_restarting) : null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                restartButton.setStateDescription(restartingLabel);
            } else if (pending) {
                restartButton.announceForAccessibility(restartingLabel);
            }
            if (pending) {
                startRestartButtonAnimation();
            }
        } catch (Throwable throwable) {
            try {
                Log.w(TAG, "Failed to update Gboard restart action", throwable);
            } catch (Throwable ignored) {
                // A restart failure must never escape into the host app.
            }
        }
    }

    private void startRestartButtonAnimation() {
        stopRestartButtonAnimation();
        if (restartButton == null) {
            return;
        }
        restartButtonAnimator = ObjectAnimator.ofFloat(
                restartButton,
                View.ROTATION,
                0f,
                -360f);
        restartButtonAnimator.setDuration(RESTART_ICON_ROTATION_DURATION_MS);
        restartButtonAnimator.setInterpolator(new LinearInterpolator());
        restartButtonAnimator.setRepeatCount(ValueAnimator.INFINITE);
        restartButtonAnimator.start();
    }

    private void stopRestartButtonAnimation() {
        if (restartButtonAnimator != null) {
            restartButtonAnimator.cancel();
            restartButtonAnimator = null;
        }
        if (restartButton != null) {
            restartButton.setRotation(0f);
        }
    }

    private void handleRestartFailure(String message, Throwable throwable) {
        try {
            if (!GboardRestartCrashRecoveryGuard.restoreIfPending(this)) {
                Log.w(TAG, "Failed to roll back Gboard restart guard");
            }
        } catch (Throwable ignored) {
            // A restart failure must never escape into the host app.
        }
        try {
            Log.w(TAG, message, throwable);
        } catch (Throwable ignored) {
            // A restart failure must never escape into the host app.
        }
        setRestartButtonPending(false);
        try {
            showRestartFailure();
        } catch (Throwable notificationThrowable) {
            try {
                Log.w(TAG, "Failed to show Gboard restart error", notificationThrowable);
            } catch (Throwable ignored) {
                // A restart failure must never escape into the host app.
            }
        }
    }

    private void showRestartFailure() {
        Toast.makeText(
                this,
                text(R.string.gboard_patches_restart_failed),
                Toast.LENGTH_LONG)
                .show();
    }

    private View buildBackButton() {
        View backButton = new View(this) {
            private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();

            {
                bgPaint.setStyle(Paint.Style.FILL);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStrokeWidth(getResources().getDisplayMetrics().density * 2.15f);
            }

            @Override
            protected void onDraw(Canvas canvas) {
                float density = getResources().getDisplayMetrics().density;
                float cx = getWidth() / 2f;
                float cy = getHeight() / 2f;
                float bgRadius = density * 20f;
                bgPaint.setColor(palette.backButtonBackground);
                canvas.drawCircle(cx, cy, bgRadius, bgPaint);

                super.onDraw(canvas);
                float iconSize = density * 24f;
                float left = (getWidth() - iconSize) / 2f;
                float top = (getHeight() - iconSize) / 2f;
                float scale = iconSize / 24f;

                paint.setColor(palette.textPrimary);
                path.reset();
                path.moveTo(left + (19.5f * scale), top + (12f * scale));
                path.lineTo(left + (7.8f * scale), top + (12f * scale));
                path.moveTo(left + (12.9f * scale), top + (7f * scale));
                path.lineTo(left + (7.8f * scale), top + (12f * scale));
                path.lineTo(left + (12.9f * scale), top + (17f * scale));
                boolean isRtl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1
                        && getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
                if (isRtl) {
                    canvas.save();
                    canvas.scale(-1f, 1f, cx, cy);
                }
                canvas.drawPath(path, paint);
                if (isRtl) {
                    canvas.restore();
                }
            }

            @Override
            public CharSequence getAccessibilityClassName() {
                return Button.class.getName();
            }
        };
        backButton.setContentDescription(text(R.string.gboard_patches_navigate_up));
        backButton.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        backButton.setBackground(buildRippleDrawable(dp(20)));
        backButton.setOnClickListener(view -> goBackOrFinish());
        return backButton;
    }

    private View buildHeaderCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            card.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        card.setBackground(buildCardDrawable(palette.surfaceAlt, palette.surfaceStroke, dp(24)));
        card.setPadding(dp(20), dp(20), dp(20), dp(20));
        card.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        card.setVisibility(View.GONE);

        headerBadgeView = new TextView(this);
        headerBadgeView.setAllCaps(true);
        headerBadgeView.setTextColor(palette.accent);
        headerBadgeView.setTypeface(Typeface.DEFAULT_BOLD);
        headerBadgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        headerBadgeView.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            headerBadgeView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }

        headerTitleView = new TextView(this);
        headerTitleView.setTextColor(palette.textPrimary);
        headerTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        headerTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        headerTitleView.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            headerTitleView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = dp(8);
        headerTitleView.setLayoutParams(titleParams);

        headerSummaryView = new TextView(this);
        headerSummaryView.setTextColor(palette.textSecondary);
        headerSummaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        headerSummaryView.setLineSpacing(0f, 1.1f);
        headerSummaryView.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            headerSummaryView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        LinearLayout.LayoutParams summaryParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        summaryParams.topMargin = dp(6);
        headerSummaryView.setLayoutParams(summaryParams);

        card.addView(headerBadgeView);
        card.addView(headerTitleView);
        card.addView(headerSummaryView);
        return card;
    }

    private View buildPanelCard() {
        panelContainer = new LinearLayout(this);
        panelContainer.setOrientation(LinearLayout.VERTICAL);
        panelContainer.setBackground(null);
        LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        panelParams.topMargin = 0;
        panelContainer.setLayoutParams(panelParams);
        panelContainer.setPadding(0, 0, 0, 0);
        return panelContainer;
    }

    private void goBackOrFinish() {
        if (navigateBack()) {
            finish();
        }
    }

    @Override
    public void openExternalUrl(String url) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException ignored) {
            // Ignore devices without a visible browser handler.
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to open external URL: " + url, throwable);
        }
    }

    @Override
    public void openSpeechRecognitionAndSynthesisStoreListing() {
        if (openGooglePlayListing(
                SPEECH_SERVICES_PACKAGE_NAME,
                SPEECH_SERVICES_PLAY_STORE_URL)) {
            return;
        }
        showSafeToast(
                R.string.gboard_patches_advanced_voice_speech_services_open_failed);
    }

    @Override
    public void openLiveTranscribeLanguageManager() {
        Intent launchIntent = null;
        try {
            launchIntent = getPackageManager().getLaunchIntentForPackage(
                    LIVE_TRANSCRIBE_PACKAGE_NAME);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to resolve Live Transcribe launcher", throwable);
        }
        if (tryStartActivity(launchIntent)) {
            return;
        }
        if (openGooglePlayListing(
                LIVE_TRANSCRIBE_PACKAGE_NAME,
                LIVE_TRANSCRIBE_PLAY_STORE_URL)) {
            return;
        }
        showSafeToast(
                R.string.gboard_patches_advanced_voice_live_transcribe_open_failed);
    }

    private void showSafeToast(int resourceId) {
        try {
            String message = GboardSettingsText.get(this, resourceId);
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        } catch (Throwable throwable) {
            try {
                Log.w(TAG, "Failed to show navigation error message", throwable);
            } catch (Throwable ignored) {
                // A patch error must never escape into the host app.
            }
        }
    }

    private boolean openGooglePlayListing(String packageName, String webUrl) {
        Intent marketIntent = new Intent(
                Intent.ACTION_VIEW,
                Uri.parse("market://details?id=" + packageName));
        marketIntent.setPackage(PLAY_STORE_PACKAGE_NAME);
        if (tryStartActivity(marketIntent)) {
            return true;
        }
        return tryStartActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)));
    }

    private boolean tryStartActivity(Intent intent) {
        if (intent == null) {
            return false;
        }
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException exception) {
            Log.w(TAG, "Activity navigation attempt failed: " + intent, exception);
            return false;
        } catch (Throwable throwable) {
            Log.w(TAG, "Unexpected activity navigation failure: " + intent, throwable);
            return false;
        }
    }

    private void refreshOfflineSpeechLanguagesForCurrentFeature() {
        GboardPatchesSettingsContract.Feature currentFeature =
                settingsOrchestrator.snapshot().getCurrent();
        if (currentFeature != null && currentFeature.requiresOfflineSpeechLanguages()) {
            queryOfflineSpeechLanguages();
            return;
        }
        offlineSpeechLanguageQueryGeneration++;
        cancelOfflineSpeechLanguageQueryTimeout();
        destroyOfflineSpeechRecognizer();
    }

    private void queryOfflineSpeechLanguages() {
        offlineSpeechLanguageQueryGeneration++;
        cancelOfflineSpeechLanguageQueryTimeout();
        destroyOfflineSpeechRecognizer();
        offlineSpeechLanguages = GboardPatchesSettingsContract.OfflineSpeechLanguages.loading();

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            offlineSpeechLanguages =
                    GboardPatchesSettingsContract.OfflineSpeechLanguages.unsupported();
            renderCurrentScreenSafely();
            return;
        }
        ComponentName recognitionService = new ComponentName(
                SPEECH_SERVICES_PACKAGE_NAME,
                SPEECH_SERVICES_RECOGNITION_SERVICE_CLASS_NAME);
        if (!isRecognitionServiceAvailable(recognitionService)) {
            offlineSpeechLanguages =
                    GboardPatchesSettingsContract.OfflineSpeechLanguages.unavailable();
            renderCurrentScreenSafely();
            return;
        }

        final int queryGeneration = offlineSpeechLanguageQueryGeneration;
        try {
            offlineSpeechRecognizer = SpeechRecognizer.createSpeechRecognizer(
                    this,
                    recognitionService);
            Intent recognitionIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            recognitionIntent.putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            recognitionIntent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            offlineSpeechLanguageQueryTimeoutRunnable = () -> {
                if (queryGeneration != offlineSpeechLanguageQueryGeneration) {
                    return;
                }
                Log.w(TAG, "Speech Services recognition support query timed out");
                completeOfflineSpeechLanguageQuery(
                        queryGeneration,
                        GboardPatchesSettingsContract.OfflineSpeechLanguages.error());
            };
            screenRefreshHandler.postDelayed(
                    offlineSpeechLanguageQueryTimeoutRunnable,
                    OFFLINE_SPEECH_LANGUAGE_QUERY_TIMEOUT_MS);
            offlineSpeechRecognizer.checkRecognitionSupport(
                    recognitionIntent,
                    getMainExecutor(),
                    new RecognitionSupportCallback() {
                        @Override
                        public void onSupportResult(RecognitionSupport recognitionSupport) {
                            if (queryGeneration != offlineSpeechLanguageQueryGeneration) {
                                return;
                            }
                            List<String> installedLanguages = recognitionSupport == null
                                    ? Collections.emptyList()
                                    : recognitionSupport.getInstalledOnDeviceLanguages();
                            Log.i(TAG, "Speech Services installed offline languages from "
                                    + recognitionService.flattenToShortString()
                                    + ": " + installedLanguages);
                            completeOfflineSpeechLanguageQuery(
                                    queryGeneration,
                                    GboardPatchesSettingsContract.OfflineSpeechLanguages.available(
                                            installedLanguages));
                        }

                        @Override
                        public void onError(int error) {
                            if (queryGeneration != offlineSpeechLanguageQueryGeneration) {
                                return;
                            }
                            Log.w(TAG,
                                    "Speech Services recognition support callback reported error "
                                            + error
                                            + "; waiting for timeout or a later support result");
                        }
                    });
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to query installed on-device speech languages", throwable);
            completeOfflineSpeechLanguageQuery(
                    queryGeneration,
                    GboardPatchesSettingsContract.OfflineSpeechLanguages.error());
        }
    }

    @SuppressWarnings("deprecation")
    private boolean isRecognitionServiceAvailable(ComponentName recognitionService) {
        try {
            android.content.pm.ServiceInfo serviceInfo = getPackageManager().getServiceInfo(
                    recognitionService,
                    0);
            return serviceInfo.enabled
                    && serviceInfo.applicationInfo != null
                    && serviceInfo.applicationInfo.enabled;
        } catch (PackageManager.NameNotFoundException exception) {
            Log.w(TAG, "Speech Services recognition service is unavailable: "
                    + recognitionService.flattenToShortString());
            return false;
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to inspect Speech Services recognition service: "
                    + recognitionService.flattenToShortString(), throwable);
            return false;
        }
    }

    private void completeOfflineSpeechLanguageQuery(
            int queryGeneration,
            GboardPatchesSettingsContract.OfflineSpeechLanguages result) {
        if (queryGeneration != offlineSpeechLanguageQueryGeneration) {
            return;
        }
        offlineSpeechLanguageQueryGeneration++;
        cancelOfflineSpeechLanguageQueryTimeout();
        offlineSpeechLanguages = result;
        destroyOfflineSpeechRecognizer();
        renderCurrentScreenSafely();
    }

    private void cancelOfflineSpeechLanguageQuery() {
        offlineSpeechLanguageQueryGeneration++;
        cancelOfflineSpeechLanguageQueryTimeout();
        destroyOfflineSpeechRecognizer();
    }

    private void cancelOfflineSpeechLanguageQueryTimeout() {
        if (offlineSpeechLanguageQueryTimeoutRunnable == null) {
            return;
        }
        screenRefreshHandler.removeCallbacks(offlineSpeechLanguageQueryTimeoutRunnable);
        offlineSpeechLanguageQueryTimeoutRunnable = null;
    }

    private void destroyOfflineSpeechRecognizer() {
        if (offlineSpeechRecognizer == null) {
            return;
        }
        try {
            offlineSpeechRecognizer.destroy();
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to destroy on-device speech recognizer", throwable);
        } finally {
            offlineSpeechRecognizer = null;
        }
    }

    private boolean navigateToRootIfNeeded() {
        return !navigateBack();
    }

    private boolean navigateBack() {
        if (standaloneFeatureMode) {
            return true;
        }
        GboardPatchesSettingsOrchestrator.State<GboardPatchesSettingsContract.Feature> state =
                settingsOrchestrator.snapshot();
        if (state.getCurrent() != null) {
            boolean returningToRoot = state.getBackStack().isEmpty();
            requestScrollPositionOnNextScreenApply(
                    scrollState.leaveFeature(returningToRoot));
        }
        return applyOrchestration(settingsOrchestrator.accept(
                GboardPatchesSettingsOrchestrator.Event.back()));
    }

    private void registerBackCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        try {
            Class<?> callbackClass = Class.forName("android.window.OnBackInvokedCallback");
            Class<?> dispatcherClass = Class.forName("android.window.OnBackInvokedDispatcher");
            Object callback = Proxy.newProxyInstance(
                    callbackClass.getClassLoader(),
                    new Class<?>[] { callbackClass },
                    (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            if ("hashCode".equals(method.getName())) {
                                return Integer.valueOf(System.identityHashCode(proxy));
                            }
                            if ("equals".equals(method.getName())) {
                                Object other = args != null && args.length > 0 ? args[0] : null;
                                return Boolean.valueOf(proxy == other);
                            }
                            if ("toString".equals(method.getName())) {
                                return "GboardPatchesOnBackInvokedCallbackProxy";
                            }
                        }
                        if ("onBackInvoked".equals(method.getName())) {
                            if (!navigateToRootIfNeeded()) {
                                finish();
                            }
                        }
                        return null;
                    });
            Object dispatcher = Activity.class.getMethod("getOnBackInvokedDispatcher")
                    .invoke(this);
            if (dispatcher == null) {
                return;
            }
            int priorityDefault = dispatcherClass.getField("PRIORITY_DEFAULT").getInt(null);
            dispatcherClass.getMethod("registerOnBackInvokedCallback", int.class, callbackClass)
                    .invoke(dispatcher, priorityDefault, callback);
            backInvokedCallback = callback;
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to register platform back callback", throwable);
            backInvokedCallback = null;
        }
    }

    private void unregisterBackCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backInvokedCallback == null) {
            return;
        }
        try {
            Class<?> callbackClass = Class.forName("android.window.OnBackInvokedCallback");
            Class<?> dispatcherClass = Class.forName("android.window.OnBackInvokedDispatcher");
            Object dispatcher = Activity.class.getMethod("getOnBackInvokedDispatcher")
                    .invoke(this);
            if (dispatcher != null) {
                dispatcherClass.getMethod("unregisterOnBackInvokedCallback", callbackClass)
                        .invoke(dispatcher, backInvokedCallback);
            }
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to unregister platform back callback", throwable);
        }
        backInvokedCallback = null;
    }

    private void installWindowInsetsHandling(View root) {
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            try {
                updateToolbarInsets(resolveTopInset(insets));
                int bottomInset = resolveBottomInset(insets);
                if (contentScrollView != null) {
                    // 29.15: footerVersionView below contentScrollView already absorbs bottomInset
                    int bottomPadding = keyboardPreviewController == null
                            ? 0
                            : keyboardPreviewController.contentBottomPadding(0);
                    contentScrollView.setPadding(0, 0, 0, bottomPadding);
                }
                if (screenActionContainer != null) {
                    screenActionContainer.setPadding(
                            dp(16), dp(8), dp(16), dp(16) + bottomInset);
                }
                if (tabRibbonHost != null && tabRibbonHost.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                    FrameLayout.LayoutParams tLp = (FrameLayout.LayoutParams) tabRibbonHost.getLayoutParams();
                    int wantedBottom = dp(18) + bottomInset;
                    if (tLp.bottomMargin != wantedBottom) {
                        tLp.bottomMargin = wantedBottom;
                        tabRibbonHost.setLayoutParams(tLp);
                    }
                }
                if (contentColumn != null) {
                    contentColumn.setPadding(0, dp(TOOLBAR_HEIGHT_DP + 14) + resolveTopInset(insets), 0, dp(128) + bottomInset);
                }
                if (footerVersionView != null) {
                    footerVersionView.setPadding(0, dp(18), 0, dp(24));
                }
                if (keyboardPreviewController != null) {
                    keyboardPreviewController.updateSafeAreaInsets(resolveRightInset(insets),
                            bottomInset);
                }
            } catch (Throwable throwable) {
                try {
                    Log.w(TAG, "Failed to apply patches settings insets", throwable);
                } catch (Throwable ignored) {
                    // Insets are optional UI polish and must not affect the settings host.
                }
            }
            return insets;
        });
        root.requestApplyInsets();
    }

    private void scheduleDeferredRender() {
        if (settingsOrchestrator.snapshot().isFatal()) {
            return;
        }
        View anchor = panelContainer != null ? panelContainer : getWindow().getDecorView();
        if (anchor == null) {
            initializeFeaturesAndRenderSafely();
            return;
        }
        anchor.removeCallbacks(deferredRenderRunnable);
        anchor.post(deferredRenderRunnable);
    }

    private void cancelDeferredRender() {
        View anchor = panelContainer != null ? panelContainer : getWindow().getDecorView();
        if (anchor != null) {
            anchor.removeCallbacks(deferredRenderRunnable);
        }
    }

    private void postToDecorView(Runnable action) {
        if (action == null) {
            return;
        }
        View anchor = panelContainer != null ? panelContainer : getWindow().getDecorView();
        if (anchor == null) {
            action.run();
            return;
        }
        anchor.post(action);
    }

    private void initializeFeaturesAndRenderSafely() {
        applyOrchestration(settingsOrchestrator.accept(
                GboardPatchesSettingsOrchestrator.Event.requestRender()));
    }

    private boolean applyOrchestration(
            GboardPatchesSettingsOrchestrator.Transition<
                    GboardPatchesSettingsContract.Feature,
                    GboardPatchesSettingsContract.Intent> transition) {
        boolean exitRequested = false;
        for (GboardPatchesSettingsOrchestrator.Effect<
                GboardPatchesSettingsContract.Feature,
                GboardPatchesSettingsContract.Intent> effect : transition.getEffects()) {
            switch (effect.getKind()) {
                case REQUEST_RENDER:
                    enqueueScreenBuild(effect.getGeneration());
                    break;
                case REFRESH_DEPENDENCIES:
                    refreshOfflineSpeechLanguagesForCurrentFeature();
                    break;
                case SCROLL_TO_TOP:
                    if (requestedScrollYOnNextScreenApply == NO_SCROLL_POSITION_REQUESTED) {
                        requestScrollPositionOnNextScreenApply(0);
                    }
                    break;
                case SCHEDULE_REFRESH:
                    scheduleScreenRefresh(effect.getDelayMs());
                    break;
                case CANCEL_REFRESH:
                    cancelScheduledScreenRefresh();
                    break;
                case CANCEL_PENDING_RENDER:
                    cancelDeferredRender();
                    break;
                case EXECUTE_INTENT:
                    GboardPatchesSettingsContract.Intent intent = effect.getPayload();
                    if (intent != null) {
                        intent.apply(this);
                    }
                    break;
                case EXIT:
                    exitRequested = true;
                    break;
                default:
                    break;
            }
        }
        syncVisibleFeatureLifecycle();
        return exitRequested;
    }

    private void syncVisibleFeatureLifecycle() {
        GboardPatchesSettingsContract.Feature target = featureLifecycleEnabled
                ? settingsOrchestrator.snapshot().getCurrent()
                : null;
        if (target == lifecycleVisibleFeature) {
            return;
        }
        GboardPatchesSettingsContract.Feature previous = lifecycleVisibleFeature;
        lifecycleVisibleFeature = target;
        if (previous != null) {
            try {
                previous.onHidden(this);
            } catch (Throwable throwable) {
                Log.w(TAG, "Failed to hide settings feature", throwable);
            }
        }
        if (target != null) {
            try {
                target.onVisible(this);
            } catch (Throwable throwable) {
                Log.w(TAG, "Failed to show settings feature", throwable);
            }
        }
    }

    private void enqueueScreenBuild(int buildGeneration) {
        try {
            screenBuildExecutor.execute(() -> buildAndApplyCurrentScreen(buildGeneration));
        } catch (RejectedExecutionException ignored) {
            // Activity is already tearing down.
        }
    }

    private static boolean containsEffect(
            GboardPatchesSettingsOrchestrator.Transition<?, ?> transition,
            GboardPatchesSettingsOrchestrator.EffectKind kind) {
        for (GboardPatchesSettingsOrchestrator.Effect<?, ?> effect : transition.getEffects()) {
            if (effect.getKind() == kind) {
                return true;
            }
        }
        return false;
    }

    private void ensureFeaturesInitialized() {
        if (featuresInitialized) {
            return;
        }
        synchronized (screenBuildLock) {
            if (featuresInitialized) {
                return;
            }
            try {
                features = GboardPatchesSettingsFeatureRegistry.features(this);
            } catch (Throwable throwable) {
                throw new IllegalStateException(
                        "Failed to resolve patches settings features",
                        throwable);
            }
            featuresInitialized = true;
        }
    }

    private void buildAndApplyCurrentScreen(int buildGeneration) {
        if (settingsOrchestrator.snapshot().isFatal()) {
            return;
        }

        GboardPatchesSettingsContract.Screen screen;
        GboardPatchesSettingsContract.Feature featureSnapshot =
                settingsOrchestrator.snapshot().getCurrent();
        try {
            ensureFeaturesInitialized();
            if (openInitialFeatureFromIntentIfNeeded()) {
                return;
            }
            featureSnapshot = settingsOrchestrator.snapshot().getCurrent();
            screen = featureSnapshot == null
                    ? buildRootScreen()
                    : featureSnapshot.buildScreen(this);
        } catch (IllegalStateException exception) {
            runOnUiThread(() -> {
                if (!isLatestScreenBuild(buildGeneration)
                        || settingsOrchestrator.snapshot().isFatal()
                        || isFinishing()) {
                    return;
                }
                Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                showFatalFallbackScreen(exception.getMessage(), cause);
            });
            return;
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to render settings screen", throwable);
            screen = buildFeatureErrorScreen(settingsOrchestrator.snapshot().getCurrent());
        }

        GboardPatchesSettingsContract.Feature appliedFeature = featureSnapshot;
        GboardPatchesSettingsContract.Screen finalScreen = screen;
        runOnUiThread(() -> {
            if (isFinishing()
                    || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1
                    && isDestroyed())) {
                return;
            }
            GboardPatchesSettingsOrchestrator.Transition<
                    GboardPatchesSettingsContract.Feature,
                    GboardPatchesSettingsContract.Intent> renderTransition =
                    settingsOrchestrator.accept(
                            GboardPatchesSettingsOrchestrator.Event.renderReady(
                                    buildGeneration,
                                    finalScreen.getRefreshIntervalMs()));
            if (!containsEffect(renderTransition,
                    GboardPatchesSettingsOrchestrator.EffectKind.APPLY_RENDER)
                    || settingsOrchestrator.snapshot().isFatal()) {
                return;
            }
            try {
                applyScreen(finalScreen);
                applyOrchestration(renderTransition);
            } catch (Throwable throwable) {
                Log.w(TAG, "Failed to apply settings screen", throwable);
                try {
                    GboardPatchesSettingsOrchestrator.Transition<
                            GboardPatchesSettingsContract.Feature,
                            GboardPatchesSettingsContract.Intent> recoveryTransition =
                            settingsOrchestrator.accept(
                                    GboardPatchesSettingsOrchestrator.Event.renderFailed(
                                            buildGeneration));
                    if (!containsEffect(recoveryTransition,
                            GboardPatchesSettingsOrchestrator.EffectKind.APPLY_RECOVERY)) {
                        return;
                    }
                    GboardPatchesSettingsContract.Screen recoveryScreen =
                            buildFeatureErrorScreen(appliedFeature);
                    GboardPatchesSettingsOrchestrator.Transition<
                            GboardPatchesSettingsContract.Feature,
                            GboardPatchesSettingsContract.Intent> recoveryReady =
                            settingsOrchestrator.accept(
                                    GboardPatchesSettingsOrchestrator.Event.recoveryReady(
                                            buildGeneration,
                                            recoveryScreen.getRefreshIntervalMs()));
                    if (!containsEffect(recoveryReady,
                            GboardPatchesSettingsOrchestrator.EffectKind.APPLY_RECOVERY)) {
                        return;
                    }
                    applyScreen(recoveryScreen);
                    applyOrchestration(recoveryReady);
                } catch (Throwable fallbackThrowable) {
                    Log.w(TAG, "Failed to apply feature error screen", fallbackThrowable);
                    try {
                        fallbackThrowable.addSuppressed(throwable);
                    } catch (Throwable ignored) {
                    }
                    showFatalFallbackScreen("Failed to apply settings screen", fallbackThrowable);
                }
            }
        });
    }

    private boolean isLatestScreenBuild(int buildGeneration) {
        return buildGeneration == settingsOrchestrator.snapshot().getRenderGeneration();
    }

    private void updateToolbarInsets(int topInset) {
        if (toolbarView == null) {
            return;
        }
        ViewGroup.LayoutParams layoutParams = toolbarView.getLayoutParams();
        int targetHeight = dp(TOOLBAR_HEIGHT_DP) + topInset;
        if (layoutParams.height != targetHeight) {
            layoutParams.height = targetHeight;
            toolbarView.setLayoutParams(layoutParams);
        }
        toolbarView.setPadding(0, topInset, 0, 0);
    }

    private int resolveTopInset(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Insets systemBarsInsets = insets.getInsets(WindowInsets.Type.systemBars());
            return systemBarsInsets.top;
        }
        return insets.getSystemWindowInsetTop();
    }

    private int resolveBottomInset(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Insets systemBarsInsets = insets.getInsets(WindowInsets.Type.systemBars());
            return systemBarsInsets.bottom;
        }
        return insets.getSystemWindowInsetBottom();
    }

    private int resolveRightInset(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Insets systemBarsInsets = insets.getInsets(WindowInsets.Type.systemBars());
            return systemBarsInsets.right;
        }
        return insets.getSystemWindowInsetRight();
    }

    private static int sTabRibbonScrollX = 0;

    private View buildHorizontalTabRibbon() {
        final float d = getResources().getDisplayMetrics().density;
        android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setClipToPadding(false);
        int padH = Math.round(4f * d);
        int padV = Math.round(6f * d);
        hsv.setPadding(padH, padV, padH, Math.round(10f * d));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);

        final String curTab = GboardVoiceSelectorSettings.getSettingsTab(this);
        // 29.70: Dark OLED Glass floating morphing tab capsule (compact icon ↔ icon + label).
        final String[][] tabs = new String[][] {
                { "general", "⚙️", "Общие" },
                { "voice", "🎤", "Голос" },
                { "appearance", "🎨", "Вид" },
                { "logs", "📊", "Логи" }
        };
        android.graphics.drawable.GradientDrawable capsuleBg = new android.graphics.drawable.GradientDrawable();
        capsuleBg.setCornerRadius(28f * d);
        capsuleBg.setColor(0xE6161418);
        capsuleBg.setStroke(Math.max(1, Math.round(1f * d)), 0x26FFFFFF);
        row.setBackground(capsuleBg);
        row.setPadding(Math.round(6f * d), Math.round(6f * d), Math.round(6f * d), Math.round(6f * d));
        row.setMinimumHeight(Math.round(56f * d));

        for (int i = 0; i < tabs.length; i++) {
            final String key = tabs[i][0];
            final String icon = tabs[i][1];
            final String shortLabel = tabs[i][2];
            final boolean active = key.equals(curTab);

            android.widget.TextView pill = new android.widget.TextView(this);
            pill.setText(active ? (icon + " " + shortLabel) : icon);
            pill.setContentDescription(shortLabel);
            pill.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, active ? 13f : 18f);
            pill.setSingleLine(true);
            pill.setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            pill.setTextColor(active ? 0xFFE2B7C6 : palette.textSecondary);
            pill.setGravity(android.view.Gravity.CENTER);
            pill.setMinHeight(Math.round(44f * d));
            pill.setMinimumWidth(Math.round((active ? 112f : 44f) * d));
            int hPad = Math.round((active ? 14f : 8f) * d);
            pill.setPadding(hPad, Math.round(6f * d), hPad, Math.round(6f * d));

            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(22f * d);
            bg.setColor(active ? 0xFF2B252E : 0x00000000);
            if (active) {
                bg.setStroke(Math.max(1, Math.round(1f * d)), 0x44E2B7C6);
            }
            pill.setBackground(bg);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, Math.round(44f * d));
            if (i > 0) lp.leftMargin = Math.round(4f * d);
            pill.setLayoutParams(lp);
            pill.setOnClickListener(v -> {
                if (!key.equals(GboardVoiceSelectorSettings.getSettingsTab(this))) {
                    sTabRibbonScrollX = hsv.getScrollX();
                    GboardVoiceSelectorSettings.setSettingsTab(this, key);
                    requestScrollPositionOnNextScreenApply(0);
                    renderCurrentScreenSafely();
                }
            });
            row.addView(pill);
        }
        hsv.addView(row);
        hsv.post(() -> {
            if (sTabRibbonScrollX > 0) {
                hsv.scrollTo(sTabRibbonScrollX, 0);
            }
            if ("logs".equals(curTab)) {
                hsv.fullScroll(View.FOCUS_RIGHT);
            }
        });
        return hsv;
    }

    private void renderCurrentScreenSafely() {
        initializeFeaturesAndRenderSafely();
    }

    private void applyScreen(GboardPatchesSettingsContract.Screen screen) {
        GboardPatchesSettingsOrchestrator.State<GboardPatchesSettingsContract.Feature> state =
                settingsOrchestrator.snapshot();
        int screenDepth = state.getBackStack().size() + (state.getCurrent() == null ? 0 : 1);
        if (appliedScreenDepth >= 0) {
            accessibilityFocusKeyByDepth.put(appliedScreenDepth, accessibilityFocusedRowKey);
        }
        rowViewsByAccessibilityKey.clear();
        toolbarTitleView.setText(screen.getToolbarTitle());
        if (restartButton != null) {
            restartButton.setVisibility(screen.isRestartActionVisible() ? View.VISIBLE : View.GONE);
        }
        headerBadgeView.setText(screen.getHeaderBadge());
        headerTitleView.setText(screen.getHeaderTitle());
        headerSummaryView.setText(screen.getHeaderSummary());
        headerSummaryView.setVisibility(
                TextUtils.isEmpty(screen.getHeaderSummary()) ? View.GONE : View.VISIBLE);
        applyPanelStyle(screen.getPanelStyle());
        stopRowIconAnimations();
        panelContainer.removeAllViews();
        boolean showStickyTabs = screenDepth == 0
                && GboardVoiceSelectorSettings.LAYOUT_TABS.equals(GboardVoiceSelectorSettings.getSettingsLayout(this));
        if (tabRibbonHost != null) {
            tabRibbonHost.removeAllViews();
            if (showStickyTabs) {
                tabRibbonHost.addView(buildHorizontalTabRibbon(), new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                tabRibbonHost.setVisibility(View.VISIBLE);
            } else {
                tabRibbonHost.setVisibility(View.GONE);
            }
        }
        if (tabRibbonDivider != null) {
            tabRibbonDivider.setVisibility(showStickyTabs ? View.VISIBLE : View.GONE);
            if (!showStickyTabs) tabRibbonDivider.setAlpha(0f);
        }
        for (GboardPatchesSettingsContract.StatusBlock statusBlock : screen.getStatusBlocks()) {
            panelContainer.addView(createStatusBlockView(statusBlock));
        }
        for (GboardPatchesSettingsContract.Section section : screen.getSections()) {
            panelContainer.addView(createSectionView(section));
        }
        screenActionContainer.removeAllViews();
        GboardPatchesSettingsContract.CommandRow primaryAction = screen.getPrimaryAction();
        if (primaryAction == null) {
            screenActionContainer.setVisibility(View.GONE);
        } else {
            screenActionContainer.addView(createSectionView(
                    new GboardPatchesSettingsContract.Section(
                            null, Collections.singletonList(primaryAction))));
            screenActionContainer.setVisibility(View.VISIBLE);
        }
        int requestedScrollY = consumeRequestedScrollPositionOnNextScreenApply();
        if (requestedScrollY >= 0) {
            scrollContentToPositionAfterLayout(requestedScrollY);
        }
        restoreAccessibilityFocus(screenDepth);
    }

    /**
     * Puts TalkBack's focus back after a rebuild: on the same row when the screen refreshed or
     * the user came back from a sub-page, and on the page title when a new page opened, so the
     * new page is announced instead of focus being lost.
     */
    private void restoreAccessibilityFocus(int screenDepth) {
        int previousDepth = appliedScreenDepth;
        appliedScreenDepth = screenDepth;
        String rowKey = screenDepth > previousDepth
                ? null
                : accessibilityFocusKeyByDepth.get(screenDepth);
        accessibilityFocusKeyByDepth.keySet().removeIf(depth -> depth >= screenDepth);
        accessibilityFocusedRowKey = rowKey;
        if (previousDepth < 0 || !isScreenReaderActive()) {
            return;
        }
        View target = rowKey == null ? null : rowViewsByAccessibilityKey.get(rowKey);
        if (target == null && screenDepth != previousDepth) {
            target = toolbarTitleView;
        }
        if (target == null) {
            return;
        }
        View focusTarget = target;
        postToDecorView(() -> focusTarget.performAccessibilityAction(
                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
    }

    private boolean isScreenReaderActive() {
        AccessibilityManager manager =
                (AccessibilityManager) getSystemService(Context.ACCESSIBILITY_SERVICE);
        return manager != null && manager.isEnabled() && manager.isTouchExplorationEnabled();
    }

    private void trackAccessibilityFocus(View rowView, CharSequence title) {
        if (title == null || title.length() == 0) {
            return;
        }
        String rowKey = title.toString();
        rowViewsByAccessibilityKey.put(rowKey, rowView);
        rowView.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public boolean performAccessibilityAction(View host, int action, Bundle arguments) {
                if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) {
                    accessibilityFocusedRowKey = rowKey;
                }
                return super.performAccessibilityAction(host, action, arguments);
            }
        });
    }

    private void applyPanelStyle(GboardPatchesSettingsContract.PanelStyle panelStyle) {
        if (panelContainer == null) {
            return;
        }
        panelContainer.setBackground(null);
        panelContainer.setPadding(0, 0, 0, 0);
    }

    private void openFeaturePath(GboardPatchesSettingsContract.Feature... featurePath) {
        if (featurePath == null || featurePath.length == 0) {
            return;
        }
        List<GboardPatchesSettingsContract.Feature> sanitizedPath =
                new ArrayList<GboardPatchesSettingsContract.Feature>();
        for (GboardPatchesSettingsContract.Feature feature : featurePath) {
            if (feature != null) {
                sanitizedPath.add(feature);
            }
        }
        if (sanitizedPath.isEmpty()) {
            return;
        }
        scrollState.resetForDirectPath(sanitizedPath.size() - 1);
        requestScrollPositionOnNextScreenApply(0);
        applyOrchestration(settingsOrchestrator.accept(
                GboardPatchesSettingsOrchestrator.Event.replacePath(sanitizedPath)));
    }

    private boolean openInitialFeatureFromIntentIfNeeded() {
        if (initialFeatureFromIntentHandled) {
            return false;
        }
        initialFeatureFromIntentHandled = true;
        Intent intent = getIntent();
        if (intent == null) {
            return false;
        }
        standaloneFeatureMode = false;
        if (ACTION_SHARE.equals(intent.getAction())) {
            GboardPatchesSettingsProvider.sharePixelBoardApk(this);
            finish();
            return true;
        }
        if (ACTION_UPDATES.equals(intent.getAction())) {
            for (GboardPatchesSettingsContract.Feature feature : features) {
                if (feature instanceof PixelBoardUpdateFeature) {
                    standaloneFeatureMode = true;
                    List<GboardPatchesSettingsContract.Feature> path =
                            Collections.singletonList(feature);
                    runOnUiThread(() -> {
                        scrollState.resetForDirectPath(0);
                        requestScrollPositionOnNextScreenApply(0);
                        applyOrchestration(settingsOrchestrator.accept(
                                GboardPatchesSettingsOrchestrator.Event.replacePath(path)));
                    });
                    return true;
                }
            }
        }
        if (restoreNavigationPathFromIntent(intent)) {
            return true;
        }
        return false;
    }

    private boolean restoreNavigationPathFromIntent(Intent intent) {
        if (!intent.hasExtra(EXTRA_NAVIGATION_PATH)) {
            return false;
        }
        ArrayList<String> pathIds = intent.getStringArrayListExtra(EXTRA_NAVIGATION_PATH);
        intent.removeExtra(EXTRA_NAVIGATION_PATH);
        List<GboardPatchesSettingsContract.Feature> resolvedPath =
                GboardPatchesNavigationPath.resolve(this, features, pathIds);
        if (pathIds == null
                || pathIds.isEmpty()
                || resolvedPath.size() != pathIds.size()) {
            return false;
        }
        runOnUiThread(() -> {
            scrollState.resetForDirectPath(resolvedPath.size() - 1);
            requestScrollPositionOnNextScreenApply(0);
            applyOrchestration(settingsOrchestrator.accept(
                    GboardPatchesSettingsOrchestrator.Event.replacePath(resolvedPath)));
        });
        return true;
    }

    private int currentScrollY() {
        return contentScrollView == null ? 0 : contentScrollView.getScrollY();
    }

    private void requestScrollPositionOnNextScreenApply(int scrollY) {
        requestedScrollYOnNextScreenApply = Math.max(0, scrollY);
    }

    private int consumeRequestedScrollPositionOnNextScreenApply() {
        int requestedScrollY = requestedScrollYOnNextScreenApply;
        requestedScrollYOnNextScreenApply = NO_SCROLL_POSITION_REQUESTED;
        return requestedScrollY;
    }

    private void scrollContentToPositionAfterLayout(int scrollY) {
        if (contentScrollView == null) {
            return;
        }
        int targetScrollY = Math.max(0, scrollY);
        contentScrollView.scrollTo(0, targetScrollY);
        contentScrollView.post(() -> {
            if (contentScrollView == null) {
                return;
            }
            contentScrollView.scrollTo(0, targetScrollY);
        });
    }

    private void scheduleScreenRefresh(long refreshIntervalMs) {
        cancelScheduledScreenRefresh();
        if (refreshIntervalMs <= 0L) {
            return;
        }
        screenRefreshHandler.postDelayed(screenRefreshRunnable, refreshIntervalMs);
    }

    private void cancelScheduledScreenRefresh() {
        screenRefreshHandler.removeCallbacks(screenRefreshRunnable);
    }

    private void showFatalFallbackScreen(String reason, Throwable throwable) {
        settingsOrchestrator.accept(GboardPatchesSettingsOrchestrator.Event.fatal());
        cancelScheduledScreenRefresh();
        setRestartButtonPending(false);
        stopRowIconAnimations();
        Log.e(TAG, reason, throwable);
        detachKeyboardPreviewSafely();
        if (palette == null) {
            palette = Palette.forConfiguration(getResources().getConfiguration());
        }
        toolbarView = null;
        toolbarTitleView = null;
        restartButton = null;
        headerBadgeView = null;
        headerTitleView = null;
        headerSummaryView = null;
        panelContainer = null;
        tabRibbonHost = null;
        tabRibbonDivider = null;
        contentScrollView = null;
        contentColumn = null;
        screenActionContainer = null;
        setContentView(buildFatalFallbackView());
    }

    private View buildFatalFallbackView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(palette.windowBackground);
        int padding = dp(24);
        root.setPadding(padding, padding, padding, padding);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        TextView titleView = new TextView(this);
        titleView.setText(text(R.string.gboard_patches_fatal_fallback_title));
        titleView.setTextColor(palette.textPrimary);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView summaryView = new TextView(this);
        summaryView.setText(text(R.string.gboard_patches_fatal_fallback_summary));
        summaryView.setTextColor(palette.textSecondary);
        summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        summaryView.setGravity(Gravity.CENTER_HORIZONTAL);
        summaryView.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams summaryParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        summaryParams.topMargin = dp(12);

        root.addView(titleView);
        root.addView(summaryView, summaryParams);
        return root;
    }

    private void detachKeyboardPreviewSafely() {
        GboardKeyboardPreviewController controller = keyboardPreviewController;
        keyboardPreviewController = null;
        if (controller == null) return;
        try {
            controller.detach();
        } catch (Throwable throwable) {
            try {
                Log.w(TAG, "Failed to detach keyboard preview", throwable);
            } catch (Throwable ignored) {
                // Activity teardown must continue even if diagnostics fail.
            }
        }
    }


    // -------------------------------------------------------------------------
    // 29.25: Drill-down submenus with per-model toggles & clear explanations
    // -------------------------------------------------------------------------
    private interface ReikoSubmenuBuilder {
        GboardPatchesSettingsContract.Screen build(GboardPatchesSettingsContract.FeatureHost host);
    }

    private static final class ReikoSubmenuFeature implements GboardPatchesSettingsContract.Feature {
        private final String entryTitle;
        private final String entrySummary;
        private final ReikoSubmenuBuilder builder;

        ReikoSubmenuFeature(String entryTitle, String entrySummary, ReikoSubmenuBuilder builder) {
            this.entryTitle = entryTitle;
            this.entrySummary = entrySummary;
            this.builder = builder;
        }

        @Override public String getEntryTitle() { return entryTitle; }
        @Override public String getEntrySummary() { return entrySummary; }
        @Override public boolean isAvailable(Context context) { return true; }
        @Override public void onVisible(GboardPatchesSettingsContract.FeatureHost host) {}
        @Override public GboardPatchesSettingsContract.Screen buildScreen(GboardPatchesSettingsContract.FeatureHost host) {
            return builder.build(host);
        }
    }

    private void openReikoEnginesSubmenu(final Context fallbackCtx) {
        openFeature(new ReikoSubmenuFeature(
                "Движки диктовки",
                "Режим распознавания, пунктуация и файлы моделей",
                host -> {
                    Context ctx = host != null && host.getContext() != null ? host.getContext() : fallbackCtx;
                    GboardVoiceSelectorSettings.ensureSyncedToDeviceStorage(ctx);
                    String active = GboardVoiceSelectorSettings.getActiveEngine(ctx);
                    boolean isTiny = GboardVoiceSelectorSettings.ENGINE_TINYASR.equals(active);
                    boolean isGovorun = GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(active);
                    boolean twoPassOn = GboardVoiceSelectorSettings.isTinyAsrTwoPassEnabled(ctx);
                    int twoPassMinSec = GboardVoiceSelectorSettings.getTinyAsrTwoPassMinSec(ctx);

                    boolean tinyReady = com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.isModelReady(ctx);
                    boolean tinyNative = com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrEngine.isNativeAvailable();
                    boolean gigaReady = ReikoGigaAmManager.isModelReady(ctx);
                    boolean govInstalled = com.akshaykadam.pixelboard.extension.govorun.ReikoGovorunApiContract.isGovorunInstalled(ctx);
                    boolean vadReady = ReikoGigaAmManager.isVadReady(ctx);
                    boolean ruPunctReady = com.akshaykadam.pixelboard.extension.govorun.ReikoRuPunctManager.isModelReady(ctx);
                    boolean ruPunctOn = GboardVoiceSelectorSettings.isRuPunctEnabled(ctx);

                    // 29.53: 4-mode model (offline TinyASR / Hybrid / GigaAM-v4 + external Govorun):
                    //   "fast"    = TinyASR only (twoPass = false)
                    //   "hybrid"  = TinyASR -> GigaAM-v4 (twoPass = true)
                    //   "exact"   = GigaAM-v4 only
                    //   "govorun" = External Govorun service (com.govorun.lite)
                    final String modeKey = isGovorun ? "govorun" : (!isTiny ? "exact" : (twoPassOn ? "hybrid" : "fast"));
                    boolean tinyRuIt = com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.isRuItInstalled(ctx);
                    final String tinyBrand = tinyRuIt ? "TinyASR-RU-IT" : "TinyASR";
                    final String modeLabel = "fast".equals(modeKey)
                            ? ("Быстрый · " + tinyBrand)
                            : ("hybrid".equals(modeKey)
                                    ? ("Гибридный · " + tinyBrand + " → GigaAM-v4")
                                    : ("govorun".equals(modeKey)
                                            ? "Говорун · внешний сервис"
                                            : "Точный · GigaAM-v4"));

                    String minSecLabel = twoPassMinSec == 0 ? "На каждой фразе (превью TinyASR → финал GigaAM)"
                            : (twoPassMinSec == 5 ? "От 5 сек (рекомендуется)"
                            : (twoPassMinSec == 10 ? "От 10 сек"
                            : (twoPassMinSec == 45 ? "От 45 сек"
                            : (twoPassMinSec == 55 ? "От 55 сек"
                            : (twoPassMinSec == 60 ? "От 1 мин"
                            : (twoPassMinSec == 120 ? "От 2 мин" : ("От " + twoPassMinSec + " сек")))))));

                    boolean modeReady = "fast".equals(modeKey)
                            ? (tinyReady && tinyNative)
                            : ("hybrid".equals(modeKey)
                                    ? (tinyReady && tinyNative && gigaReady)
                                    : ("govorun".equals(modeKey) ? govInstalled : gigaReady));

                    String statusSummary;
                    if ("fast".equals(modeKey)) {
                        statusSummary = modeReady
                                ? "Готов ✓ · ~46 МБ RAM, мгновенная вставка (RU+EN+UK). GigaAM-v4 выгружена из памяти."
                                : "Нужна модель TinyASR (~32 МБ) — скачай в «Файлах моделей» ниже.";
                    } else if ("hybrid".equals(modeKey)) {
                        statusSummary = modeReady
                                ? ("Готов ✓ · старт на TinyASR, фоновое уточнение GigaAM-v4 (" + minSecLabel + ").")
                                : "Для гибридного режима нужны обе модели (TinyASR и GigaAM-v4) — проверь «Файлы моделей».";
                    } else if ("govorun".equals(modeKey)) {
                        statusSummary = modeReady
                                ? "Готов ✓ · внешний сервис Говорун (com.govorun.lite): пунктуация, переносы и списки. GigaAM-v4 выгружена."
                                : "Приложение Говорун (com.govorun.lite) не найдено на телефоне.";
                    } else {
                        statusSummary = modeReady
                                ? ("Готов ✓ · максимум точности на русском" + (vadReady ? " · Silero VAD ✓" : "") + ".")
                                : "Нужна модель GigaAM-v4 (~248 МБ) — скачай в «Файлах моделей» ниже.";
                    }

                    List<GboardPatchesSettingsContract.StatusBlock> blocks = new ArrayList<GboardPatchesSettingsContract.StatusBlock>();
                    blocks.add(new GboardPatchesSettingsContract.StatusBlock(
                            modeLabel,
                            statusSummary,
                            modeReady ? GboardPatchesSettingsContract.StatusTone.INFO : GboardPatchesSettingsContract.StatusTone.WARNING));

                    List<GboardPatchesSettingsContract.Row> modeRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                    modeRows.add(new GboardPatchesSettingsContract.SelectorRow(
                            "Режим диктовки",
                            "Выбери один из четырёх режимов (3 офлайн-режима: TinyASR / гибрид / GigaAM-v4, или внешний Говорун).",
                            modeLabel,
                            true,
                            () -> showChoiceDialog(
                                    "Режим диктовки",
                                    new String[] {
                                            "Быстрый · " + tinyBrand + " (~46 МБ RAM, RU+EN+UK)",
                                            "Гибридный · " + tinyBrand + " → GigaAM-v4 (автоуточнение)",
                                            "Точный · GigaAM-v4 (максимум точности RU)",
                                            "Говорун · внешний сервис" + (govInstalled ? " (установлен ✓)" : " (не установлен)")
                                    },
                                    new String[] { "fast", "hybrid", "exact", "govorun" },
                                    modeKey,
                                    null,
                                    null,
                                    val -> {
                                        if ("fast".equals(val)) {
                                            GboardVoiceSelectorSettings.setActiveEngine(ctx, GboardVoiceSelectorSettings.ENGINE_TINYASR);
                                            GboardVoiceSelectorSettings.setTinyAsrTwoPassEnabled(ctx, false);
                                            com.akshaykadam.pixelboard.extension.govorun.ReikoGigaAmEngine.unloadNow(ctx);
                                            Toast.makeText(ctx, "Быстрый режим: чистый " + tinyBrand + " (GigaAM выгружена)", Toast.LENGTH_SHORT).show();
                                        } else if ("hybrid".equals(val)) {
                                            GboardVoiceSelectorSettings.setActiveEngine(ctx, GboardVoiceSelectorSettings.ENGINE_TINYASR);
                                            GboardVoiceSelectorSettings.setTinyAsrTwoPassEnabled(ctx, true);
                                            Toast.makeText(ctx, "Гибридный режим: " + tinyBrand + " → GigaAM-v4", Toast.LENGTH_SHORT).show();
                                        } else if ("govorun".equals(val)) {
                                            GboardVoiceSelectorSettings.setActiveEngine(ctx, GboardVoiceSelectorSettings.ENGINE_GOVORUN);
                                            GboardVoiceSelectorSettings.setTinyAsrTwoPassEnabled(ctx, false);
                                            com.akshaykadam.pixelboard.extension.govorun.ReikoGigaAmEngine.unloadNow(ctx);
                                            Toast.makeText(ctx, govInstalled
                                                    ? "Включён Говорун (внешний сервис) ✓"
                                                    : "Выбран Говорун (установи com.govorun.lite)", Toast.LENGTH_SHORT).show();
                                        } else {
                                            GboardVoiceSelectorSettings.setActiveEngine(ctx, GboardVoiceSelectorSettings.ENGINE_GIGAAM);
                                            GboardVoiceSelectorSettings.setTinyAsrTwoPassEnabled(ctx, false);
                                            Toast.makeText(ctx, "Точный режим: GigaAM-v4", Toast.LENGTH_SHORT).show();
                                        }
                                        renderCurrentScreenSafely();
                                    })));
                    String govPrevMode = GboardVoiceSelectorSettings.getGovorunPreviewMode(ctx);
                    modeRows.add(new GboardPatchesSettingsContract.SelectorRow(
                            "Облачко Говоруна 2",
                            "Прямой ввод с чистой волной, мгновенный черновик TinyASR → точный финал Говоруна, или буфер Говоруна.",
                            GboardVoiceSelectorSettings.describeGovorunPreviewMode(govPrevMode),
                            true,
                            () -> showChoiceDialog(
                                    "Облачко Говоруна 2",
                                    new String[] {
                                            "Прямо в поле + чистая волна (без «Слушаю…»)",
                                            "Гибрид: живое превью TinyASR → финал Говоруна",
                                            "Буфер Говоруна в облачке (вставка по Стоп)"
                                    },
                                    new String[] {
                                            GboardVoiceSelectorSettings.GOVORUN_PREVIEW_DIRECT,
                                            GboardVoiceSelectorSettings.GOVORUN_PREVIEW_HYBRID,
                                            GboardVoiceSelectorSettings.GOVORUN_PREVIEW_BUFFERED
                                    },
                                    govPrevMode,
                                    null,
                                    null,
                                    val -> {
                                        GboardVoiceSelectorSettings.setGovorunPreviewMode(ctx, val);
                                        Toast.makeText(ctx, GboardVoiceSelectorSettings.describeGovorunPreviewMode(val), Toast.LENGTH_SHORT).show();
                                        renderCurrentScreenSafely();
                                    })));
                    String holdEng = GboardVoiceSelectorSettings.getHoldEngine(ctx);
                    modeRows.add(new GboardPatchesSettingsContract.SelectorRow(
                            "Удержание микрофона / Замочек ↑",
                            "Выбери, какой движок запускается при удержании микрофона и свайпе вверх на замочек 🔒.",
                            GboardVoiceSelectorSettings.describeHoldEngine(holdEng),
                            true,
                            () -> showChoiceDialog(
                                    "Движок на удержание / Замочек ↑",
                                    new String[] {
                                            "GigaAM-v4 (офлайн, до 2 мин + VAD)",
                                            "Говорун 2 (внешний сервис)",
                                            "Гибрид: живое превью TinyASR → Говорун 2"
                                    },
                                    new String[] {
                                            GboardVoiceSelectorSettings.HOLD_ENGINE_GIGAAM,
                                            GboardVoiceSelectorSettings.HOLD_ENGINE_GOVORUN,
                                            GboardVoiceSelectorSettings.HOLD_ENGINE_HYBRID
                                    },
                                    holdEng,
                                    null,
                                    null,
                                    val -> {
                                        GboardVoiceSelectorSettings.setHoldEngine(ctx, val);
                                        Toast.makeText(ctx, "Удержание: " + GboardVoiceSelectorSettings.describeHoldEngine(val), Toast.LENGTH_SHORT).show();
                                        renderCurrentScreenSafely();
                                    })));

                    List<GboardPatchesSettingsContract.Section> secs = new ArrayList<GboardPatchesSettingsContract.Section>();
                    secs.add(new GboardPatchesSettingsContract.Section("Режим диктовки", modeRows));

                    // 29.42: Progressive disclosure — hybrid settings appear ONLY when Hybrid mode is active
                    if ("hybrid".equals(modeKey)) {
                        List<GboardPatchesSettingsContract.Row> hybridRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                        hybridRows.add(new GboardPatchesSettingsContract.SelectorRow(
                                "Когда подключать GigaAM-v4",
                                "Короткие фразы идут на холодном TinyASR; после порога фоном подключается GigaAM-v4 (значок G✦).",
                                minSecLabel,
                                true,
                                () -> showChoiceDialog(
                                        "Когда подключать GigaAM-v4",
                                        new String[] {
                                                "От 5 сек (рекомендуется)",
                                                "От 10 сек",
                                                "От 45 сек",
                                                "От 1 мин",
                                                "От 2 мин",
                                                "На каждой фразе (превью TinyASR → финал GigaAM)"
                                        },
                                        new String[] { "5", "10", "45", "60", "120", "0" },
                                        String.valueOf(twoPassMinSec),
                                        null,
                                        null,
                                        val -> {
                                            try {
                                                GboardVoiceSelectorSettings.setTinyAsrTwoPassMinSec(ctx, Integer.parseInt(val));
                                            } catch (Throwable ignored) {}
                                            renderCurrentScreenSafely();
                                        })));
                        secs.add(new GboardPatchesSettingsContract.Section("Параметры гибридного режима", hybridRows));
                    }

                    String curProvider = GboardVoiceSelectorSettings.getGigaAmProvider(ctx);
                    boolean isXnnpack = GboardVoiceSelectorSettings.GIGAAM_PROVIDER_XNNPACK.equals(curProvider);
                    List<GboardPatchesSettingsContract.Row> postRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                    postRows.add(new GboardPatchesSettingsContract.SelectorRow(
                            "Ускоритель GigaAM-v4 (ONNX)",
                            "На чём работает GigaAM-v4: CPU — стабильно и без сюрпризов; XNNPACK — быстрее на ядрах телефона, при ошибке сам откатится на CPU.",
                            isXnnpack ? "XNNPACK (ARM64 SIMD, эксперимент)" : "CPU (надёжно)",
                            true,
                            () -> showChoiceDialog(
                                    "Ускоритель GigaAM-v4",
                                    new String[] {
                                            "CPU (надёжно, по умолчанию)",
                                            "XNNPACK (ARM64 SIMD, эксперимент)"
                                    },
                                    new String[] {
                                            GboardVoiceSelectorSettings.GIGAAM_PROVIDER_CPU,
                                            GboardVoiceSelectorSettings.GIGAAM_PROVIDER_XNNPACK
                                    },
                                    curProvider,
                                    null,
                                    null,
                                    val -> {
                                        GboardVoiceSelectorSettings.setGigaAmProvider(ctx, val);
                                        com.akshaykadam.pixelboard.extension.govorun.ReikoGigaAmEngine.unloadNow(ctx);
                                        Toast.makeText(ctx,
                                                GboardVoiceSelectorSettings.GIGAAM_PROVIDER_XNNPACK.equals(val)
                                                        ? "GigaAM-v4: XNNPACK (при ошибке сам откатится на CPU)"
                                                        : "GigaAM-v4: CPU (надёжно)",
                                                Toast.LENGTH_SHORT).show();
                                        renderCurrentScreenSafely();
                                    })));
                    if (ruPunctReady) {
                        postRows.add(new GboardPatchesSettingsContract.ToggleRow(
                                "Нейропунктуация RuPunct ONNX",
                                "По умолчанию выкл (TinyASR-RU-IT и GigaAM-v4 сами ставят знаки). Включай только если нужен дополнительный проход (~30 мс).",
                                true,
                                ruPunctOn,
                                checked -> {
                                    GboardVoiceSelectorSettings.setRuPunctEnabled(ctx, checked);
                                    renderCurrentScreenSafely();
                                }));
                    } else {
                        postRows.add(new GboardPatchesSettingsContract.CommandRow(
                                com.akshaykadam.pixelboard.extension.govorun.ReikoRuPunctManager.isDownloading()
                                        ? ("Загрузка RuPunct: " + com.akshaykadam.pixelboard.extension.govorun.ReikoRuPunctManager.getProgressPct() + "%…")
                                        : "Скачать RuPunct ONNX (~29 МБ)",
                                "Опциональная INT8-модель пунктуации (выкл по умолчанию).",
                                true,
                                () -> ReikoVoiceRouter.triggerRuPunctDownload(ctx, this::renderCurrentScreenSafely)));
                    }
                    secs.add(new GboardPatchesSettingsContract.Section("Ускоритель и постобработка", postRows));

                    boolean denReady = com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.isAnyModelReady(ctx);
                    long totalMb = 0L;
                    if (tinyReady) totalMb += Math.max(1L, com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.getInstalledBytes(ctx) / (1024L * 1024L));
                    if (gigaReady) totalMb += 248L;
                    if (ruPunctReady) totalMb += Math.max(1L, com.akshaykadam.pixelboard.extension.govorun.ReikoRuPunctManager.getInstalledBytes(ctx) / (1024L * 1024L));
                    if (denReady) totalMb += Math.max(1L, com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.getTotalInstalledBytes(ctx) / (1024L * 1024L));
                    String storageSummary = "Занято ~" + totalMb + " МБ · "
                            + (tinyReady ? (tinyBrand + " ✓") : "TinyASR —") + " · "
                            + (gigaReady ? "GigaAM ✓" : "GigaAM —") + " · "
                            + (ruPunctReady ? "RuPunct ✓" : "RuPunct —")
                            + (denReady ? " · Шумодав ✓" : "");

                    List<GboardPatchesSettingsContract.Row> storageRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                    storageRows.add(new GboardPatchesSettingsContract.NavigationRow(
                            "Файлы моделей на устройстве",
                            storageSummary,
                            true,
                            () -> openReikoModelsStorageSubmenu(ctx)));
                    secs.add(new GboardPatchesSettingsContract.Section("Файлы и хранилище", storageRows));

                    return new GboardPatchesSettingsContract.Screen(
                            "Движки диктовки",
                            null, null, null, blocks, secs,
                            GboardPatchesSettingsContract.RefreshPolicy.none(),
                            GboardPatchesSettingsContract.PanelStyle.FLAT);
                }));
    }

    private void openReikoModelsStorageSubmenu(final Context fallbackCtx) {
        openFeature(new ReikoSubmenuFeature(
                "Файлы моделей",
                "Загрузка и удаление офлайн-моделей диктовки",
                host -> {
                    Context ctx = host != null && host.getContext() != null ? host.getContext() : fallbackCtx;
                    boolean tinyReady = com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.isModelReady(ctx);
                    boolean gigaReady = ReikoGigaAmManager.isModelReady(ctx);
                    boolean vadReady = ReikoGigaAmManager.isVadReady(ctx);
                    boolean ruPunctReady = com.akshaykadam.pixelboard.extension.govorun.ReikoRuPunctManager.isModelReady(ctx);

                    List<GboardPatchesSettingsContract.Row> dlRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                    boolean tinyRuItStore = com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.isRuItInstalled(ctx);
                    boolean tinyDlStore = com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.isDownloading();
                    dlRows.add(new GboardPatchesSettingsContract.CommandRow(
                            tinyDlStore
                                    ? ("Загрузка TinyASR-RU-IT: " + com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.getProgressPct() + "%…")
                                    : (tinyReady
                                            ? (tinyRuItStore ? "TinyASR-RU-IT (32 МБ): скачана ✓" : "Обновить на TinyASR-RU-IT (~32 МБ) ↑")
                                            : "Скачать TinyASR-RU-IT (~32 МБ + свой VAD)"),
                            tinyReady
                                    ? (tinyRuItStore
                                            ? ("en-ru-uk.tzf (TinyASR-RU-IT, ~" + Math.max(1L, com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.getInstalledBytes(ctx) / (1024L * 1024L)) + " МБ). Лучше RU+EN и IT-термины.")
                                            : "Сейчас стоит старая база Telegram. Нажми, чтобы заменить на TinyASR-RU-IT (RU+EN IT, ~32 МБ).")
                                    : "Офлайн-модель TinyASR-RU-IT (Apache-2.0, разговорный RU+EN+IT).",
                            true,
                            () -> ReikoVoiceRouter.triggerTinyAsrDownload(ctx, this::renderCurrentScreenSafely)));
                    dlRows.add(new GboardPatchesSettingsContract.CommandRow(
                            gigaReady ? "GigaAM-v4 (248 МБ): скачана ✓" : "Скачать GigaAM-v4 (~248 МБ)",
                            gigaReady
                                    ? "Офлайн-модель GigaAM-v4 RNN-T INT8 готова к работе."
                                    : "Скачать точную русскую офлайн-модель (~248 МБ).",
                            true,
                            () -> ReikoVoiceRouter.triggerGigaAmDownload(ctx, this::renderCurrentScreenSafely)));
                    dlRows.add(new GboardPatchesSettingsContract.CommandRow(
                            vadReady ? "Silero VAD (~629 КБ): готов ✓" : "Скачать Silero VAD (~629 КБ)",
                            "Нейросетевой детектор речи для GigaAM-v4 (отсекает шум и режет паузы).",
                            true,
                            () -> {
                                if (ReikoGigaAmManager.isVadReady(ctx)) {
                                    Toast.makeText(ctx, "Silero VAD уже установлен и активен", Toast.LENGTH_SHORT).show();
                                } else {
                                    Toast.makeText(ctx, "Скачиваю Silero VAD (~629 КБ)…", Toast.LENGTH_SHORT).show();
                                    ReikoGigaAmManager.downloadVadAsync(ctx, new ReikoGigaAmManager.DownloadListener() {
                                        @Override public void onProgress(String f, int pct, long d, long t) {}
                                        @Override public void onComplete(java.io.File dir) {
                                            Toast.makeText(ctx, "Silero VAD готов ✓", Toast.LENGTH_SHORT).show();
                                            renderCurrentScreenSafely();
                                        }
                                        @Override public void onError(String msg) {
                                            Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
                                            renderCurrentScreenSafely();
                                        }
                                    });
                                }
                            }));
                    dlRows.add(new GboardPatchesSettingsContract.CommandRow(
                            ruPunctReady
                                    ? "RuPunct ONNX (29 МБ): готова ✓"
                                    : (com.akshaykadam.pixelboard.extension.govorun.ReikoRuPunctManager.isDownloading()
                                            ? ("Загрузка RuPunct: " + com.akshaykadam.pixelboard.extension.govorun.ReikoRuPunctManager.getProgressPct() + "%…")
                                            : "Скачать RuPunct ONNX (~29 МБ)"),
                            ruPunctReady
                                    ? ("Опциональная нейропунктуация (~" + Math.max(1L, com.akshaykadam.pixelboard.extension.govorun.ReikoRuPunctManager.getInstalledBytes(ctx) / (1024L * 1024L)) + " МБ, выкл по умолчанию).")
                                    : "Опциональная INT8-модель пунктуации (выкл по умолчанию).",
                            true,
                            () -> ReikoVoiceRouter.triggerRuPunctDownload(ctx, this::renderCurrentScreenSafely)));
                    boolean gtcrnReady = com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.isModelReady(
                            ctx, com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.MODEL_GTCRN);
                    boolean dpdfReady = com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.isModelReady(
                            ctx, com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.MODEL_DPDFNET);
                    boolean denDl = com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.isDownloading();
                    String denDlId = com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.getDownloadingModelId();
                    dlRows.add(new GboardPatchesSettingsContract.CommandRow(
                            (denDl && com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.MODEL_GTCRN.equals(denDlId))
                                    ? ("Загрузка GTCRN: " + com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.getProgressPct() + "%…")
                                    : (gtcrnReady ? "Нейро-шумодав GTCRN (0.5 МБ): готов ✓" : "Скачать нейро-шумодав GTCRN (~0.5 МБ)"),
                            "Сверхлёгкий офлайн-шумодав (Apache-2.0, sherpa-onnx). Почти не тратит CPU и батарею.",
                            true,
                            () -> ReikoVoiceRouter.triggerDenoiserDownload(
                                    ctx, com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.MODEL_GTCRN, this::renderCurrentScreenSafely)));
                    dlRows.add(new GboardPatchesSettingsContract.CommandRow(
                            (denDl && com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.MODEL_DPDFNET.equals(denDlId))
                                    ? ("Загрузка DPDFNet: " + com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.getProgressPct() + "%…")
                                    : (dpdfReady ? "Нейро-шумодав DPDFNet (8.8 МБ): готов ✓" : "Скачать нейро-шумодав DPDFNet (~8.8 МБ)"),
                            "Усиленный офлайн-шумодав (Apache-2.0) для улицы, машины и шумного кафе.",
                            true,
                            () -> ReikoVoiceRouter.triggerDenoiserDownload(
                                    ctx, com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.MODEL_DPDFNET, this::renderCurrentScreenSafely)));

                    List<GboardPatchesSettingsContract.Section> secs = new ArrayList<GboardPatchesSettingsContract.Section>();
                    secs.add(new GboardPatchesSettingsContract.Section("Установленные и доступные модели", dlRows));

                    List<GboardPatchesSettingsContract.Row> delRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                    if (tinyReady) {
                        delRows.add(new GboardPatchesSettingsContract.CommandRow(
                                "Удалить файлы TinyASR",
                                "Освободит ~33 МБ. Активным станет GigaAM-v4.",
                                true,
                                () -> {
                                    AlertDialog dlg = new AlertDialog.Builder(ctx)
                                            .setTitle("Удалить файлы TinyASR?")
                                            .setMessage("Освободит ~33 МБ. Активным движком станет GigaAM-v4.")
                                            .setPositiveButton("Удалить", (d, w) -> {
                                                com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.deleteModel(ctx);
                                                if (GboardVoiceSelectorSettings.ENGINE_TINYASR.equals(GboardVoiceSelectorSettings.getActiveEngine(ctx))) {
                                                    GboardVoiceSelectorSettings.setActiveEngine(ctx, GboardVoiceSelectorSettings.ENGINE_GIGAAM);
                                                    GboardVoiceSelectorSettings.setTinyAsrTwoPassEnabled(ctx, false);
                                                }
                                                Toast.makeText(ctx, "Файлы TinyASR удалены", Toast.LENGTH_SHORT).show();
                                                renderCurrentScreenSafely();
                                            })
                                            .setNegativeButton("Отмена", null)
                                            .show();
                                    android.widget.Button pos = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
                                    if (pos != null) pos.setTextColor(0xFFEF4444);
                                }));
                    }
                    if (ruPunctReady) {
                        delRows.add(new GboardPatchesSettingsContract.CommandRow(
                                "Удалить файлы RuPunct ONNX",
                                "Освободит ~31 МБ на диске.",
                                true,
                                () -> {
                                    AlertDialog dlg = new AlertDialog.Builder(ctx)
                                            .setTitle("Удалить RuPunct ONNX?")
                                            .setMessage("Освободит ~31 МБ на диске. Словарь и базовый пост-фильтр продолжат работать.")
                                            .setPositiveButton("Удалить", (d, w) -> {
                                                com.akshaykadam.pixelboard.extension.govorun.ReikoRuPunctManager.deleteModel(ctx);
                                                Toast.makeText(ctx, "Файлы RuPunct удалены", Toast.LENGTH_SHORT).show();
                                                renderCurrentScreenSafely();
                                            })
                                            .setNegativeButton("Отмена", null)
                                            .show();
                                    android.widget.Button pos = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
                                    if (pos != null) pos.setTextColor(0xFFEF4444);
                                }));
                    }
                    if (gtcrnReady || dpdfReady) {
                        delRows.add(new GboardPatchesSettingsContract.CommandRow(
                                "Удалить файлы нейро-шумодава",
                                "Удалит GTCRN / DPDFNet и автоматически выключит нейро-шумодав.",
                                true,
                                () -> {
                                    AlertDialog dlg = new AlertDialog.Builder(ctx)
                                            .setTitle("Удалить нейро-шумодав?")
                                            .setMessage("Файлы GTCRN и DPDFNet будут удалены, а тумблер нейро-шумодава выключится.")
                                            .setPositiveButton("Удалить", (d, w) -> {
                                                com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.deleteAllModels(ctx);
                                                Toast.makeText(ctx, "Файлы нейро-шумодава удалены", Toast.LENGTH_SHORT).show();
                                                renderCurrentScreenSafely();
                                            })
                                            .setNegativeButton("Отмена", null)
                                            .show();
                                    android.widget.Button pos = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
                                    if (pos != null) pos.setTextColor(0xFFEF4444);
                                }));
                    }
                    if (!delRows.isEmpty()) {
                        secs.add(new GboardPatchesSettingsContract.Section("Очистка хранилища", delRows));
                    }

                    return new GboardPatchesSettingsContract.Screen(
                            "Файлы моделей",
                            null, null, null, Collections.emptyList(), secs,
                            GboardPatchesSettingsContract.RefreshPolicy.none(),
                            GboardPatchesSettingsContract.PanelStyle.FLAT);
                }));
    }

    private String reikoDictSearchQuery = "";

    private void saveUnifiedDictRaw(Context ctx, String raw) {
        GboardVoiceSelectorSettings.setCustomDict(ctx, raw);
        GboardVoiceSelectorSettings.setGigaAmHotwords(ctx, raw);
        ReikoGigaAmManager.syncHotwordsFile(ctx, raw);
    }

    private void openReikoDictionarySubmenu(final Context fallbackCtx, final Runnable openRawEditorFallback) {
        reikoDictSearchQuery = "";
        openFeature(new ReikoSubmenuFeature(
                "Словарь диктовки",
                "Поиск, добавление и безопасное редактирование правил",
                host -> {
                    final Context ctx = host != null && host.getContext() != null ? host.getContext() : fallbackCtx;
                    String rawCur = GboardVoiceSelectorSettings.getCustomDict(ctx);
                    if (rawCur == null || rawCur.trim().isEmpty()) {
                        rawCur = com.akshaykadam.pixelboard.extension.govorun.ReikoTextCorrector.DEFAULT_CUSTOM_DICT;
                    }
                    final String[] allLines = rawCur.replace("\r", "\n").split("\n", -1);
                    final List<Integer> entryLineIndices = new ArrayList<Integer>();
                    int replaceCount = 0;
                    int hotwordCount = 0;
                    for (int i = 0; i < allLines.length; i++) {
                        String t = allLines[i].trim();
                        if (t.isEmpty() || t.startsWith("#")) continue;
                        entryLineIndices.add(i);
                        if (t.indexOf('=') > 0) replaceCount++;
                        else hotwordCount++;
                    }

                    List<GboardPatchesSettingsContract.StatusBlock> blocks = new ArrayList<GboardPatchesSettingsContract.StatusBlock>();
                    blocks.add(new GboardPatchesSettingsContract.StatusBlock(
                            "Словарь диктовки · " + entryLineIndices.size() + " записей",
                            "Автозамен: " + replaceCount + " · Отдельных терминов: " + hotwordCount
                                    + ". Листай свободно — клавиатура не выскочит. Нажми на запись для правки или удаления.",
                            GboardPatchesSettingsContract.StatusTone.INFO));

                    List<GboardPatchesSettingsContract.Row> ctrlRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                    ctrlRows.add(new GboardPatchesSettingsContract.ToggleRow(
                            "Применять словарь и пост-фильтр (0 мс)",
                            "Мгновенные автозамены после TinyASR, GigaAM и (если включено ниже) Говоруна 2 + hotwords для GigaAM-v4.",
                            true,
                            GboardVoiceSelectorSettings.isPostFilterEnabled(ctx),
                            checked -> {
                                GboardVoiceSelectorSettings.setPostFilterEnabled(ctx, checked);
                                renderCurrentScreenSafely();
                            }));
                    ctrlRows.add(new GboardPatchesSettingsContract.ToggleRow(
                            "Постобработка для Говоруна 2 (0 мс)",
                            "Прогонять финальный текст Говоруна 2 через автозамены, автосписки и чистку пунктуации.",
                            GboardVoiceSelectorSettings.isPostFilterEnabled(ctx),
                            GboardVoiceSelectorSettings.isPostFilterForGovorunEnabled(ctx),
                            checked -> {
                                GboardVoiceSelectorSettings.setPostFilterForGovorunEnabled(ctx, checked);
                                renderCurrentScreenSafely();
                            }));
                    ctrlRows.add(new GboardPatchesSettingsContract.ToggleRow(
                            "Автосписки (1. / 2. / 3. и - )",
                            "Оформлять перечисления («первое… второе…», «1-е… 2-е…», «1) … 2) …», «список: …») построчно.",
                            GboardVoiceSelectorSettings.isPostFilterEnabled(ctx),
                            GboardVoiceSelectorSettings.isAutoListsEnabled(ctx),
                            checked -> {
                                GboardVoiceSelectorSettings.setAutoListsEnabled(ctx, checked);
                                renderCurrentScreenSafely();
                            }));
                    ctrlRows.add(new GboardPatchesSettingsContract.ToggleRow(
                            "Заглавные буквы после точек",
                            "Автоматически поднимать регистр после . ! ? (пропуская сокращения т. д., т. е., т. п.).",
                            GboardVoiceSelectorSettings.isPostFilterEnabled(ctx),
                            GboardVoiceSelectorSettings.isCapitalizeSentencesEnabled(ctx),
                            checked -> {
                                GboardVoiceSelectorSettings.setCapitalizeSentencesEnabled(ctx, checked);
                                renderCurrentScreenSafely();
                            }));
                    ctrlRows.add(new GboardPatchesSettingsContract.ActionRow(
                            "+ Добавить слово или замену",
                            "Добавить новое правило «исходное → замена» или термин.",
                            true,
                            () -> {
                                final float dd = ctx.getResources().getDisplayMetrics().density;
                                android.widget.LinearLayout box = new android.widget.LinearLayout(ctx);
                                box.setOrientation(android.widget.LinearLayout.VERTICAL);
                                int pH = Math.round(18f * dd);
                                box.setPadding(pH, Math.round(10f * dd), pH, Math.round(6f * dd));
                                final android.widget.EditText etSrc = new android.widget.EditText(ctx);
                                etSrc.setHint("Как слышится (или термин)");
                                etSrc.setSingleLine(true);
                                final android.widget.EditText etDst = new android.widget.EditText(ctx);
                                etDst.setHint("Замена (оставь пустым для hotword)");
                                etDst.setSingleLine(true);
                                box.addView(etSrc);
                                box.addView(etDst);
                                new AlertDialog.Builder(ctx)
                                        .setTitle("Новое правило словаря")
                                        .setView(box)
                                        .setPositiveButton("Добавить", (d, w) -> {
                                            String s = etSrc.getText() == null ? "" : etSrc.getText().toString().trim();
                                            String r = etDst.getText() == null ? "" : etDst.getText().toString().trim();
                                            if (s.isEmpty()) return;
                                            String line = r.isEmpty() ? s : (s + " = " + r);
                                            String cur = GboardVoiceSelectorSettings.getCustomDict(ctx);
                                            String next = (cur == null || cur.trim().isEmpty()) ? line : (cur.trim() + "\n" + line);
                                            saveUnifiedDictRaw(ctx, next);
                                            Toast.makeText(ctx, "Добавлено: " + line, Toast.LENGTH_SHORT).show();
                                            renderCurrentScreenSafely();
                                        })
                                        .setNegativeButton("Отмена", null)
                                        .show();
                            }));
                    final String q = reikoDictSearchQuery == null ? "" : reikoDictSearchQuery.trim();
                    ctrlRows.add(new GboardPatchesSettingsContract.ActionRow(
                            q.isEmpty() ? "Поиск по словарю" : ("Поиск: «" + q + "» (нажми чтобы изменить/сбросить)"),
                            q.isEmpty() ? "Быстро найти правило по исходному слову или замене." : "Оставь поле пустым, чтобы показать весь словарь.",
                            true,
                            () -> {
                                final android.widget.EditText etSearch = new android.widget.EditText(ctx);
                                etSearch.setSingleLine(true);
                                etSearch.setHint("Например: гига, gradle, репо…");
                                etSearch.setText(q);
                                new AlertDialog.Builder(ctx)
                                        .setTitle("Поиск по словарю")
                                        .setView(etSearch)
                                        .setPositiveButton("Найти", (d, w) -> {
                                            reikoDictSearchQuery = etSearch.getText() == null ? "" : etSearch.getText().toString().trim();
                                            renderCurrentScreenSafely();
                                        })
                                        .setNeutralButton("Сбросить", (d, w) -> {
                                            reikoDictSearchQuery = "";
                                            renderCurrentScreenSafely();
                                        })
                                        .setNegativeButton("Отмена", null)
                                        .show();
                            }));
                    if (openRawEditorFallback != null) {
                        ctrlRows.add(new GboardPatchesSettingsContract.ActionRow(
                                "Редактировать списком (текст)",
                                "Для массовой вставки или копирования всего словаря сразу.",
                                true,
                                openRawEditorFallback));
                    }

                    List<GboardPatchesSettingsContract.Row> dictRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                    String qLower = q.toLowerCase(java.util.Locale.ROOT);
                    for (final int lineIdx : entryLineIndices) {
                        final String rawLine = allLines[lineIdx].trim();
                        if (!qLower.isEmpty() && !rawLine.toLowerCase(java.util.Locale.ROOT).contains(qLower)) {
                            continue;
                        }
                        int eq = rawLine.indexOf('=');
                        final String left = eq > 0 ? rawLine.substring(0, eq).trim() : rawLine;
                        final String right = eq > 0 ? rawLine.substring(eq + 1).trim() : "";
                        String title = eq > 0 ? (left + "  →  " + right) : left;
                        String summary = eq > 0 ? "Автозамена (0 мс) · нажми для правки или удаления" : "Термин (hotword) · нажми для правки или удаления";
                        dictRows.add(new GboardPatchesSettingsContract.ActionRow(
                                title,
                                summary,
                                true,
                                () -> {
                                    final float dd = ctx.getResources().getDisplayMetrics().density;
                                    android.widget.LinearLayout box = new android.widget.LinearLayout(ctx);
                                    box.setOrientation(android.widget.LinearLayout.VERTICAL);
                                    int pH = Math.round(18f * dd);
                                    box.setPadding(pH, Math.round(10f * dd), pH, Math.round(6f * dd));
                                    final android.widget.EditText etSrc = new android.widget.EditText(ctx);
                                    etSrc.setHint("Как слышится (или термин)");
                                    etSrc.setSingleLine(true);
                                    etSrc.setText(left);
                                    final android.widget.EditText etDst = new android.widget.EditText(ctx);
                                    etDst.setHint("Замена (пусто для hotword)");
                                    etDst.setSingleLine(true);
                                    etDst.setText(right);
                                    box.addView(etSrc);
                                    box.addView(etDst);
                                    new AlertDialog.Builder(ctx)
                                            .setTitle("Редактировать правило")
                                            .setView(box)
                                            .setPositiveButton("Сохранить", (d, w) -> {
                                                String s = etSrc.getText() == null ? "" : etSrc.getText().toString().trim();
                                                String r = etDst.getText() == null ? "" : etDst.getText().toString().trim();
                                                if (s.isEmpty()) return;
                                                allLines[lineIdx] = r.isEmpty() ? s : (s + " = " + r);
                                                StringBuilder sb = new StringBuilder();
                                                for (int k = 0; k < allLines.length; k++) {
                                                    if (k > 0) sb.append('\n');
                                                    sb.append(allLines[k]);
                                                }
                                                saveUnifiedDictRaw(ctx, sb.toString());
                                                Toast.makeText(ctx, "Правило обновлено", Toast.LENGTH_SHORT).show();
                                                renderCurrentScreenSafely();
                                            })
                                            .setNeutralButton("Удалить", (d, w) -> {
                                                new AlertDialog.Builder(ctx)
                                                        .setTitle("Удалить правило?")
                                                        .setMessage("Удалить запись «" + title + "» из словаря?")
                                                        .setPositiveButton("Удалить", (d2, w2) -> {
                                                            StringBuilder sb = new StringBuilder();
                                                            for (int k = 0; k < allLines.length; k++) {
                                                                if (k == lineIdx) continue;
                                                                if (sb.length() > 0) sb.append('\n');
                                                                sb.append(allLines[k]);
                                                            }
                                                            saveUnifiedDictRaw(ctx, sb.toString());
                                                            Toast.makeText(ctx, "Правило удалено", Toast.LENGTH_SHORT).show();
                                                            renderCurrentScreenSafely();
                                                        })
                                                        .setNegativeButton("Отмена", null)
                                                        .show();
                                            })
                                            .setNegativeButton("Отмена", null)
                                            .show();
                                }));
                    }
                    if (dictRows.isEmpty()) {
                        dictRows.add(new GboardPatchesSettingsContract.ActionRow(
                                "Ничего не найдено",
                                "По запросу «" + q + "» записей нет. Нажми «Поиск по словарю» → «Сбросить».",
                                false,
                                () -> {}));
                    }

                    List<GboardPatchesSettingsContract.Section> secs = new ArrayList<GboardPatchesSettingsContract.Section>();
                    secs.add(new GboardPatchesSettingsContract.Section("Управление словарём", ctrlRows));
                    secs.add(new GboardPatchesSettingsContract.Section(
                            q.isEmpty() ? ("Записи словаря (" + dictRows.size() + ")") : ("Найдено (" + dictRows.size() + ")"),
                            dictRows));

                    return new GboardPatchesSettingsContract.Screen(
                            "Словарь диктовки",
                            null, null, null, blocks, secs,
                            GboardPatchesSettingsContract.RefreshPolicy.none(),
                            GboardPatchesSettingsContract.PanelStyle.FLAT);
                }));
    }

    private void openReikoLlmSubmenu(final Context fallbackCtx) {
        openFeature(new ReikoSubmenuFeature(
                "Локальная LLM и И✨",
                "Модели GGUF, HTTP-сервер, стиль и автоулучшение",
                host -> {
                    Context ctx = host != null && host.getContext() != null ? host.getContext() : fallbackCtx;
                    boolean llmOn = GboardVoiceSelectorSettings.isLocalLlmEnabled(ctx);
                    String endpoint = GboardVoiceSelectorSettings.getLocalLlmEndpoint(ctx);
                    boolean isHttpMode = llmOn && endpoint != null && (endpoint.startsWith("http://") || endpoint.startsWith("https://"));
                    boolean isLocalMode = llmOn && !isHttpMode;
                    boolean hasRuntime = ReikoLocalLlmEngine.isNativeLlamaRuntimeAvailable();
                    String curModel = GboardVoiceSelectorSettings.getLocalLlmModel(ctx);
                    boolean activeDownloaded = ReikoLocalLlmEngine.isModelDownloaded(ctx);

                    List<GboardPatchesSettingsContract.StatusBlock> blocks = new ArrayList<GboardPatchesSettingsContract.StatusBlock>();
                    boolean warn = isLocalMode && (!hasRuntime || !activeDownloaded);
                    String statusBody = ReikoLocalLlmEngine.getStatusSummary(ctx);
                    if (isLocalMode && !hasRuntime) {
                        statusBody += "\n⚠ В этот APK не встроен нативный llama.cpp runtime — локальные .gguf файлы без внешнего HTTP-сервера (Ollama / llama-server) не запустятся, вместо них сработают правила 0 мс.";
                    }
                    blocks.add(new GboardPatchesSettingsContract.StatusBlock(
                            "Статус ИИ-улучшения",
                            statusBody,
                            warn ? GboardPatchesSettingsContract.StatusTone.WARNING : GboardPatchesSettingsContract.StatusTone.INFO));

                    List<GboardPatchesSettingsContract.Row> modeRowsSub = new ArrayList<GboardPatchesSettingsContract.Row>();
                    modeRowsSub.add(new GboardPatchesSettingsContract.ToggleRow(
                            "Выключено (только мгновенные правила 0 мс)",
                            "Нейросеть не запускается. Автоулучшение длинных диктовок отключено. Кнопка И✨ по выделению чистит повторы и слова-паразиты правилами за 0 мс.",
                            true,
                            !llmOn,
                            checked -> {
                                if (checked) {
                                    GboardVoiceSelectorSettings.setLocalLlmEnabled(ctx, false);
                                    ReikoLocalLlmEngine.unloadAsync("toggle_off");
                                    renderCurrentScreenSafely();
                                }
                            }));
                    modeRowsSub.add(new GboardPatchesSettingsContract.ToggleRow(
                            "Локальная GGUF-модель (офлайн)",
                            "Работает в связке с GigaAM-v4 / TinyASR и кнопкой И✨. Требует встроенный llama.cpp runtime и скачанный файл .gguf ниже.",
                            true,
                            isLocalMode,
                            checked -> {
                                if (checked) {
                                    showHeavyLlmWarningDialog(ctx, () -> {
                                        GboardVoiceSelectorSettings.setLocalLlmEndpoint(ctx, "");
                                        GboardVoiceSelectorSettings.setLocalLlmEnabled(ctx, true);
                                    });
                                } else {
                                    GboardVoiceSelectorSettings.setLocalLlmEnabled(ctx, false);
                                    ReikoLocalLlmEngine.unloadAsync("toggle_off");
                                    renderCurrentScreenSafely();
                                }
                            }));
                    modeRowsSub.add(new GboardPatchesSettingsContract.ToggleRow(
                            "Внешний HTTP-сервер (Ollama / llama-server)",
                            (isHttpMode ? ("URL: " + endpoint + " · ") : "") + "OpenAI-совместимый /v1/chat/completions в локальной сети или на ПК. Не требует встроенного llama.cpp и скачивания GGUF на телефон.",
                            true,
                            isHttpMode,
                            checked -> {
                                if (checked) {
                                    showHttpEndpointInputDialog(ctx);
                                }
                            }));
                    if (isHttpMode) {
                        modeRowsSub.add(new GboardPatchesSettingsContract.CommandRow(
                                "Изменить URL HTTP-сервера",
                                endpoint,
                                true,
                                () -> showHttpEndpointInputDialog(ctx)));
                    }

                    List<GboardPatchesSettingsContract.Row> modelRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                    if (hasRuntime) {
                        String curLlmBackend = GboardVoiceSelectorSettings.getLocalLlmBackend(ctx);
                        boolean isLlmVulkan = GboardVoiceSelectorSettings.LLM_BACKEND_VULKAN.equals(curLlmBackend);
                        boolean gpuBlacklisted = GboardVoiceSelectorSettings.isLlmGpuBlacklisted(ctx);
                        String backendValueLabel = isLlmVulkan
                                ? (gpuBlacklisted ? "CPU (автооткат после сбоя GPU)" : "GPU Adreno (Vulkan)")
                                : "CPU (запасной)";
                        modelRows.add(new GboardPatchesSettingsContract.SelectorRow(
                                "Ускоритель LLM",
                                isLocalMode
                                        ? "Adreno GPU (Vulkan) — быстрее и меньше нагрузка на CPU. При сбое сам откатится на CPU."
                                        : "Неактивно: включи режим «Локальная GGUF-модель» выше.",
                                backendValueLabel,
                                isLocalMode,
                                () -> showChoiceDialog(
                                        "Ускоритель локальной LLM",
                                        new String[] {
                                                "GPU Adreno (Vulkan, по умолчанию)",
                                                "CPU (запасной режим)"
                                        },
                                        new String[] {
                                                GboardVoiceSelectorSettings.LLM_BACKEND_VULKAN,
                                                GboardVoiceSelectorSettings.LLM_BACKEND_CPU
                                        },
                                        curLlmBackend,
                                        null,
                                        null,
                                        val -> {
                                            if (!val.equals(curLlmBackend) || GboardVoiceSelectorSettings.isLlmGpuBlacklisted(ctx)) {
                                                GboardVoiceSelectorSettings.setLocalLlmBackend(ctx, val);
                                                GboardVoiceSelectorSettings.setLlmGpuBlacklisted(ctx, false);
                                                GboardVoiceSelectorSettings.setLlmGpuInitGuard(ctx, false);
                                                ReikoLocalLlmEngine.unloadAsync("backend_switch");
                                                Toast.makeText(ctx,
                                                        GboardVoiceSelectorSettings.LLM_BACKEND_VULKAN.equals(val)
                                                                ? "LLM: GPU Adreno (Vulkan, с автооткатом на CPU)"
                                                                : "LLM: CPU (запасной режим)",
                                                        Toast.LENGTH_SHORT).show();
                                                renderCurrentScreenSafely();
                                            }
                                        })));
                        String[][] mDefs = new String[][] {
                                { "qwen35_08b_unimerge", "Uni-Merge-Qwen3.5-0.8B Q4_K_M (~582 МБ)", "Сверхкомпактная универсальная модель (Apache-2.0, 16-в-1). Минимум RAM и быстрый старт." },
                                { "qwen3_1_7b", "Qwen3-1.7B Q4_0 (~1.06 ГБ)", "Оптимальный баланс скорости и качества русской правки. Работает с кнопкой И✨, оговорками и автоулучшением." },
                                { "qwen35_2b", "Qwen3.5-2B Q4_0 (~1.21 ГБ)", "Лучшая русская морфология, стиль и пунктуация. Требует больше RAM (~1.6 ГБ)." },
                                { "gemma3_1b", "Gemma 3 1B Q4 (~806 МБ)", "Компактная модель с умеренным расходом оперативной памяти." }
                        };
                        for (final String[] md : mDefs) {
                            final String mid = md[0];
                            boolean selected = mid.equals(curModel);
                            java.io.File mf = ReikoLocalLlmEngine.getModelFile(ctx, mid);
                            boolean dl = mf.exists() && mf.length() > 100L * 1024L * 1024L;
                            String badge = dl ? (" [скачана · " + (mf.length() / (1024L * 1024L)) + " МБ]") : " [не скачана]";
                            modelRows.add(new GboardPatchesSettingsContract.ToggleRow(
                                    md[1] + badge,
                                    md[2],
                                    isLocalMode,
                                    isLocalMode && selected,
                                    checked -> {
                                        if (checked) {
                                            GboardVoiceSelectorSettings.setLocalLlmModel(ctx, mid);
                                            ReikoLocalLlmEngine.unloadAsync("model_switch");
                                            renderCurrentScreenSafely();
                                        }
                                    }));
                        }
                        boolean llmDownloadingNow = ReikoLocalLlmEngine.isDownloading();
                        int llmDlPct = ReikoLocalLlmEngine.getDownloadProgressPct();
                        modelRows.add(new GboardPatchesSettingsContract.CommandRow(
                                activeDownloaded
                                        ? "Активная модель уже на диске ✓"
                                        : (llmDownloadingNow
                                                ? ("Загрузка GGUF: " + llmDlPct + "%…")
                                                : ("Скачать выбранную GGUF-модель (" + ReikoLocalLlmEngine.describeModel(curModel) + ")")),
                                llmDownloadingNow
                                        ? "Дождись окончания текущей загрузки (прогресс обновляется прямо здесь)."
                                        : (isLocalMode
                                                ? "Разовая загрузка с HuggingFace (нативный llama.cpp готов ✓)."
                                                : "Сначала выбери режим «Локальная GGUF-модель» выше."),
                                isLocalMode && !activeDownloaded && !llmDownloadingNow,
                                () -> {
                                    Toast.makeText(ctx, "Загрузка " + ReikoLocalLlmEngine.describeModel(curModel) + "…", Toast.LENGTH_SHORT).show();
                                    ReikoLocalLlmEngine.downloadActiveModelAsync(ctx, new ReikoLocalLlmEngine.DownloadListener() {
                                        int lastUiPct = -1;
                                        @Override public void onProgress(int pct, long doneMb, long totalMb) {
                                            if (pct == 100 || pct - lastUiPct >= 5) {
                                                lastUiPct = pct;
                                                renderCurrentScreenSafely();
                                            }
                                        }
                                        @Override public void onComplete(java.io.File modelFile) {
                                            Toast.makeText(ctx, "Модель LLM готова ✓", Toast.LENGTH_LONG).show();
                                            renderCurrentScreenSafely();
                                        }
                                        @Override public void onError(String message) {
                                            Toast.makeText(ctx, "Ошибка загрузки: " + message, Toast.LENGTH_LONG).show();
                                            renderCurrentScreenSafely();
                                        }
                                    });
                                }));
                        if (llmDownloadingNow) {
                            modelRows.add(new GboardPatchesSettingsContract.CommandRow(
                                    "Отменить загрузку GGUF",
                                    "Остановить скачивание и удалить временный файл .part.",
                                    true,
                                    () -> {
                                        ReikoLocalLlmEngine.cancelDownload();
                                        Toast.makeText(ctx, "Отменяю загрузку GGUF…", Toast.LENGTH_SHORT).show();
                                        renderCurrentScreenSafely();
                                    }));
                        }
                    } else {
                        modelRows.add(new GboardPatchesSettingsContract.ActionRow(
                                "Нативный llama.cpp runtime недоступен",
                                "В этом APK нет llama.cpp ради 120 FPS и экономии RAM. В каталог добавлена Uni-Merge-Qwen3.5-0.8B (~582 МБ, для ветки LLM_TEST или внешнего HTTP-сервера).",
                                false,
                                () -> {}));
                    }
                    java.util.List<String> dlList = ReikoLocalLlmEngine.listDownloadedModelIds(ctx);
                    if (!dlList.isEmpty()) {
                        modelRows.add(new GboardPatchesSettingsContract.CommandRow(
                                "Удалить скачанные GGUF-модели (" + dlList.size() + ")",
                                "Освободить место во внутренней памяти телефона.",
                                true,
                                () -> new AlertDialog.Builder(ctx)
                                        .setTitle("Удалить скачанные GGUF-модели?")
                                        .setMessage("Будут удалены " + dlList.size() + " файл(а) локальной LLM из памяти телефона.")
                                        .setPositiveButton("Удалить", (d, w) -> {
                                            for (String did : dlList) {
                                                ReikoLocalLlmEngine.deleteModelById(ctx, did);
                                            }
                                            Toast.makeText(ctx, "Скачанные GGUF-модели удалены", Toast.LENGTH_SHORT).show();
                                            renderCurrentScreenSafely();
                                        })
                                        .setNegativeButton("Отмена", null)
                                        .show()));
                    }

                    List<GboardPatchesSettingsContract.Row> autoRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                    autoRows.add(new GboardPatchesSettingsContract.ToggleRow(
                            "Автоулучшение длинных диктовок (60–10 000 симв.)",
                            "Работает только при включённой LLM (выше) в связке с GigaAM-v4 и TinyASR. Уважает режим пунктуации «Без точек».",
                            llmOn,
                            GboardVoiceSelectorSettings.isLlmAutoImproveEnabled(ctx),
                            checked -> {
                                GboardVoiceSelectorSettings.setLlmAutoImproveEnabled(ctx, checked);
                                renderCurrentScreenSafely();
                            }));
                    autoRows.add(new GboardPatchesSettingsContract.ToggleRow(
                            "Авто-исправление оговорок в диктовке",
                            "Срабатывает при готовой LLM на фразы «ой нет», «точнее», «вернее», «в смысле», «нет подожди» — вырезает оговорку и оставляет правильный вариант.",
                            llmOn,
                            GboardVoiceSelectorSettings.isLlmAutoSelfCorrectEnabled(ctx),
                            checked -> {
                                GboardVoiceSelectorSettings.setLlmAutoSelfCorrectEnabled(ctx, checked);
                                renderCurrentScreenSafely();
                            }));
                    boolean holdAi = GboardVoiceSelectorSettings.HOLD_BEHAVIOR_AI.equals(GboardVoiceSelectorSettings.getLlmHoldBehavior(ctx));
                    autoRows.add(new GboardPatchesSettingsContract.ToggleRow(
                            hasRuntime ? "Удержание микрофона включает ИИ-улучшение" : "Удержание микрофона включает правку правилами (0 мс)",
                            hasRuntime
                                    ? "Вкл — удерживаешь микрофон, диктуешь, отпускаешь → текст улучшается. Выкл — обычная диктовка."
                                    : "В tiny-сборке при удержании применяются мгновенные правила словаря и чистки оговорок (0 мс) без LLM.",
                            true,
                            holdAi,
                            checked -> {
                                GboardVoiceSelectorSettings.setLlmHoldBehavior(ctx,
                                        checked ? GboardVoiceSelectorSettings.HOLD_BEHAVIOR_AI : GboardVoiceSelectorSettings.HOLD_BEHAVIOR_DICTATE);
                                renderCurrentScreenSafely();
                            }));
                    autoRows.add(new GboardPatchesSettingsContract.ToggleRow(
                            "Вибро-предупреждение до лимита (2 мин)",
                            "Для TinyASR и GigaAM-v4: 3 мягких вибросигнала за 3-2-1 с до лимита 120 с (2 мин) при удержании микрофона.",
                            true,
                            GboardVoiceSelectorSettings.isHoldSmartVibrateWarnEnabled(ctx),
                            checked -> {
                                GboardVoiceSelectorSettings.setHoldSmartVibrateWarnEnabled(ctx, checked);
                                renderCurrentScreenSafely();
                            }));
                    String curStyle = GboardVoiceSelectorSettings.getLlmDefaultStyle(ctx);
                    String styleLabel = GboardVoiceSelectorSettings.LLM_STYLE_LIGHT.equals(curStyle) ? "Лёгкая правка"
                            : (GboardVoiceSelectorSettings.LLM_STYLE_SHORTER.equals(curStyle) ? "Короче" : "Связно");
                    autoRows.add(new GboardPatchesSettingsContract.ActionRow(
                            "Стиль улучшения по умолчанию: " + styleLabel,
                            "Применяется при автоулучшении, удержании микрофона и быстром нажатии на И✨.",
                            true,
                            () -> showChoiceDialog(
                                    "Стиль улучшения текста",
                                    new String[] { "Связно (чистый живой текст)", "Лёгкая правка (минимум изменений)", "Короче (сжато по сути)" },
                                    new String[] { GboardVoiceSelectorSettings.LLM_STYLE_COHERENT, GboardVoiceSelectorSettings.LLM_STYLE_LIGHT, GboardVoiceSelectorSettings.LLM_STYLE_SHORTER },
                                    curStyle, null, null,
                                    sel -> {
                                        GboardVoiceSelectorSettings.setLlmDefaultStyle(ctx, sel);
                                        renderCurrentScreenSafely();
                                    })));
                    String curUi = GboardVoiceSelectorSettings.getAiSelectionUiMode(ctx);
                    autoRows.add(new GboardPatchesSettingsContract.ActionRow(
                            "Кнопка при выделении текста: " + GboardVoiceSelectorSettings.describeAiSelectionUiMode(curUi),
                            "Скрыта в покое · появляется при выделении текста.",
                            true,
                            () -> showChoiceDialog(
                                    "Вид панели при выделении",
                                    new String[] {
                                            "Вертикальная капсула справа 48 dp (по умолч.)",
                                            "Плавающая «птичка» над клавиатурой",
                                            "Панель на тулбаре клавиатуры"
                                    },
                                    new String[] {
                                            GboardVoiceSelectorSettings.AI_SEL_UI_VERTICAL_RAIL,
                                            GboardVoiceSelectorSettings.AI_SEL_UI_BIRD,
                                            GboardVoiceSelectorSettings.AI_SEL_UI_TOOLBAR
                                    },
                                    curUi, null, null,
                                    sel -> {
                                        GboardVoiceSelectorSettings.setAiSelectionUiMode(ctx, sel);
                                        renderCurrentScreenSafely();
                                    })));
                    boolean birdLockedLlm = GboardVoiceSelectorSettings.isAiBirdLocked(ctx);
                    autoRows.add(new GboardPatchesSettingsContract.ActionRow(
                            "Позиция «птички» И✦: " + (birdLockedLlm ? "Зафиксирована 🔒" : "Подвижная 🔓"),
                            "Нажми, чтобы переключить фиксацию или сбросить координаты.",
                            true,
                            () -> {
                                GboardVoiceSelectorSettings.setAiBirdLocked(ctx, !birdLockedLlm);
                                renderCurrentScreenSafely();
                            }));
                    int curUnload = GboardVoiceSelectorSettings.getModelIdleUnloadMin(ctx);
                    autoRows.add(new GboardPatchesSettingsContract.ActionRow(
                            "Выгрузка моделей из RAM: " + GboardVoiceSelectorSettings.describeModelIdleUnload(curUnload),
                            "Через сколько минут простоя выгружать GigaAM-v4 и локальную LLM из оперативной памяти.",
                            true,
                            () -> showChoiceDialog(
                                    "Выгрузка моделей из памяти",
                                    new String[] { "Никогда", "Через 2 мин", "Через 5 мин (по умолч.)", "Через 10 мин", "Через 15 мин", "Через 25 мин", "Через 60 мин" },
                                    new String[] { "0", "2", "5", "10", "15", "25", "60" },
                                    String.valueOf(curUnload), null, null,
                                    sel -> {
                                        try { GboardVoiceSelectorSettings.setModelIdleUnloadMin(ctx, Integer.parseInt(sel)); } catch (Throwable ignored) {}
                                        renderCurrentScreenSafely();
                                    })));

                    List<GboardPatchesSettingsContract.Section> secs = new ArrayList<GboardPatchesSettingsContract.Section>();
                    secs.add(new GboardPatchesSettingsContract.Section("Режим ИИ-улучшения", modeRowsSub));
                    secs.add(new GboardPatchesSettingsContract.Section("Модели GGUF (тумблеры выбора)", modelRows));
                    secs.add(new GboardPatchesSettingsContract.Section("Автоматизация, стиль и кнопка И✨", autoRows));
                    return new GboardPatchesSettingsContract.Screen(
                            "Локальная LLM и И✨",
                            null, null, null, blocks, secs,
                            GboardPatchesSettingsContract.RefreshPolicy.none(),
                            GboardPatchesSettingsContract.PanelStyle.FLAT);
                }));
    }

    private void showHttpEndpointInputDialog(final Context ctx) {
        final android.widget.EditText et = new android.widget.EditText(ctx);
        et.setHint("http://192.168.1.10:11434/v1/chat/completions");
        et.setText(GboardVoiceSelectorSettings.getLocalLlmEndpoint(ctx));
        et.setSingleLine(true);
        new android.app.AlertDialog.Builder(this)
                .setTitle("URL HTTP-сервера LLM")
                .setMessage("Укажи OpenAI-совместимый адрес (Ollama / llama-server).")
                .setView(et)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String u = et.getText() == null ? "" : et.getText().toString().trim();
                    GboardVoiceSelectorSettings.setLocalLlmEndpoint(ctx, u);
                    if (u.isEmpty()) { GboardVoiceSelectorSettings.setLocalLlmEnabled(ctx, false); } else { showHeavyLlmWarningDialog(ctx, () -> GboardVoiceSelectorSettings.setLocalLlmEnabled(ctx, true)); }
                    renderCurrentScreenSafely();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    // 29.34: Live row caches rebuilt on every submenu render (fixes frozen switches in submenus)
    private List<GboardPatchesSettingsContract.Row> liveEngineVoiceRows = new ArrayList<GboardPatchesSettingsContract.Row>();
    private List<GboardPatchesSettingsContract.Row> liveSoundHeadsetRows = new ArrayList<GboardPatchesSettingsContract.Row>();
    private List<GboardPatchesSettingsContract.Row> liveSvGroupRows = new ArrayList<GboardPatchesSettingsContract.Row>();
    private List<GboardPatchesSettingsContract.Row> liveCloudGroupRows = new ArrayList<GboardPatchesSettingsContract.Row>();
    private List<GboardPatchesSettingsContract.Row> liveDraftDiagRows = new ArrayList<GboardPatchesSettingsContract.Row>();
    private List<GboardPatchesSettingsContract.Row> liveRamblerRows = new ArrayList<GboardPatchesSettingsContract.Row>();
    private List<GboardPatchesSettingsContract.Row> liveAfterDictationRows = new ArrayList<GboardPatchesSettingsContract.Row>();

    private void showHeavyLlmWarningDialog(final Context ctx, final Runnable onConfirm) {
        postToDecorView(() -> {
            new AlertDialog.Builder(ctx)
                    .setTitle("Включить локальную LLM?")
                    .setMessage("Локальная нейросеть загружается по требованию (кнопка И✨ и оговорки) и выгружается после простоя.\n\n• Uni-Merge-Qwen3.5-0.8B (~582 МБ) на GPU Adreno (Vulkan) — самый лёгкий и быстрый вариант.\n• Модели 1.7B–2B требуют больше RAM и времени.\n\nПри ошибках драйвера GPU движок автоматически переключится на CPU.")
                    .setPositiveButton("Включить", (d, w) -> {
                        if (onConfirm != null) onConfirm.run();
                        renderCurrentScreenSafely();
                    })
                    .setNegativeButton("Отмена", (d, w) -> renderCurrentScreenSafely())
                    .setOnCancelListener(d -> renderCurrentScreenSafely())
                    .show();
        });
    }

    private void openReikoPipelineSubmenu(
            final Context fallbackCtx,
            final List<GboardPatchesSettingsContract.Row> engineVoiceRows,
            final List<GboardPatchesSettingsContract.Row> draftDiagRows) {
        openFeature(new ReikoSubmenuFeature(
                "Конвейер и словарь",
                "Обработка речи, пунктуация и параметры движков",
                host -> {
                    Context ctx = host != null && host.getContext() != null ? host.getContext() : fallbackCtx;
                    String activeEng = GboardVoiceSelectorSettings.getActiveEngine(ctx);
                    boolean isTiny = GboardVoiceSelectorSettings.ENGINE_TINYASR.equals(activeEng);
                    boolean isGov = GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(activeEng);

                    List<GboardPatchesSettingsContract.StatusBlock> blocks = new ArrayList<GboardPatchesSettingsContract.StatusBlock>();
                    String pipeTinyName = com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.isRuItInstalled(ctx)
                            ? "TinyASR-RU-IT" : "TinyASR";
                    String pipeActiveLabel = isGov ? "сейчас Говорун" : (isTiny ? ("сейчас " + pipeTinyName) : "сейчас GigaAM-v4");
                    blocks.add(new GboardPatchesSettingsContract.StatusBlock(
                            "Схема работы конвейера (" + pipeActiveLabel + ")",
                            "1. Микрофон → 2. Шумодав (только при MIC) → 3. Движок речи → 4. Пост-фильтр и словарь → 5. Пунктуация → 6. Локальная LLM (если включена).\nПункты ниже разделены на общие и специфичные только для GigaAM-v4.",
                            GboardPatchesSettingsContract.StatusTone.INFO));

                    List<GboardPatchesSettingsContract.Row> commonRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                    boolean rpReadyPipe = com.akshaykadam.pixelboard.extension.govorun.ReikoRuPunctManager.isModelReady(ctx);
                    boolean rpOnPipe = GboardVoiceSelectorSettings.isRuPunctEnabled(ctx);
                    if (rpReadyPipe) {
                        commonRows.add(new GboardPatchesSettingsContract.ToggleRow(
                                "Нейропунктуация RuPunct (29 МБ, ~30 мс)",
                                "По умолчанию выкл (TinyASR-RU-IT и GigaAM-v4 сами ставят знаки).",
                                true,
                                rpOnPipe,
                                next -> {
                                    GboardVoiceSelectorSettings.setRuPunctEnabled(ctx, next);
                                    Toast.makeText(ctx, next ? "Нейропунктуация RuPunct включена ✓" : "Нейропунктуация RuPunct выключена", Toast.LENGTH_SHORT).show();
                                    renderCurrentScreenSafely();
                                }));
                    } else {
                        commonRows.add(new GboardPatchesSettingsContract.CommandRow(
                                "Скачать RuPunct (~29 МБ)",
                                "Опциональная модель пунктуации (выкл по умолчанию).",
                                true,
                                () -> ReikoVoiceRouter.triggerRuPunctDownload(ctx, this::renderCurrentScreenSafely)));
                    }
                    final String curDenModel = GboardVoiceSelectorSettings.getNeuralDenoiserModel(ctx);
                    final boolean denActiveReady = com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.isModelReady(ctx, curDenModel);
                    final boolean denOnPipe = GboardVoiceSelectorSettings.isNeuralDenoiserEnabled(ctx);
                    if (denActiveReady) {
                        commonRows.add(new GboardPatchesSettingsContract.ToggleRow(
                                "Нейро-шумодав (" + com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.getDisplayName(curDenModel) + ")",
                                "Очищает речь от шума улицы/ветра до распознавания (авто-откат при сбое).",
                                true,
                                denOnPipe,
                                next -> {
                                    GboardVoiceSelectorSettings.setNeuralDenoiserEnabled(ctx, next);
                                    com.akshaykadam.pixelboard.extension.govorun.ReikoNeuralDenoiser.resetSessionFailure();
                                    if (!next) {
                                        com.akshaykadam.pixelboard.extension.govorun.ReikoNeuralDenoiser.release();
                                    }
                                    Toast.makeText(ctx, next ? "Нейро-шумодав включён ✓" : "Нейро-шумодав выключен", Toast.LENGTH_SHORT).show();
                                    renderCurrentScreenSafely();
                                }));
                    } else {
                        commonRows.add(new GboardPatchesSettingsContract.CommandRow(
                                "Скачать шумодав " + com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.getDisplayName(curDenModel),
                                "Скачает выбранную модель нейро-шумодава и включит очистку речи.",
                                true,
                                () -> ReikoVoiceRouter.triggerDenoiserDownload(ctx, curDenModel, this::renderCurrentScreenSafely)));
                    }
                    commonRows.add(new GboardPatchesSettingsContract.SelectorRow(
                            "Модель нейро-шумодава",
                            "GTCRN (~0.5 МБ) — лёгкий для улицы; DPDFNet (~8.8 МБ) — агрессивный для метро/кафе (в тишине может тишить голос).",
                            com.akshaykadam.pixelboard.extension.govorun.ReikoDenoiserManager.getDisplayName(curDenModel)
                                    + (denActiveReady ? " · готова ✓" : " · не скачана"),
                            true,
                            () -> showChoiceDialog(
                                    "Модель нейро-шумодава",
                                    new String[] {
                                            "GTCRN (~0.5 МБ, лёгкий)",
                                            "DPDFNet (~8.8 МБ, сильный — только для шума)"
                                    },
                                    new String[] {
                                            GboardVoiceSelectorSettings.DENOISER_GTCRN,
                                            GboardVoiceSelectorSettings.DENOISER_DPDFNET
                                    },
                                    curDenModel,
                                    null,
                                    null,
                                    val -> {
                                        GboardVoiceSelectorSettings.setNeuralDenoiserModel(ctx, val);
                                        com.akshaykadam.pixelboard.extension.govorun.ReikoNeuralDenoiser.resetSessionFailure();
                                        com.akshaykadam.pixelboard.extension.govorun.ReikoNeuralDenoiser.release();
                                        renderCurrentScreenSafely();
                                    })));
                    List<GboardPatchesSettingsContract.Row> gigaOnlyRows = new ArrayList<GboardPatchesSettingsContract.Row>();

                    buildRootScreen();
                    List<GboardPatchesSettingsContract.Row> freshEngineRows = liveEngineVoiceRows;
                    List<GboardPatchesSettingsContract.Row> freshDraftRows = liveDraftDiagRows;
                    for (GboardPatchesSettingsContract.Row r : freshEngineRows) {
                        String t = r.getTitle() == null ? "" : r.getTitle().toString();
                        // Skip LLM rows (they now live cleanly in openReikoLlmSubmenu) and duplicate Silero download
                        if (t.contains("LLM") || t.contains("оговорок") || t.contains("Silero VAD (~629")) continue;
                        if (t.contains("Пауза после речи") || t.contains("Декодер GigaAM") || t.contains("Noise Gate")) {
                            gigaOnlyRows.add(r);
                        } else {
                            commonRows.add(r);
                        }
                    }
                    if (freshDraftRows.size() > 1) {
                        gigaOnlyRows.add(freshDraftRows.get(1)); // Калибровка микрофона (15 с) — GigaAM-only
                    }

                    List<GboardPatchesSettingsContract.Section> secs = new ArrayList<GboardPatchesSettingsContract.Section>();
                    secs.add(new GboardPatchesSettingsContract.Section("Работает со всеми движками (TinyASR + GigaAM-v4)", commonRows));
                    secs.add(new GboardPatchesSettingsContract.Section("Только для GigaAM-v4 (на TinyASR не влияют)", gigaOnlyRows));
                    return new GboardPatchesSettingsContract.Screen(
                            "Конвейер и словарь",
                            null, null, null, blocks, secs,
                            GboardPatchesSettingsContract.RefreshPolicy.none(),
                            GboardPatchesSettingsContract.PanelStyle.FLAT);
                }));
    }

    private void openReikoStorageSubmenu(final Context fallbackCtx) {
        openFeature(new ReikoSubmenuFeature(
                "Хранилище и очистка",
                "Сколько занимают модели и кэш клавиатуры",
                host -> {
                    Context ctx = host != null && host.getContext() != null ? host.getContext() : fallbackCtx;
                    com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.StorageReport r =
                            com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.scan(ctx);

                    String breakdown =
                            "Всего в данных клавиатуры: " + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.getTotalTrackedBytes()) + "\n"
                            + "• TinyASR (активный): " + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.tinyAsrBytes) + "\n"
                            + "• RuPunct ONNX (пунктуация): " + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.ruPunctBytes) + "\n"
                            + "• GigaAM-v4 (тяжёлый ASR): " + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.gigaAmBytes) + "\n"
                            + "• 3D-Speaker (отпечаток): " + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.speakerSvBytes) + "\n"
                            + "• Старые LLM / GGUF: " + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.llmBytes) + "\n"
                            + "• Хвосты/старые модели: " + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.legacyModelsBytes) + "\n"
                            + "• Аудио-отладка и логи: " + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.debugLogsBytes) + "\n"
                            + "• Кэш клавиатуры: " + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.cacheBytes);

                    List<GboardPatchesSettingsContract.StatusBlock> blocks = new ArrayList<GboardPatchesSettingsContract.StatusBlock>();
                    blocks.add(new GboardPatchesSettingsContract.StatusBlock(
                            "Разбор хранилища",
                            breakdown,
                            GboardPatchesSettingsContract.StatusTone.INFO));

                    List<GboardPatchesSettingsContract.Row> quickRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                    quickRows.add(new GboardPatchesSettingsContract.CommandRow(
                            "Очистить старый хлам и кэш (~"
                                    + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.getSafeJunkBytes()) + ")",
                            "Безопасно удалит старые GGUF/LLM, хвосты .part/.tmp, аудио-отладку и кэш Gboard. Настройки, словарь, TinyASR, RuPunct и GigaAM останутся.",
                            true,
                            () -> {
                                Toast.makeText(ctx, "Очищаю кэш и старый хлам…", Toast.LENGTH_SHORT).show();
                                new Thread(() -> {
                                    long freed = com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.cleanSafeJunk(ctx);
                                    runOnUiThread(() -> {
                                        Toast.makeText(ctx, "Очищено: " + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(freed) + " ✓", Toast.LENGTH_LONG).show();
                                        renderCurrentScreenSafely();
                                    });
                                }, "ReikoStorageClean").start();
                            }));
                    quickRows.add(new GboardPatchesSettingsContract.CommandRow(
                            "Оставить только TinyASR + RuPunct (освободит ~"
                                    + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.getTinyOnlyReclaimBytes()) + ")",
                            "Удалит весь хлам, кэш, тяжёлую GigaAM-v4 (~248 МБ) и 3D-Speaker. Останется только лёгкая связка TinyASR + RuPunct (~64 МБ) и твой словарь.",
                            true,
                            () -> new AlertDialog.Builder(ctx)
                                    .setTitle("Оставить только TinyASR + RuPunct?")
                                    .setMessage("Будут удалены GigaAM-v4, 3D-Speaker, старые LLM-файлы, логи отладки и кэш (освободит ~"
                                            + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.getTinyOnlyReclaimBytes())
                                            + "). Твой словарь, настройки, TinyASR и RuPunct останутся.")
                                    .setPositiveButton("Очистить", (d, w) -> {
                                        Toast.makeText(ctx, "Очищаю тяжёлые модели и кэш…", Toast.LENGTH_SHORT).show();
                                        new Thread(() -> {
                                            long freed = com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.cleanToTinyOnly(ctx);
                                            runOnUiThread(() -> {
                                                Toast.makeText(ctx, "Освобождено: " + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(freed) + " ✓", Toast.LENGTH_LONG).show();
                                                renderCurrentScreenSafely();
                                            });
                                        }, "ReikoStorageCleanTiny").start();
                                    })
                                    .setNegativeButton("Отмена", null)
                                    .show()));

                    List<GboardPatchesSettingsContract.Row> itemRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                    if (r.gigaAmBytes > 0L) {
                        itemRows.add(new GboardPatchesSettingsContract.CommandRow(
                                "Удалить GigaAM-v4 (" + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.gigaAmBytes) + ")",
                                "Если пользуешься только TinyASR, GigaAM-v4 можно смело удалить (всегда можно скачать обратно).",
                                true,
                                () -> new Thread(() -> {
                                    long freed = com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.deleteGigaAm(ctx);
                                    runOnUiThread(() -> {
                                        Toast.makeText(ctx, "GigaAM-v4 удалена (-" + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(freed) + ")", Toast.LENGTH_SHORT).show();
                                        renderCurrentScreenSafely();
                                    });
                                }, "ReikoDelGiga").start()));
                    }
                    if (r.speakerSvBytes > 0L) {
                        itemRows.add(new GboardPatchesSettingsContract.CommandRow(
                                "Удалить 3D-Speaker (" + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.speakerSvBytes) + ")",
                                "Модель отпечатка голоса (используется только с GigaAM-v4).",
                                true,
                                () -> new Thread(() -> {
                                    long freed = com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.deleteSpeakerSv(ctx);
                                    runOnUiThread(() -> {
                                        Toast.makeText(ctx, "3D-Speaker удалён (-" + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(freed) + ")", Toast.LENGTH_SHORT).show();
                                        renderCurrentScreenSafely();
                                    });
                                }, "ReikoDelSv").start()));
                    }
                    if (r.llmBytes > 0L) {
                        itemRows.add(new GboardPatchesSettingsContract.CommandRow(
                                "Удалить старые LLM / GGUF (" + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(r.llmBytes) + ")",
                                "Остатки локальных LLM-моделей от прошлых сборок.",
                                true,
                                () -> new Thread(() -> {
                                    long freed = com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.deleteLlm(ctx);
                                    runOnUiThread(() -> {
                                        Toast.makeText(ctx, "LLM-файлы удалены (-" + com.akshaykadam.pixelboard.extension.govorun.ReikoStorageCleaner.fmtMb(freed) + ")", Toast.LENGTH_SHORT).show();
                                        renderCurrentScreenSafely();
                                    });
                                }, "ReikoDelLlm").start()));
                    }

                    List<GboardPatchesSettingsContract.Section> secs = new ArrayList<GboardPatchesSettingsContract.Section>();
                    secs.add(new GboardPatchesSettingsContract.Section("Быстрая очистка в 1 нажатие", quickRows));
                    if (!itemRows.isEmpty()) {
                        secs.add(new GboardPatchesSettingsContract.Section("Удалить по отдельности", itemRows));
                    }
                    return new GboardPatchesSettingsContract.Screen(
                            "Хранилище и очистка",
                            null, null, null, blocks, secs,
                            GboardPatchesSettingsContract.RefreshPolicy.none(),
                            GboardPatchesSettingsContract.PanelStyle.FLAT);
                }));
    }

    private void openReikoVoiceprintSubmenu(
            final Context fallbackCtx,
            final List<GboardPatchesSettingsContract.Row> svGroupRows) {
        openFeature(new ReikoSubmenuFeature(
                "Отпечаток голоса",
                "3D-Speaker · только для GigaAM-v4",
                host -> {
                    Context ctx = host != null && host.getContext() != null ? host.getContext() : fallbackCtx;
                    String svEngine = GboardVoiceSelectorSettings.getActiveEngine(ctx);
                    boolean isGigaActive = GboardVoiceSelectorSettings.ENGINE_GIGAAM.equals(svEngine);
                    String svEngineName = GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(svEngine) ? "Говорун" : "TinyASR";
                    List<GboardPatchesSettingsContract.StatusBlock> blocks = new ArrayList<GboardPatchesSettingsContract.StatusBlock>();
                    blocks.add(new GboardPatchesSettingsContract.StatusBlock(
                            "Связка с движком",
                            !isGigaActive
                                    ? ("Сейчас выбран " + svEngineName + " — отпечаток голоса 3D-Speaker работает только в связке с GigaAM-v4.")
                                    : "Работает в связке с GigaAM-v4: отбрасывает чужие голоса на фоне по записанным образцам твоего голоса.",
                            !isGigaActive ? GboardPatchesSettingsContract.StatusTone.WARNING : GboardPatchesSettingsContract.StatusTone.INFO));
                    List<GboardPatchesSettingsContract.Section> secs = new ArrayList<GboardPatchesSettingsContract.Section>();
                    buildRootScreen();
                    secs.add(new GboardPatchesSettingsContract.Section("Настройки 3D-Speaker", liveSvGroupRows));
                    return new GboardPatchesSettingsContract.Screen(
                            "Отпечаток голоса",
                            null, null, null, blocks, secs,
                            GboardPatchesSettingsContract.RefreshPolicy.none(),
                            GboardPatchesSettingsContract.PanelStyle.FLAT);
                }));
    }

    private void openReikoCloudSubmenu(
            final Context fallbackCtx,
            final List<GboardPatchesSettingsContract.Row> ramblerRows,
            final List<GboardPatchesSettingsContract.Row> cloudGroupRows) {
        openFeature(new ReikoSubmenuFeature(
                "Облачко и индикация",
                "Строки, живой текст, цвет и превью",
                host -> {
                    List<GboardPatchesSettingsContract.StatusBlock> blocks = new ArrayList<GboardPatchesSettingsContract.StatusBlock>();
                    Context ctx = host != null && host.getContext() != null ? host.getContext() : fallbackCtx;
                    blocks.add(new GboardPatchesSettingsContract.StatusBlock(
                            "Плавная лента (3/4 строки) и плотный фон",
                            "Облачко над клавиатурой и живой текст работают всегда, даже без Fluid Cloud.\nВ режиме ленты строки плавно прокручиваются вверх с мягким затуханием сверху на более плотном матовом фоне (80% по умолчанию).",
                            GboardPatchesSettingsContract.StatusTone.INFO));
                    List<GboardPatchesSettingsContract.Row> rows = new ArrayList<GboardPatchesSettingsContract.Row>();
                    buildRootScreen();
                    for (int ri = 2; ri < liveRamblerRows.size(); ri++) {
                        rows.add(liveRamblerRows.get(ri));
                    }
                    for (GboardPatchesSettingsContract.Row r : liveCloudGroupRows) {
                        String t = r.getTitle() == null ? "" : r.getTitle().toString();
                        if (t.contains("Вибро-предупреждение")) continue; // перенесено в подменю LLM
                        rows.add(r);
                    }
                    List<GboardPatchesSettingsContract.Section> secs = new ArrayList<GboardPatchesSettingsContract.Section>();
                    secs.add(new GboardPatchesSettingsContract.Section("Параметры облачка и системной капсулы", rows));
                    return new GboardPatchesSettingsContract.Screen(
                            "Облачко и индикация",
                            null, null, null, blocks, secs,
                            GboardPatchesSettingsContract.RefreshPolicy.none(),
                            GboardPatchesSettingsContract.PanelStyle.FLAT);
                }));
    }

    private void openReikoAudioAfterSubmenu(
            final Context fallbackCtx,
            final List<GboardPatchesSettingsContract.Row> soundHeadsetRows,
            final List<GboardPatchesSettingsContract.Row> afterDictationRows) {
        openFeature(new ReikoSubmenuFeature(
                "Звук и после диктовки",
                "Гарнитура, музыка, буфер и RAM",
                host -> {
                    List<GboardPatchesSettingsContract.StatusBlock> blocks = new ArrayList<GboardPatchesSettingsContract.StatusBlock>();
                    blocks.add(new GboardPatchesSettingsContract.StatusBlock(
                            "Общие для всех движков",
                            "Гарнитура (LE Audio / Bluetooth SCO), управление музыкой, хранение последней записи и пометка 🎙 работают одинаково с TinyASR и GigaAM-v4. Выгрузка из RAM относится к GigaAM-v4 и локальной LLM.",
                            GboardPatchesSettingsContract.StatusTone.INFO));
                    List<GboardPatchesSettingsContract.Section> secs = new ArrayList<GboardPatchesSettingsContract.Section>();
                    buildRootScreen();
                    secs.add(new GboardPatchesSettingsContract.Section("Звук и гарнитура", liveSoundHeadsetRows));
                    secs.add(new GboardPatchesSettingsContract.Section("После диктовки и память", liveAfterDictationRows));
                    return new GboardPatchesSettingsContract.Screen(
                            "Звук и после диктовки",
                            null, null, null, blocks, secs,
                            GboardPatchesSettingsContract.RefreshPolicy.none(),
                            GboardPatchesSettingsContract.PanelStyle.FLAT);
                }));
    }

    private GboardPatchesSettingsContract.Screen buildRootScreen() {
        Context context = this;
        SharedPreferences writingPrefs = GboardAiWritingToolsSettings.preferences(context);
        SharedPreferences voicePrefs = GboardAdvancedVoiceSettings.preferences(context);
        SharedPreferences patchesPrefs = GboardPatchesSettings.preferences(context);

        if (writingPrefs != null) {
            GboardAiWritingToolsSettings.ensureDefaults(writingPrefs);
            if (!writingPrefs.getBoolean("pref_defaults_migrated_v4", false)) {
                writingPrefs.edit()
                        .putBoolean(GboardAiWritingToolsSettings.PREF_KEY_ENABLED, true)
                        .putBoolean(GboardAiWritingToolsSettings.PREF_KEY_ALL_KEYBOARDS, true)
                        .putBoolean("pref_defaults_migrated_v4", true)
                        .apply();
            }
        }
        if (voicePrefs != null) {
            if (!voicePrefs.getBoolean("pref_defaults_migrated_v7_reiko_native_trackpad", false)) {
                GboardTrackpadRuntime.setSmoothTrackpadEnabled(context, false);
                voicePrefs.edit()
                        .putBoolean("pref_defaults_migrated_v7_reiko_native_trackpad", true)
                        .apply();
            }
            if (!voicePrefs.getBoolean("pref_defaults_migrated_v6_reiko_restore_rambler", false)) {
                voicePrefs.edit()
                        .putBoolean(GboardAdvancedVoiceSettings.PREF_KEY_ENABLED, true)
                        .putBoolean("pref_defaults_migrated_v6_reiko_restore_rambler", true)
                        .apply();
            }
        }
        if (patchesPrefs != null) {
            GboardGoogleSansSettings.ensureDefaults(context, patchesPrefs);
            GboardUndoSettings.ensureDefaults(context, patchesPrefs);
            GboardExpressiveLookSettings.ensureDefaults(patchesPrefs);
        }

        boolean aiWritingToolsEnabled = writingPrefs == null
                || GboardAiWritingToolsSettings.readEnabled(writingPrefs);
        boolean allKeyboardsEnabled = writingPrefs == null
                || GboardAiWritingToolsSettings.readAllKeyboardsEnabled(writingPrefs);
        boolean advancedVoiceEnabled = voicePrefs == null
                || GboardAdvancedVoiceSettings.readEnabled(voicePrefs);
        boolean ramblerEnabled = GboardRamblerSettings.isRamblerEnabled(context);
        boolean expressiveLookEnabled = patchesPrefs == null
                || GboardExpressiveLookSettings.readEnabled(patchesPrefs);
        boolean frequentEmojisEnabled = patchesPrefs != null
                && GboardEmojiSettings.readFrequentEmojisEnabled(patchesPrefs);

        List<GboardPatchesSettingsContract.Row> writingToolsRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();

        writingToolsRows.add(new GboardPatchesSettingsContract.ToggleRow(
                GboardSettingsText.get(context, R.string.gboard_patches_ai_writing_tools_enabled_title),
                GboardSettingsText.get(context, R.string.gboard_patches_ai_writing_tools_enabled_summary),
                true,
                aiWritingToolsEnabled,
                value -> {
                    if (writingPrefs != null) {
                        GboardAiWritingToolsSettings.writeEnabled(writingPrefs, value);
                        renderCurrentScreenSafely();
                    }
                }));

        writingToolsRows.add(new GboardPatchesSettingsContract.ToggleRow(
                GboardSettingsText.get(context, R.string.gboard_patches_ai_writing_tools_all_keyboards_title),
                GboardSettingsText.get(context, R.string.gboard_patches_ai_writing_tools_all_keyboards_summary),
                aiWritingToolsEnabled,
                allKeyboardsEnabled,
                value -> {
                    if (writingPrefs != null) {
                        GboardAiWritingToolsSettings.writeAllKeyboardsEnabled(writingPrefs, value);
                    }
                }));

        writingToolsRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Предпросмотр буфера в Переводчике",
                "Показывать текст из буфера обмена при открытии встроенного Переводчика (выключено по умолчанию ради приватности)",
                patchesPrefs != null,
                GboardTranslateClipboardRuntime.isPreviewEnabled(patchesPrefs),
                value -> {
                    if (patchesPrefs != null) {
                        patchesPrefs.edit().putBoolean(
                                GboardTranslateClipboardRuntime.PREF_KEY_PREVIEW_ENABLED, value).apply();
                    }
                }));

        List<GboardPatchesSettingsContract.Row> ramblerRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();

        // 29.19: Removed legacy Pixel Rambler advanced voice toggle (GigaAM-v4 is sole engine).

        GboardVoiceSelectorSettings.ensureSyncedToDeviceStorage(context);
        boolean gigaReadyMain = ReikoGigaAmManager.isModelReady(context);
        boolean tinyReadyMain = com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.isModelReady(context);
        boolean tinyNativeOk = com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrEngine.isNativeAvailable();
        String curEngine = GboardVoiceSelectorSettings.getActiveEngine(context);
        boolean isTinySelected = GboardVoiceSelectorSettings.ENGINE_TINYASR.equals(curEngine);
        boolean isGovSelected = GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(curEngine);
        boolean govReadyMain = com.akshaykadam.pixelboard.extension.govorun.ReikoGovorunApiContract.isGovorunInstalled(context);
        boolean tinyRuItRoot = com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.isRuItInstalled(context);
        String tinyNameRoot = tinyRuItRoot ? "TinyASR-RU-IT" : "TinyASR";
        ramblerRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Движок диктовки: " + (isGovSelected ? "Говорун (внешний)" : (isTinySelected ? (tinyNameRoot + " (32 МБ)") : "GigaAM-v4 (248 МБ)")),
                isGovSelected
                        ? (govReadyMain ? "Говорун (com.govorun.lite) подключён ✓." : "Говорун (com.govorun.lite) не установлен.")
                        : (isTinySelected
                                ? (tinyReadyMain
                                        ? (tinyNameRoot + " en-ru-uk (стриминг + 2-й проход, готова ✓).")
                                        : "Нажми ниже, чтобы скачать 32 МБ модель TinyASR-RU-IT.")
                                : (gigaReadyMain ? "GigaAM-v4 RNN-T INT8 (готова офлайн ✓)." : "Модель GigaAM-v4 ещё не скачана (~248 МБ).")),
                true,
                () -> showChoiceDialog(
                        "Выбор движка диктовки",
                        new String[] { tinyNameRoot + " (32 МБ, RU+EN)", "GigaAM-v4 (248 МБ, RU)", "Говорун (внешний сервис)" },
                        new String[] { GboardVoiceSelectorSettings.ENGINE_TINYASR, GboardVoiceSelectorSettings.ENGINE_GIGAAM, GboardVoiceSelectorSettings.ENGINE_GOVORUN },
                        isGovSelected ? GboardVoiceSelectorSettings.ENGINE_GOVORUN : (isTinySelected ? GboardVoiceSelectorSettings.ENGINE_TINYASR : GboardVoiceSelectorSettings.ENGINE_GIGAAM),
                        null,
                        null,
                        sel -> {
                            GboardVoiceSelectorSettings.setActiveEngine(context, sel);
                            renderCurrentScreenSafely();
                        })));
        boolean tinyRuItMain = com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.isRuItInstalled(context);
        ramblerRows.add(new GboardPatchesSettingsContract.ActionRow(
                tinyReadyMain
                        ? (tinyRuItMain ? "TinyASR-RU-IT (32 МБ): готова ✓" : "Обновить на TinyASR-RU-IT (~32 МБ) ↑")
                        : "Скачать TinyASR-RU-IT (~32 МБ)",
                tinyReadyMain
                        ? (tinyRuItMain
                                ? ("Модель TinyASR-RU-IT загружена (~46 МБ RAM, " + (tinyNativeOk ? "нативный модуль ✓" : "ожидание .so") + ").")
                                : "Сейчас стоит старая база Telegram. Нажми, чтобы обновиться на TinyASR-RU-IT.")
                        : "Открытая модель TinyASR-RU-IT (Apache-2.0, RU+EN IT, стриминг + 2-й проход).",
                true,
                () -> ReikoVoiceRouter.triggerTinyAsrDownload(context, this::renderCurrentScreenSafely)));
        String curAccent = GboardVoiceSelectorSettings.getCloudLiveTailAccent(context);
        ramblerRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Подсветка живых слов: " + (GboardVoiceSelectorSettings.ACCENT_NEON_PINK.equals(curAccent) ? "Розовый неон" : "Синий Telegram"),
                "Цвет последних уточняемых слов в облачке до их фиксации.",
                true,
                () -> showChoiceDialog(
                        "Цвет подсветки живых слов",
                        new String[] { "Синий Telegram", "Розовый неон" },
                        new String[] { GboardVoiceSelectorSettings.ACCENT_TELEGRAM_BLUE, GboardVoiceSelectorSettings.ACCENT_NEON_PINK },
                        curAccent,
                        null,
                        null,
                        sel -> {
                            GboardVoiceSelectorSettings.setCloudLiveTailAccent(context, sel);
                            renderCurrentScreenSafely();
                        })));

        String curUiMode = GboardVoiceSelectorSettings.getVoiceUiMode(context);
        String curUiLabel = GboardVoiceSelectorSettings.UI_MODE_TOOLBAR.equals(curUiMode)
                ? "Поверх тулбара"
                : GboardVoiceSelectorSettings.UI_MODE_FIELD.equals(curUiMode)
                ? "В поле ввода (компактный)"
                : "Овал над клавиатурой (Material 3)";
        boolean livePartialOn = GboardVoiceSelectorSettings.isLivePartialTextEnabled(context);
        ramblerRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Показывать текст во время записи",
                "Вкл — слова появляются сразу по ходу речи (каждую ~1 сек, как в 1012). Выкл — только облачко, текст вставляется после остановки.",
                true,
                livePartialOn,
                value -> {
                    GboardVoiceSelectorSettings.setLivePartialTextEnabled(context, value);
                    Toast.makeText(context, value ? "Живой текст: Вкл" : "Живой текст: Выкл", Toast.LENGTH_SHORT).show();
                    renderCurrentScreenSafely();
                }
        ));
        ramblerRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Режим индикации голоса: " + curUiLabel,
                "Лёгкий плоский Material 3 (переключается мгновенно, без перезагрузки).",
                true,
                () -> showChoiceDialog(
                        "Режим индикации голоса",
                        new String[] {
                                "Овал над клавиатурой (Material 3)",
                                "Поверх тулбара",
                                "В поле ввода (компактный)"
                        },
                        new String[] {
                                GboardVoiceSelectorSettings.UI_MODE_OVAL,
                                GboardVoiceSelectorSettings.UI_MODE_TOOLBAR,
                                GboardVoiceSelectorSettings.UI_MODE_FIELD
                        },
                        GboardVoiceSelectorSettings.getVoiceUiMode(context),
                        null,
                        null,
                        selected -> {
                            GboardVoiceSelectorSettings.setVoiceUiMode(context, selected);
                            Toast.makeText(context, "Режим индикации: " + selected, Toast.LENGTH_SHORT).show();
                            renderCurrentScreenSafely();
                        })));

        List<GboardPatchesSettingsContract.Row> uiRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();

        uiRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Экспрессивный вид",
                "Скруглённые верхние углы и кнопки панели инструментов (применяется после перезапуска клавиатуры).", 
                true,
                expressiveLookEnabled,
                value -> {
                    if (GboardExpressiveLookSettings.writeEnabled(patchesPrefs, value)) {
                        GboardRoundedKeysSettings.applyToGboardPreferences(context, value);
                        renderCurrentScreenSafely();
                    }
                }));

        uiRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Инвертировать верхние углы",
                "Выключено по умолчанию (на Gboard 18.8.3 вызывает вогнутый скос наружу и зазор сверху, #330).", 
                expressiveLookEnabled && patchesPrefs != null,
                patchesPrefs != null && patchesPrefs.getBoolean(
                        GboardExpressiveLookSettings.PREF_KEY_INVERT_TOP_CORNERS, false),
                value -> {
                    if (patchesPrefs != null) {
                        patchesPrefs.edit().putBoolean(
                                GboardExpressiveLookSettings.PREF_KEY_INVERT_TOP_CORNERS, value).apply();
                        renderCurrentScreenSafely();
                    }
                }));

        uiRows.add(new GboardPatchesSettingsContract.ToggleRow(
                GboardSettingsText.get(context, R.string.gboard_patches_frequently_used_emojis_title),
                GboardSettingsText.get(context, R.string.gboard_patches_frequently_used_emojis_summary),
                true,
                frequentEmojisEnabled,
                value -> {
                    if (patchesPrefs != null) {
                        GboardEmojiSettings.writeFrequentEmojisEnabled(patchesPrefs, value);
                        renderCurrentScreenSafely();
                    }
                }));

        List<GboardPatchesSettingsContract.Section> sections =
                new ArrayList<GboardPatchesSettingsContract.Section>();
        // 29.6: All sections are assembled cleanly below once every row list is populated.
        // 0925-20: Open test toggles & thematic cards
        List<GboardPatchesSettingsContract.Row> engineVoiceRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        List<GboardPatchesSettingsContract.Row> soundHeadsetRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        List<GboardPatchesSettingsContract.Row> svGroupRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        List<GboardPatchesSettingsContract.Row> cloudGroupRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        List<GboardPatchesSettingsContract.Row> draftDiagRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        boolean vadReady = com.akshaykadam.pixelboard.extension.govorun.ReikoGigaAmManager.isVadReady(context);
        engineVoiceRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Silero VAD (~629 КБ): " + (vadReady ? "готов ✓" : "скачать"),
                "Умная нарезка по реальным паузам (≥ 400 мс) + асинхронный FIFO-пайплайн GigaAM-v4.",
                true,
                () -> {
                    if (com.akshaykadam.pixelboard.extension.govorun.ReikoGigaAmManager.isVadReady(context)) {
                        Toast.makeText(context, "Silero VAD уже установлен и активен", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(context, "Скачиваю Silero VAD (~629 КБ)…", Toast.LENGTH_SHORT).show();
                        com.akshaykadam.pixelboard.extension.govorun.ReikoGigaAmManager.downloadVadAsync(
                                context,
                                new com.akshaykadam.pixelboard.extension.govorun.ReikoGigaAmManager.DownloadListener() {
                                    @Override public void onProgress(String f, int pct, long d, long t) {}
                                    @Override public void onComplete(java.io.File dir) {
                                        Toast.makeText(context, "Silero VAD готов ✓", Toast.LENGTH_SHORT).show();
                                        renderCurrentScreenSafely();
                                    }
                                    @Override public void onError(String msg) {
                                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show();
                                        renderCurrentScreenSafely();
                                    }
                                });
                    }
                }));
        engineVoiceRows.add(new GboardPatchesSettingsContract.ActionRow(
                "ⓘ Как устроен конвейер «Голос и ИИ»",
                "Простое пояснение всех пунктов по порядку: VAD, GigaAM-v4, декодер, словарь, пост-фильтр и ИИ.",
                true,
                () -> new android.app.AlertDialog.Builder(context)
                        .setTitle("Как работает диктовка (по шагам)")
                        .setMessage(
                                "1. Микрофон и калибровка — захват звука и настройка усиления.\n\n"
                                + "2. Silero VAD — нейросеть отличает голос от шума воды/фона и режет фразы по паузе (по умолчанию 0.85 с).\n\n"
                                + "3. GigaAM-v4 + Декодер — офлайн-модель распознавания речи. Режим modified_beam_search (4 пути) учитывает приоритетные слова из словаря.\n\n"
                                + "4. Словарь диктовки и Пост-фильтр (0 мс) — мгновенно исправляет термины («исходное = замена»), убирает фантомы и лишние точки.\n\n"
                                + "5. Улучшение текста (ИИ) — необязательная локальная LLM или сервер для связности и стиля.")
                        .setPositiveButton("Понятно", null)
                        .show()));
        String curPunct = GboardVoiceSelectorSettings.getPunctMode(context);
        engineVoiceRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Пунктуация диктовки: " + (GboardVoiceSelectorSettings.PUNCT_NO_PERIODS.equals(curPunct)
                        ? "Без точек (запятые и ?)" : "Обычная"),
                "Выбор расстановки точек. «Без точек» убирает точки между фразами, оставляя запятые, ? и числа вроде 29.17.",
                true,
                () -> showChoiceDialog(
                        "Пунктуация диктовки",
                        new String[] { "Обычная (точки, запятые, ?)", "Без точек (только запятые и ?)" },
                        new String[] {
                                GboardVoiceSelectorSettings.PUNCT_STANDARD,
                                GboardVoiceSelectorSettings.PUNCT_NO_PERIODS
                        },
                        curPunct,
                        null,
                        null,
                        selected -> {
                            GboardVoiceSelectorSettings.setPunctMode(context, selected);
                            renderCurrentScreenSafely();
                        })));
        float curVadSil = GboardVoiceSelectorSettings.getVadMinSilenceSec(context);
        String curVadSilStr = String.format(java.util.Locale.US, "%.2f", curVadSil);
        engineVoiceRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Пауза после речи (Silero VAD): " + curVadSilStr + " с",
                "Сколько тишины ждать перед завершением фразы. Больше значение — реже рвёт длинные предложения.",
                true,
                () -> showChoiceDialog(
                        "Пауза после речи (Silero VAD)",
                        new String[] { "0.45 с (быстро)", "0.85 с (стандарт)", "1.00 с (спокойно)", "1.40 с (длинные паузы)", "1.90 с (максимум)" },
                        new String[] { "0.45", "0.85", "1.00", "1.40", "1.90" },
                        curVadSilStr,
                        null,
                        null,
                        selected -> {
                            try {
                                GboardVoiceSelectorSettings.setVadMinSilenceSec(context, Float.parseFloat(selected));
                            } catch (Throwable ignored) {}
                            renderCurrentScreenSafely();
                        })));
        engineVoiceRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Не гасить экран во время диктовки",
                "Экран остаётся включённым, пока активно облачко записи (сразу сбрасывается после остановки).",
                true,
                GboardVoiceSelectorSettings.isKeepScreenOnDictation(context),
                value -> {
                    GboardVoiceSelectorSettings.setKeepScreenOnDictation(context, value);
                    renderCurrentScreenSafely();
                }));
        engineVoiceRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Вибрация при диктовке",
                "Тактильный отклик на старт, завершение и предупреждение при долгой записи.",
                true,
                GboardVoiceSelectorSettings.isDictationVibrationEnabled(context),
                value -> {
                    GboardVoiceSelectorSettings.setDictationVibrationEnabled(context, value);
                    renderCurrentScreenSafely();
                }));
        String curDecode = GboardVoiceSelectorSettings.getGigaAmDecodingMethod(context);
        engineVoiceRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Декодер GigaAM-v4: " + (GboardVoiceSelectorSettings.DECODE_MODIFIED_BEAM.equals(curDecode)
                        ? "modified_beam_search (hotwords)" : "greedy_search (базовый)"),
                "modified_beam_search (4 пути) усиливает термины из словаря; при сбое сам откатится на greedy.",
                true,
                () -> showChoiceDialog(
                        "Декодер GigaAM-v4",
                        new String[] { "modified_beam_search + словарь", "greedy_search (быстрый базовый)" },
                        new String[] {
                                GboardVoiceSelectorSettings.DECODE_MODIFIED_BEAM,
                                GboardVoiceSelectorSettings.DECODE_GREEDY
                        },
                        GboardVoiceSelectorSettings.getGigaAmDecodingMethod(context),
                        null,
                        null,
                        selected -> {
                            GboardVoiceSelectorSettings.setGigaAmDecodingMethod(context, selected);
                            renderCurrentScreenSafely();
                        })));
        Runnable openUnifiedDictDialog = () -> {
            final float dd = context.getResources().getDisplayMetrics().density;
            android.widget.LinearLayout box = new android.widget.LinearLayout(context);
            box.setOrientation(android.widget.LinearLayout.VERTICAL);
            int pH = Math.round(16f * dd);
            box.setPadding(pH, Math.round(10f * dd), pH, Math.round(6f * dd));

            android.widget.TextView hint = new android.widget.TextView(context);
            hint.setText("Единый словарь: термины идут в hotwords GigaAM, а правила «исходное = замена» срабатывают мгновенно (0 мс).");
            hint.setTextSize(12.5f);
            box.addView(hint);

            android.widget.LinearLayout addRow = new android.widget.LinearLayout(context);
            addRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            android.widget.EditText quickEt = new android.widget.EditText(context);
            quickEt.setHint("Название или исходное = замена");
            quickEt.setSingleLine(true);
            android.widget.LinearLayout.LayoutParams qLp = new android.widget.LinearLayout.LayoutParams(
                    0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            addRow.addView(quickEt, qLp);
            android.widget.Button addBtn = new android.widget.Button(context);
            addBtn.setText("Добавить");
            addRow.addView(addBtn);
            box.addView(addRow);

            android.widget.CheckBox cbEnable = new android.widget.CheckBox(context);
            cbEnable.setText("Применять словарь и пост-фильтр (0 мс)");
            cbEnable.setChecked(GboardVoiceSelectorSettings.isPostFilterEnabled(context));
            box.addView(cbEnable);

            String curDict = GboardVoiceSelectorSettings.getCustomDict(context);
            if (curDict == null || curDict.trim().isEmpty()) {
                curDict = "# Термины\nРэйко\nСтарФордж\n\n# Имена\n\n# Сорняки / Замены\n"
                        + com.akshaykadam.pixelboard.extension.govorun.ReikoTextCorrector.DEFAULT_CUSTOM_DICT;
            }
            final android.widget.EditText rulesEt = new android.widget.EditText(context);
            rulesEt.setText(curDict);
            rulesEt.setMinLines(8);
            rulesEt.setMaxLines(14);
            rulesEt.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
            rulesEt.setTextSize(13f);
            box.addView(rulesEt);

            addBtn.setOnClickListener(v -> {
                String entry = quickEt.getText() == null ? "" : quickEt.getText().toString().trim();
                if (!entry.isEmpty()) {
                    String cur = rulesEt.getText() == null ? "" : rulesEt.getText().toString();
                    rulesEt.setText((cur.trim().isEmpty() ? "" : cur.trim() + "\n") + entry);
                    quickEt.setText("");
                }
            });

            new android.app.AlertDialog.Builder(context)
                    .setTitle("Словарь диктовки")
                    .setView(box)
                    .setPositiveButton("Сохранить", (d1, w1) -> {
                        String raw = rulesEt.getText() == null ? "" : rulesEt.getText().toString();
                        GboardVoiceSelectorSettings.setPostFilterEnabled(context, cbEnable.isChecked());
                        GboardVoiceSelectorSettings.setCustomDict(context, raw);
                        GboardVoiceSelectorSettings.setGigaAmHotwords(context, raw);
                        ReikoGigaAmManager.syncHotwordsFile(context, raw);
                        Toast.makeText(context, "Словарь диктовки сохранён", Toast.LENGTH_SHORT).show();
                        renderCurrentScreenSafely();
                    })
                    .setNegativeButton("Отмена", null)
                    .show();
        };
        engineVoiceRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Словарь диктовки (единый)",
                "Отдельный экран: безопасный просмотр, поиск, добавление и правка правил (0 мс).",
                true,
                () -> openReikoDictionarySubmenu(context, openUnifiedDictDialog)));
        String curAudioSrc = GboardVoiceSelectorSettings.getGigaAmAudioSource(context);
        engineVoiceRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Источник микрофона: " + (GboardVoiceSelectorSettings.AUDIO_SOURCE_MIC.equals(curAudioSrc)
                        ? "MIC (сырой)" : "VOICE_RECOGNITION (стандарт)"),
                "VOICE_RECOGNITION — ровная АЧХ по Android CDD; MIC — для A/B-теста на OnePlus 15.",
                true,
                () -> showChoiceDialog(
                        "Источник микрофона GigaAM-v4",
                        new String[] { "VOICE_RECOGNITION (рекомендуется)", "MIC (сырой микрофон)" },
                        new String[] {
                                GboardVoiceSelectorSettings.AUDIO_SOURCE_VOICE_REC,
                                GboardVoiceSelectorSettings.AUDIO_SOURCE_MIC
                        },
                        GboardVoiceSelectorSettings.getGigaAmAudioSource(context),
                        null,
                        null,
                        selected -> {
                            GboardVoiceSelectorSettings.setGigaAmAudioSource(context, selected);
                            renderCurrentScreenSafely();
                        })));
        boolean isMicSource = GboardVoiceSelectorSettings.AUDIO_SOURCE_MIC.equals(curAudioSrc);
        boolean nsOn = GboardVoiceSelectorSettings.isNoiseSuppressorEnabled(context);
        engineVoiceRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Аппаратный NoiseSuppressor",
                isMicSource
                        ? "Шумоподавление Android AudioEffect (активно для сырого MIC)."
                        : "Только для режима MIC — в VOICE_RECOGNITION уже работает системное шумоподавление.",
                isMicSource,
                isMicSource && nsOn,
                value -> {
                    GboardVoiceSelectorSettings.setNoiseSuppressorEnabled(context, value);
                    renderCurrentScreenSafely();
                }));
        boolean vadNsOn = GboardVoiceSelectorSettings.isVadNsEnabled(context);
        engineVoiceRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Жёсткий Noise Gate (отсечение тишины)",
                "Отсекает тихие стуки и пустые фантомы до декодирования GigaAM-v4.",
                true,
                vadNsOn,
                value -> {
                    GboardVoiceSelectorSettings.setVadNsEnabled(context, value);
                    renderCurrentScreenSafely();
                }));
        final String clipBackupMode = GboardVoiceSelectorSettings.getClipboardBackupMode(context);
        String clipBackupLabel = GboardVoiceSelectorSettings.CLIP_BACKUP_ALWAYS_ON_HIDE.equals(clipBackupMode)
                ? "Дублировать при сворачивании"
                : (GboardVoiceSelectorSettings.CLIP_BACKUP_DRAFTS_ONLY.equals(clipBackupMode)
                        ? "Только в черновики голоса"
                        : "Только если не вставилось");
        engineVoiceRows.add(new GboardPatchesSettingsContract.SelectorRow(
                "Резервное копирование в буфер",
                "По умолчанию не засоряет системный буфер обмена, если текст успешно вставился в поле.",
                clipBackupLabel,
                true,
                () -> showChoiceDialog(
                        "Резервное копирование в буфер",
                        new String[] {
                                "Только если не вставилось (по умолчанию)",
                                "Дублировать при сворачивании клавиатуры",
                                "Только в черновики голоса (не трогать буфер)"
                        },
                        new String[] {
                                GboardVoiceSelectorSettings.CLIP_BACKUP_FAILED_ONLY,
                                GboardVoiceSelectorSettings.CLIP_BACKUP_ALWAYS_ON_HIDE,
                                GboardVoiceSelectorSettings.CLIP_BACKUP_DRAFTS_ONLY
                        },
                        clipBackupMode,
                        null,
                        null,
                        val -> {
                            GboardVoiceSelectorSettings.setClipboardBackupMode(context, val);
                            renderCurrentScreenSafely();
                        })));
        boolean headsetLeOn = GboardVoiceSelectorSettings.isHeadsetLeEnabled(context);
        soundHeadsetRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "OnePlus Buds Pro 4 (LE Audio / гарнитура)",
                "Предпочитает TYPE_BLE_HEADSET (LC3), затем USB/провод и Bluetooth SCO. Сброс гарантирован на всех выходах.",
                true,
                headsetLeOn,
                value -> {
                    GboardVoiceSelectorSettings.setHeadsetLeEnabled(context, value);
                    renderCurrentScreenSafely();
                }));
        String curFocusMode = GboardVoiceSelectorSettings.getAudioFocusMode(context);
        soundHeadsetRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Поведение звука во время диктовки: " + GboardVoiceSelectorSettings.describeAudioFocusMode(curFocusMode),
                "Авто: пауза при записи в телефон, приглушение в наушниках.",
                true,
                () -> showChoiceDialog(
                        "Аудиофокус при диктовке",
                        new String[] { "Авто (умный режим)", "Не трогать", "Приглушать", "На паузу" },
                        new String[] {
                                GboardVoiceSelectorSettings.AUDIO_FOCUS_AUTO,
                                GboardVoiceSelectorSettings.AUDIO_FOCUS_NONE,
                                GboardVoiceSelectorSettings.AUDIO_FOCUS_DUCK,
                                GboardVoiceSelectorSettings.AUDIO_FOCUS_PAUSE
                        },
                        GboardVoiceSelectorSettings.getAudioFocusMode(context),
                        null,
                        null,
                        selected -> {
                            GboardVoiceSelectorSettings.setAudioFocusMode(context, selected);
                            renderCurrentScreenSafely();
                        })));
        boolean beepOn = GboardVoiceSelectorSettings.isBeepEnabled(context);
        engineVoiceRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Короткий сигнал старт / стоп",
                "Ненавязчивый тон при начале и завершении диктовки (только в обычном режиме звука).",
                true,
                beepOn,
                value -> {
                    GboardVoiceSelectorSettings.setBeepEnabled(context, value);
                    renderCurrentScreenSafely();
                }));
        int curSoftness = GboardVoiceSelectorSettings.getCloudSoftness(context);
        cloudGroupRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Мягкость краёв облачка: " + curSoftness + "%",
                "Плавность градиента без рамки (30% компактное / 45% стандарт / 60% воздушное).",
                true,
                () -> showChoiceDialog(
                        "Мягкость краёв облачка",
                        new String[] { "30% (компактное)", "45% (стандарт)", "60% (воздушное)" },
                        new String[] { "30", "45", "60" },
                        String.valueOf(GboardVoiceSelectorSettings.getCloudSoftness(context)),
                        null,
                        null,
                        selected -> {
                            try {
                                GboardVoiceSelectorSettings.setCloudSoftness(context, Integer.parseInt(selected));
                            } catch (Throwable ignored) {}
                            renderCurrentScreenSafely();
                        })));
        int curThreads = GboardVoiceSelectorSettings.getGigaAmThreads(context);
        draftDiagRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Проверить устройство (CPU 4 vs 6) — сейчас " + curThreads,
                "Локальный бенчмарк GigaAM-v4 без микрофона: сравнивает 4 и 6 потоков и сохраняет более быстрый.",
                true,
                () -> {
                    Toast.makeText(context, "Запускаю тест CPU (4 vs 6 потоков)…", Toast.LENGTH_SHORT).show();
                    new Thread(() -> {
                        final String report = com.akshaykadam.pixelboard.extension.govorun.ReikoGigaAmEngine.runCpuBenchmark(context);
                        runOnUiThread(() -> {
                            new AlertDialog.Builder(context)
                                    .setTitle("Результат проверки устройства")
                                    .setMessage(report)
                                    .setPositiveButton("Скопировать", (d, w) -> {
                                        try {
                                            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                                    context.getSystemService(Context.CLIPBOARD_SERVICE);
                                            if (cm != null) {
                                                cm.setPrimaryClip(ClipData.newPlainText("Reiko Benchmark", report));
                                            }
                                            Toast.makeText(context, "Отчёт скопирован", Toast.LENGTH_SHORT).show();
                                        } catch (Throwable ignored) {}
                                    })
                                    .setNegativeButton("Закрыть", null)
                                    .show();
                            renderCurrentScreenSafely();
                        });
                    }, "ReikoBench").start();
                }));

        // 29.3: 15-second acoustic microphone calibration (noise floor + soft-gain + VAD threshold)
        String calibSummary = GboardVoiceSelectorSettings.getMicCalibrationSummary(context);
        draftDiagRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Калибровка микрофона (15 с)",
                "Настраивает громкость и порог тишины под твой голос и комнату. Сейчас: " + calibSummary,
                true,
                () -> {
                    final AlertDialog progressDlg = new AlertDialog.Builder(context)
                            .setTitle("Калибровка микрофона (15 с)")
                            .setMessage("Подготавливаю микрофон…")
                            .setCancelable(false)
                            .show();
                    com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceRouter.calibrateMicrophone15sAsync(
                            context,
                            new com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceRouter.CalibrationCallback() {
                                @Override
                                public void onProgress(String status) {
                                    try { progressDlg.setMessage(status); } catch (Throwable ignored) {}
                                }
                                @Override
                                public void onDone(String report) {
                                    try { progressDlg.dismiss(); } catch (Throwable ignored) {}
                                    new AlertDialog.Builder(context)
                                            .setTitle("Калибровка микрофона")
                                            .setMessage(report)
                                            .setPositiveButton("Готово", null)
                                            .show();
                                    renderCurrentScreenSafely();
                                }
                            });
                }));

        // 29.3: On-demand Local LLM (Qwen3-1.7B / Qwen3.5-2B) for И✦ button & dictation self-corrections
        boolean llmOn = GboardVoiceSelectorSettings.isLocalLlmEnabled(context);
        String llmStatus = com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.getStatusSummary(context);
        engineVoiceRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Локальная LLM (кнопка И✦ и оговорки)",
                "Автовыгрузка из RAM: " + GboardVoiceSelectorSettings.describeModelIdleUnload(GboardVoiceSelectorSettings.getModelIdleUnloadMin(context)) + ". Статус: " + llmStatus,
                true,
                llmOn,
                value -> {
                    if (value) {
                        showHeavyLlmWarningDialog(context, () ->
                                GboardVoiceSelectorSettings.setLocalLlmEnabled(context, true));
                    } else {
                        GboardVoiceSelectorSettings.setLocalLlmEnabled(context, false);
                        com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.unloadAsync("toggle_off");
                    }
                }));
        engineVoiceRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Авто-исправление оговорок в диктовке",
                "Если сказал «завтра… ой, нет, послезавтра», LLM оставит «послезавтра». На обычных фразах — 0 мс.",
                llmOn,
                GboardVoiceSelectorSettings.isLlmAutoSelfCorrectEnabled(context),
                value -> {
                    GboardVoiceSelectorSettings.setLlmAutoSelfCorrectEnabled(context, value);
                    renderCurrentScreenSafely();
                }));
        String curLlmModel = GboardVoiceSelectorSettings.getLocalLlmModel(context);
        engineVoiceRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Модель LLM: " + com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.describeModel(curLlmModel),
                "Разовая докачка GGUF (Q4_K_M / Q4_0) с HuggingFace (работает полностью офлайн).",
                true,
                () -> showChoiceDialog(
                        "Модель локальной LLM (GGUF)",
                        new String[] {
                                "Uni-Merge-Qwen3.5-0.8B (~582 МБ, GPU, рекомендуем)",
                                "Qwen3-1.7B Q4_0 (~1.06 ГБ, баланс)",
                                "Qwen3.5-2B Q4_0 (~1.21 ГБ, сильнее RU)",
                                "Gemma 3 1B Q4 (~806 МБ, лёгкая)"
                        },
                        new String[] {
                                com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.MODEL_QWEN35_08B_UNIMERGE,
                                com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.MODEL_QWEN3_1_7B,
                                com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.MODEL_QWEN35_2B,
                                com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.MODEL_GEMMA3_1B
                        },
                        curLlmModel,
                        null,
                        null,
                        selected -> {
                            GboardVoiceSelectorSettings.setLocalLlmModel(context, selected);
                            com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.unloadAsync("model_switch");
                            renderCurrentScreenSafely();
                        })));
        boolean llmDownloaded = com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.isModelDownloaded(context);
        java.util.List<String> downloadedLlmIds = com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.listDownloadedModelIds(context);
        if (!llmDownloaded) {
            engineVoiceRows.add(new GboardPatchesSettingsContract.ActionRow(
                    "Скачать модель LLM (разово)",
                    "Скачает выбранную модель в память приложения.",
                    true,
                    () -> {
                        Toast.makeText(context, "Начинаю загрузку модели LLM…", Toast.LENGTH_SHORT).show();
                        com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.downloadActiveModelAsync(
                                context,
                                new com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.DownloadListener() {
                                    @Override public void onProgress(int pct, long doneMb, long totalMb) {
                                        if (pct % 25 == 0) {
                                            Toast.makeText(context, "LLM: " + pct + "% (" + doneMb + "/" + totalMb + " МБ)", Toast.LENGTH_SHORT).show();
                                        }
                                    }
                                    @Override public void onComplete(java.io.File modelFile) {
                                        Toast.makeText(context, "Модель LLM готова!", Toast.LENGTH_LONG).show();
                                        renderCurrentScreenSafely();
                                    }
                                    @Override public void onError(String message) {
                                        Toast.makeText(context, message, Toast.LENGTH_LONG).show();
                                    }
                                });
                    }));
        }
        if (!downloadedLlmIds.isEmpty()) {
            engineVoiceRows.add(new GboardPatchesSettingsContract.ActionRow(
                    "Удалить скачанную модель LLM (" + downloadedLlmIds.size() + ")",
                    "Выбрать конкретную модель на диске, чтобы освободить место.",
                    true,
                    () -> {
                        final String[] ids = downloadedLlmIds.toArray(new String[0]);
                        final String[] labels = new String[ids.length];
                        for (int i = 0; i < ids.length; i++) {
                            java.io.File mf = com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.getModelFile(context, ids[i]);
                            long mb = (mf != null && mf.exists()) ? (mf.length() / (1024L * 1024L)) : 0L;
                            labels[i] = com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.describeModel(ids[i])
                                    + (mb > 0L ? " (" + mb + " МБ)" : "");
                        }
                        new android.app.AlertDialog.Builder(context)
                                .setTitle("Какую модель LLM удалить?")
                                .setItems(labels, (d, idx) -> {
                                    boolean ok = com.akshaykadam.pixelboard.extension.govorun.ReikoLocalLlmEngine.deleteModelById(context, ids[idx]);
                                    Toast.makeText(context,
                                            ok ? ("Удалена: " + labels[idx]) : "Не удалось удалить модель",
                                            Toast.LENGTH_SHORT).show();
                                    renderCurrentScreenSafely();
                                })
                                .setNegativeButton("Отмена", null)
                                .show();
                    }));
        }

        // 0925-20: Offline multi-profile Speaker Verification ("только я")
        boolean svOn = GboardVoiceSelectorSettings.isSpeakerVerifyEnabled(context);
        String svStatus = com.akshaykadam.pixelboard.extension.govorun.ReikoSpeakerVerifier.getStatusSummary(context);
        svGroupRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Верификация голоса (только я)",
                "Отсекает чужие голоса и ТВ по голосовому отпечатку sherpa-onnx. Статус: " + svStatus,
                true,
                svOn,
                value -> {
                    GboardVoiceSelectorSettings.setSpeakerVerifyEnabled(context, value);
                    renderCurrentScreenSafely();
                }));
        svGroupRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Скачать модель отпечатка голоса (3D-Speaker)",
                com.akshaykadam.pixelboard.extension.govorun.ReikoSpeakerVerifier.isModelReady(context)
                        ? "Модель уже загружена и готова к работе офлайн."
                        : "Разовая загрузка ONNX-модели для распознавания тембра (sherpa-onnx).",
                true,
                () -> {
                    Toast.makeText(context, "Загружаю модель отпечатка голоса…", Toast.LENGTH_SHORT).show();
                    com.akshaykadam.pixelboard.extension.govorun.ReikoSpeakerVerifier.downloadModelAsync(
                            context,
                            new com.akshaykadam.pixelboard.extension.govorun.ReikoSpeakerVerifier.ModelListener() {
                                @Override
                                public void onProgress(int percent, long done, long total) {
                                    if (percent == 50) {
                                        Toast.makeText(context, "Модель голоса: 50%", Toast.LENGTH_SHORT).show();
                                    }
                                }
                                @Override
                                public void onComplete(java.io.File modelFile) {
                                    Toast.makeText(context, "Модель голоса готова!", Toast.LENGTH_SHORT).show();
                                    renderCurrentScreenSafely();
                                }
                                @Override
                                public void onError(String message) {
                                    Toast.makeText(context, message, Toast.LENGTH_LONG).show();
                                }
                            });
                }));
        svGroupRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Записать образец моего голоса (4 с)",
                "Можно добавить до 8 профилей под разные условия (обычно, тихо, в наушниках, с фоном).",
                true,
                () -> showChoiceDialog(
                        "Условия записи образца (4 с)",
                        new String[] { "Обычный (телефон)", "Тихо / вечером", "В наушниках", "С фоном / ТВ" },
                        new String[] { "Обычный (телефон)", "Тихо / вечером", "В наушниках", "С фоном / ТВ" },
                        "Обычный (телефон)",
                        null,
                        null,
                        label -> {
                            final android.widget.TextView tvPrompt = new android.widget.TextView(context);
                            int pad = Math.round(20f * context.getResources().getDisplayMetrics().density);
                            tvPrompt.setPadding(pad, pad, pad, pad);
                            tvPrompt.setTextSize(15f);
                            tvPrompt.setText("Условие: " + label + "\n\nПрочитайте вслух:\n«Привет, Рэйко, это мой голос, запоминай меня только в этой ситуации.»\n\nНажмите «Начать запись (4 с)».");
                            final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(context)
                                    .setTitle("Запись образца голоса")
                                    .setView(tvPrompt)
                                    .setNegativeButton("Закрыть", null)
                                    .setPositiveButton("Начать запись (4 с)", null)
                                    .create();
                            dlg.setCancelable(false);
                            dlg.setOnShowListener(di -> {
                                final android.widget.Button btn = dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
                                btn.setOnClickListener(v -> {
                                    btn.setEnabled(false);
                                    final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
                                    final int[] left = new int[] { 4 };
                                    final Runnable tick = new Runnable() {
                                        @Override
                                        public void run() {
                                            if (!dlg.isShowing()) return;
                                            if (left[0] > 0) {
                                                tvPrompt.setText("Идёт запись (" + label + ")… Осталось: " + left[0] + " с\n\n«Привет, Рэйко, это мой голос, запоминай меня только в этой ситуации.»");
                                                left[0]--;
                                                h.postDelayed(this, 1000L);
                                            }
                                        }
                                    };
                                    h.post(tick);
                                    com.akshaykadam.pixelboard.extension.govorun.ReikoSpeakerVerifier.enrollFromMicAsync(
                                            context,
                                            label,
                                            new com.akshaykadam.pixelboard.extension.govorun.ReikoSpeakerVerifier.EnrollListener() {
                                                @Override
                                                public void onSuccess(int totalProfiles, String savedLabel, int rmsAvg) {
                                                    try { dlg.dismiss(); } catch (Throwable ignored) {}
                                                    Toast.makeText(context,
                                                            "Голос сохранён: " + savedLabel + " (всего " + totalProfiles + ", rms=" + rmsAvg + ")",
                                                            Toast.LENGTH_LONG).show();
                                                    renderCurrentScreenSafely();
                                                }
                                                @Override
                                                public void onError(String message) {
                                                    try { dlg.dismiss(); } catch (Throwable ignored) {}
                                                    Toast.makeText(context, message, Toast.LENGTH_LONG).show();
                                                }
                                            });
                                });
                            });
                            dlg.show();
                        })));
        float curSvThresh = GboardVoiceSelectorSettings.getSpeakerVerifyThreshold(context);
        svGroupRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Порог совпадения голоса: " + GboardVoiceSelectorSettings.describeSpeakerThreshold(curSvThresh),
                "Ниже порога — речь отклоняется как чужая или фон.",
                true,
                () -> showChoiceDialog(
                        "Порог верификации голоса",
                        new String[] { "Мягкий (0.40)", "Средний (0.52)", "Строгий (0.64)" },
                        new String[] { "0.40", "0.52", "0.64" },
                        String.format(java.util.Locale.US, "%.2f", curSvThresh),
                        null,
                        null,
                        selected -> {
                            try {
                                GboardVoiceSelectorSettings.setSpeakerVerifyThreshold(context, Float.parseFloat(selected));
                            } catch (Throwable ignored) {}
                            renderCurrentScreenSafely();
                        })));
        int curViolet = GboardVoiceSelectorSettings.getCloudViolet(context);
        int curOpacity = GboardVoiceSelectorSettings.getCloudOpacity(context);
        int curWidthPct = GboardVoiceSelectorSettings.getCloudWidthPct(context);
        int curTopPct = GboardVoiceSelectorSettings.getCloudTopPct(context);
        String curAnim = GboardVoiceSelectorSettings.getCloudAnimMode(context);
        String curAnimName = GboardVoiceSelectorSettings.CLOUD_ANIM_MIST.equals(curAnim) ? "Из тумана" : "Телесуфлёр";
        String curStyle = GboardVoiceSelectorSettings.getCloudStyle(context);
        String curStyleName = GboardVoiceSelectorSettings.describeCloudStyle(curStyle);
        boolean isThreeLine = GboardVoiceSelectorSettings.isCloudTelegram3LineMode(context);
        boolean isTwoLine = GboardVoiceSelectorSettings.isCloudTwoLineMode(context);
        int rollerLinesCur = GboardVoiceSelectorSettings.getCloudRollerLines(context);
        String curLinesVal = isThreeLine ? (rollerLinesCur == 4 ? "4" : "3") : (isTwoLine ? "2" : "1");
        String curLinesLabel = isThreeLine
                ? (rollerLinesCur == 4 ? "4 строки (плавная лента)" : "3 строки (плавная лента)")
                : (isTwoLine ? "2 строки (конвейер)" : "1 строка (бегущая)");
        cloudGroupRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Строк в облачке: " + curLinesLabel,
                "Единый выбор высоты и стиля бегущего текста в облачке: 1, 2, 3 или 4 строки.",
                true,
                () -> showChoiceDialog(
                        "Режим строк в облачке",
                        new String[] {
                                "1 строка (бегущая)",
                                "2 строки (конвейер)",
                                "3 строки (плавная лента)",
                                "4 строки (больше текста)"
                        },
                        new String[] { "1", "2", "3", "4" },
                        curLinesVal,
                        null,
                        null,
                        sel -> {
                            if ("4".equals(sel)) {
                                GboardVoiceSelectorSettings.setCloudRollerLines(context, 4);
                                GboardVoiceSelectorSettings.setCloudTelegram3LineMode(context, true);
                                GboardVoiceSelectorSettings.setCloudTwoLineMode(context, true);
                            } else if ("3".equals(sel)) {
                                GboardVoiceSelectorSettings.setCloudRollerLines(context, 3);
                                GboardVoiceSelectorSettings.setCloudTelegram3LineMode(context, true);
                                GboardVoiceSelectorSettings.setCloudTwoLineMode(context, true);
                            } else if ("2".equals(sel)) {
                                GboardVoiceSelectorSettings.setCloudTelegram3LineMode(context, false);
                                GboardVoiceSelectorSettings.setCloudTwoLineMode(context, true);
                            } else {
                                GboardVoiceSelectorSettings.setCloudTelegram3LineMode(context, false);
                                GboardVoiceSelectorSettings.setCloudTwoLineMode(context, false);
                            }
                            renderCurrentScreenSafely();
                        })));
        String curFluidPill = GboardVoiceSelectorSettings.getFluidPillMode(context);
        boolean isWordsPill = GboardVoiceSelectorSettings.FLUID_PILL_WORDS_MODEL.equals(curFluidPill);
        cloudGroupRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Fluid Cloud (системная капсула): " + (isWordsPill ? "Слова + модель" : "Живой таймер"),
                "Влияет только на системный островок ColorOS (не на облачко над клавиатурой). Нажми для выбора.",
                true,
                () -> showChoiceDialog(
                        "Режим системной капсулы Fluid Cloud",
                        new String[] {
                                "Живой таймер (секундомер в капсуле, слова внутри)",
                                "Слова + модель (счётчик слов в капсуле, движок внутри)"
                        },
                        new String[] {
                                GboardVoiceSelectorSettings.FLUID_PILL_TIMER,
                                GboardVoiceSelectorSettings.FLUID_PILL_WORDS_MODEL
                        },
                        curFluidPill,
                        null,
                        null,
                        sel -> {
                            GboardVoiceSelectorSettings.setFluidPillMode(context, sel);
                            renderCurrentScreenSafely();
                        })));
        boolean holdVibOn = GboardVoiceSelectorSettings.isHoldSmartVibrateWarnEnabled(context);
        cloudGroupRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Вибро-предупреждение (удержание И✨)",
                "3 лёгкие вибрации за 3-2-1 сек до лимита 60 сек с микро-мьютом микрофона 35 мс (красный таймер и мерцание работают всегда).",
                true,
                holdVibOn,
                value -> {
                    GboardVoiceSelectorSettings.setHoldSmartVibrateWarnEnabled(context, value);
                    renderCurrentScreenSafely();
                }));
        cloudGroupRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Вид и позиция облачка (живое превью)",
                curStyleName + " • " + curAnimName + " • фиол. " + curViolet + "% • плотн. " + curOpacity + "% • шир. " + curWidthPct + "% • выс. " + curTopPct + "%",
                true,
                () -> {
                    final float d = context.getResources().getDisplayMetrics().density;
                    final int[] vState = new int[] {
                            GboardVoiceSelectorSettings.getCloudViolet(context),
                            GboardVoiceSelectorSettings.getCloudOpacity(context),
                            GboardVoiceSelectorSettings.getCloudWidthPct(context),
                            GboardVoiceSelectorSettings.getCloudTopPct(context),
                            GboardVoiceSelectorSettings.getCloudWaveScale(context),
                            GboardVoiceSelectorSettings.getCloudTextSp(context),
                            GboardVoiceSelectorSettings.getCloudOrganic(context),
                            GboardVoiceSelectorSettings.getCloudLensBlur(context)
                    };
                    final String[] animState = new String[] { GboardVoiceSelectorSettings.getCloudAnimMode(context) };
                    final String[] styleState = new String[] { GboardVoiceSelectorSettings.getCloudStyle(context) };
                    final int softnessCur = GboardVoiceSelectorSettings.getCloudSoftness(context);

                    android.widget.LinearLayout root = new android.widget.LinearLayout(context);
                    root.setOrientation(android.widget.LinearLayout.VERTICAL);
                    int pad = Math.round(16f * d);
                    root.setPadding(pad, Math.round(10f * d), pad, Math.round(6f * d));

                    // Mini screen preview host showing cloud width, vertical height, violet tint, opacity & live animation!
                    final android.widget.FrameLayout phoneStage = new android.widget.FrameLayout(context);
                    android.graphics.drawable.GradientDrawable stageBg = new android.graphics.drawable.GradientDrawable();
                    stageBg.setColor(android.graphics.Color.parseColor("#13151D"));
                    stageBg.setCornerRadius(14f * d);
                    phoneStage.setBackground(stageBg);
                    final int stageH = Math.round(138f * d);
                    final android.widget.LinearLayout dialogRoot = new android.widget.LinearLayout(context);
                    dialogRoot.setOrientation(android.widget.LinearLayout.VERTICAL);
                    android.widget.LinearLayout.LayoutParams stageLp = new android.widget.LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT, stageH);
                    stageLp.leftMargin = pad;
                    stageLp.rightMargin = pad;
                    stageLp.topMargin = Math.round(10f * d);
                    stageLp.bottomMargin = Math.round(6f * d);
                    dialogRoot.addView(phoneStage, stageLp);

                    // Faint keyboard bar at bottom of mini stage
                    android.view.View kbHint = new android.view.View(context);
                    android.graphics.drawable.GradientDrawable kbBg = new android.graphics.drawable.GradientDrawable();
                    kbBg.setColor(android.graphics.Color.argb(45, 255, 255, 255));
                    kbBg.setCornerRadius(8f * d);
                    kbHint.setBackground(kbBg);
                    android.widget.FrameLayout.LayoutParams kbLp = new android.widget.FrameLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT, Math.round(34f * d), android.view.Gravity.BOTTOM);
                    kbLp.leftMargin = Math.round(10f * d);
                    kbLp.rightMargin = Math.round(10f * d);
                    kbLp.bottomMargin = Math.round(8f * d);
                    phoneStage.addView(kbHint, kbLp);

                    final com.akshaykadam.pixelboard.extension.govorun.ReikoVoicePillOverlay.CloudGlowBgView cloudPreview =
                            new com.akshaykadam.pixelboard.extension.govorun.ReikoVoicePillOverlay.CloudGlowBgView(context, softnessCur);
                    final int cloudH = Math.round(56f * d);
                    final android.widget.FrameLayout.LayoutParams cpLp = new android.widget.FrameLayout.LayoutParams(
                            Math.round(260f * d), cloudH, android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
                    phoneStage.addView(cloudPreview, cpLp);

                    final android.widget.TextView previewText = new android.widget.TextView(context);
                    previewText.setTextColor(android.graphics.Color.parseColor("#F8FAFC"));
                    previewText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12.5f);
                    previewText.setSingleLine(true);
                    previewText.setShadowLayer(4f * d, 0f, 1f * d, android.graphics.Color.argb(140, 0, 0, 0));
                    android.widget.FrameLayout.LayoutParams ptLp = new android.widget.FrameLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                            android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
                    phoneStage.addView(previewText, ptLp);

                    final android.widget.TextView lblViolet = new android.widget.TextView(context);
                    final android.widget.TextView lblOpacity = new android.widget.TextView(context);
                    final android.widget.TextView lblWidth = new android.widget.TextView(context);
                    final android.widget.TextView lblTop = new android.widget.TextView(context);
                    final android.widget.TextView lblWave = new android.widget.TextView(context);
                    final android.widget.TextView lblFont = new android.widget.TextView(context);
                    final android.widget.TextView lblOrganic = new android.widget.TextView(context);
                    final android.widget.Button btnAnim = new android.widget.Button(context);

                    final Runnable refreshPreview = () -> {
                        int stW = phoneStage.getWidth();
                        if (stW <= 0) stW = Math.round(290f * d);
                        int cw = Math.round(stW * (vState[2] / 100f));
                        int topPx = Math.round((stageH - cloudH) * (vState[3] / 40f) * 0.68f);
                        cpLp.width = cw;
                        cpLp.topMargin = Math.max(2, topPx);
                        cloudPreview.setLayoutParams(cpLp);
                        cloudPreview.setPreviewParams(vState[0], vState[1], softnessCur, styleState[0], vState[6], vState[7]);

                        ptLp.topMargin = cpLp.topMargin + Math.round(19f * d);
                        previewText.setLayoutParams(ptLp);

                        previewText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, vState[5]);
                        lblViolet.setText("Фиолетовость: " + vState[0] + "%");
                        lblOpacity.setText("Плотность фона: " + vState[1] + "%");
                        lblWidth.setText("Ширина облачка: " + vState[2] + "%");
                        lblTop.setText("Высота (отступ сверху): " + vState[3] + "%");
                        lblWave.setText("Размер осциллограммы: " + vState[4] + "%");
                        lblFont.setText("Размер шрифта: " + vState[5] + " sp");
                        lblOrganic.setText("Неровность / облачность краёв: " + vState[6] + "%");
                        boolean isMist = GboardVoiceSelectorSettings.CLOUD_ANIM_MIST.equals(animState[0]);
                        btnAnim.setText(isMist ? "Анимация: Из тумана (нажми для смены)" : "Анимация: Телесуфлёр (нажми для смены)");
                    };

                    // Live text animation timer inside preview dialog
                    final String sample = "Привет, Рэйко — это живое превью облачка с выделением слова";
                    final String[] words = sample.split(" ");
                    final int[] tickIdx = new int[] { 2 };
                    final android.os.Handler animH = new android.os.Handler(android.os.Looper.getMainLooper());
                    final boolean[] alive = new boolean[] { true };
                    final Runnable animTick = new Runnable() {
                        @Override
                        public void run() {
                            if (!alive[0]) return;
                            int idx = tickIdx[0] % words.length;
                            boolean isMist = GboardVoiceSelectorSettings.CLOUD_ANIM_MIST.equals(animState[0]);
                            int start = isMist ? Math.max(0, idx - 2) : Math.max(0, idx - 4);
                            StringBuilder sb = new StringBuilder();
                            for (int i = start; i <= idx; i++) {
                                if (i > start) sb.append(' ');
                                sb.append(words[i]);
                            }
                            String txt = sb.toString();
                            android.text.SpannableStringBuilder ssb = new android.text.SpannableStringBuilder(txt);
                            int sp = txt.lastIndexOf(' ');
                            int bs = (sp >= 0 && sp + 1 < txt.length()) ? sp + 1 : 0;
                            ssb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), bs, txt.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                            previewText.setText(ssb);
                            if (isMist) {
                                previewText.setAlpha(0.35f);
                                previewText.animate().alpha(1f).setDuration(260L).start();
                            } else {
                                previewText.setAlpha(1f);
                            }
                            tickIdx[0] = tickIdx[0] + 1;
                            animH.postDelayed(this, isMist ? 900L : 520L);
                        }
                    };

                    btnAnim.setOnClickListener(v -> {
                        animState[0] = GboardVoiceSelectorSettings.CLOUD_ANIM_MIST.equals(animState[0])
                                ? GboardVoiceSelectorSettings.CLOUD_ANIM_TELEPROMPTER
                                : GboardVoiceSelectorSettings.CLOUD_ANIM_MIST;
                        refreshPreview.run();
                    });
                    android.widget.LinearLayout.LayoutParams btnLp = new android.widget.LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                    // 29.28: Removed dead Капсула/Плашка/Неон style buttons (borderless cloud is unified)

                    btnLp.topMargin = Math.round(8f * d);
                    root.addView(btnAnim, btnLp);

                    // 29.2: Transparent Settings & Dialog while dragging Высота so the real-position cloud is 100% unobstructed!
                    final android.view.ViewGroup activityDecor = (getWindow() != null && getWindow().getDecorView() instanceof android.view.ViewGroup)
                            ? (android.view.ViewGroup) getWindow().getDecorView() : null;
                    final android.app.AlertDialog[] dlgRef = new android.app.AlertDialog[1];
                    final android.widget.SeekBar[] seekBars = new android.widget.SeekBar[7];
                    final android.graphics.drawable.Drawable[] savedDlgBg = new android.graphics.drawable.Drawable[1];
                    final float[] savedDim = new float[] { 0.5f };
                    final boolean[] heightDragMode = new boolean[] { false };
                    final android.widget.FrameLayout[] livePosOverlay = new android.widget.FrameLayout[1];
                    final com.akshaykadam.pixelboard.extension.govorun.ReikoVoicePillOverlay.CloudGlowBgView[] livePosBg =
                            new com.akshaykadam.pixelboard.extension.govorun.ReikoVoicePillOverlay.CloudGlowBgView[1];
                    final android.widget.TextView[] livePosLbl = new android.widget.TextView[1];
                    final java.util.function.Consumer<Boolean> setHeightDragVisuals = (dragging) -> {
                        boolean on = Boolean.TRUE.equals(dragging);
                        if (heightDragMode[0] == on) return;
                        heightDragMode[0] = on;
                        try {
                            android.app.AlertDialog ad = dlgRef[0];
                            if (ad != null && ad.getWindow() != null) {
                                android.view.Window win = ad.getWindow();
                                if (on) {
                                    savedDlgBg[0] = win.getDecorView().getBackground();
                                    savedDim[0] = win.getAttributes() != null ? win.getAttributes().dimAmount : 0.5f;
                                    win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
                                    win.setDimAmount(0f);
                                } else {
                                    if (savedDlgBg[0] != null) {
                                        win.setBackgroundDrawable(savedDlgBg[0]);
                                    }
                                    win.setDimAmount(savedDim[0]);
                                }
                                android.view.View dlgDecor = win.getDecorView();
                                int titleId = context.getResources().getIdentifier("topPanel", "id", "android");
                                int btnId = context.getResources().getIdentifier("buttonPanel", "id", "android");
                                if (titleId != 0) {
                                    android.view.View tp = dlgDecor.findViewById(titleId);
                                    if (tp != null) tp.setAlpha(on ? 0f : 1f);
                                }
                                if (btnId != 0) {
                                    android.view.View bp = dlgDecor.findViewById(btnId);
                                    if (bp != null) bp.setAlpha(on ? 0f : 1f);
                                }
                            }
                            for (int ci = 0; ci < root.getChildCount(); ci++) {
                                android.view.View ch = root.getChildAt(ci);
                                boolean keep = (ch == lblTop || ch == seekBars[3]);
                                ch.setAlpha(on ? (keep ? 1f : 0f) : 1f);
                            }
                            if (on) {
                                android.graphics.drawable.GradientDrawable pillBg = new android.graphics.drawable.GradientDrawable();
                                pillBg.setColor(android.graphics.Color.argb(185, 18, 20, 28));
                                pillBg.setCornerRadius(12f * d);
                                lblTop.setBackground(pillBg);
                                lblTop.setPadding(Math.round(10f * d), Math.round(4f * d), Math.round(10f * d), Math.round(4f * d));
                                lblTop.setTextColor(android.graphics.Color.WHITE);
                                if (seekBars[3] != null) {
                                    android.graphics.drawable.GradientDrawable sbBg = new android.graphics.drawable.GradientDrawable();
                                    sbBg.setColor(android.graphics.Color.argb(185, 18, 20, 28));
                                    sbBg.setCornerRadius(12f * d);
                                    seekBars[3].setBackground(sbBg);
                                }
                            } else {
                                lblTop.setBackground(null);
                                lblTop.setPadding(0, 0, 0, 0);
                                if (seekBars[3] != null) seekBars[3].setBackground(null);
                            }
                            if (activityDecor != null && activityDecor.getChildCount() > 0) {
                                android.view.View contentChild = activityDecor.getChildAt(0);
                                if (contentChild != null && contentChild != livePosOverlay[0]) {
                                    contentChild.setAlpha(on ? 0.08f : 1f);
                                }
                            }
                        } catch (Throwable ignored) {}
                    };
                    final Runnable hideLivePosOverlay = () -> {
                        setHeightDragVisuals.accept(false);
                        if (activityDecor != null && livePosOverlay[0] != null) {
                            try { activityDecor.removeView(livePosOverlay[0]); } catch (Throwable ignored) {}
                            livePosOverlay[0] = null;
                            livePosBg[0] = null;
                            livePosLbl[0] = null;
                        }
                    };
                    final Runnable showOrUpdateLivePosOverlay = () -> {
                        if (activityDecor == null) return;
                        animH.removeCallbacks(hideLivePosOverlay);
                        setHeightDragVisuals.accept(true);
                        int decorW = activityDecor.getWidth();
                        int decorH = activityDecor.getHeight();
                        if (decorW <= 0 || decorH <= 0) return;
                        int pillW = Math.round(decorW * (vState[2] / 100f));
                        int pillH = Math.round(58f * d);
                        int topY = Math.round(decorH * (vState[3] / 100f));
                        topY = Math.max(0, Math.min(topY, Math.max(0, decorH - pillH)));
                        if (livePosOverlay[0] == null) {
                            android.widget.FrameLayout box = new android.widget.FrameLayout(context);
                            box.setClickable(false);
                            box.setFocusable(false);
                            box.setElevation(24f * d);
                            com.akshaykadam.pixelboard.extension.govorun.ReikoVoicePillOverlay.CloudGlowBgView bg =
                                    new com.akshaykadam.pixelboard.extension.govorun.ReikoVoicePillOverlay.CloudGlowBgView(context, softnessCur);
                            box.addView(bg, new android.widget.FrameLayout.LayoutParams(
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT));
                            android.widget.TextView tv = new android.widget.TextView(context);
                            tv.setTextColor(android.graphics.Color.WHITE);
                            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13.5f);
                            tv.setGravity(android.view.Gravity.CENTER);
                            tv.setShadowLayer(4f * d, 0f, 1f * d, android.graphics.Color.argb(170, 0, 0, 0));
                            box.addView(tv, new android.widget.FrameLayout.LayoutParams(
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT));
                            android.widget.FrameLayout.LayoutParams olp = new android.widget.FrameLayout.LayoutParams(
                                    pillW, pillH, android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
                            olp.topMargin = topY;
                            activityDecor.addView(box, olp);
                            livePosOverlay[0] = box;
                            livePosBg[0] = bg;
                            livePosLbl[0] = tv;
                        } else {
                            android.widget.FrameLayout.LayoutParams olp =
                                    (android.widget.FrameLayout.LayoutParams) livePosOverlay[0].getLayoutParams();
                            olp.width = pillW;
                            olp.topMargin = topY;
                            livePosOverlay[0].setLayoutParams(olp);
                        }
                        if (livePosBg[0] != null) {
                            livePosBg[0].setPreviewParams(vState[0], vState[1], softnessCur, styleState[0], vState[6], vState[7]);
                        }
                        if (livePosLbl[0] != null) {
                            String warn = vState[3] < 5 ? "  (зона статус-бара)" : "";
                            livePosLbl[0].setText("Облачко здесь: " + vState[3] + "%" + warn);
                        }
                    };

                    final int[] mins = new int[] { 0, 10, 65, 0, 60, 11, 0 };
                    final int[] maxs = new int[] { 100, 96, 96, 40, 180, 20, 100 };
                    final android.widget.TextView[] lbls = new android.widget.TextView[] { lblViolet, lblOpacity, lblWidth, lblTop, lblWave, lblFont, lblOrganic };
                    for (int si = 0; si < 7; si++) {
                        final int idx = si;
                        lbls[idx].setTextSize(13f);
                        android.widget.LinearLayout.LayoutParams llp = new android.widget.LinearLayout.LayoutParams(
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                        llp.topMargin = Math.round(8f * d);
                        root.addView(lbls[idx], llp);
                        android.widget.SeekBar sb = new android.widget.SeekBar(context);
                        seekBars[idx] = sb;
                        sb.setMax(maxs[idx] - mins[idx]);
                        sb.setProgress(Math.max(0, Math.min(maxs[idx] - mins[idx], vState[idx] - mins[idx])));
                        sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                            @Override
                            public void onProgressChanged(android.widget.SeekBar bar, int progress, boolean fromUser) {
                                vState[idx] = mins[idx] + progress;
                                refreshPreview.run();
                                if (fromUser && idx == 3) {
                                    showOrUpdateLivePosOverlay.run();
                                }
                            }
                            @Override
                            public void onStartTrackingTouch(android.widget.SeekBar bar) {
                                if (idx == 3) showOrUpdateLivePosOverlay.run();
                            }
                            @Override
                            public void onStopTrackingTouch(android.widget.SeekBar bar) {
                                if (idx == 3) animH.postDelayed(hideLivePosOverlay, 600L);
                            }
                        });
                        root.addView(sb);
                    }

                    // 29.17: Circular accent color palette
                    final int[] accentState = new int[] { GboardVoiceSelectorSettings.getCloudAccentColor(context) };
                    android.widget.TextView lblAccent = new android.widget.TextView(context);
                    lblAccent.setText("Цвет акцента");
                    lblAccent.setTextSize(13f);
                    android.widget.LinearLayout.LayoutParams acLblLp = new android.widget.LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                    acLblLp.topMargin = Math.round(10f * d);
                    root.addView(lblAccent, acLblLp);

                    android.widget.LinearLayout paletteRow = new android.widget.LinearLayout(context);
                    paletteRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
                    paletteRow.setPadding(0, Math.round(6f * d), 0, Math.round(6f * d));
                    final int[] palette = new int[] {
                            0xFF9B72CB, 0xFF4285F4, 0xFFD96570, 0xFF10B981, 0xFFF59E0B, 0xFF06B6D4, 0xFFCBD5E1
                    };
                    final android.view.View[] swatchViews = new android.view.View[palette.length];
                    for (int pi = 0; pi < palette.length; pi++) {
                        final int col = palette[pi];
                        final int pIdx = pi;
                        android.view.View sw = new android.view.View(context);
                        int swSz = Math.round(30f * d);
                        android.widget.LinearLayout.LayoutParams swLp = new android.widget.LinearLayout.LayoutParams(swSz, swSz);
                        swLp.rightMargin = Math.round(8f * d);
                        android.graphics.drawable.GradientDrawable swBg = new android.graphics.drawable.GradientDrawable();
                        swBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                        swBg.setColor(col);
                        if (col == accentState[0]) {
                            swBg.setStroke(Math.round(2.5f * d), android.graphics.Color.WHITE);
                        }
                        sw.setBackground(swBg);
                        sw.setOnClickListener(v -> {
                            accentState[0] = col;
                            for (int k = 0; k < swatchViews.length; k++) {
                                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                                bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                                bg.setColor(palette[k]);
                                if (k == pIdx) bg.setStroke(Math.round(2.5f * d), android.graphics.Color.WHITE);
                                swatchViews[k].setBackground(bg);
                            }
                        });
                        swatchViews[pi] = sw;
                        paletteRow.addView(sw, swLp);
                    }
                    root.addView(paletteRow);

                    android.widget.ScrollView svWrap = new android.widget.ScrollView(context);
                    svWrap.addView(root);
                    dialogRoot.addView(svWrap, new android.widget.LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT, Math.round(310f * d)));
                    android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(context)
                            .setTitle("Настройка облачка")
                            .setView(dialogRoot)
                            .setPositiveButton("Сохранить", (d1, w1) -> {
                                GboardVoiceSelectorSettings.setCloudViolet(context, vState[0]);
                                GboardVoiceSelectorSettings.setCloudOpacity(context, vState[1]);
                                GboardVoiceSelectorSettings.setCloudWidthPct(context, vState[2]);
                                GboardVoiceSelectorSettings.setCloudTopPct(context, vState[3]);
                                GboardVoiceSelectorSettings.setCloudWaveScale(context, vState[4]);
                                GboardVoiceSelectorSettings.setCloudTextSp(context, vState[5]);
                                GboardVoiceSelectorSettings.setCloudOrganic(context, vState[6]);
                                GboardVoiceSelectorSettings.setCloudLensBlur(context, vState[7]);
                                GboardVoiceSelectorSettings.setCloudAnimMode(context, animState[0]);
                                GboardVoiceSelectorSettings.setCloudStyle(context, styleState[0]);
                                GboardVoiceSelectorSettings.setCloudAccentColor(context, accentState[0]);
                                Toast.makeText(context, "Облачко сохранено (" + GboardVoiceSelectorSettings.describeCloudStyle(styleState[0]) + ")", Toast.LENGTH_SHORT).show();
                                renderCurrentScreenSafely();
                            })
                            .setNeutralButton("Сбросить", (d2, w2) -> {
                                GboardVoiceSelectorSettings.setCloudViolet(context, 48);
                                GboardVoiceSelectorSettings.setCloudOpacity(context, 78);
                                GboardVoiceSelectorSettings.setCloudWidthPct(context, 86);
                                GboardVoiceSelectorSettings.setCloudTopPct(context, 12);
                                GboardVoiceSelectorSettings.setCloudWaveScale(context, 100);
                                GboardVoiceSelectorSettings.setCloudTextSp(context, 14);
                                GboardVoiceSelectorSettings.setCloudOrganic(context, 42);
                                GboardVoiceSelectorSettings.setCloudLensBlur(context, 8);
                                GboardVoiceSelectorSettings.setCloudAccentColor(context, GboardVoiceSelectorSettings.DEFAULT_CLOUD_ACCENT_COLOR);
                                Toast.makeText(context, "Внешний вид облачка сброшен", Toast.LENGTH_SHORT).show();
                                renderCurrentScreenSafely();
                            })
                            .setNegativeButton("Отмена", null)
                            .create();
                    dlgRef[0] = dlg;
                    dlg.setOnDismissListener(di -> {
                        alive[0] = false;
                        hideLivePosOverlay.run();
                        animH.removeCallbacksAndMessages(null);
                        previewText.animate().cancel();
                    });
                    dlg.show();
                    phoneStage.post(() -> {
                        refreshPreview.run();
                        animH.post(animTick);
                    });
                }));
        int voiceDraftCount = com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceDraftStore.getCount(context);
        draftDiagRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Черновики голоса (" + voiceDraftCount + ")",
                voiceDraftCount == 0
                        ? "Отдельный буфер для недовставленных диктовок — системный буфер обмена не засоряется."
                        : "Недовставленные при сворачивании фразы. Нажми, чтобы скопировать нужную или удалить.",
                true,
                () -> {
                    final java.util.List<com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceDraftStore.DraftEntry> drafts =
                            com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceDraftStore.listDrafts(context);
                    if (drafts.isEmpty()) {
                        Toast.makeText(context, "Черновики голоса пока пусты", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String[] labels = new String[drafts.size()];
                    for (int i = 0; i < drafts.size(); i++) {
                        com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceDraftStore.DraftEntry e = drafts.get(i);
                        String preview = e.text.length() > 70 ? e.text.substring(0, 70) + "…" : e.text;
                        labels[i] = "[" + com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceDraftStore.formatTime(e.ts) + "] " + preview;
                    }
                    new android.app.AlertDialog.Builder(context)
                            .setTitle("Черновики голоса (" + drafts.size() + ")")
                            .setItems(labels, (di, which) -> {
                                final com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceDraftStore.DraftEntry picked = drafts.get(which);
                                new android.app.AlertDialog.Builder(context)
                                        .setTitle("Черновик " + com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceDraftStore.formatTime(picked.ts))
                                        .setMessage(picked.text)
                                        .setPositiveButton("В буфер обмена", (d2, w2) -> {
                                            try {
                                                android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                                        context.getSystemService(Context.CLIPBOARD_SERVICE);
                                                if (cm != null) {
                                                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Рэйко (черновик)", picked.text));
                                                    Toast.makeText(context, "Скопировано в обычный буфер", Toast.LENGTH_SHORT).show();
                                                }
                                            } catch (Throwable ignored) {}
                                        })
                                        .setNeutralButton("Удалить", (d2, w2) -> {
                                            com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceDraftStore.removeDraftAt(context, which);
                                            renderCurrentScreenSafely();
                                        })
                                        .setNegativeButton("Закрыть", null)
                                        .show();
                            })
                            .setNeutralButton("Очистить всё", (di, w) -> {
                                com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceDraftStore.clearAll(context);
                                Toast.makeText(context, "Черновики голоса очищены", Toast.LENGTH_SHORT).show();
                                renderCurrentScreenSafely();
                            })
                            .setNegativeButton("Закрыть", null)
                            .show();
                }));
        svGroupRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Сбросить все образцы голоса",
                "Удалит сохранённые профили (модель останется на устройстве).",
                true,
                () -> {
                    com.akshaykadam.pixelboard.extension.govorun.ReikoSpeakerVerifier.clearProfiles(context);
                    Toast.makeText(context, "Образцы голоса сброшены", Toast.LENGTH_SHORT).show();
                    renderCurrentScreenSafely();
                }));

        List<GboardPatchesSettingsContract.Row> aboutRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        aboutRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Версия сборки: (270102-1815-29.70-PREBETA) Рэйко Пребета",
                "Открытые компоненты: PixelBoard (GPLv3), sherpa-onnx (Apache-2.0), GigaAM-v4 (MIT).",
                true,
                () -> Toast.makeText(context, "Рэйко Пребета 270102-1815-29.70-PREBETA • GPLv3 / Apache-2.0 / MIT", Toast.LENGTH_LONG).show()));
        aboutRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Пребета 29.70: Замена тулбара капсулой (" + (com.akshaykadam.pixelboard.extension.govorun.ReikoPreBetaFeatures.isReplaceToolbarEnabled(context) ? "ВКЛ" : "ВЫКЛ") + ")",
                "Опция полной замены стокового тулбара Gboard стеклом 0x9E с fallback на сток при сбое.",
                true,
                () -> {
                    boolean next = !com.akshaykadam.pixelboard.extension.govorun.ReikoPreBetaFeatures.isReplaceToolbarEnabled(context);
                    com.akshaykadam.pixelboard.extension.govorun.ReikoPreBetaFeatures.setReplaceToolbarEnabled(context, next);
                    Toast.makeText(context, "Замена тулбара капсулой: " + (next ? "ВКЛ" : "ВЫКЛ"), Toast.LENGTH_SHORT).show();
                    renderCurrentScreenSafely();
                }));
        aboutRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Пребета 29.70: O-Haptics и микрофон в капсуле",
                "Микрофон внутри капсулы: " + (com.akshaykadam.pixelboard.extension.govorun.ReikoPreBetaFeatures.isMicInCapsuleEnabled(context) ? "ВКЛ" : "ВЫКЛ") + " • O-Haptics: " + (com.akshaykadam.pixelboard.extension.govorun.ReikoPreBetaFeatures.isOHapticsEnabled(context) ? "ВКЛ" : "ВЫКЛ"),
                true,
                () -> {
                    final boolean curMic = com.akshaykadam.pixelboard.extension.govorun.ReikoPreBetaFeatures.isMicInCapsuleEnabled(context);
                    final boolean curHap = com.akshaykadam.pixelboard.extension.govorun.ReikoPreBetaFeatures.isOHapticsEnabled(context);
                    final String[] items = new String[] {
                            (curMic ? "✓ " : "○ ") + "Микрофон внутри капсулы",
                            (curHap ? "✓ " : "○ ") + "Профиль O-Haptics (ColorOS 17)"
                    };
                    new android.app.AlertDialog.Builder(context)
                            .setTitle("Рэйко Пребета 29.70")
                            .setItems(items, (dPb, idxPb) -> {
                                if (idxPb == 0) {
                                    com.akshaykadam.pixelboard.extension.govorun.ReikoPreBetaFeatures.setMicInCapsuleEnabled(context, !curMic);
                                } else {
                                    com.akshaykadam.pixelboard.extension.govorun.ReikoPreBetaFeatures.setOHapticsEnabled(context, !curHap);
                                }
                                renderCurrentScreenSafely();
                            })
                            .setNegativeButton("Закрыть", null)
                            .show();
                }));
        aboutRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Диагностика хуков (Hook Health)",
                "Проверка статуса капсулы, микрофона, PCM-гарда (0 WAV) и пакета prebeta.",
                true,
                () -> new android.app.AlertDialog.Builder(context)
                        .setTitle("Hook Health • Пребета 29.70")
                        .setMessage(com.akshaykadam.pixelboard.extension.govorun.ReikoPreBetaFeatures.buildDiagnosticsReport(context))
                        .setPositiveButton("ОК", null)
                        .show()));

        // 0925-20: Clean thematic grouping + live 3-variant menu switcher (Табы / Хаб 2×2 / Аккордеон)
        String curLayout = GboardVoiceSelectorSettings.getSettingsLayout(context);
        String curTab = GboardVoiceSelectorSettings.getSettingsTab(context);
        List<GboardPatchesSettingsContract.Row> modeRows = new ArrayList<GboardPatchesSettingsContract.Row>();
        modeRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Вид меню (тест 3 вариантов): " + GboardVoiceSelectorSettings.describeSettingsLayout(curLayout),
                "Переключение на лету: Табы • Хаб 2×2 • Аккордеон (чистые карточки без рамок)",
                true,
                () -> {
                    final String[] labels = new String[] { "1 · Табы сверху", "2 · Хаб 2×2 (обзор)", "3 · Аккордеон (списком)" };
                    final String[] keys = new String[] {
                            GboardVoiceSelectorSettings.LAYOUT_TABS,
                            GboardVoiceSelectorSettings.LAYOUT_HUB,
                            GboardVoiceSelectorSettings.LAYOUT_ACCORDION
                    };
                    new android.app.AlertDialog.Builder(context)
                            .setTitle("Выбор компоновки меню")
                            .setItems(labels, (d0, idx0) -> {
                                GboardVoiceSelectorSettings.setSettingsLayout(context, keys[idx0]);
                                renderCurrentScreenSafely();
                            })
                            .setNegativeButton("Закрыть", null)
                            .show();
                }));
        final List<GboardPatchesSettingsContract.Row> afterDictationRows = new ArrayList<GboardPatchesSettingsContract.Row>();
        liveEngineVoiceRows = engineVoiceRows;
        liveSoundHeadsetRows = soundHeadsetRows;
        liveSvGroupRows = svGroupRows;
        liveCloudGroupRows = cloudGroupRows;
        liveDraftDiagRows = draftDiagRows;
        liveRamblerRows = ramblerRows;
        liveAfterDictationRows = afterDictationRows;
        if (!GboardVoiceSelectorSettings.LAYOUT_TABS.equals(curLayout)) {
            sections.add(new GboardPatchesSettingsContract.Section("🧩 Компоновка меню", modeRows));
        }
        if (GboardVoiceSelectorSettings.LAYOUT_TABS.equals(curLayout)) {
            // 29.6: Populated cleanly at the bottom once govorunRows & uiRows are built
        } else if (GboardVoiceSelectorSettings.LAYOUT_HUB.equals(curLayout)) {
            List<GboardPatchesSettingsContract.Row> hubRows = new ArrayList<GboardPatchesSettingsContract.Row>();
            hubRows.add(new GboardPatchesSettingsContract.NavigationRow(
                    "Движки диктовки (TinyASR / GigaAM-v4)",
                    "Выбор офлайн-движка тумблерами, статус моделей, скачивание и пояснения",
                    true, () -> openReikoEnginesSubmenu(context)));
            hubRows.add(new GboardPatchesSettingsContract.NavigationRow(
                    "Локальная LLM и улучшение текста (И✨)",
                    ReikoLocalLlmEngine.getStatusSummary(context),
                    true, () -> openReikoLlmSubmenu(context)));
            hubRows.add(new GboardPatchesSettingsContract.NavigationRow(
                    "Конвейер распознавания и словарь",
                    "Пунктуация, словарь, микрофон, шумодав и параметры GigaAM-v4",
                    true, () -> openReikoPipelineSubmenu(context, engineVoiceRows, draftDiagRows)));
            hubRows.add(new GboardPatchesSettingsContract.NavigationRow(
                    "Отпечаток голоса (3D-Speaker)",
                    "Только для GigaAM-v4 • Распознавание только твоего голоса",
                    true, () -> openReikoVoiceprintSubmenu(context, svGroupRows)));
            hubRows.add(new GboardPatchesSettingsContract.NavigationRow(
                    "Облачко и индикация",
                    "Живой текст (1/2/3 строки), подсветка, превью — независимо от Fluid Cloud",
                    true, () -> openReikoCloudSubmenu(context, ramblerRows, cloudGroupRows)));
            hubRows.add(new GboardPatchesSettingsContract.NavigationRow(
                    "Звук, гарнитура и после диктовки",
                    "Buds Pro 4 LE Audio, фокус звука, буфер памяти и выгрузка из RAM",
                    true, () -> openReikoAudioAfterSubmenu(context, soundHeadsetRows, afterDictationRows)));
            sections.add(new GboardPatchesSettingsContract.Section("Хаб настроек (нажми, чтобы открыть раздел)", hubRows));
            sections.add(new GboardPatchesSettingsContract.Section("О программе", aboutRows));
        } else {
            // Accordion layout: collapsible single-screen categories with status badges
            String[][] accDefs = new String[][] {
                    { "cloud", "Облачко и стиль", curStyleName + " • " + curAnimName },
                    { "voice", "Голос и движок", "GigaAM-v4 • VAD" },
                    { "audio", "Звук и гарнитура", "LE Audio • Авто" },
                    { "sv", "Отпечаток голоса", "Только я" },
                    { "system", "Черновики и отладка", "Черновики: " + voiceDraftCount }
            };
            List<List<GboardPatchesSettingsContract.Row>> accLists = new ArrayList<List<GboardPatchesSettingsContract.Row>>();
            accLists.add(cloudGroupRows);
            accLists.add(engineVoiceRows);
            accLists.add(soundHeadsetRows);
            accLists.add(svGroupRows);
            accLists.add(draftDiagRows);
            String accOpen = GboardVoiceSelectorSettings.getAccordionOpenSection(context);
            for (int ai = 0; ai < accDefs.length; ai++) {
                final String ak = accDefs[ai][0];
                boolean isOpen = ak.equals(accOpen);
                List<GboardPatchesSettingsContract.Row> block = new ArrayList<GboardPatchesSettingsContract.Row>();
                block.add(new GboardPatchesSettingsContract.ActionRow(
                        (isOpen ? "▾ " : "▸ ") + accDefs[ai][1],
                        accDefs[ai][2] + (isOpen ? " — нажми, чтобы свернуть" : " — нажми, чтобы раскрыть"),
                        true,
                        () -> {
                            GboardVoiceSelectorSettings.setAccordionOpenSection(context, isOpen ? "none" : ak);
                            renderCurrentScreenSafely();
                        }));
                if (isOpen) {
                    block.addAll(accLists.get(ai));
                }
                sections.add(new GboardPatchesSettingsContract.Section(accDefs[ai][1], block));
            }
            sections.add(new GboardPatchesSettingsContract.Section("О программе", aboutRows));
        }
        List<GboardPatchesSettingsContract.Row> govorunRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        // 29.1: Legacy Govorun / Google / Rambler voice engine toggles removed; GigaAM-v4 is always active.
        GboardVoiceSelectorSettings.ensureSyncedToDeviceStorage(context);
        govorunRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Скопировать диагностику (лог + телеметрия)",
                com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceLogger.getLastLine(context),
                true,
                () -> {
                    com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceLogger.copyToClipboard(context);
                    renderCurrentScreenSafely();
                }));
        govorunRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Поделиться диагностикой (лог + телеметрия)",
                "Единый пакет Snapshot + JSONL (координаты, CE/DE, права, тайминги, RMS).",
                true,
                () -> com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceLogger.shareLog(context)));
        boolean audioDbgOn = com.akshaykadam.pixelboard.extension.govorun.ReikoAudioDebugStore.isEnabled(context);
        int audioDbgCount = com.akshaykadam.pixelboard.extension.govorun.ReikoAudioDebugStore.getSavedCount(context);
        govorunRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Записывать аудио для отладки (8 кГц)",
                "Сохраняет последние 30 диктовок (WAV 8 кГц + распознанный текст + RMS) с автоудалением через 48 ч. По умолчанию выкл.",
                true,
                audioDbgOn,
                value -> {
                    com.akshaykadam.pixelboard.extension.govorun.ReikoAudioDebugStore.setEnabled(context, value);
                    renderCurrentScreenSafely();
                }));
        govorunRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Экспорт диагностики + аудио (.zip) — " + audioDbgCount + " WAV",
                "Сохраняет в Загрузки и открывает Поделиться: телеметрия нажатий/фризов, manifest.jsonl и WAV-записи.",
                true,
                () -> com.akshaykadam.pixelboard.extension.govorun.ReikoAudioDebugStore.exportAndShareZip(
                        context,
                        com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceLogger.getBuildCode())));
        govorunRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Очистить лог, телеметрию и WAV",
                "Сбросить накопленные события, счётчики фризов и отладочные аудиозаписи перед новым тестом.",
                true,
                () -> {
                    com.akshaykadam.pixelboard.extension.govorun.ReikoVoiceLogger.clear(context);
                    com.akshaykadam.pixelboard.extension.govorun.ReikoAudioDebugStore.clear(context);
                    com.akshaykadam.pixelboard.extension.govorun.ReikoScreenDebugStore.clear(context);
                    renderCurrentScreenSafely();
                }));
        boolean gigaReady = ReikoGigaAmManager.isModelReady(context);
        long gigaMb = Math.max(0L, ReikoGigaAmManager.getInstalledBytes(context) / (1024L * 1024L));
        govorunRows.add(new GboardPatchesSettingsContract.ActionRow(
                gigaReady ? "GigaAM-v4 (Офлайн): готова ✓" : "Скачать GigaAM-v4 (~248 МБ)",
                gigaReady
                        ? "Модель RNN-T INT8 загружена (" + gigaMb + " МБ, MIT). Пунктуация и «ё» встроены."
                        : "Открытые веса ai-sage/GigaAM-v4 (MIT). Загрузка по HTTPS с атомарной записью.",
                true,
                () -> ReikoVoiceRouter.triggerGigaAmDownload(
                        context, this::renderCurrentScreenSafely)));
        final boolean aiImproveLlmOn = GboardVoiceSelectorSettings.isLocalLlmEnabled(context);
        final String aiImproveEndpoint = GboardVoiceSelectorSettings.getLocalLlmEndpoint(context);
        final String aiImproveStyle = GboardVoiceSelectorSettings.getLlmDefaultStyle(context);
        final String aiSelUiMode = GboardVoiceSelectorSettings.getAiSelectionUiMode(context);
        String aiEngineSummary = !aiImproveLlmOn
                ? "Выключено (0 мс правила)"
                : (!aiImproveEndpoint.isEmpty() ? "HTTP-сервер" : ReikoLocalLlmEngine.getStatusSummary(context));
        govorunRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Улучшение текста (ИИ): " + GboardVoiceSelectorSettings.describeAiSelectionUiMode(aiSelUiMode),
                aiEngineSummary + " • нажми для выбора режима И✦ (тулбар/птичка), LLM и стиля.",
                true,
                () -> {
                    final float dd = context.getResources().getDisplayMetrics().density;
                    android.widget.LinearLayout box = new android.widget.LinearLayout(context);
                    box.setOrientation(android.widget.LinearLayout.VERTICAL);
                    int pH = Math.round(16f * dd);
                    box.setPadding(pH, Math.round(10f * dd), pH, Math.round(6f * dd));

                    android.widget.TextView h1 = new android.widget.TextView(context);
                    h1.setText("Движок улучшения (только реально работающие):");
                    h1.setTextSize(13f);
                    box.addView(h1);

                    final android.widget.RadioGroup rgEngine = new android.widget.RadioGroup(context);
                    final android.widget.RadioButton rbOff = new android.widget.RadioButton(context);
                    rbOff.setText("Выключено (мгновенный словарь 0 мс)");
                    rbOff.setId(101);
                    final android.widget.RadioButton rbLocal = new android.widget.RadioButton(context);
                    rbLocal.setText("Локальная LLM на устройстве (.gguf)");
                    rbLocal.setId(102);
                    final android.widget.RadioButton rbHttp = new android.widget.RadioButton(context);
                    rbHttp.setText("Свой HTTP-сервер (OpenAI / Ollama)");
                    rbHttp.setId(103);
                    rgEngine.addView(rbOff);
                    rgEngine.addView(rbLocal);
                    rgEngine.addView(rbHttp);
                    if (!aiImproveLlmOn) rgEngine.check(101);
                    else if (!aiImproveEndpoint.isEmpty()) rgEngine.check(103);
                    else rgEngine.check(102);
                    box.addView(rgEngine);

                    final android.widget.EditText epEt = new android.widget.EditText(context);
                    epEt.setHint("URL сервера, напр. http://127.0.0.1:11434/v1/chat/completions");
                    epEt.setText(aiImproveEndpoint);
                    epEt.setSingleLine(true);
                    box.addView(epEt);

                    android.widget.TextView h2 = new android.widget.TextView(context);
                    h2.setText("Стиль по умолчанию:");
                    h2.setTextSize(13f);
                    h2.setPadding(0, Math.round(10f * dd), 0, Math.round(2f * dd));
                    box.addView(h2);

                    final android.widget.RadioGroup rgStyle = new android.widget.RadioGroup(context);
                    final android.widget.RadioButton rsCoh = new android.widget.RadioButton(context);
                    rsCoh.setText("Связно");
                    rsCoh.setId(201);
                    final android.widget.RadioButton rsLight = new android.widget.RadioButton(context);
                    rsLight.setText("Лёгкая правка");
                    rsLight.setId(202);
                    final android.widget.RadioButton rsShort = new android.widget.RadioButton(context);
                    rsShort.setText("Короче");
                    rsShort.setId(203);
                    rgStyle.addView(rsCoh);
                    rgStyle.addView(rsLight);
                    rgStyle.addView(rsShort);
                    if (GboardVoiceSelectorSettings.LLM_STYLE_LIGHT.equals(aiImproveStyle)) rgStyle.check(202);
                    else if (GboardVoiceSelectorSettings.LLM_STYLE_SHORTER.equals(aiImproveStyle)) rgStyle.check(203);
                    else rgStyle.check(201);
                    box.addView(rgStyle);

                    final android.widget.CheckBox cbAuto = new android.widget.CheckBox(context);
                    cbAuto.setText("Автоулучшать длинные диктовки (60–10 000 симв.)");
                    cbAuto.setChecked(GboardVoiceSelectorSettings.isLlmAutoImproveEnabled(context));
                    box.addView(cbAuto);

                    final android.widget.CheckBox cbHoldAi = new android.widget.CheckBox(context);
                    cbHoldAi.setText("Удержание микрофона включает ИИ-улучшение");
                    cbHoldAi.setChecked(GboardVoiceSelectorSettings.HOLD_BEHAVIOR_AI.equals(
                            GboardVoiceSelectorSettings.getLlmHoldBehavior(context)));
                    box.addView(cbHoldAi);

                    android.widget.TextView h3 = new android.widget.TextView(context);
                    h3.setText("Кнопка И✦ при выделении текста:");
                    h3.setTextSize(13f);
                    h3.setPadding(0, Math.round(12f * dd), 0, Math.round(2f * dd));
                    box.addView(h3);

                    final android.widget.RadioGroup rgSelUi = new android.widget.RadioGroup(context);
                    final android.widget.RadioButton rbSelToolbar = new android.widget.RadioButton(context);
                    rbSelToolbar.setText("Оверлей на тулбаре (слоты 2–6, 4 квадрата свободны)");
                    rbSelToolbar.setId(301);
                    final android.widget.RadioButton rbSelBird = new android.widget.RadioButton(context);
                    rbSelBird.setText("Плавающая кнопка «как птичка» (перетаскиваемая)");
                    rbSelBird.setId(302);
                    final android.widget.RadioButton rbSelRail = new android.widget.RadioButton(context);
                    rbSelRail.setText("Компактная капсула справа 48 dp (рекомендуется)");
                    rbSelRail.setId(303);
                    rgSelUi.addView(rbSelRail);
                    rgSelUi.addView(rbSelToolbar);
                    rgSelUi.addView(rbSelBird);
                    rgSelUi.check(GboardVoiceSelectorSettings.AI_SEL_UI_VERTICAL_RAIL.equals(aiSelUiMode) ? 303
                            : (GboardVoiceSelectorSettings.AI_SEL_UI_BIRD.equals(aiSelUiMode) ? 302 : 301));
                    box.addView(rgSelUi);

                    final android.widget.CheckBox cbBirdLock = new android.widget.CheckBox(context);
                    cbBirdLock.setText("Зафиксировать позицию «птички» И✦ (запретить перетаскивание)");
                    cbBirdLock.setChecked(GboardVoiceSelectorSettings.isAiBirdLocked(context));
                    box.addView(cbBirdLock);

                    android.widget.TextView tvLlmStatus = new android.widget.TextView(context);
                    tvLlmStatus.setText("Статус LLM: " + ReikoLocalLlmEngine.getStatusSummary(context));
                    tvLlmStatus.setTextSize(11.5f);
                    tvLlmStatus.setPadding(0, Math.round(8f * dd), 0, Math.round(4f * dd));
                    box.addView(tvLlmStatus);

                    android.widget.ScrollView sv = new android.widget.ScrollView(context);
                    sv.addView(box);
                    new android.app.AlertDialog.Builder(context)
                            .setTitle("Улучшение текста (ИИ)")
                            .setView(sv)
                            .setPositiveButton("Сохранить", (d1, w1) -> {
                                int engId = rgEngine.getCheckedRadioButtonId();
                                if (engId == 101) { GboardVoiceSelectorSettings.setLocalLlmEnabled(context, false); } else { showHeavyLlmWarningDialog(context, () -> GboardVoiceSelectorSettings.setLocalLlmEnabled(context, true)); }
                                if (engId == 103) {
                                    GboardVoiceSelectorSettings.setLocalLlmEndpoint(context, epEt.getText() == null ? "" : epEt.getText().toString().trim());
                                } else {
                                    GboardVoiceSelectorSettings.setLocalLlmEndpoint(context, "");
                                }
                                int stId = rgStyle.getCheckedRadioButtonId();
                                String st = stId == 202 ? GboardVoiceSelectorSettings.LLM_STYLE_LIGHT
                                        : (stId == 203 ? GboardVoiceSelectorSettings.LLM_STYLE_SHORTER
                                                : GboardVoiceSelectorSettings.LLM_STYLE_COHERENT);
                                GboardVoiceSelectorSettings.setLlmDefaultStyle(context, st);
                                GboardVoiceSelectorSettings.setLlmAutoImproveEnabled(context, cbAuto.isChecked());
                                GboardVoiceSelectorSettings.setLlmHoldBehavior(context, cbHoldAi.isChecked()
                                        ? GboardVoiceSelectorSettings.HOLD_BEHAVIOR_AI
                                        : GboardVoiceSelectorSettings.HOLD_BEHAVIOR_DICTATE);
                                int selUiId = rgSelUi.getCheckedRadioButtonId();
                                GboardVoiceSelectorSettings.setAiSelectionUiMode(context,
                                        selUiId == 303 ? GboardVoiceSelectorSettings.AI_SEL_UI_VERTICAL_RAIL
                                                : (selUiId == 302 ? GboardVoiceSelectorSettings.AI_SEL_UI_BIRD
                                                        : GboardVoiceSelectorSettings.AI_SEL_UI_TOOLBAR));
                                GboardVoiceSelectorSettings.setAiBirdLocked(context, cbBirdLock.isChecked());
                                renderCurrentScreenSafely();
                            })
                            .setNeutralButton("Сбросить «птичку»", (d1, w1) -> {
                                GboardVoiceSelectorSettings.resetAiBirdPosition(context);
                                Toast.makeText(context, "Позиция «птички» И✦ сброшена", Toast.LENGTH_SHORT).show();
                                renderCurrentScreenSafely();
                            })
                            .setNegativeButton("Отмена", null)
                            .show();
                }));
        final List<GboardPatchesSettingsContract.Row> dedicatedTrackpadRows = new ArrayList<GboardPatchesSettingsContract.Row>();
        boolean nativeTpScaleOn = GboardTrackpadRuntime.isNativeScaleEnabled(context);
        dedicatedTrackpadRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Замедлить родной трекпад PixelBoard",
                "Родной трекпад с замком и лупой остаётся на 100%, просто мягко уменьшается скорость свайпа.",
                true,
                nativeTpScaleOn,
                value -> {
                    GboardTrackpadRuntime.setNativeScaleEnabled(context, value);
                    renderCurrentScreenSafely();
                }));
        String tpPreset = GboardTrackpadRuntime.getScalePreset(context);
        dedicatedTrackpadRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Скорость родного трекпада: " + GboardTrackpadRuntime.describeScalePreset(tpPreset),
                "Масштаб свайпа для родного трекпада (0.50× / 0.65× / 0.80× / 1.00× сток).",
                nativeTpScaleOn,
                () -> showChoiceDialog(
                        "Скорость родного трекпада",
                        new String[] {
                                "Медленно (0.50×)",
                                "Точный (0.65×)",
                                "Средне (0.80×)",
                                "Сток (1.00×)"
                        },
                        new String[] {
                                GboardTrackpadRuntime.PRESET_50,
                                GboardTrackpadRuntime.PRESET_65,
                                GboardTrackpadRuntime.PRESET_80,
                                GboardTrackpadRuntime.PRESET_100
                        },
                        GboardTrackpadRuntime.getScalePreset(context),
                        null,
                        null,
                        selected -> {
                            GboardTrackpadRuntime.setScalePreset(context, selected);
                            renderCurrentScreenSafely();
                        })));
        boolean bs2dOn = ReikoBackspace2dController.isEnabled(context);
        dedicatedTrackpadRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "2D-свайп с Backspace (влево + вверх)",
                "Тяни с Backspace влево для выделения слов и вверх для захвата строк выше; возврат пальца отменяет, после удаления — чип «↩» / «↩ N».",
                true,
                bs2dOn,
                value -> {
                    ReikoBackspace2dController.setEnabled(context, value);
                    renderCurrentScreenSafely();
                }));
        String bs2dPreset = ReikoBackspace2dController.getStepPreset(context);
        dedicatedTrackpadRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Чувствительность 2D-Backspace: " + ReikoBackspace2dController.describeStepPreset(bs2dPreset),
                "Размер шага по словам и строкам при 2D-свайпе с Backspace.",
                bs2dOn,
                () -> showChoiceDialog(
                        "Чувствительность 2D-Backspace",
                        new String[] {
                                "Мелкий (точный)",
                                "Средний",
                                "Крупный (быстрый)"
                        },
                        new String[] {
                                ReikoBackspace2dController.STEP_FINE,
                                ReikoBackspace2dController.STEP_MEDIUM,
                                ReikoBackspace2dController.STEP_FAST
                        },
                        ReikoBackspace2dController.getStepPreset(context),
                        null,
                        null,
                        selected -> {
                            ReikoBackspace2dController.setStepPreset(context, selected);
                            renderCurrentScreenSafely();
                        })));
        String curUndoPos = GboardVoiceSelectorSettings.getUndoPosition(context);
        String curUndoStyle = GboardVoiceSelectorSettings.getUndoStyle(context);
        dedicatedTrackpadRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Кнопка «↩ Вернуть»: " + GboardVoiceSelectorSettings.describeUndoPosition(curUndoPos),
                "Стиль: " + GboardVoiceSelectorSettings.describeUndoStyle(curUndoStyle) + " · Нажми, чтобы настроить с живым превью.",
                bs2dOn,
                () -> showUndoPillCustomizerDialog(context)));
        int curUnloadMin = GboardVoiceSelectorSettings.getModelIdleUnloadMin(context);
        afterDictationRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Выгружать модели из RAM: " + GboardVoiceSelectorSettings.describeModelIdleUnload(curUnloadMin),
                "Освобождает память после простоя GigaAM-v4 и локальной LLM.",
                true,
                () -> showChoiceDialog(
                        "Выгрузка моделей из памяти",
                        new String[] { "Никогда", "Через 2 мин", "Через 5 мин (по умолч.)", "Через 10 мин", "Через 15 мин", "Через 25 мин", "Через 60 мин" },
                        new String[] { "0", "2", "5", "10", "15", "25", "60" },
                        String.valueOf(curUnloadMin),
                        null,
                        null,
                        selected -> {
                            try {
                                GboardVoiceSelectorSettings.setModelIdleUnloadMin(context, Integer.parseInt(selected));
                            } catch (Throwable ignored) {}
                            renderCurrentScreenSafely();
                        })));
        afterDictationRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Хранить последнюю запись в памяти",
                "Позволяет быстро скопировать последний надиктованный текст, если он потерялся.",
                true,
                GboardVoiceSelectorSettings.isKeepLastVoiceInRam(context),
                value -> {
                    GboardVoiceSelectorSettings.setKeepLastVoiceInRam(context, value);
                    renderCurrentScreenSafely();
                }));
        String lastVoicePreview = ReikoVoiceRouter.getLastCommittedVoiceText();
        afterDictationRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Скопировать последнюю запись",
                lastVoicePreview.isEmpty() ? "Пока нет сохранённой записи в этой сессии." : ("«" + (lastVoicePreview.length() > 64 ? lastVoicePreview.substring(0, 64) + "…" : lastVoicePreview) + "»"),
                !lastVoicePreview.isEmpty(),
                () -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null && !lastVoicePreview.isEmpty()) {
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Рэйко (последняя запись)", lastVoicePreview));
                        Toast.makeText(context, "Последняя запись скопирована", Toast.LENGTH_SHORT).show();
                    }
                }));
        String curMark = GboardVoiceSelectorSettings.getVoiceTextMarkMode(context);
        afterDictationRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Пометка голосового текста: " + GboardVoiceSelectorSettings.describeVoiceTextMarkMode(curMark),
                "Добавлять ли значок 🎙 к тексту, набранному голосом.",
                true,
                () -> showChoiceDialog(
                        "Пометка голосового текста",
                        new String[] { "Не помечать", "Краткий (🎙 в начале)", "Подробный (строка в конце)" },
                        new String[] {
                                GboardVoiceSelectorSettings.VOICE_MARK_NONE,
                                GboardVoiceSelectorSettings.VOICE_MARK_SHORT,
                                GboardVoiceSelectorSettings.VOICE_MARK_DETAILED
                        },
                        curMark,
                        null,
                        null,
                        selected -> {
                            GboardVoiceSelectorSettings.setVoiceTextMarkMode(context, selected);
                            renderCurrentScreenSafely();
                        })));
        uiRows.add(new GboardPatchesSettingsContract.ActionRow(
                "Диагностика вибрации",
                "Читает системные флаги (haptic_feedback_enabled, vibrate_on, intensity) и тестирует виброотклик.",
                true,
                () -> {
                    android.content.ContentResolver cr = context.getContentResolver();
                    int hfeSys = -1, hfeSec = -1, vibOn = -1, hfi = -1, tsvi = -1;
                    try { hfeSys = Settings.System.getInt(cr, "haptic_feedback_enabled", -1); } catch (Throwable ignored) {}
                    try { hfeSec = Settings.Secure.getInt(cr, "haptic_feedback_enabled", -1); } catch (Throwable ignored) {}
                    try { vibOn = Settings.System.getInt(cr, "vibrate_on", -1); } catch (Throwable ignored) {}
                    try { hfi = Settings.System.getInt(cr, "haptic_feedback_intensity", -1); } catch (Throwable ignored) {}
                    try { tsvi = Settings.System.getInt(cr, "touch_stepless_vibration_intensity", -1); } catch (Throwable ignored) {}
                    String msg = "haptic_feedback_enabled (system): " + hfeSys
                            + "\nhaptic_feedback_enabled (secure): " + hfeSec
                            + "\nvibrate_on (system): " + vibOn
                            + "\nhaptic_feedback_intensity: " + hfi
                            + "\ntouch_stepless_vibration_intensity: " + tsvi
                            + (vibOn == 0 && hfeSys == 1
                                    ? "\n\nОбнаружен рассинхрон ColorOS: vibrate_on = 0 при haptic_feedback_enabled = 1."
                                    : "\n\nСистемные флаги выглядят согласованно.");
                    new android.app.AlertDialog.Builder(context)
                            .setTitle("Диагностика вибрации")
                            .setMessage(msg)
                            .setPositiveButton("Тест тика", (d, w) -> {
                                View dv = getWindow() != null ? getWindow().peekDecorView() : null;
                                if (dv != null) {
                                    int c = android.os.Build.VERSION.SDK_INT >= 34
                                            ? HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
                                            : HapticFeedbackConstants.CLOCK_TICK;
                                    dv.performHapticFeedback(c);
                                }
                            })
                            .setNeutralButton("Тест старта", (d, w) -> {
                                View dv = getWindow() != null ? getWindow().peekDecorView() : null;
                                if (dv != null) {
                                    int c = android.os.Build.VERSION.SDK_INT >= 30
                                            ? HapticFeedbackConstants.GESTURE_START
                                            : HapticFeedbackConstants.KEYBOARD_TAP;
                                    dv.performHapticFeedback(c);
                                }
                            })
                            .setNegativeButton("Закрыть", null)
                            .show();
                }));

        if (GboardVoiceSelectorSettings.LAYOUT_TABS.equals(curLayout)) {
            // 29.6: Clean 4-tab semantic grouping (no legacy Rambler header, no misplaced items)
            List<GboardPatchesSettingsContract.Row> tabGeneralTrackpad = new ArrayList<GboardPatchesSettingsContract.Row>();
            List<GboardPatchesSettingsContract.Row> tabVoiceCore = new ArrayList<GboardPatchesSettingsContract.Row>();
            List<GboardPatchesSettingsContract.Row> tabAppearanceCloud = new ArrayList<GboardPatchesSettingsContract.Row>();
            List<GboardPatchesSettingsContract.Row> tabAppearanceLook = new ArrayList<GboardPatchesSettingsContract.Row>();
            List<GboardPatchesSettingsContract.Row> tabLogsExport = new ArrayList<GboardPatchesSettingsContract.Row>();
            List<GboardPatchesSettingsContract.Row> tabLogsTools = new ArrayList<GboardPatchesSettingsContract.Row>();

            // 29.17: Clean deterministic split — trackpad lives in dedicatedTrackpadRows, never leaks into Voice!
            int voiceStartIdx = Math.max(0, govorunRows.size() - 2);
            for (int ri = 0; ri < govorunRows.size(); ri++) {
                GboardPatchesSettingsContract.Row r = govorunRows.get(ri);
                if (ri < voiceStartIdx) {
                    tabLogsExport.add(r);
                } else {
                    tabVoiceCore.add(r);
                }
            }
            tabGeneralTrackpad.addAll(dedicatedTrackpadRows);
            // draftDiagRows: [0]=CPU benchmark -> Logs; [1]=Mic calibration (15s) -> Voice; [2]=Drafts -> Logs
            for (int ri = 0; ri < draftDiagRows.size(); ri++) {
                GboardPatchesSettingsContract.Row r = draftDiagRows.get(ri);
                if (ri == 1) {
                    tabVoiceCore.add(r);
                } else {
                    tabLogsTools.add(r);
                }
            }
            // 29.24: ramblerRows [0]=engine selector, [1]=TinyASR download -> Voice tab; [2..]=cloud live accent/text/mode -> Appearance
            for (int ri = 0; ri < ramblerRows.size(); ri++) {
                GboardPatchesSettingsContract.Row r = ramblerRows.get(ri);
                if (ri <= 1) {
                    tabVoiceCore.add(r);
                } else {
                    tabAppearanceCloud.add(r);
                }
            }
            tabVoiceCore.addAll(engineVoiceRows);
            tabAppearanceCloud.addAll(cloudGroupRows);
            // uiRows: [0..1]=Expressive look & top corners -> Appearance; [2]=Frequent emojis -> General; [3]=Vibration diag -> Logs
            for (int ri = 0; ri < uiRows.size(); ri++) {
                GboardPatchesSettingsContract.Row r = uiRows.get(ri);
                if (ri <= 1) {
                    tabAppearanceLook.add(r);
                } else if (ri == 2) {
                    tabGeneralTrackpad.add(r);
                } else {
                    tabLogsTools.add(r);
                }
            }

            if ("voice".equals(curTab)) {
                String activeEng = GboardVoiceSelectorSettings.getActiveEngine(context);
                boolean isTiny = GboardVoiceSelectorSettings.ENGINE_TINYASR.equals(activeEng);
                boolean isGovTab = GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(activeEng);
                boolean govOk = com.akshaykadam.pixelboard.extension.govorun.ReikoGovorunApiContract.isGovorunInstalled(context);
                boolean tinyOk = com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.isModelReady(context);
                boolean tinyRuItTab = com.akshaykadam.pixelboard.extension.govorun.ReikoTinyAsrManager.isRuItInstalled(context);
                String tinyTabName = tinyRuItTab ? "TinyASR-RU-IT" : "TinyASR";
                boolean gigaOk = ReikoGigaAmManager.isModelReady(context);
                List<GboardPatchesSettingsContract.Row> voiceMenuRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                String curBirdMode = GboardVoiceSelectorSettings.getAiSelectionUiMode(context);
                boolean isRailNow = GboardVoiceSelectorSettings.AI_SEL_UI_VERTICAL_RAIL.equals(curBirdMode);
                boolean isBirdNow = GboardVoiceSelectorSettings.AI_SEL_UI_BIRD.equals(curBirdMode);
                boolean railLockedNow = GboardVoiceSelectorSettings.isAiRailLocked(context);
                String curModeTitle = isRailNow ? "Капсула 48 dp" : (isBirdNow ? "Птичка И✦" : "Тулбар И✨");
                voiceMenuRows.add(new GboardPatchesSettingsContract.ActionRow(
                        "Плавающая панель: " + curModeTitle,
                        (isRailNow ? (railLockedNow ? "Справа · зафиксирована" : "Справа · подвижная")
                                : (isBirdNow ? "Старая плавающая кнопка" : "Чип на тулбаре"))
                                + " · скрыта в покое",
                        true,
                        () -> showChoiceDialog(
                                "Режим плавающей панели",
                                new String[] {
                                        "Вертикальная капсула справа 48 dp (по умолч.)",
                                        "Старая плавающая «птичка» И✦",
                                        "Чип И✨ на тулбаре (legacy)",
                                        railLockedNow ? "Разблокировать позицию капсулы" : "Зафиксировать позицию капсулы",
                                        "Сбросить позицию капсулы"
                                },
                                new String[] { "vertical_rail", "bird", "toolbar", "toggle_lock", "reset_pos" },
                                curBirdMode, null, null,
                                sel -> {
                                    if ("vertical_rail".equals(sel) || "bird".equals(sel) || "toolbar".equals(sel)) {
                                        GboardVoiceSelectorSettings.setAiSelectionUiMode(context, sel);
                                    } else if ("toggle_lock".equals(sel)) {
                                        GboardVoiceSelectorSettings.setAiRailLocked(context, !railLockedNow);
                                    } else if ("reset_pos".equals(sel)) {
                                        GboardVoiceSelectorSettings.resetAiRailPosition(context);
                                    }
                                    renderCurrentScreenSafely();
                                })));
                voiceMenuRows.add(new GboardPatchesSettingsContract.ActionRow(
                        "Тестовое поле капсулы",
                        "Выдели текст и проверь компактную капсулу 48 dp прямо здесь",
                        true,
                        () -> showCapsuleTestDialog(context)));
                voiceMenuRows.add(new GboardPatchesSettingsContract.NavigationRow(
                        "Движки диктовки: " + (isGovTab ? "Говорун" : (isTiny ? tinyTabName : "GigaAM-v4")),
                        isGovTab
                                ? (govOk ? "Говорун · активен ✓" : "Говорун · не установлен")
                                : (isTiny
                                        ? (tinyTabName + (tinyOk ? " · готова ✓" : " · нужно 32 МБ"))
                                        : ("GigaAM-v4" + (gigaOk ? " · готова ✓" : " · нужно 248 МБ"))),
                        true,
                        () -> openReikoEnginesSubmenu(context)));
                voiceMenuRows.add(new GboardPatchesSettingsContract.NavigationRow(
                        "Локальная LLM и И✨",
                        ReikoLocalLlmEngine.getStatusSummary(context),
                        true,
                        () -> openReikoLlmSubmenu(context)));
                voiceMenuRows.add(new GboardPatchesSettingsContract.NavigationRow(
                        "Конвейер и словарь",
                        "Пунктуация, словарь, микрофон и VAD",
                        true,
                        () -> openReikoPipelineSubmenu(context, engineVoiceRows, draftDiagRows)));
                voiceMenuRows.add(new GboardPatchesSettingsContract.NavigationRow(
                        "Отпечаток голоса (3D-Speaker)",
                        GboardVoiceSelectorSettings.isSpeakerVerifyEnabled(context) ? "Вкл · GigaAM-v4" : "Выкл · GigaAM-v4",
                        true,
                        () -> openReikoVoiceprintSubmenu(context, svGroupRows)));
                voiceMenuRows.add(new GboardPatchesSettingsContract.NavigationRow(
                        "Звук, гарнитура и после диктовки",
                        "LE Audio, музыка, автокопирование и RAM",
                        true,
                        () -> openReikoAudioAfterSubmenu(context, soundHeadsetRows, afterDictationRows)));
                // 29.41: Avoid synchronous recursive filesystem scan on main UI thread during root settings render
                voiceMenuRows.add(new GboardPatchesSettingsContract.NavigationRow(
                        "Хранилище и очистка",
                        "Модели, логи и кэш · очистка в 1 тап",
                        true,
                        () -> openReikoStorageSubmenu(context)));
                sections.add(new GboardPatchesSettingsContract.Section("Голос и ИИ", voiceMenuRows));
            } else if ("appearance".equals(curTab)) {
                boolean liveOn = GboardVoiceSelectorSettings.isLivePartialTextEnabled(context);
                boolean is3 = GboardVoiceSelectorSettings.isCloudTelegram3LineMode(context);
                boolean is2 = GboardVoiceSelectorSettings.isCloudTwoLineMode(context);
                int rLines = GboardVoiceSelectorSettings.getCloudRollerLines(context);
                String linesDesc = is3 ? (rLines == 4 ? "4 строки (лента)" : "3 строки (лента)") : (is2 ? "2 строки" : "1 строка");
                List<GboardPatchesSettingsContract.Row> appMenuRows = new ArrayList<GboardPatchesSettingsContract.Row>();
                appMenuRows.add(new GboardPatchesSettingsContract.NavigationRow(
                        "Облачко и индикация: " + linesDesc,
                        (liveOn ? "Живой текст вкл" : "Живой текст выкл")
                                + " · Независимо от Fluid Cloud. Нажми для настройки строк, цвета, превью и капсулы.",
                        true,
                        () -> openReikoCloudSubmenu(context, ramblerRows, cloudGroupRows)));
                sections.add(new GboardPatchesSettingsContract.Section("Облачко диктовки", appMenuRows));
                sections.add(new GboardPatchesSettingsContract.Section("Оформление клавиатуры", tabAppearanceLook));
            } else if ("logs".equals(curTab)) {
                sections.add(new GboardPatchesSettingsContract.Section("Диагностика и экспорт", tabLogsExport));
                sections.add(new GboardPatchesSettingsContract.Section("Черновики и тесты", tabLogsTools));
            } else {
                sections.add(new GboardPatchesSettingsContract.Section(
                        GboardSettingsText.get(context, R.string.gboard_patches_section_writing_tools),
                        writingToolsRows));
                sections.add(new GboardPatchesSettingsContract.Section("Трекпад и клавиатура", tabGeneralTrackpad));
                sections.add(new GboardPatchesSettingsContract.Section("Компоновка меню", modeRows));
                sections.add(new GboardPatchesSettingsContract.Section("О программе", aboutRows));
            }
        } else {
            sections.add(0, new GboardPatchesSettingsContract.Section(
                    GboardSettingsText.get(context, R.string.gboard_patches_section_writing_tools),
                    writingToolsRows));
            sections.add(new GboardPatchesSettingsContract.Section(
                    "Трекпад и диагностика",
                    govorunRows));
            sections.add(new GboardPatchesSettingsContract.Section(
                    GboardSettingsText.get(context, R.string.gboard_patches_section_ui_keyboard),
                    uiRows));
        }

        return new GboardPatchesSettingsContract.Screen(
                GboardSettingsText.get(context, R.string.gboard_patches_activity_title),
                null,
                null,
                null,
                Collections.emptyList(),
                sections,
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }

    static GboardPatchesSettingsContract.Screen createRootScreen(
            GboardPatchesSettingsContract.FeatureHost host,
            List<? extends GboardPatchesSettingsContract.Feature> rootFeatures,
            String aboutAuthor,
            String patchVersion,
            Runnable authorAction,
            Runnable patchRepositoryAction) {
        List<GboardPatchesSettingsContract.Row> featureRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        Context context = host == null ? null : host.getContext();
        for (GboardPatchesSettingsContract.Feature feature : rootFeatures) {
            featureRows.add(new GboardPatchesSettingsContract.NavigationRow(
                    feature.getEntryTitle(),
                    feature.getEntrySummary(),
                    true,
                    () -> feature.openRootEntry(host)));
        }
        List<GboardPatchesSettingsContract.Row> preferenceRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        preferenceRows.add(new GboardPatchesSettingsContract.SelectorRow(
                GboardSettingsText.get(context, R.string.gboard_patches_language_title),
                GboardSettingsText.get(context, R.string.gboard_patches_language_summary),
                currentLanguageLabel(context),
                true,
                () -> showLanguageDialog(host)));
        List<GboardPatchesSettingsContract.Row> aboutRows =
                new ArrayList<GboardPatchesSettingsContract.Row>();
        if (isReleaseApkSharingAvailable(context)) {
            aboutRows.add(new GboardPatchesSettingsContract.CommandRow(
                    GboardSettingsText.get(context, R.string.gboard_patches_share_apk_title),
                    GboardSettingsText.get(context, R.string.gboard_patches_share_apk_summary),
                    true,
                    () -> GboardPatchesSettingsProvider.sharePixelBoardApk(context)));
        }
        aboutRows.add(new GboardPatchesSettingsContract.CommandRow(
                GboardSettingsText.get(context, R.string.gboard_patches_about_author_title),
                aboutAuthor,
                true,
                authorAction));
        aboutRows.add(new GboardPatchesSettingsContract.CommandRow(
                GboardSettingsText.get(context,
                        R.string.gboard_patches_about_patch_version_title),
                patchVersion,
                true,
                patchRepositoryAction));
        return new GboardPatchesSettingsContract.Screen(
                GboardSettingsText.get(context, R.string.gboard_patches_activity_title),
                GboardSettingsText.get(context, R.string.gboard_patches_header_badge),
                GboardSettingsText.get(context, R.string.gboard_patches_header_title),
                GboardSettingsText.get(context, R.string.gboard_patches_header_summary),
                Collections.emptyList(),
                Arrays.asList(
                        new GboardPatchesSettingsContract.Section(
                                GboardSettingsText.get(context,
                                        R.string.gboard_patches_section_features),
                                featureRows),
                        new GboardPatchesSettingsContract.Section(
                                GboardSettingsText.get(context,
                                        R.string.gboard_patches_section_about),
                                aboutRows),
                        new GboardPatchesSettingsContract.Section(
                                GboardSettingsText.get(context,
                                        R.string.gboard_patches_section_preferences),
                                preferenceRows)));
    }

    private static boolean isReleaseApkSharingAvailable(Context context) {
        return context != null && context.getResources().getIdentifier(
                "pixelboard_patches_updates_title", "string", context.getPackageName()) != 0;
    }

    private static void showLanguageDialog(GboardPatchesSettingsContract.FeatureHost host) {
        if (host == null) {
            return;
        }
        Context context = host.getContext();
        GboardPatchesSettingsContract.showChoiceDialog(host,
                GboardSettingsText.get(context, R.string.gboard_patches_language_title),
                new String[] {
                        GboardSettingsText.get(context,
                                R.string.gboard_patches_language_system_label),
                        GboardSettingsText.get(context,
                                R.string.gboard_patches_language_english_label)
                },
                new String[] {
                        GboardSettingsLocaleManager.LANGUAGE_SYSTEM,
                        GboardSettingsLocaleManager.LANGUAGE_ENGLISH
                },
                context == null
                        ? GboardSettingsLocaleManager.LANGUAGE_SYSTEM
                        : GboardSettingsLocaleManager.readLanguagePreference(
                                GboardPatchesSettings.preferences(context)),
                "",
                () -> {
                },
                value -> {
                    if (context == null) {
                        return;
                    }
                    GboardSettingsLocaleManager.writeLanguagePreference(context, value);
                    if (context instanceof Activity activity) {
                        activity.recreate();
                    } else {
                        GboardPatchesSettingsContract.refresh(host);
                    }
                });
    }

    private static String currentLanguageLabel(Context context) {
        SharedPreferences preferences = context == null
                ? null
                : GboardPatchesSettings.preferences(context);
        String preference = GboardSettingsLocaleManager.readLanguagePreference(preferences);
        if (GboardSettingsLocaleManager.LANGUAGE_ENGLISH.equals(preference)) {
            return GboardSettingsText.get(context,
                    R.string.gboard_patches_language_english_label);
        }
        return GboardSettingsText.format(context,
                R.string.gboard_patches_language_system_value,
                GboardSettingsText.get(context,
                        R.string.gboard_patches_language_english_label));
    }

    private GboardPatchesSettingsContract.Screen buildFeatureErrorScreen(
            GboardPatchesSettingsContract.Feature feature) {
        String toolbarTitle = feature != null
                ? feature.getEntryTitle()
                : TOOLBAR_TITLE_PATCHES;
        List<GboardPatchesSettingsContract.StatusBlock> statusBlocks =
                new ArrayList<GboardPatchesSettingsContract.StatusBlock>();
        statusBlocks.add(new GboardPatchesSettingsContract.StatusBlock(
                text(R.string.gboard_patches_error_row_title),
                text(R.string.gboard_patches_error_row_summary),
                GboardPatchesSettingsContract.StatusTone.WARNING));
        return new GboardPatchesSettingsContract.Screen(
                toolbarTitle,
                text(R.string.gboard_patches_header_badge),
                text(R.string.gboard_patches_error_header_title),
                text(R.string.gboard_patches_error_header_summary),
                statusBlocks,
                Collections.emptyList());
    }

    private View createRowView(GboardPatchesSettingsContract.Row row) {
        View rowView = createRowContentView(row);
        GboardPatchesSettingsContract.PreviewSpec previewSpec = row.getPreviewSpec();
        if (previewSpec != null && rowView instanceof AccessibleRow accessibleRow) {
            accessibleRow.setPreviewAction(text(R.string.gboard_patches_preview_label),
                    () -> runSafely("show row preview", () -> showPreviewDialog(previewSpec)));
        }
        return rowView;
    }

    private View createRowContentView(GboardPatchesSettingsContract.Row row) {
        if (row instanceof GboardPatchesSettingsContract.ToggleRow toggleRow) {
            return createToggleRow(toggleRow);
        }
        if (row instanceof GboardPatchesSettingsContract.NavigationRow navigationRow) {
            return createNavigationRow(navigationRow);
        }
        if (row instanceof GboardPatchesSettingsContract.SelectorRow selectorRow) {
            return createSelectorRow(selectorRow);
        }
        if (row instanceof GboardPatchesSettingsContract.RadioRow radioRow) {
            return createRadioRow(radioRow);
        }
        if (row instanceof GboardPatchesSettingsContract.DetailRow detailRow) {
            return createDetailRow(detailRow);
        }
        if (row instanceof GboardPatchesSettingsContract.DangerRow dangerRow) {
            return createDangerRow(dangerRow);
        }
        if (row instanceof GboardPatchesSettingsContract.CommandRow commandRow) {
            return createCommandRow(commandRow);
        }
        if (row instanceof GboardPatchesSettingsContract.SwitchRow switchRow) {
            return createToggleRow(new GboardPatchesSettingsContract.ToggleRow(
                    switchRow.getTitle(),
                    switchRow.getSummary(),
                    switchRow.isEnabled(),
                    switchRow.isChecked(),
                    switchRow.getToggleAction(),
                    switchRow.getPreviewSpec()));
        }
        if (row instanceof GboardPatchesSettingsContract.ActionRow actionRow) {
            if (actionRow.shouldShowChevron()) {
                return createNavigationRow(new GboardPatchesSettingsContract.NavigationRow(
                        actionRow.getTitle(),
                        actionRow.getSummary(),
                        null,
                        actionRow.isEnabled(),
                        actionRow.getAction(),
                        actionRow.getPreviewSpec()));
            }
            return createCommandRow(new GboardPatchesSettingsContract.CommandRow(
                    actionRow.getTitle(),
                    actionRow.getSummary(),
                    actionRow.isEnabled(),
                    actionRow.getAction(),
                    actionRow.getPreviewSpec()));
        }
        if (row instanceof GboardPatchesSettingsContract.InfoRow infoRow) {
            return createDetailRow(new GboardPatchesSettingsContract.DetailRow(
                    infoRow.getTitle(),
                    infoRow.getSummary(),
                    infoRow.isEnabled(),
                    isLikelyMonospace(infoRow.getSummary())));
        }
        throw new IllegalArgumentException("Unsupported row type: " + row.getClass().getName());
    }

    private View createToggleRow(GboardPatchesSettingsContract.ToggleRow rowModel) {
        AccessibleRow row = buildBaseRow();
        LinearLayout textColumn = buildRowTextColumn(true);
        TextView titleView = buildRowTitle(rowModel.getTitle());
        TextView summaryView = buildRowSummary(rowModel.getSummary(), false);
        if (rowModel.getBadge() != null && !rowModel.getBadge().isEmpty()) {
            LinearLayout titleContainer = new LinearLayout(this);
            titleContainer.setOrientation(LinearLayout.HORIZONTAL);
            titleContainer.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                titleContainer.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            }
            titleContainer.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            titleView.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            titleContainer.addView(titleView);

            TextView badgeView = buildBetaBadge(rowModel.getBadge());
            LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeParams.leftMargin = dp(8);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                badgeParams.setMarginStart(dp(8));
            }
            titleContainer.addView(badgeView, badgeParams);

            textColumn.addView(titleContainer);
        } else {
            textColumn.addView(titleView);
        }
        textColumn.addView(summaryView);
        LinearLayout toggleSupportLine = buildToggleSupportLine(rowModel);
        if (toggleSupportLine != null) {
            textColumn.addView(toggleSupportLine);
        }

        Switch switchView = new Switch(this);
        switchView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        switchView.setShowText(false);
        applySwitchTint(switchView);
        switchView.setChecked(rowModel.isChecked());
        switchView.setOnCheckedChangeListener((buttonView, isChecked) -> {
            try {
                backgroundStateExecutor.execute(() -> {
                    try {
                        rowModel.getToggleAction().accept(isChecked);
                    } catch (Throwable throwable) {
                        Log.w(TAG, "Failed to toggle switch row", throwable);
                    }
                    postToDecorView(this::renderCurrentScreenSafely);
                });
            } catch (RejectedExecutionException ignored) {
                // Activity is already tearing down.
            }
        });

        row.addView(textColumn);
        row.addView(switchView);
        row.describeAs(switchView, Switch.class);
        bindSwitchRowState(row, titleView, summaryView, toggleSupportLine, switchView,
                rowModel.isEnabled());
        row.setOnClickListener(view -> {
            if (row.isEnabled()) {
                runSafely("toggle switch row", switchView::toggle);
            }
        });
        return row;
    }

    private View createNavigationRow(GboardPatchesSettingsContract.NavigationRow rowModel) {
        LinearLayout row = buildBaseRow();
        LinearLayout textColumn = buildRowTextColumn(true);
        TextView titleView = buildRowTitle(rowModel.getTitle());
        TextView summaryView = buildRowSummary(rowModel.getSummary(), false);
        textColumn.addView(titleView);
        textColumn.addView(summaryView);
        row.addView(textColumn);
        if (rowModel.getTrailingText() != null && !rowModel.getTrailingText().isEmpty()) {
            row.addView(buildTrailingValue(rowModel.getTrailingText()), trailingLayoutParams(dp(10)));
        }
        View previewButton = buildPreviewButton(rowModel);
        if (previewButton != null) {
            row.addView(previewButton, trailingLayoutParams(dp(10)));
        }
        TextView chevronView = null;
        if (rowModel.shouldShowChevron()) {
            chevronView = buildChevronView();
            row.addView(chevronView);
        }
        bindActionRowState(row, titleView, summaryView, chevronView, rowModel.isEnabled());
        row.setOnClickListener(view -> {
            if (row.isEnabled()) {
                runSafely("handle navigation row", rowModel.getAction());
            }
        });
        return row;
    }

    private View createSelectorRow(GboardPatchesSettingsContract.SelectorRow rowModel) {
        LinearLayout row = buildBaseRow();
        LinearLayout textColumn = buildRowTextColumn(true);
        TextView titleView = buildRowTitle(rowModel.getTitle());
        TextView summaryView = buildRowSummary(rowModel.getSummary(), false);
        textColumn.addView(titleView);
        textColumn.addView(summaryView);
        LinearLayout selectorSupportLine = buildSelectorSupportLine(rowModel);
        if (selectorSupportLine != null) {
            textColumn.addView(selectorSupportLine);
        }
        row.addView(textColumn);
        TextView chevronView = buildChevronView();
        row.addView(chevronView);
        bindSelectorRowState(row, titleView, summaryView, selectorSupportLine, chevronView,
                rowModel.isEnabled());
        row.setOnClickListener(view -> {
            if (row.isEnabled()) {
                runSafely("handle selector row", rowModel.getAction());
            }
        });
        return row;
    }

    private View createRadioRow(GboardPatchesSettingsContract.RadioRow rowModel) {
        AccessibleRow row = buildBaseRow();

        if (rowModel.getIconDrawable() != null) {
            ImageView iconView = new ImageView(this);
            iconView.setImageDrawable(rowModel.getIconDrawable());
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(24), dp(24));
            iconParams.rightMargin = dp(16);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                iconParams.setMarginEnd(dp(16));
            }
            iconParams.gravity = Gravity.CENTER_VERTICAL;
            row.addView(iconView, iconParams);
        }

        LinearLayout textColumn = buildRowTextColumn(true);
        TextView titleView = buildRowTitle(rowModel.getTitle());
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        TextView summaryView = buildRowSummary(rowModel.getSummary(), false);
        textColumn.addView(titleView);
        textColumn.addView(summaryView);
        row.addView(textColumn);

        TextView chevronView = buildChevronView();
        LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        chevronParams.gravity = Gravity.CENTER_VERTICAL;
        chevronParams.rightMargin = dp(12);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            chevronParams.setMarginEnd(dp(12));
        }
        row.addView(chevronView, chevronParams);

        View verticalDivider = new View(this);
        verticalDivider.setBackgroundColor(blendAlpha(palette.textSecondary, 0.25f));
        LinearLayout.LayoutParams vDivParams = new LinearLayout.LayoutParams(dp(1), dp(28));
        vDivParams.gravity = Gravity.CENTER_VERTICAL;
        vDivParams.rightMargin = dp(16);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            vDivParams.setMarginEnd(dp(16));
        }
        row.addView(verticalDivider, vDivParams);

        RadioButton radioButton = new RadioButton(this);
        radioButton.setClickable(false);
        radioButton.setFocusable(false);
        ColorStateList radioTint = new ColorStateList(
                new int[][] {
                        new int[] { android.R.attr.state_checked },
                        new int[] { -android.R.attr.state_checked }
                },
                new int[] {
                        palette.accent,
                        blendAlpha(palette.textSecondary, 0.5f)
                });
        radioButton.setButtonTintList(radioTint);
        radioButton.setChecked(rowModel.isChecked());
        LinearLayout.LayoutParams radioParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        radioParams.gravity = Gravity.CENTER_VERTICAL;
        row.addView(radioButton, radioParams);
        row.describeAs(radioButton, RadioButton.class);

        row.setEnabled(rowModel.isEnabled());
        row.setClickable(rowModel.isEnabled());
        titleView.setTextColor(rowModel.isEnabled() ? palette.textPrimary : palette.textDisabled);
        summaryView.setTextColor(rowModel.isEnabled() ? palette.textSecondary : palette.textDisabled);
        chevronView.setAlpha(rowModel.isEnabled() ? 1f : 0.4f);
        verticalDivider.setAlpha(rowModel.isEnabled() ? 1f : 0.4f);
        radioButton.setEnabled(rowModel.isEnabled());
        row.setAlpha(rowModel.isEnabled() ? 1f : 0.6f);

        row.setOnClickListener(view -> {
            if (row.isEnabled() && rowModel.getSelectAction() != null) {
                runSafely("select radio row", rowModel.getSelectAction());
            }
        });

        return row;
    }

    private View createDetailRow(GboardPatchesSettingsContract.DetailRow rowModel) {
        LinearLayout row = buildDetailRowContainer();
        TextView titleView = buildRowTitle(rowModel.getTitle());
        TextView summaryView = buildRowSummary(rowModel.getSummary(), rowModel.isMonospace());
        row.addView(titleView);
        row.addView(summaryView);
        titleView.setTextColor(rowModel.isEnabled() ? palette.textPrimary : palette.textDisabled);
        summaryView.setTextColor(rowModel.isEnabled() ? palette.textSecondary : palette.textDisabled);
        row.setAlpha(rowModel.isEnabled() ? 1f : 0.92f);
        return row;
    }

    private void showUndoPillCustomizerDialog(final Context ctx) {
        final float d = Math.max(1f, ctx.getResources().getDisplayMetrics().density);
        final String[] posState = new String[] { GboardVoiceSelectorSettings.getUndoPosition(ctx) };
        final String[] styleState = new String[] { GboardVoiceSelectorSettings.getUndoStyle(ctx) };
        final int[] offsetState = new int[] { GboardVoiceSelectorSettings.getUndoFloatOffsetDp(ctx) };

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(14), dp(18), dp(10));

        // Live preview stage
        final FrameLayout stage = new FrameLayout(ctx);
        GradientDrawable stageBg = new GradientDrawable();
        stageBg.setColor(0xFF141115);
        stageBg.setCornerRadius(dp(14));
        stageBg.setStroke(dp(1), 0x22FFFFFF);
        stage.setBackground(stageBg);
        LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(96));
        stageLp.bottomMargin = dp(14);
        root.addView(stage, stageLp);

        final TextView offsetLbl = new TextView(ctx);
        offsetLbl.setTextColor(palette.textSecondary);
        offsetLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);

        final android.widget.SeekBar offsetSeek = new android.widget.SeekBar(ctx);
        offsetSeek.setMax(88); // 8..96 dp
        offsetSeek.setProgress(Math.max(0, offsetState[0] - 8));

        final Runnable refreshLiveUndo = () -> {
            stage.removeAllViews();
            boolean cloud = GboardVoiceSelectorSettings.UNDO_STYLE_CLOUD.equals(styleState[0]);
            boolean strip = GboardVoiceSelectorSettings.UNDO_POS_TB_STRIP.equals(posState[0]);
            boolean topFloat = GboardVoiceSelectorSettings.UNDO_POS_TOP_FLOAT.equals(posState[0]);

            FrameLayout pillHost = new FrameLayout(ctx);
            TextView tv = new TextView(ctx);
            tv.setText("↩ Вернуть (95)");
            tv.setTextColor(0xFFF6EEFC);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            tv.setGravity(Gravity.CENTER);
            if (cloud) {
                int soft = GboardVoiceSelectorSettings.getCloudSoftness(ctx);
                pillHost.addView(new com.akshaykadam.pixelboard.extension.govorun.ReikoVoicePillOverlay.CloudGlowBgView(ctx, soft),
                        new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                tv.setPadding(dp(20), dp(9), dp(20), dp(9));
                tv.setShadowLayer(5f * d, 0f, 1.5f * d, android.graphics.Color.argb(215, 6, 4, 16));
                pillHost.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            } else {
                tv.setPadding(dp(14), dp(7), dp(14), dp(7));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0xF21A1526);
                bg.setCornerRadius(18f * d);
                bg.setStroke(Math.max(1, Math.round(1.2f * d)), 0xBBD48CE8);
                tv.setBackground(bg);
                pillHost.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            }
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    strip ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(cloud ? 42 : 38),
                    topFloat ? (Gravity.TOP | Gravity.CENTER_HORIZONTAL) : Gravity.CENTER);
            if (strip) {
                lp.leftMargin = dp(12);
                lp.rightMargin = dp(48);
            }
            if (topFloat) {
                lp.topMargin = dp(Math.min(48, Math.max(4, Math.round(offsetState[0] * 0.55f))));
            }
            stage.addView(pillHost, lp);
            offsetLbl.setVisibility(topFloat ? View.VISIBLE : View.GONE);
            offsetSeek.setVisibility(topFloat ? View.VISIBLE : View.GONE);
            offsetLbl.setText("Отступ сверху: " + offsetState[0] + " dp (чтобы не наезжать на «Готово»)");
        };

        TextView posHead = new TextView(ctx);
        posHead.setText("Позиция кнопки");
        posHead.setTextColor(palette.accent);
        posHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        posHead.setTypeface(posHead.getTypeface(), Typeface.BOLD);
        root.addView(posHead);

        android.widget.RadioGroup rgPos = new android.widget.RadioGroup(ctx);
        String[][] posOpts = new String[][] {
                { GboardVoiceSelectorSettings.UNDO_POS_TB_PILL, "На тулбаре (компактная капсула)" },
                { GboardVoiceSelectorSettings.UNDO_POS_TB_STRIP, "На тулбаре (полоса до микрофона)" },
                { GboardVoiceSelectorSettings.UNDO_POS_TOP_FLOAT, "Сверху (плавающая)" }
        };
        for (int i = 0; i < posOpts.length; i++) {
            final String code = posOpts[i][0];
            android.widget.RadioButton rb = new android.widget.RadioButton(ctx);
            rb.setId(View.generateViewId());
            rb.setText(posOpts[i][1]);
            rb.setTextColor(palette.textPrimary);
            rb.setChecked(code.equals(posState[0]));
            rb.setOnClickListener(v -> { posState[0] = code; refreshLiveUndo.run(); });
            rgPos.addView(rb);
        }
        root.addView(rgPos);

        TextView stHead = new TextView(ctx);
        stHead.setText("Визуальный стиль");
        stHead.setTextColor(palette.accent);
        stHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        stHead.setTypeface(stHead.getTypeface(), Typeface.BOLD);
        stHead.setPadding(0, dp(10), 0, 0);
        root.addView(stHead);

        android.widget.RadioGroup rgSt = new android.widget.RadioGroup(ctx);
        String[][] stOpts = new String[][] {
                { GboardVoiceSelectorSettings.UNDO_STYLE_CLOUD, "Мягкое облачко (без контура)" },
                { GboardVoiceSelectorSettings.UNDO_STYLE_BORDER, "Чёткая капсула с контуром" }
        };
        for (int i = 0; i < stOpts.length; i++) {
            final String code = stOpts[i][0];
            android.widget.RadioButton rb = new android.widget.RadioButton(ctx);
            rb.setId(View.generateViewId());
            rb.setText(stOpts[i][1]);
            rb.setTextColor(palette.textPrimary);
            rb.setChecked(code.equals(styleState[0]));
            rb.setOnClickListener(v -> { styleState[0] = code; refreshLiveUndo.run(); });
            rgSt.addView(rb);
        }
        root.addView(rgSt);

        offsetLbl.setPadding(0, dp(10), 0, dp(4));
        root.addView(offsetLbl);
        root.addView(offsetSeek);
        offsetSeek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar sb, int progress, boolean fromUser) {
                offsetState[0] = 8 + progress;
                refreshLiveUndo.run();
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar sb) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar sb) {}
        });

        refreshLiveUndo.run();

        new AlertDialog.Builder(ctx)
                .setTitle("Кнопка «↩ Вернуть (N)»")
                .setView(root)
                .setPositiveButton("Сохранить", (dlg, which) -> {
                    GboardVoiceSelectorSettings.setUndoPosition(ctx, posState[0]);
                    GboardVoiceSelectorSettings.setUndoStyle(ctx, styleState[0]);
                    GboardVoiceSelectorSettings.setUndoFloatOffsetDp(ctx, offsetState[0]);
                    Toast.makeText(ctx, "Сохранено ✓", Toast.LENGTH_SHORT).show();
                    renderCurrentScreenSafely();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private View createCommandRow(GboardPatchesSettingsContract.CommandRow rowModel) {
        AccessibleRow row = buildBaseRow();

        Drawable icon = rowModel.getIconDrawable();
        boolean trailingDownloadButton = false;
        if (icon == null && rowModel instanceof GboardPatchesSettingsContract.PrimaryCommandRow) {
            CharSequence cmdTitle = rowModel.getTitle();
            String titleStr = cmdTitle != null ? cmdTitle.toString() : "";
            if (!rowModel.isAnimating()
                    && (titleStr.startsWith("Update Available")
                            || titleStr.startsWith("Download")
                            || titleStr.startsWith("Install"))) {
                trailingDownloadButton = true;
            } else {
                icon = createSyncIcon(palette.accent);
            }
        }
        ImageView iconView = null;
        if (icon != null) {
            iconView = new ImageView(this);
            iconView.setImageDrawable(icon);
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(24), dp(24));
            iconParams.rightMargin = dp(16);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                iconParams.setMarginEnd(dp(16));
            }
            iconParams.gravity = Gravity.CENTER_VERTICAL;
            row.addView(iconView, iconParams);

            if (rowModel.isAnimating()) {
                startRowIconAnimation(iconView);
            }
        }

        LinearLayout textColumn = buildRowTextColumn(true);
        TextView titleView = buildRowTitle(rowModel.getTitle());
        TextView summaryView = buildRowSummary(rowModel.getSummary(), false);
        textColumn.addView(titleView);
        textColumn.addView(summaryView);
        row.addView(textColumn);
        View previewButton = buildPreviewButton(rowModel);
        String cmdTitleForBadge = rowModel.getTitle() != null ? rowModel.getTitle().toString() : "";
        boolean isModelReadyBadge = cmdTitleForBadge.contains(": скачана ✓")
                || cmdTitleForBadge.contains(": готова ✓")
                || cmdTitleForBadge.contains(": готов ✓");
        boolean isModelMissingBadge = cmdTitleForBadge.startsWith("Скачать ") && cmdTitleForBadge.contains("МБ");
        if (previewButton != null) {
            row.addView(previewButton, trailingLayoutParams(dp(10)));
        } else if (isModelReadyBadge || isModelMissingBadge) {
            TextView statusBadge = new TextView(this);
            statusBadge.setText(isModelReadyBadge ? "✓ Готова" : "Скачать");
            statusBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            statusBadge.setTypeface(statusBadge.getTypeface(), Typeface.BOLD);
            statusBadge.setTextColor(isModelReadyBadge ? 0xFF4ADE80 : 0xFF9A98A3);
            statusBadge.setPadding(dp(9), dp(4), dp(9), dp(4));
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setCornerRadius(dp(12));
            badgeBg.setColor(isModelReadyBadge ? 0x1F22C55E : 0x14FFFFFF);
            badgeBg.setStroke(Math.max(1, dp(1)), isModelReadyBadge ? 0x6622C55E : 0xFF3A3842);
            statusBadge.setBackground(badgeBg);
            row.addView(statusBadge, trailingLayoutParams(dp(10)));
        } else if (trailingDownloadButton) {
            FrameLayout downloadBadge = new FrameLayout(this);
            downloadBadge.setBackground(buildCardDrawable(
                    blendAlpha(palette.accent, 0.12f),
                    0,
                    dp(20)));
            ImageView dlIcon = new ImageView(this);
            dlIcon.setImageDrawable(createDownloadIcon(palette.accent));
            FrameLayout.LayoutParams dlIconParams = new FrameLayout.LayoutParams(dp(22), dp(22));
            dlIconParams.gravity = Gravity.CENTER;
            downloadBadge.addView(dlIcon, dlIconParams);
            LinearLayout.LayoutParams badgeParams = trailingLayoutParams(dp(12));
            badgeParams.width = dp(40);
            badgeParams.height = dp(40);
            row.addView(downloadBadge, badgeParams);
        }
        bindActionRowState(row, titleView, summaryView, null, rowModel.isEnabled());
        if (rowModel.isAnimating()) {
            row.setAlpha(1f);
        }
        if (rowModel instanceof GboardPatchesSettingsContract.PrimaryCommandRow) {
            if (rowModel.isEnabled() || rowModel.isAnimating()) {
                titleView.setTextColor(palette.accent);
                titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            }
        }
        final ImageView finalIconView = iconView;
        row.setOnClickListener(view -> {
            if (row.isEnabled()) {
                if (finalIconView != null) {
                    startRowIconAnimation(finalIconView);
                }
                runSafely("handle command row", rowModel.getAction());
            }
        });
        return row;
    }

    private void startRowIconAnimation(View iconView) {
        if (iconView == null) {
            return;
        }
        ObjectAnimator existing = rowIconAnimators.get(iconView);
        if (existing != null && existing.isRunning()) {
            return;
        }
        if (existing != null) {
            existing.cancel();
        }
        ObjectAnimator animator = ObjectAnimator.ofFloat(iconView, View.ROTATION, 0f, 360f);
        animator.setDuration(1000L);
        animator.setInterpolator(new LinearInterpolator());
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.start();
        rowIconAnimators.put(iconView, animator);
    }

    private void stopRowIconAnimations() {
        for (Map.Entry<View, ObjectAnimator> entry : rowIconAnimators.entrySet()) {
            ObjectAnimator animator = entry.getValue();
            if (animator != null) {
                animator.cancel();
            }
            View view = entry.getKey();
            if (view != null) {
                view.setRotation(0f);
            }
        }
        rowIconAnimators.clear();
    }

    private Drawable createDownloadIcon(int color) {
        return new Drawable() {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();
            {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(color);
            }

            @Override
            public void draw(Canvas canvas) {
                Rect bounds = getBounds();
                int width = bounds.width() > 0 ? bounds.width() : dp(24);
                int height = bounds.height() > 0 ? bounds.height() : dp(24);
                canvas.save();
                canvas.translate(bounds.left, bounds.top);
                float scale = Math.min(width, height) / 24f;

                path.reset();
                // Arrow pointing down
                path.moveTo(9f * scale, 3f * scale);
                path.lineTo(15f * scale, 3f * scale);
                path.lineTo(15f * scale, 9f * scale);
                path.lineTo(19f * scale, 9f * scale);
                path.lineTo(12f * scale, 16f * scale);
                path.lineTo(5f * scale, 9f * scale);
                path.lineTo(9f * scale, 9f * scale);
                path.close();
                // Bottom tray bar
                path.moveTo(5f * scale, 18f * scale);
                path.lineTo(19f * scale, 18f * scale);
                path.lineTo(19f * scale, 20f * scale);
                path.lineTo(5f * scale, 20f * scale);
                path.close();

                canvas.drawPath(path, paint);
                canvas.restore();
            }

            @Override
            public int getIntrinsicWidth() {
                return dp(24);
            }

            @Override
            public int getIntrinsicHeight() {
                return dp(24);
            }

            @Override
            public void setAlpha(int alpha) {
                paint.setAlpha(alpha);
            }

            @Override
            public void setColorFilter(ColorFilter colorFilter) {
                paint.setColorFilter(colorFilter);
            }

            @Override
            public int getOpacity() {
                return PixelFormat.TRANSLUCENT;
            }
        };
    }

    private Drawable createSyncIcon(int color) {
        return new Drawable() {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();
            {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(color);
            }

            @Override
            public void draw(Canvas canvas) {
                Rect bounds = getBounds();
                int width = bounds.width() > 0 ? bounds.width() : dp(24);
                int height = bounds.height() > 0 ? bounds.height() : dp(24);
                canvas.save();
                canvas.translate(bounds.left, bounds.top);
                float scale = Math.min(width, height) / 24f;

                path.reset();
                path.moveTo(17.65f * scale, 6.35f * scale);
                path.cubicTo(16.2f * scale, 4.9f * scale, 14.21f * scale, 4f * scale, 12f * scale, 4f * scale);
                path.cubicTo(7.58f * scale, 4f * scale, 4.01f * scale, 7.58f * scale, 4.01f * scale, 12f * scale);
                path.cubicTo(4.01f * scale, 16.42f * scale, 7.58f * scale, 20f * scale, 12f * scale, 20f * scale);
                path.cubicTo(15.73f * scale, 20f * scale, 18.84f * scale, 17.45f * scale, 19.73f * scale, 14f * scale);
                path.lineTo(17.65f * scale, 14f * scale);
                path.cubicTo(16.83f * scale, 16.33f * scale, 14.61f * scale, 18f * scale, 12f * scale, 18f * scale);
                path.cubicTo(8.69f * scale, 18f * scale, 6f * scale, 15.31f * scale, 6f * scale, 12f * scale);
                path.cubicTo(6f * scale, 8.69f * scale, 8.69f * scale, 6f * scale, 12f * scale, 6f * scale);
                path.cubicTo(13.66f * scale, 6f * scale, 15.14f * scale, 6.69f * scale, 16.22f * scale, 7.78f * scale);
                path.lineTo(13f * scale, 11f * scale);
                path.lineTo(20f * scale, 11f * scale);
                path.lineTo(20f * scale, 4f * scale);
                path.close();

                canvas.drawPath(path, paint);
                canvas.restore();
            }

            @Override
            public int getIntrinsicWidth() {
                return dp(24);
            }

            @Override
            public int getIntrinsicHeight() {
                return dp(24);
            }

            @Override
            public void setAlpha(int alpha) {
                paint.setAlpha(alpha);
            }

            @Override
            public void setColorFilter(ColorFilter colorFilter) {
                paint.setColorFilter(colorFilter);
            }

            @Override
            public int getOpacity() {
                return PixelFormat.TRANSLUCENT;
            }
        };
    }

    private View createDangerRow(GboardPatchesSettingsContract.DangerRow rowModel) {
        View row = createCommandRow(rowModel);
        row.setOnClickListener(view -> {
            if (row.isEnabled()) {
                showConfirmDialog(
                        rowModel.getConfirmTitle(),
                        rowModel.getConfirmMessage(),
                        rowModel.getAction());
            }
        });
        return row;
    }

    private View createStatusBlockView(GboardPatchesSettingsContract.StatusBlock block) {
        LinearLayout container = buildSectionContainer(false);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            card.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        int bgColor = toneBackground(block.getTone());
        int strokeColor = block.getTone() == GboardPatchesSettingsContract.StatusTone.WARNING
                ? Color.parseColor("#6A4B3B")
                : Color.parseColor("#5E3A47");
        card.setBackground(buildCardDrawable(bgColor, strokeColor, dp(20)));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            card.setClipToOutline(true);
        }
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.leftMargin = dp(16);
        cardParams.rightMargin = dp(16);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            cardParams.setMarginStart(dp(16));
            cardParams.setMarginEnd(dp(16));
        }
        cardParams.topMargin = dp(8);
        cardParams.bottomMargin = dp(8);
        card.setLayoutParams(cardParams);
        card.setPadding(dp(20), dp(16), dp(20), dp(16));

        TextView titleView = new TextView(this);
        titleView.setText(block.getTitle());
        titleView.setTextColor(block.getTone() == GboardPatchesSettingsContract.StatusTone.INFO
                ? Color.parseColor("#F09BB0")
                : palette.textPrimary);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleView.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            titleView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        if (block.getTone() == GboardPatchesSettingsContract.StatusTone.WARNING) {
            titleView.setContentDescription(
                    text(R.string.gboard_patches_warning_label) + ": " + block.getTitle());
        }
        card.addView(titleView);

        if (block.getSummary() != null && !block.getSummary().isEmpty()) {
            TextView summaryView = new TextView(this);
            summaryView.setText(block.getSummary());
            summaryView.setTextColor(palette.textSecondary);
            summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            summaryView.setLineSpacing(dp(2), 1.15f);
            summaryView.setGravity(Gravity.START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                summaryView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            }
            LinearLayout.LayoutParams summaryParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            summaryParams.topMargin = dp(4);
            card.addView(summaryView, summaryParams);
        }

        container.addView(card);
        return container;
    }

    private View createChangelogSectionView(GboardPatchesSettingsContract.Section section) {
        LinearLayout container = buildSectionContainer(false);

        List<GboardPatchesSettingsContract.Row> items = section.getItems();
        if (items == null || items.isEmpty()) {
            return container;
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            card.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        card.setBackground(buildCardDrawable(
                palette.surfaceAlt,
                0,
                dp(24)));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            card.setClipToOutline(true);
        }
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.leftMargin = dp(16);
        cardParams.rightMargin = dp(16);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            cardParams.setMarginStart(dp(16));
            cardParams.setMarginEnd(dp(16));
        }
        cardParams.topMargin = dp(4);
        cardParams.bottomMargin = dp(12);
        card.setLayoutParams(cardParams);
        card.setPadding(dp(20), dp(20), dp(20), dp(20));

        // --- 1. HEADER (Normal typography, no accent highlight) ---
        TextView categoryLabel = new TextView(this);
        categoryLabel.setText("ЧТО НОВОГО");
        categoryLabel.setTextColor(palette.accent);
        categoryLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        categoryLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        categoryLabel.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            categoryLabel.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        LinearLayout.LayoutParams catParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        card.addView(categoryLabel, catParams);

        // Main Title (e.g. "PixelBoard v1.3.7")
        TextView titleView = new TextView(this);
        String displayTitle = section.getTitle();
        if (displayTitle == null || displayTitle.isEmpty()) {
            displayTitle = "PixelBoard 1.4.2 (voice-step3)";
        }
        titleView.setText(displayTitle);
        titleView.setTextColor(palette.textPrimary);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        titleView.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
        titleView.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            titleView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = dp(4);
        card.addView(titleView, titleParams);

        // Subtitle / Summary (e.g. "Highlights and improvements in this release")
        String subtitleText = section.getDescription();
        if (subtitleText == null || subtitleText.isEmpty()) {
            subtitleText = "Основные изменения и улучшения в этом релизе";
        }
        TextView subtitleView = new TextView(this);
        subtitleView.setText(subtitleText);
        subtitleView.setTextColor(palette.textSecondary);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        subtitleView.setLineSpacing(dp(2), 1.15f);
        subtitleView.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            subtitleView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        subParams.topMargin = dp(3);
        card.addView(subtitleView, subParams);

        // Subtle Divider Line below the header
        View divider = new View(this);
        divider.setBackgroundColor(palette.windowBackground);
        LinearLayout.LayoutParams divParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1.5f));
        divParams.topMargin = dp(16);
        divParams.bottomMargin = dp(16);
        card.addView(divider, divParams);

        // --- 2. HIGHLIGHT ITEMS (Clean bold titles and descriptions, no tags) ---
        for (int i = 0; i < items.size(); i++) {
            GboardPatchesSettingsContract.Row item = items.get(i);
            boolean isLast = (i == items.size() - 1);

            if (item instanceof GboardPatchesSettingsContract.CommandRow commandRow) {
                // Action Button at bottom of card
                LinearLayout actionButton = new LinearLayout(this);
                actionButton.setOrientation(LinearLayout.HORIZONTAL);
                actionButton.setGravity(Gravity.CENTER);
                actionButton.setBackground(buildInteractiveButtonDrawable(
                        blendAlpha(palette.accent, 0.12f),
                        0,
                        dp(20)));
                actionButton.setPadding(dp(18), dp(12), dp(18), dp(12));
                actionButton.setClickable(true);
                actionButton.setFocusable(true);
                actionButton.setOnClickListener(v -> {
                    if (commandRow.getAction() != null) {
                        commandRow.getAction().run();
                    }
                });

                TextView label = new TextView(this);
                label.setText(commandRow.getTitle());
                label.setTextColor(palette.accent);
                label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                label.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                actionButton.addView(label);

                LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                btnParams.topMargin = dp(6);
                card.addView(actionButton, btnParams);
                continue;
            }

            // Regular Highlight Row with bullet dot
            LinearLayout itemRow = new LinearLayout(this);
            itemRow.setOrientation(LinearLayout.HORIZONTAL);
            itemRow.setGravity(Gravity.START | Gravity.TOP);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                itemRow.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            }
            LinearLayout.LayoutParams itemParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            itemParams.bottomMargin = isLast ? 0 : dp(16);
            itemRow.setLayoutParams(itemParams);

            TextView bulletView = new TextView(this);
            bulletView.setText("•");
            bulletView.setTextColor(palette.textPrimary);
            bulletView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            bulletView.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            LinearLayout.LayoutParams bulletParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                bulletParams.setMarginEnd(dp(8));
            } else {
                bulletParams.rightMargin = dp(8);
            }
            itemRow.addView(bulletView, bulletParams);

            LinearLayout itemBlock = new LinearLayout(this);
            itemBlock.setOrientation(LinearLayout.VERTICAL);
            itemBlock.setGravity(Gravity.START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                itemBlock.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            }
            LinearLayout.LayoutParams blockParams = new LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f);
            itemBlock.setLayoutParams(blockParams);

            // Item Title
            String rawTitle = item.getTitle() != null ? item.getTitle().toString() : "";
            String cleanTitle = rawTitle;
            if (cleanTitle.startsWith("[")) {
                int closing = cleanTitle.indexOf(']');
                if (closing > 0) {
                    cleanTitle = cleanTitle.substring(closing + 1).trim();
                }
            }
            TextView itemTitleView = new TextView(this);
            itemTitleView.setText(cleanTitle);
            itemTitleView.setTextColor(palette.textPrimary);
            itemTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            itemTitleView.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            itemTitleView.setGravity(Gravity.START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                itemTitleView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            }
            LinearLayout.LayoutParams itemTitleParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            itemBlock.addView(itemTitleView, itemTitleParams);

            // Item Summary / Description
            String summary = item.getSummary();
            if (summary != null && !summary.isEmpty()) {
                TextView descView = new TextView(this);
                descView.setText(summary);
                descView.setTextColor(palette.textSecondary);
                descView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                descView.setLineSpacing(dp(2), 1.15f);
                descView.setGravity(Gravity.START);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                    descView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
                }
                LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                descParams.topMargin = dp(4);
                itemBlock.addView(descView, descParams);
            }

            itemRow.addView(itemBlock);
            card.addView(itemRow);
        }

        container.addView(card);
        return container;
    }

    private View createSectionView(GboardPatchesSettingsContract.Section section) {
        if (section.getStyle() == GboardPatchesSettingsContract.SectionStyle.CHANGELOG) {
            return createChangelogSectionView(section);
        }
        LinearLayout container = buildSectionContainer(
                section.getStyle() == GboardPatchesSettingsContract.SectionStyle.ADVANCED);
        if (section.getTitle() != null && !section.getTitle().isEmpty()) {
            container.addView(buildSectionTitle(section.getTitle()));
        }
        if (section.getDescription() != null && !section.getDescription().isEmpty()) {
            container.addView(buildSectionSummary(section.getDescription(), false));
        }
        List<GboardPatchesSettingsContract.Row> items = section.getItems();
        if (items != null && !items.isEmpty()) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                card.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            }
            card.setBackground(buildCardDrawable(palette.surfaceAlt, 0, dp(24)));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                card.setClipToOutline(true);
            }
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            cardParams.leftMargin = dp(16);
            cardParams.rightMargin = dp(16);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                cardParams.setMarginStart(dp(16));
                cardParams.setMarginEnd(dp(16));
            }
            cardParams.topMargin = dp(4);
            cardParams.bottomMargin = dp(12);
            card.setLayoutParams(cardParams);

            boolean first = true;
            for (GboardPatchesSettingsContract.Row item : items) {
                if (!first) {
                    View divider = new View(this);
                    divider.setBackgroundColor(palette.windowBackground);
                    LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            dp(1.5f));
                    card.addView(divider, dividerParams);
                }
                View rowView = createRowView(item);
                trackAccessibilityFocus(rowView, item.getTitle());
                card.addView(rowView);
                first = false;
            }
            container.addView(card);
        }
        return container;
    }

    private void bindSwitchRowState(LinearLayout row, TextView titleView, TextView summaryView,
            LinearLayout supportLine, Switch switchView, boolean enabled) {
        row.setEnabled(enabled);
        row.setClickable(enabled);
        switchView.setEnabled(enabled);
        titleView.setTextColor(enabled ? palette.textPrimary : palette.textDisabled);
        summaryView.setTextColor(enabled ? palette.textSecondary : palette.textDisabled);
        if (supportLine != null) {
            for (int index = 0; index < supportLine.getChildCount(); index++) {
                View child = supportLine.getChildAt(index);
                child.setEnabled(enabled);
                child.setAlpha(enabled ? 1f : 0.9f);
            }
        }
        row.setAlpha(enabled ? 1f : 0.92f);
    }

    private void applySwitchTint(Switch switchView) {
        switchView.setThumbTintList(null);
        switchView.setTrackTintList(null);
        switchView.setTrackDrawable(new Material3SwitchTrackDrawable());
        switchView.setThumbDrawable(new Material3SwitchThumbDrawable());
        switchView.setSwitchMinWidth(dp(52));
        switchView.setThumbTextPadding(0);
        switchView.setShowText(false);
    }

    private final class Material3SwitchTrackDrawable extends Drawable {
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean isChecked = false;
        private boolean isEnabled = true;

        Material3SwitchTrackDrawable() {
            fillPaint.setStyle(Paint.Style.FILL);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(dp(2));
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(int[] state) {
            boolean checked = false;
            boolean enabled = false;
            for (int s : state) {
                if (s == android.R.attr.state_checked) {
                    checked = true;
                }
                if (s == android.R.attr.state_enabled) {
                    enabled = true;
                }
            }
            if (isChecked != checked || isEnabled != enabled) {
                isChecked = checked;
                isEnabled = enabled;
                invalidateSelf();
                return true;
            }
            return false;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float radius = bounds.height() / 2f;
            // 29.59: High-contrast OLED Green ON / Neutral Grey OFF switches (Dusty Rose theme preserved elsewhere)
            final int onTrack = 0xFF22C55E;
            final int offTrack = 0xFF3A3842;
            if (isChecked) {
                fillPaint.setColor(isEnabled ? onTrack : blendAlpha(onTrack, 0.38f));
                canvas.drawRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, radius, radius, fillPaint);
            } else {
                fillPaint.setColor(isEnabled ? offTrack : blendAlpha(offTrack, 0.38f));
                canvas.drawRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, radius, radius, fillPaint);
            }
        }

        @Override
        public int getIntrinsicWidth() {
            return dp(52);
        }

        @Override
        public int getIntrinsicHeight() {
            return dp(32);
        }

        @Override
        public void setAlpha(int alpha) {
            fillPaint.setAlpha(alpha);
            strokePaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            fillPaint.setColorFilter(colorFilter);
            strokePaint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private final class Material3SwitchThumbDrawable extends Drawable {
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path checkPath = new Path();
        private boolean isChecked = false;
        private boolean isEnabled = true;

        Material3SwitchThumbDrawable() {
            thumbPaint.setStyle(Paint.Style.FILL);
            checkPaint.setStyle(Paint.Style.STROKE);
            checkPaint.setStrokeCap(Paint.Cap.ROUND);
            checkPaint.setStrokeJoin(Paint.Join.ROUND);
            checkPaint.setStrokeWidth(dp(2.2f));
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(int[] state) {
            boolean checked = false;
            boolean enabled = false;
            for (int s : state) {
                if (s == android.R.attr.state_checked) {
                    checked = true;
                }
                if (s == android.R.attr.state_enabled) {
                    enabled = true;
                }
            }
            if (isChecked != checked || isEnabled != enabled) {
                isChecked = checked;
                isEnabled = enabled;
                invalidateSelf();
                return true;
            }
            return false;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float cx = bounds.exactCenterX();
            float cy = bounds.exactCenterY();
            float density = getResources().getDisplayMetrics().density;

            if (isChecked) {
                thumbPaint.setColor(isEnabled ? 0xFFFFFFFF : blendAlpha(0xFFFFFFFF, 0.6f));
                canvas.drawCircle(cx, cy, 12f * density, thumbPaint);

                checkPaint.setColor(isEnabled ? 0xFF16A34A : blendAlpha(0xFF16A34A, 0.6f));
                checkPath.reset();
                checkPath.moveTo(cx - (4.2f * density), cy - (0.2f * density));
                checkPath.lineTo(cx - (1.2f * density), cy + (3.0f * density));
                checkPath.lineTo(cx + (4.5f * density), cy - (3.2f * density));
                canvas.drawPath(checkPath, checkPaint);
            } else {
                thumbPaint.setColor(isEnabled ? 0xFF9A98A3 : blendAlpha(0xFF9A98A3, 0.38f));
                canvas.drawCircle(cx, cy, 8f * density, thumbPaint);
            }
        }

        @Override
        public int getIntrinsicWidth() {
            return dp(32);
        }

        @Override
        public int getIntrinsicHeight() {
            return dp(32);
        }

        @Override
        public void setAlpha(int alpha) {
            thumbPaint.setAlpha(alpha);
            checkPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            thumbPaint.setColorFilter(colorFilter);
            checkPaint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private void runSafely(String operationName, Runnable action) {
        try {
            action.run();
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to " + operationName, throwable);
            renderCurrentScreenSafely();
        }
    }

    private void bindActionRowState(LinearLayout row, TextView titleView, TextView summaryView,
            TextView chevronView, boolean enabled) {
        row.setEnabled(enabled);
        row.setClickable(enabled);
        titleView.setTextColor(enabled ? palette.textPrimary : palette.textDisabled);
        summaryView.setTextColor(enabled ? palette.textSecondary : palette.textDisabled);
        if (chevronView != null) {
            chevronView.setTextColor(enabled ? palette.textSecondary : palette.textDisabled);
        }
        row.setAlpha(enabled ? 1f : 0.92f);
    }

    private void bindSelectorRowState(LinearLayout row, TextView titleView, TextView summaryView,
            LinearLayout supportLine, TextView chevronView, boolean enabled) {
        bindActionRowState(row, titleView, summaryView, chevronView, enabled);
        if (supportLine != null) {
            for (int index = 0; index < supportLine.getChildCount(); index++) {
                View child = supportLine.getChildAt(index);
                child.setEnabled(enabled);
                child.setAlpha(enabled ? 1f : 0.9f);
            }
        }
    }

    private AccessibleRow buildBaseRow() {
        AccessibleRow row = new AccessibleRow(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(64));
        row.setPadding(dp(16), dp(16), dp(16), dp(16));
        row.setBackground(buildRippleDrawable(0));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private LinearLayout buildDetailRowContainer() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            row.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        row.setPadding(dp(16), dp(16), dp(16), dp(16));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private LinearLayout buildSectionContainer(boolean advanced) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            container.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        container.setBackground(null);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = 0;
        container.setLayoutParams(params);
        container.setPadding(0, 0, 0, 0);
        return container;
    }

    private LinearLayout buildRowTextColumn(boolean trailingSpacing) {
        LinearLayout textColumn = new LinearLayout(this);
        textColumn.setOrientation(LinearLayout.VERTICAL);
        textColumn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            textColumn.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f);
        textParams.gravity = Gravity.CENTER_VERTICAL;
        textColumn.setLayoutParams(textParams);
        int endPadding = trailingSpacing ? dp(16) : 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            textColumn.setPaddingRelative(0, 0, endPadding, 0);
        } else {
            textColumn.setPadding(0, 0, endPadding, 0);
        }
        return textColumn;
    }

    private TextView buildRowTitle(CharSequence text) {
        TextView titleView = new TextView(this);
        titleView.setTextColor(palette.textPrimary);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleView.setLineSpacing(0f, 1.15f);
        titleView.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            titleView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        titleView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        titleView.setText(text);
        return titleView;
    }

    private TextView buildRowSummary(String text, boolean monospace) {
        TextView summaryView = new TextView(this);
        summaryView.setTextColor(palette.textSecondary);
        summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        summaryView.setLineSpacing(dp(2), 1.15f);
        summaryView.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            summaryView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(4);
        summaryView.setLayoutParams(params);
        summaryView.setText(text);
        summaryView.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
        if (monospace || isLikelyMonospace(text)) {
            summaryView.setTypeface(Typeface.MONOSPACE);
            summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            summaryView.setLineSpacing(0f, 1.0f);
        }
        return summaryView;
    }

    private TextView buildSectionTitle(String text) {
        TextView titleView = new TextView(this);
        titleView.setText(text);
        titleView.setTextColor(Color.parseColor("#F09BB0"));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleView.setAllCaps(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            titleView.setLetterSpacing(0.02f);
        }
        titleView.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            titleView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            titleView.setPaddingRelative(dp(20), dp(18), dp(20), dp(6));
        } else {
            titleView.setPadding(dp(20), dp(18), dp(20), dp(6));
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        titleView.setLayoutParams(params);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            titleView.setAccessibilityHeading(true);
        }
        return titleView;
    }

    private TextView buildSectionSummary(String text, boolean monospace) {
        TextView summaryView = new TextView(this);
        summaryView.setText(text);
        summaryView.setTextColor(palette.textSecondary);
        summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        summaryView.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            summaryView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.leftMargin = dp(20);
        params.rightMargin = dp(20);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            params.setMarginStart(dp(20));
            params.setMarginEnd(dp(20));
        }
        params.topMargin = dp(4);
        params.bottomMargin = dp(8);
        summaryView.setLayoutParams(params);
        summaryView.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
        if (monospace || isLikelyMonospace(text)) {
            summaryView.setTypeface(Typeface.MONOSPACE);
            summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        }
        return summaryView;
    }

    private TextView buildTrailingValue(String text) {
        TextView valueView = new TextView(this);
        valueView.setText(text);
        valueView.setTextColor(palette.accent);
        valueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        valueView.setTypeface(Typeface.DEFAULT_BOLD);
        valueView.setGravity(Gravity.CENTER_VERTICAL);
        return valueView;
    }

    private LinearLayout buildSelectorSupportLine(
            GboardPatchesSettingsContract.SelectorRow rowModel) {
        boolean hasCurrentValue =
                rowModel.getCurrentValue() != null && !rowModel.getCurrentValue().isEmpty();
        View previewButton = buildPreviewButton(rowModel);
        if (!hasCurrentValue && previewButton == null) {
            return null;
        }

        LinearLayout supportLine = new LinearLayout(this);
        supportLine.setOrientation(LinearLayout.HORIZONTAL);
        supportLine.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            supportLine.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        supportLine.setBaselineAligned(false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(4);
        supportLine.setLayoutParams(params);

        if (hasCurrentValue) {
            TextView currentValueChip = buildCurrentValueChip(rowModel.getCurrentValue());
            currentValueChip.setContentDescription(
                    text(R.string.gboard_patches_current_value_label) + ": "
                            + rowModel.getCurrentValue());
            supportLine.addView(currentValueChip, supportChipLayoutParams(0));
        }
        if (previewButton != null) {
            supportLine.addView(previewButton, supportChipLayoutParams(hasCurrentValue ? dp(8) : 0));
        }
        return supportLine;
    }

    private LinearLayout buildToggleSupportLine(
            GboardPatchesSettingsContract.ToggleRow rowModel) {
        View previewButton = buildPreviewButton(rowModel);
        if (previewButton == null) {
            return null;
        }

        LinearLayout supportLine = new LinearLayout(this);
        supportLine.setOrientation(LinearLayout.HORIZONTAL);
        supportLine.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            supportLine.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(10);
        supportLine.setLayoutParams(params);
        supportLine.addView(previewButton);
        return supportLine;
    }

    private TextView buildSupportLineLabel(String text) {
        TextView labelView = new TextView(this);
        labelView.setText(text);
        labelView.setTextColor(palette.textSecondary);
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        labelView.setTypeface(Typeface.DEFAULT_BOLD);
        labelView.setAllCaps(true);
        labelView.setGravity(Gravity.START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            labelView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        return labelView;
    }

    private TextView buildCurrentValueChip(String text) {
        TextView chipView = new TextView(this);
        chipView.setText(text);
        chipView.setTextColor(palette.accent);
        chipView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        chipView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        chipView.setMaxLines(1);
        chipView.setEllipsize(TextUtils.TruncateAt.END);
        chipView.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            chipView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        chipView.setPadding(0, 0, 0, 0);
        return chipView;
    }

    private TextView buildBetaBadge(String text) {
        TextView badgeView = new TextView(this);
        badgeView.setText(text);
        badgeView.setTextColor(palette.accent);
        badgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        badgeView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        badgeView.setAllCaps(true);
        badgeView.setPadding(dp(6), dp(2), dp(6), dp(2));
        badgeView.setGravity(Gravity.CENTER);
        badgeView.setBackground(buildCardDrawable(palette.infoContainer, palette.surfaceStroke, dp(4)));
        return badgeView;
    }

    private TextView buildChevronView() {
        TextView chevronView = new TextView(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1
                && getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) {
            chevronView.setText("\u2039");
        } else {
            chevronView.setText("\u203a");
        }
        chevronView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        chevronView.setTextColor(palette.textSecondary);
        chevronView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
        chevronView.setTypeface(Typeface.DEFAULT_BOLD);
        chevronView.setGravity(Gravity.CENTER_VERTICAL);
        return chevronView;
    }

    private View buildPreviewButton(GboardPatchesSettingsContract.Row rowModel) {
        GboardPatchesSettingsContract.PreviewSpec previewSpec = rowModel.getPreviewSpec();
        if (previewSpec == null) {
            return null;
        }
        TextView previewButton = new TextView(this);
        previewButton.setText(text(R.string.gboard_patches_preview_label));
        previewButton.setTextColor(palette.accent);
        previewButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        previewButton.setTypeface(Typeface.DEFAULT_BOLD);
        previewButton.setPadding(dp(10), dp(6), dp(10), dp(6));
        previewButton.setBackground(buildChipDrawable(palette.infoContainer, palette.surfaceStroke));
        previewButton.setOnClickListener(view ->
                runSafely("show row preview", () -> showPreviewDialog(previewSpec)));
        previewButton.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return previewButton;
    }

    private LinearLayout.LayoutParams trailingLayoutParams(int rightMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.rightMargin = rightMargin;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            params.setMarginEnd(rightMargin);
        }
        return params;
    }

    private LinearLayout.LayoutParams supportChipLayoutParams(int leftMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.leftMargin = leftMargin;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            params.setMarginStart(leftMargin);
        }
        return params;
    }

    private boolean isLikelyMonospace(String summaryText) {
        return summaryText != null
                && summaryText.contains("\n")
                && (summaryText.contains("|--")
                || summaryText.contains("`--")
                || summaryText.contains("├─")
                || summaryText.contains("└─")
                || summaryText.contains("\n  |")
                || summaryText.startsWith("[PC]")
                || summaryText.startsWith("[This device]")
                || summaryText.startsWith("http://")
                || summaryText.startsWith("https://"));
    }

    private int toneBackground(GboardPatchesSettingsContract.StatusTone tone) {
        if (tone == GboardPatchesSettingsContract.StatusTone.WARNING) {
            return palette.warningContainer;
        }
        if (tone == GboardPatchesSettingsContract.StatusTone.INFO) {
            return palette.infoContainer;
        }
        return palette.surfaceAlt;
    }

    private Drawable buildChipDrawable(int fillColor, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        drawable.setCornerRadius(dp(999));
        drawable.setStroke(dp(1), strokeColor);
        return drawable;
    }

    private void showConfirmDialog(String title, String message, Runnable confirmAction) {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(text(R.string.gboard_patches_confirm_action),
                        (dialogInterface, which) ->
                        runSafely("confirm settings action", confirmAction))
                .setNegativeButton(
                        text(R.string.gboard_patches_dialog_cancel),
                        null)
                .create();
        dialog.setOnDismissListener(ignored -> onManagedDialogDismissed());
        try {
            dialog.show();
            onManagedDialogShown();
            tintDialogButtons(dialog);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to show confirmation dialog", throwable);
        }
    }

    private void tintDialogButtons(AlertDialog dialog) {
        if (dialog == null) {
            return;
        }
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    buildCardDrawable(palette.surfaceAlt, palette.surfaceStroke, dp(28)));
        }
        if (dialog.getListView() != null) {
            ListView listView = dialog.getListView();
            listView.setDivider(null);
            listView.setSelector(buildRippleDrawable(dp(16)));
            listView.setOverScrollMode(View.OVER_SCROLL_NEVER);
            ColorStateList radioTint = new ColorStateList(
                    new int[][] {
                            new int[] { android.R.attr.state_checked },
                            new int[] { -android.R.attr.state_checked }
                    },
                    new int[] {
                            palette.accent,
                            blendAlpha(palette.textSecondary, 0.6f)
                    });
            listView.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                @Override
                public void onChildViewAdded(View parent, View child) {
                    if (child instanceof CheckedTextView) {
                        CheckedTextView checkedView = (CheckedTextView) child;
                        checkedView.setTextColor(palette.textPrimary);
                        checkedView.setCheckMarkTintList(radioTint);
                    }
                }

                @Override
                public void onChildViewRemoved(View parent, View child) {
                }
            });
            for (int i = 0; i < listView.getChildCount(); i++) {
                View child = listView.getChildAt(i);
                if (child instanceof CheckedTextView) {
                    CheckedTextView checkedView = (CheckedTextView) child;
                    checkedView.setTextColor(palette.textPrimary);
                    checkedView.setCheckMarkTintList(radioTint);
                }
            }
        }
        try {
            int titleId = getResources().getIdentifier("alertTitle", "id", "android");
            if (titleId != 0) {
                TextView titleView = dialog.findViewById(titleId);
                if (titleView != null) {
                    titleView.setTextColor(palette.textPrimary);
                }
            }
            TextView messageView = dialog.findViewById(android.R.id.message);
            if (messageView != null) {
                messageView.setTextColor(palette.textSecondary);
            }
        } catch (Throwable ignored) {
        }
        TextView positiveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (positiveButton != null) {
            positiveButton.setTextColor(palette.accent);
        }
        TextView negativeButton = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (negativeButton != null) {
            negativeButton.setTextColor(palette.accent);
        }
        TextView neutralButton = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        if (neutralButton != null) {
            neutralButton.setTextColor(palette.accent);
        }
    }

    private int parsePositiveInteger(String value) {
        if (value == null) {
            return -1;
        }
        try {
            int parsed = Integer.parseInt(value.trim());
            return parsed > 0 ? parsed : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private int resolveCheckedIndex(String[] values, String currentValue) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(currentValue)) {
                return i;
            }
        }
        return -1;
    }

    private Drawable buildCardDrawable(int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        drawable.setCornerRadius(radiusDp);
        if (strokeColor != 0) {
            drawable.setStroke(dp(1), strokeColor);
        }
        return drawable;
    }

    private Drawable buildRippleDrawable(int radiusDp) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radiusDp);
        return new RippleDrawable(
                ColorStateList.valueOf(palette.pressedOverlay),
                null,
                mask);
    }

    private Drawable buildInteractiveButtonDrawable(int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fillColor);
        content.setCornerRadius(radiusDp);
        if (strokeColor != 0) {
            content.setStroke(dp(1), strokeColor);
        }
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radiusDp);
        return new RippleDrawable(
                ColorStateList.valueOf(palette.pressedOverlay),
                content,
                mask);
    }

    private static int blendAlpha(int color, float alphaFraction) {
        int alpha = Math.round(Color.alpha(color) * alphaFraction);
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    private String text(int resId) {
        return GboardSettingsText.get(this, resId);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /**
     * A settings row that TalkBack reads as a single control. When it holds a switch or radio
     * button, the row takes that control's role and checked state and the control itself is
     * hidden, so TalkBack has one stop that says "on" or "off" instead of an unlabelled second
     * stop. A row with a preview offers it in the TalkBack actions menu.
     */
    private static final class AccessibleRow extends LinearLayout {
        // Any id that is not a platform action id works for a custom action.
        private static final int ACTION_PREVIEW = 0x50420001;

        private CompoundButton stateControl;
        private CharSequence accessibilityClassName;
        private CharSequence previewLabel;
        private Runnable previewAction;

        AccessibleRow(Context context) {
            super(context);
        }

        void describeAs(CompoundButton control, Class<?> role) {
            stateControl = control;
            accessibilityClassName = role.getName();
            control.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setPreviewAction(CharSequence label, Runnable action) {
            previewLabel = label;
            previewAction = action;
        }

        @Override
        public CharSequence getAccessibilityClassName() {
            return accessibilityClassName != null
                    ? accessibilityClassName
                    : super.getAccessibilityClassName();
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if (stateControl != null) {
                info.setCheckable(true);
                info.setChecked(stateControl.isChecked());
            }
            if (previewAction != null && isEnabled()) {
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                        ACTION_PREVIEW, previewLabel));
            }
        }

        @Override
        public void onInitializeAccessibilityEvent(AccessibilityEvent event) {
            super.onInitializeAccessibilityEvent(event);
            if (stateControl != null) {
                event.setChecked(stateControl.isChecked());
            }
        }

        @Override
        public boolean performAccessibilityAction(int action, Bundle arguments) {
            if (action == ACTION_PREVIEW && previewAction != null && isEnabled()) {
                previewAction.run();
                return true;
            }
            return super.performAccessibilityAction(action, arguments);
        }
    }

    private static final class PendingTextDocumentWrite {
        final String text;
        final Runnable completionAction;

        PendingTextDocumentWrite(String text, Runnable completionAction) {
            this.text = text;
            this.completionAction = completionAction;
        }
    }

    private static final class PendingBinaryDocumentWrite {
        final byte[] data;
        final Runnable completionAction;

        PendingBinaryDocumentWrite(byte[] data, Runnable completionAction) {
            this.data = data;
            this.completionAction = completionAction;
        }
    }

    private static final class Palette {
        final int windowBackground;
        final int surface;
        final int surfaceAlt;
        final int surfaceStroke;
        final int infoContainer;
        final int warningContainer;
        final int advancedContainer;
        final int textPrimary;
        final int textSecondary;
        final int textDisabled;
        final int accent;
        final int pressedOverlay;
        final int onPrimary;
        final int switchTrackUnchecked;
        final int switchThumbUnchecked;
        final int backButtonBackground;

        Palette(int windowBackground, int surface, int surfaceAlt, int surfaceStroke,
                int infoContainer, int warningContainer, int advancedContainer, int textPrimary,
                int textSecondary, int textDisabled, int accent, int pressedOverlay,
                int onPrimary, int switchTrackUnchecked, int switchThumbUnchecked,
                int backButtonBackground) {
            this.windowBackground = windowBackground;
            this.surface = surface;
            this.surfaceAlt = surfaceAlt;
            this.surfaceStroke = surfaceStroke;
            this.infoContainer = infoContainer;
            this.warningContainer = warningContainer;
            this.advancedContainer = advancedContainer;
            this.textPrimary = textPrimary;
            this.textSecondary = textSecondary;
            this.textDisabled = textDisabled;
            this.accent = accent;
            this.pressedOverlay = pressedOverlay;
            this.onPrimary = onPrimary;
            this.switchTrackUnchecked = switchTrackUnchecked;
            this.switchThumbUnchecked = switchThumbUnchecked;
            this.backButtonBackground = backButtonBackground;
        }

        Palette(int windowBackground, int surface, int surfaceAlt, int surfaceStroke,
                int infoContainer, int warningContainer, int advancedContainer, int textPrimary,
                int textSecondary, int textDisabled, int accent, int pressedOverlay) {
            this(windowBackground, surface, surfaceAlt, surfaceStroke,
                    infoContainer, warningContainer, advancedContainer, textPrimary,
                    textSecondary, textDisabled, accent, pressedOverlay,
                    accent, surfaceAlt, textSecondary, surfaceAlt);
        }

        static Palette forConfiguration(Configuration configuration) {
            return forContext(null, configuration);
        }

        static Palette forContext(Context context, Configuration configuration) {
            // Рэйко v1.5: фиксированная тёмная пыльно-розовая палитра только для меню настроек.
            // Сама клавиатура остаётся в чистом стиле Google Pixel Material You.
            return new Palette(
                    Color.parseColor("#1A1618"), // windowBackground
                    Color.parseColor("#1A1618"), // surface
                    Color.parseColor("#251F22"), // surfaceAlt (карточки)
                    0,                           // surfaceStroke
                    Color.parseColor("#2A1E24"), // infoContainer
                    Color.parseColor("#3A2A24"), // warningContainer
                    Color.parseColor("#251F22"), // advancedContainer
                    Color.parseColor("#F2E9EC"), // textPrimary
                    Color.parseColor("#B09DA3"), // textSecondary
                    Color.parseColor("#7A6A70"), // textDisabled
                    Color.parseColor("#C98E9B"), // accent (пыльная роза)
                    Color.parseColor("#2ED4A0AB"), // pressedOverlay
                    Color.parseColor("#1A1618"), // onPrimary
                    Color.parseColor("#352C30"), // switchTrackUnchecked
                    Color.parseColor("#B09DA3"), // switchThumbUnchecked
                    Color.parseColor("#2F2429")); // backButtonBackground
        }

        private static int resolveSystemColor(Context context, String name, int fallback) {
            if (context == null) {
                return fallback;
            }
            try {
                int id = context.getResources().getIdentifier(name, "color", "android");
                if (id != 0) {
                    return context.getColor(id);
                }
            } catch (Throwable ignored) {
            }
            return fallback;
        }

        private static int resolveAttrByName(Context context, String name, int fallback) {
            if (context == null) {
                return fallback;
            }
            try {
                int id = context.getResources().getIdentifier(name, "attr", context.getPackageName());
                if (id == 0) {
                    id = context.getResources().getIdentifier(name, "attr", "android");
                }
                if (id != 0) {
                    return resolveThemeColor(context, id, fallback);
                }
            } catch (Throwable ignored) {
            }
            return fallback;
        }

        private static int resolveThemeColor(Context context, int attrId, int fallback) {
            if (context == null) {
                return fallback;
            }
            TypedValue typedValue = new TypedValue();
            if (context.getTheme().resolveAttribute(attrId, typedValue, true)) {
                if (typedValue.type >= TypedValue.TYPE_FIRST_COLOR_INT
                        && typedValue.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                    return typedValue.data;
                }
                if (typedValue.resourceId != 0) {
                    try {
                        return context.getColor(typedValue.resourceId);
                    } catch (Throwable ignored) {
                    }
                }
            }
            return fallback;
        }
    }

    // 29.70: Built-in interactive sandbox to preview & test the compact 48dp vertical rail inside Settings.
    private void showCapsuleTestDialog(final Context ctx) {
        try {
            LinearLayout container = new LinearLayout(ctx);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setPadding(dp(14), dp(12), dp(14), dp(12));
            container.setBackgroundColor(0xFF121018);

            LinearLayout stateRow = new LinearLayout(ctx);
            stateRow.setOrientation(LinearLayout.HORIZONTAL);
            stateRow.setGravity(Gravity.CENTER);
            final String[] states = new String[] { "Покой", "Выдел.", "Отмена", "ИИ-правка" };
            final int[] activeIdx = new int[] { 1 };
            final TextView[] chips = new TextView[states.length];

            FrameLayout stage = new FrameLayout(ctx);
            GradientDrawable stageBg = new GradientDrawable();
            stageBg.setCornerRadius(dp(16));
            stageBg.setColor(0xFF1B1822);
            stageBg.setStroke(Math.max(1, dp(1)), 0x26FFFFFF);
            stage.setBackground(stageBg);
            stage.setPadding(dp(12), dp(12), dp(12), dp(12));

            EditText testEt = new EditText(ctx);
            testEt.setText("Люблю грозу в начале мая, когда весенний первый гром, как бы резвяся и играя, грохочет в небе голубом.");
            testEt.setTextColor(0xFFF3E8FF);
            testEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            testEt.setBackgroundColor(0x00000000);
            testEt.setGravity(Gravity.TOP | Gravity.START);
            testEt.setPadding(0, 0, dp(56), 0);
            testEt.setSelection(25, 48);
            stage.addView(testEt, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(220)));

            final LinearLayout rail = new LinearLayout(ctx);
            rail.setOrientation(LinearLayout.VERTICAL);
            rail.setGravity(Gravity.CENTER_HORIZONTAL);
            rail.setPadding(dp(4), dp(6), dp(4), dp(6));
            final GradientDrawable rBg = new GradientDrawable();
            rBg.setCornerRadius(dp(22));
            rBg.setColor(0xD8121018);
            rBg.setStroke(Math.max(1, dp(1)), GboardVoiceSelectorSettings.isAiRailLocked(ctx) ? 0xDDFFBE5C : 0x33FFFFFF);
            rail.setBackground(rBg);

            final Runnable renderRail = () -> {
                rail.removeAllViews();
                for (int i = 0; i < chips.length; i++) {
                    if (chips[i] == null) continue;
                    boolean on = (i == activeIdx[0]);
                    GradientDrawable cbg = new GradientDrawable();
                    cbg.setCornerRadius(dp(12));
                    cbg.setColor(on ? 0x33FF7EB6 : 0x1AFFFFFF);
                    cbg.setStroke(Math.max(1, dp(1)), on ? 0xAAFF7EB6 : 0x22FFFFFF);
                    chips[i].setBackground(cbg);
                    chips[i].setTextColor(on ? 0xFFFFFFFF : 0xFFBBB4C4);
                }
                if (activeIdx[0] == 0) {
                    rail.setVisibility(View.GONE);
                    return;
                }
                rail.setVisibility(View.VISIBLE);
                String[] labels;
                int[] colors;
                if (activeIdx[0] == 1) {
                    labels = new String[] { "Вырез.", "Копир.", "Всё", "Правка" };
                    colors = new int[] { 0xFF64B5F6, 0xFF64B5F6, 0xFF64B5F6, 0xFFFF7EB6 };
                } else if (activeIdx[0] == 2) {
                    labels = new String[] { "Вернуть", "Повтор", "Встав." };
                    colors = new int[] { 0xFFFFBE5C, 0xFFFFBE5C, 0xFF64B5F6 };
                } else {
                    labels = new String[] { "Принять", "Отмена", "Откат" };
                    colors = new int[] { 0xFF5BE49B, 0xFFFF6B7A, 0xFFFF6B7A };
                }
                for (int i = 0; i < labels.length; i++) {
                    TextView dot = new TextView(ctx);
                    dot.setText(labels[i]);
                    dot.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8f);
                    dot.setTextColor(0xFFE5E7EB);
                    dot.setGravity(Gravity.CENTER);
                    dot.setSingleLine(true);
                    GradientDrawable dbg = new GradientDrawable();
                    dbg.setShape(GradientDrawable.OVAL);
                    dbg.setColor((colors[i] & 0x00FFFFFF) | 0x22000000);
                    dbg.setStroke(Math.max(1, dp(1)), colors[i]);
                    dot.setBackground(dbg);
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(34), dp(34));
                    dlp.bottomMargin = dp(4);
                    rail.addView(dot, dlp);
                }
            };

            for (int i = 0; i < states.length; i++) {
                final int idx = i;
                TextView ch = new TextView(ctx);
                ch.setText(states[i]);
                ch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                ch.setGravity(Gravity.CENTER);
                ch.setPadding(dp(8), dp(6), dp(8), dp(6));
                ch.setOnClickListener(v -> {
                    activeIdx[0] = idx;
                    renderRail.run();
                });
                chips[i] = ch;
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                clp.rightMargin = (i < states.length - 1) ? dp(4) : 0;
                stateRow.addView(ch, clp);
            }

            FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                    dp(48), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL);
            stage.addView(rail, rlp);
            renderRail.run();

            LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            srLp.bottomMargin = dp(10);
            container.addView(stateRow, srLp);
            container.addView(stage, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(244)));

            AlertDialog dlg = new AlertDialog.Builder(ctx)
                    .setTitle("Тестовое поле · Капсула 48 dp")
                    .setView(container)
                    .setPositiveButton("Закрыть", null)
                    .create();
            if (dlg.getWindow() != null) {
                dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            dlg.show();
            tintDialogButtons(dlg);
        } catch (Throwable t) {
            Toast.makeText(ctx, "Ошибка превью: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }
}
