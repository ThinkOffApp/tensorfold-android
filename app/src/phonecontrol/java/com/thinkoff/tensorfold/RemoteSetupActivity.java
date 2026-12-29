package com.thinkoff.tensorfold;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * Guided "Set up Remote" flow for the Android control edition:
 * 1. Phone control (Accessibility) — opens Accessibility as close to our entry as Android allows,
 *    auto-returns when the service connects, and offers an App Info shortcut for Restricted Settings.
 * 2. Microphone — requests RECORD_AUDIO, or opens App Info if permanently denied.
 * 3. Background — brand-specific instructions + Battery optimization settings.
 * 4. Real test — live spoken "scroll down" (verified by real ScrollView movement from an Accessibility
 *    gesture) followed by live spoken "go home" (verified by leaving to Home and returning).
 *
 * Every green check reflects live observed state, never a saved preference.
 */
public final class RemoteSetupActivity extends Activity {
    private static final String TAG = "LF-SETUP";
    private static final int REQ_MIC = 4101;
    static final String EXTRA_TARGET_STEP = "target_step";

    private static final int BG = 0xFF0E0D14;
    private static final int CARD_BG = 0xFF1A1726;
    private static final int CARD_ACTIVE = 0xFF231E36;
    private static final int BORDER = 0xFF2D2842;
    private static final int ACCENT = 0xFF7B1FA2;
    private static final int GREEN = 0xFF22C55E;
    private static final int AMBER = 0xFFF59E0B;
    private static final int MUTED = 0xFFB0AABF;

    private final Handler main = new Handler(Looper.getMainLooper());

    private boolean micDeniedOnce;
    private boolean waitingForService;
    private boolean scrollVerified;
    private boolean homeVerified;
    private boolean awaitingHomeLeave;
    private boolean sawHomeLeave;
    private boolean voiceActive;

    private Ear ear;
    private int voiceEpoch;

    // UI references updated live in refresh()
    private TextView bannerView;
    private LinearLayout cardA11y, cardMic, cardBg, cardTest;
    private TextView checkA11y, checkMic, checkBg, checkTest;
    private TextView statusA11y, statusMic, statusBg, statusTest;
    private TextView btnA11y, btnRestricted, btnMic, btnBg, btnStartTest;
    private TextView testScrollBadge, testHomeBadge, heardLine;
    private ScrollView testScrollBox;
    private int scrollBeforeGesture = -1;
    private boolean checkingScrollMove;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (PhoneControl.serviceOn()) {
            // Only when it was switched on from here: somebody who turned it off in our settings may be just reading.
            if (waitingForService) PhoneControl.setEnabled(this, true);
            waitingForService = false;
            PhoneControlService.onSetupConnected = null;
        }
        if (awaitingHomeLeave && sawHomeLeave && PhoneControl.serviceOn()) {
            awaitingHomeLeave = false;
            sawHomeLeave = false;
            homeVerified = true;
            stopVoice();
        }
        refresh();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (awaitingHomeLeave) {
            sawHomeLeave = true;
        }
        stopVoice();
    }

    @Override
    protected void onDestroy() {
        PhoneControlService.onSetupConnected = null;
        stopVoice();
        super.onDestroy();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, int radiusDp, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) d.setStroke(Math.max(1, dp(1)), strokeColor);
        return d;
    }

    private TextView actionButton(String label, int bgColor, View.OnClickListener onClick) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTextSize(14f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), dp(11), dp(16), dp(11));
        b.setBackground(rounded(bgColor, 12, 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        b.setOnClickListener(onClick);
        return b;
    }

    private LinearLayout makeCard(String title, TextView[] checkOut, TextView[] statusOut) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(rounded(CARD_BG, 16, BORDER));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(12);
        card.setLayoutParams(clp);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView check = new TextView(this);
        check.setText("○");
        check.setTextColor(MUTED);
        check.setTextSize(18f);
        check.setTypeface(Typeface.DEFAULT_BOLD);
        check.setPadding(0, 0, dp(10), 0);
        header.addView(check);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(16f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        card.addView(header);

        TextView status = new TextView(this);
        status.setTextColor(MUTED);
        status.setTextSize(13.5f);
        status.setPadding(0, dp(6), 0, 0);
        card.addView(status);

        checkOut[0] = check;
        statusOut[0] = status;
        return card;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // Top bar
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(18), dp(42), dp(16), dp(14));

        TextView title = new TextView(this);
        title.setText("Set up Remote");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView close = new TextView(this);
        close.setText("Done");
        close.setTextColor(Color.WHITE);
        close.setTextSize(14f);
        close.setTypeface(Typeface.DEFAULT_BOLD);
        close.setPadding(dp(14), dp(8), dp(14), dp(8));
        close.setBackground(rounded(0xFF2B2640, 10, 0));
        close.setOnClickListener(v -> finish());
        bar.addView(close);
        root.addView(bar);

        ScrollView scroller = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(4), dp(16), dp(28));

        // Status banner ("Remote works" only when all live checks + real test passed)
        bannerView = new TextView(this);
        bannerView.setTextColor(Color.WHITE);
        bannerView.setTextSize(14.5f);
        bannerView.setTypeface(Typeface.DEFAULT_BOLD);
        bannerView.setPadding(dp(14), dp(12), dp(14), dp(12));
        bannerView.setBackground(rounded(0xFF211C33, 12, BORDER));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.bottomMargin = dp(14);
        bannerView.setLayoutParams(blp);
        content.addView(bannerView);

        // Step 1: Phone control (Accessibility)
        TextView[] chk = new TextView[1], st = new TextView[1];
        cardA11y = makeCard("1. Phone control", chk, st);
        checkA11y = chk[0];
        statusA11y = st[0];
        btnA11y = actionButton("Open Accessibility settings", ACCENT, v -> openAccessibilitySettings());
        btnRestricted = actionButton("Switch is grey? Allow restricted settings", 0xFF2D2842, v -> openAppInfoForRestricted());
        cardA11y.addView(btnA11y);
        cardA11y.addView(btnRestricted);
        content.addView(cardA11y);

        // Step 2: Microphone
        cardMic = makeCard("2. Microphone", chk, st);
        checkMic = chk[0];
        statusMic = st[0];
        btnMic = actionButton("Allow microphone", ACCENT, v -> requestOrOpenMic());
        cardMic.addView(btnMic);
        content.addView(cardMic);

        // Step 3: Background
        cardBg = makeCard("3. Background", chk, st);
        checkBg = chk[0];
        statusBg = st[0];
        btnBg = actionButton("Allow in the background", ACCENT, v -> allowBackground());
        cardBg.addView(btnBg);
        content.addView(cardBg);

        // Step 4: Real test
        cardTest = makeCard("4. Real test", chk, st);
        checkTest = chk[0];
        statusTest = st[0];

        testScrollBadge = new TextView(this);
        testScrollBadge.setTextSize(14f);
        testScrollBadge.setPadding(0, dp(8), 0, dp(4));
        cardTest.addView(testScrollBadge);

        testHomeBadge = new TextView(this);
        testHomeBadge.setTextSize(14f);
        testHomeBadge.setPadding(0, dp(2), 0, dp(8));
        cardTest.addView(testHomeBadge);

        // Real scrollable area for the "scroll down" voice check
        testScrollBox = new ScrollView(this);
        testScrollBox.setBackground(rounded(0xFF12101B, 10, BORDER));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(128));
        slp.topMargin = dp(4);
        slp.bottomMargin = dp(8);
        testScrollBox.setLayoutParams(slp);

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(12), dp(10), dp(12), dp(10));
        for (int i = 1; i <= 14; i++) {
            TextView line = new TextView(this);
            line.setText("Test line " + i + " — say \"scroll down\" to move this list");
            line.setTextColor(i <= 3 ? Color.WHITE : MUTED);
            line.setTextSize(13.5f);
            line.setPadding(0, dp(6), 0, dp(6));
            inner.addView(line);
        }
        testScrollBox.addView(inner);
        // Where the page itself can scroll (a smaller screen, RedMagic 27 Dec 2026) it took the stroke, and the box never moved.
        testScrollBox.setOnTouchListener((v, e) -> { v.getParent().requestDisallowInterceptTouchEvent(true); return false; });
        testScrollBox.setOnScrollChangeListener((v, scrollX, scrollY, oldX, oldY) -> {
            if (checkingScrollMove && scrollBeforeGesture >= 0
                    && RemoteSetupCore.scrollMoved(scrollBeforeGesture, scrollY)) {
                checkingScrollMove = false;
                scrollVerified = true;
                Log.i(TAG, "real scroll verified: " + scrollBeforeGesture + " -> " + scrollY);
                refresh();
                // Keep listening seamlessly for "go home"
                if (voiceActive && !homeVerified) {
                    main.postDelayed(this::startVoiceSession, 350);
                }
            }
        });
        cardTest.addView(testScrollBox);

        heardLine = new TextView(this);
        heardLine.setTextColor(AMBER);
        heardLine.setTextSize(13f);
        heardLine.setPadding(0, dp(2), 0, dp(4));
        cardTest.addView(heardLine);

        btnStartTest = actionButton("Start real test", ACCENT, v -> toggleVoiceTest());
        cardTest.addView(btnStartTest);
        content.addView(cardTest);

        scroller.addView(content);
        root.addView(scroller, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private RemoteSetupCore.State liveState() {
        boolean serviceOn = PhoneControl.serviceOn();
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean bg = isBackgroundUnrestricted();
        if (!serviceOn) {
            scrollVerified = false;
            homeVerified = false;
        }
        return new RemoteSetupCore.State(serviceOn, mic, micDeniedOnce && !mic, bg, scrollVerified, homeVerified);
    }

    private boolean isBackgroundUnrestricted() {
        PowerManager pm = getSystemService(PowerManager.class);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void refresh() {
        RemoteSetupCore.State s = liveState();
        RemoteSetupCore.Step cur = RemoteSetupCore.currentStep(s);

        // Banner
        if (RemoteSetupCore.isComplete(s)) {
            bannerView.setText("✓ Remote works — ready to use in other apps");
            bannerView.setBackground(rounded(0xFF143522, 12, GREEN));
        } else if (!s.serviceConnected) {
            bannerView.setText("Step 1 of 4: Turn on LocalFrontier phone control in Accessibility");
            bannerView.setBackground(rounded(0xFF211C33, 12, BORDER));
        } else if (!s.micGranted) {
            bannerView.setText("Step 2 of 4: Allow the microphone so Remote can hear commands");
            bannerView.setBackground(rounded(0xFF211C33, 12, BORDER));
        } else if (!s.backgroundUnrestricted) {
            bannerView.setText("Step 3 of 4: Allow background running so listening stays on");
            bannerView.setBackground(rounded(0xFF211C33, 12, BORDER));
        } else if (!s.scrollVerified) {
            bannerView.setText("Step 4 of 4: Start the test and say \"scroll down\"");
            bannerView.setBackground(rounded(0xFF211C33, 12, BORDER));
        } else {
            bannerView.setText("Step 4 of 4: Now say \"go home\" (we will come right back)");
            bannerView.setBackground(rounded(0xFF211C33, 12, BORDER));
        }

        // Step 1: Accessibility
        setCheck(checkA11y, s.serviceConnected);
        cardA11y.setBackground(rounded(cur == RemoteSetupCore.Step.ACCESSIBILITY ? CARD_ACTIVE : CARD_BG, 16,
                s.serviceConnected ? GREEN : BORDER));
        if (s.serviceConnected) {
            statusA11y.setText("Connected: LocalFrontier phone control is on.");
            btnA11y.setVisibility(View.GONE);
            btnRestricted.setVisibility(View.GONE);
        } else {
            statusA11y.setText("Tap Installed apps (or Downloaded apps) → LocalFrontier phone control → turn it on. This screen returns automatically once it connects.");
            btnA11y.setVisibility(View.VISIBLE);
            btnRestricted.setVisibility(View.VISIBLE);
        }

        // Step 2: Microphone
        setCheck(checkMic, s.micGranted);
        cardMic.setBackground(rounded(cur == RemoteSetupCore.Step.MICROPHONE ? CARD_ACTIVE : CARD_BG, 16,
                s.micGranted ? GREEN : BORDER));
        if (s.micGranted) {
            statusMic.setText("Microphone permission granted.");
            btnMic.setVisibility(View.GONE);
        } else if (s.micPermanentlyDenied) {
            statusMic.setText("Microphone was refused. Open App info → Permissions → Microphone → Allow while using the app.");
            btnMic.setText("Open App info for Microphone");
            btnMic.setVisibility(View.VISIBLE);
        } else {
            statusMic.setText("Needed to hear voice commands while you are in other apps.");
            btnMic.setText("Allow microphone");
            btnMic.setVisibility(View.VISIBLE);
        }

        // Step 3: Background
        RemoteSetupCore.BrandGuide bgGuide = RemoteSetupCore.backgroundGuide(Build.MANUFACTURER, Build.BRAND);
        setCheck(checkBg, s.backgroundUnrestricted);
        cardBg.setBackground(rounded(cur == RemoteSetupCore.Step.BACKGROUND ? CARD_ACTIVE : CARD_BG, 16,
                s.backgroundUnrestricted ? GREEN : BORDER));
        if (s.backgroundUnrestricted) {
            statusBg.setText("Unrestricted background battery is enabled (" + bgGuide.brandLabel + ").");
            btnBg.setVisibility(View.GONE);
        } else {
            statusBg.setText(askedBg ? bgGuide.brandLabel + ": " + bgGuide.instructions
                    : "Android stops listening after a while unless you allow this. One tap, then Allow.");
            btnBg.setText(askedBg ? "Open battery settings" : "Allow in the background");
            btnBg.setVisibility(View.VISIBLE);
        }

        // Step 4: Real test
        boolean bothPassed = s.scrollVerified && s.homeVerified;
        setCheck(checkTest, bothPassed);
        cardTest.setBackground(rounded((cur == RemoteSetupCore.Step.TEST_SCROLL || cur == RemoteSetupCore.Step.TEST_HOME)
                ? CARD_ACTIVE : CARD_BG, 16, bothPassed ? GREEN : BORDER));
        if (!RemoteSetupCore.realTestReady(s)) {
            statusTest.setText("Finish steps 1 and 2 first, then test \"scroll down\" and \"go home\" live here.");
            btnStartTest.setEnabled(false);
            btnStartTest.setAlpha(0.45f);
            btnStartTest.setText("Start real test");
        } else if (bothPassed) {
            statusTest.setText("Both voice actions ran and were verified on screen.");
            btnStartTest.setEnabled(true);
            btnStartTest.setAlpha(1f);
            btnStartTest.setText("Run test again");
        } else {
            statusTest.setText(s.scrollVerified
                    ? "Say \"go home\" out loud. The phone will go Home and return here."
                    : "Tap below and say \"scroll down\" to scroll the box, then \"go home\".");
            btnStartTest.setEnabled(true);
            btnStartTest.setAlpha(1f);
            btnStartTest.setText(voiceActive ? "Stop listening" : "Start real test");
        }

        testScrollBadge.setText((s.scrollVerified ? "✓ " : "○ ") + "Say \"scroll down\" (verified by real scroll)");
        testScrollBadge.setTextColor(s.scrollVerified ? GREEN : Color.WHITE);
        testHomeBadge.setText((s.homeVerified ? "✓ " : "○ ") + "Say \"go home\" (verified by Home and back)");
        testHomeBadge.setTextColor(s.homeVerified ? GREEN : Color.WHITE);
    }

    private void setCheck(TextView v, boolean ok) {
        v.setText(ok ? "✓" : "○");
        v.setTextColor(ok ? GREEN : MUTED);
    }

    // ── Step 1 actions ───────────────────────────────────────────────────────

    private void openAccessibilitySettings() {
        PhoneControl.setEnabled(this, true);
        waitingForService = true;
        final ComponentName self = new ComponentName(this, RemoteSetupActivity.class);
        PhoneControlService.onSetupConnected = () -> {
            if (!waitingForService) return;
            waitingForService = false;
            try {
                Intent back = new Intent().setComponent(self)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(back);
            } catch (RuntimeException e) {
                Log.w(TAG, "auto-return after service connect failed", e);
            }
        };
        Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        // Hint Android 12+ / Samsung / Pixel to highlight our Accessibility entry directly when supported.
        String entry = new ComponentName(this, PhoneControlService.class).flattenToString();
        Bundle args = new Bundle();
        args.putString(":settings:fragment_args_key", entry);
        i.putExtra(":settings:fragment_args_key", entry);
        i.putExtra(":settings:show_fragment_args", args);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private void openAppInfoForRestricted() {
        statusA11y.setText("In App info, tap the three dots (⋮) at the top right → Allow restricted settings, then press Back and open Accessibility again.");
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        } catch (ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    // ── Step 2 actions ───────────────────────────────────────────────────────

    private void requestOrOpenMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            refresh();
            return;
        }
        if (micDeniedOnce && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
            } catch (ActivityNotFoundException e) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
            return;
        }
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC) {
            boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (!granted) micDeniedOnce = true;
            refresh();
        }
    }

    // ── Step 3 actions ───────────────────────────────────────────────────────

    /** Android's own question, answered with one tap. If it is refused or missing, the next tap opens the list with the brand's words. */
    private boolean askedBg;
    private void allowBackground() {
        if (askedBg) { openBatterySettings(); return; }
        askedBg = true;
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", getPackageName(), null)));
        } catch (ActivityNotFoundException | SecurityException e) {
            refresh();
        }
    }

    private void openBatterySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
            } catch (ActivityNotFoundException ignored) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        }
    }

    // ── Step 4 real voice test ───────────────────────────────────────────────

    private void toggleVoiceTest() {
        if (scrollVerified && homeVerified) {
            scrollVerified = false;
            homeVerified = false;
            testScrollBox.scrollTo(0, 0);
            refresh();
        }
        if (voiceActive) {
            stopVoice();
            heardLine.setText("");
            refresh();
            return;
        }
        voiceActive = true;
        heardLine.setText("🎤 Listening… say " + (scrollVerified ? "\"go home\"" : "\"scroll down\""));
        refresh();
        startVoiceSession();
    }

    private void stopVoice() {
        voiceActive = false;
        voiceEpoch++;
        if (ear != null) ear.close();
    }

    private void startVoiceSession() {
        if (!voiceActive) return;
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            heardLine.setText("On-device speech recognizer is not available on this phone.");
            voiceActive = false;
            refresh();
            return;
        }
        if (ear == null) ear = new Ear(this, 5_000, DirectCommand::moreMs);
        final int ep = ++voiceEpoch;
        try {
            RecognitionListener line = new RecognitionListener() {
                private boolean ok() { return voiceActive && ep == voiceEpoch; }
                private String first(Bundle b) {
                    ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    return r == null || r.isEmpty() || r.get(0) == null ? "" : r.get(0).trim();
                }
                @Override public void onReadyForSpeech(Bundle params) {
                    if (ok()) heardLine.setText("🎤 Listening… say " + (scrollVerified ? "\"go home\"" : "\"scroll down\""));
                }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rmsdB) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                @Override public void onEndOfSpeech() {}
                @Override public void onEvent(int eventType, Bundle params) {}
                @Override public void onPartialResults(Bundle partialResults) {
                    if (!ok()) return;
                    String l = first(partialResults);
                    if (!l.isEmpty()) heardLine.setText("Heard: \"" + l + "\"");
                }
                @Override public void onError(int error) {
                    if (!ok()) return;
                    main.postDelayed(() -> { if (ok()) startVoiceSession(); }, 350);
                }
                @Override public void onResults(Bundle results) {
                    if (!ok()) return;
                    ArrayList<String> list = results == null ? null : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String picked = DirectCommand.pick(list);
                    handleTestUtterance(picked);
                }
            };
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
            if (Build.VERSION.SDK_INT >= 33) {
                i.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,
                        new ArrayList<>(Arrays.asList("scroll down", "go home")));
            }
            ear.open(i, line);
        } catch (RuntimeException e) {
            Log.w(TAG, "setup voice recognizer failed", e);
            heardLine.setText("Could not start microphone listener.");
            voiceActive = false;
            refresh();
        }
    }

    private void handleTestUtterance(String heard) {
        if (heard == null || heard.trim().isEmpty()) {
            main.postDelayed(this::startVoiceSession, 250);
            return;
        }
        heardLine.setText("Heard: \"" + heard + "\"");
        PhoneControlService svc = PhoneControlService.live;
        if (svc == null) {
            stopVoice();
            refresh();
            return;
        }
        if (!scrollVerified) {
            if (RemoteSetupCore.isScrollTestCommand(heard)) {
                int[] loc = new int[2];
                testScrollBox.getLocationOnScreen(loc);
                float cx = loc[0] + testScrollBox.getWidth() / 2f;
                float startY = loc[1] + testScrollBox.getHeight() * 0.80f;
                float endY = loc[1] + testScrollBox.getHeight() * 0.20f;
                scrollBeforeGesture = testScrollBox.getScrollY();
                checkingScrollMove = true;
                heardLine.setText("Running real scroll gesture…");
                new Thread(() -> {
                    boolean sent = svc.performScrollGestureForSetup(cx, startY, endY);
                    main.postDelayed(() -> {
                        if (!scrollVerified) {
                            checkingScrollMove = false;
                            if (RemoteSetupCore.scrollMoved(scrollBeforeGesture, testScrollBox.getScrollY())) {
                                scrollVerified = true;
                                refresh();
                                if (voiceActive) startVoiceSession();
                            } else {
                                heardLine.setText(sent
                                        ? "Gesture ran but the box didn't move — try saying \"scroll down\" again."
                                        : "Accessibility gesture failed — check Accessibility settings.");
                                if (voiceActive) startVoiceSession();
                            }
                        }
                    }, 700);
                }, "setup-scroll").start();
                return;
            }
            heardLine.setText("Heard \"" + heard + "\" — say \"scroll down\"");
            main.postDelayed(this::startVoiceSession, 350);
            return;
        }
        if (!homeVerified) {
            if (RemoteSetupCore.isHomeTestCommand(heard)) {
                awaitingHomeLeave = true;
                sawHomeLeave = false;
                heardLine.setText("Going Home and returning…");
                ComponentName self = new ComponentName(this, RemoteSetupActivity.class);
                new Thread(() -> {
                    boolean ok = svc.goHomeAndReturnForSetup(self);
                    if (!ok) {
                        main.post(() -> {
                            awaitingHomeLeave = false;
                            heardLine.setText("Android refused Go Home — try again.");
                            if (voiceActive) startVoiceSession();
                        });
                    }
                }, "setup-home").start();
                return;
            }
            heardLine.setText("Heard \"" + heard + "\" — now say \"go home\"");
            main.postDelayed(this::startVoiceSession, 350);
        }
    }
}
