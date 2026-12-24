package com.thinkoff.tensorfold;

import android.app.Activity;
import android.content.SharedPreferences;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import androidx.core.util.Consumer;
import androidx.window.java.layout.WindowInfoTrackerCallbackAdapter;
import androidx.window.layout.DisplayFeature;
import androidx.window.layout.FoldingFeature;
import androidx.window.layout.WindowInfoTracker;
import androidx.window.layout.WindowLayoutInfo;
import java.util.Locale;
import org.json.JSONObject;

/** The bundled Canvas stage has its own WebView. A generated page never receives chat text or callbacks. */
final class CanvasStage {
    private static final String PAGE = "file:///android_asset/stage.html";
    static final String AVATAR = "canvas_avatar", COLOR = "canvas_color", SHOW_CODE = "canvas_show_code";
    /** The Christmas edition (23 Dec 2026): the lobster's elf hat and snow, on by the phone's date. */
    static final String CHRISTMAS = "christmas";

    /** 1 to 30 December, the same dates as in stage.html. */
    static boolean christmasSeason(java.util.Calendar c) {
        return c.get(java.util.Calendar.MONTH) == java.util.Calendar.DECEMBER && c.get(java.util.Calendar.DAY_OF_MONTH) <= 30;
    }

    /** The lobster's color, from the same list; orange by default (16 Dec 2026). */
    static final String LOBSTER_COLOR = "canvas_lobster_color", LOBSTER_DEFAULT = "#ff8800";
    // Red, then the ThinkOff colors; yellow, orange and the greens are the ThinkOff app's thinkoff_yellow,
    // thinkoff_orange, thinkoff_green_light and thinkoff_green (16 Dec 2026). The iPhone has the same list.
    static final String[] COLORS = {"#ff1a1a", "#ff00ff", "#ff69b4", "#e6b8ff", "#ffdd00", "#ff8800", "#99dd00", "#55aa00"};
    static final String[] LABELS = {"Red", "Magenta", "Hot pink", "Lavender", "Yellow", "Orange", "Lime green", "Royal green"};
    private final Activity host;
    private final SharedPreferences prefs;
    private final WindowInfoTrackerCallbackAdapter tracker;
    private final Consumer<WindowLayoutInfo> observer = this::posture;
    private WebView view;
    /** Only the face, over the whole screen: no code window. */
    boolean faceOnly;
    private boolean ready, started, scheduled, half, flat, upright;
    private String state = "idle", code = "", lastCode, lastSettings, lastTalk;
    /** Face to face's last lines, for the half of a half-folded screen that the face leaves free. */
    private org.json.JSONArray talk = new org.json.JSONArray();

    void talkLine(String who, String text, boolean me) {
        try {
            talk.put(new JSONObject().put("who", who).put("text", text).put("me", me));
        } catch (org.json.JSONException ignored) {
            return;
        }
        while (talk.length() > 6) talk.remove(0);
        refresh();
    }

    void levels(int[] levels, int stepMs) {
        if (started && ready && view != null && view.getParent() != null) {
            view.evaluateJavascript("stage.levels(" + java.util.Arrays.toString(levels) + "," + stepMs + ")", null);
        }
    }

    private String note = "", lastNote;

    /** A few words under the face: how far the page being written is. */
    void note(String text) { note = text; }

    void clearTalk() {
        talk = new org.json.JSONArray();
        refresh();
    }

    private final Runnable render = this::render;

    CanvasStage(Activity host) {
        this.host = host;
        prefs = host.getPreferences(0);
        tracker = new WindowInfoTrackerCallbackAdapter(WindowInfoTracker.getOrCreate(host));
    }

    void start() {
        started = true;
        tracker.addWindowLayoutInfoListener(host, host.getMainExecutor(), observer);
        if (view != null && view.getParent() != null) view.onResume();
        refresh();
    }

    void stop() {
        started = false;
        tracker.removeWindowLayoutInfoListener(observer);
        if (view != null) view.onPause();
    }

    void destroy() {
        if (started) stop();
        if (view == null) return;
        detach();
        view.destroy();
        view = null;
    }

    private void posture(WindowLayoutInfo info) {
        half = flat = upright = false;
        for (DisplayFeature feature : info.getDisplayFeatures()) {
            if (!(feature instanceof FoldingFeature)) continue;
            FoldingFeature fold = (FoldingFeature) feature;
            half |= fold.getState() == FoldingFeature.State.HALF_OPENED;
            flat |= fold.getState() == FoldingFeature.State.FLAT;
            upright |= fold.getOrientation() == FoldingFeature.Orientation.VERTICAL;
        }
        refresh();
    }

    private void create() {
        view = new WebView(host);
        if (android.os.Build.VERSION.SDK_INT >= 35) view.setRequestedFrameRate(30f);  // was 120, next to the model on one GPU
        view.setBackgroundColor(0xff08080c);
        WebSettings settings = view.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setJavaScriptEnabled(true);
        view.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest request) {
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView w, WebResourceRequest request) {
                if (request.isForMainFrame() && PAGE.equals(request.getUrl().toString())) return null;
                return new WebResourceResponse("text/plain", "utf-8", new java.io.ByteArrayInputStream(new byte[0]));
            }
            @Override public void onPageFinished(WebView w, String url) {
                if (view == w && PAGE.equals(url)) {
                    ready = true;
                    lastCode = lastSettings = lastTalk = lastNote = null;
                    refresh();
                }
            }
        });
        view.loadUrl(PAGE);
    }

    private void detach() {
        view.removeCallbacks(render);
        scheduled = false;
        if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
    }

    /** At rest use the empty preview pane. During a turn span the hinge and keep the top bar accessible. */
    void display(FrameLayout parent, String next, String text) {
        state = next;
        code = text;
        if (parent == null) {
            if (view != null && view.getParent() != null) {
                view.onPause();
                detach();
                if (ready) view.evaluateJavascript("window.stage && stage.code('')", null);
                lastCode = null;
            }
            return;
        }
        if (view == null) create();
        if (view.getParent() != parent) {
            detach();
            parent.addView(view, 0, new FrameLayout.LayoutParams(-1, -1));
            if (started) view.onResume();
        }
        refresh();
    }

    // Coalesce token bursts. Read the latest state at delivery, including tokens received before page load.
    void refresh() {
        if (!started || !ready || view == null || view.getParent() == null || scheduled) return;
        scheduled = true;
        view.postOnAnimation(render);
    }

    private void render() {
        scheduled = false;
        if (!started || view == null || view.getParent() == null) return;
        String layout = layout(half, flat, host.getResources().getConfiguration().smallestScreenWidthDp);
        String js = "stage.avatar(" + JSONObject.quote(prefs.getString(AVATAR, "hal")) + ");"
                + "stage.color(" + JSONObject.quote(prefs.getString(COLOR, COLORS[0])) + ");"
                + "stage.lobsterColor(" + JSONObject.quote(prefs.getString(LOBSTER_COLOR, LOBSTER_DEFAULT)) + ");"
                + "stage.christmas('" + (prefs.getBoolean(CHRISTMAS, true) ? "auto" : "off") + "');"
                + "stage.layout('" + layout + "');stage.showCode(" + (!faceOnly && prefs.getBoolean(SHOW_CODE, true)) + ");"
                + "stage.full(" + faceOnly + "," + upright + ");"
                + "stage.set(" + JSONObject.quote(state) + ");";
        // Avoid restarting CSS animations when only the streaming text changed.
        if (js.equals(lastSettings)) js = "";
        else {
            lastSettings = js;
            lastCode = null;
        }
        if (!code.equals(lastCode)) {
            js += "stage.code(" + JSONObject.quote(code) + ");";
            lastCode = code;
        }
        if (!note.equals(lastNote)) {
            js += "stage.note(" + JSONObject.quote(note) + ");";
            lastNote = note;
        }
        String lines = talk.toString();
        if (!lines.equals(lastTalk)) {
            lastTalk = lines;
            js += "stage.talk(" + lines + ");";
        }
        if (!js.isEmpty()) view.evaluateJavascript(js, null);
    }

    static String layout(boolean half, boolean flat, int smallestWidthDp) {
        if (half) return "half";
        // Cover displays generally report no FoldingFeature. Rotation alone mustn't open a phone.
        return flat || smallestWidthDp >= 600 ? "open" : "folded";
    }

    // Android provides no standard gender property. Only use an explicitly labelled local voice.
    static void selectVoice(TextToSpeech tts, Voice normal, boolean lower) {
        if (normal == null || normal.isNetworkConnectionRequired()) return;
        Voice selected = normal;
        java.util.Set<Voice> voices = lower ? tts.getVoices() : null;
        if (voices != null) {
            for (Voice v : voices) {
                if (v.isNetworkConnectionRequired() || !normal.getLocale().getLanguage().equals(v.getLocale().getLanguage())) continue;
                if (v.getName().toLowerCase(Locale.ROOT).matches(".*\\bmale\\b.*")) {
                    selected = v;
                    if (v.getLocale().equals(normal.getLocale())) break;
                }
            }
        }
        if (!selected.equals(tts.getVoice()) && tts.setVoice(selected) != TextToSpeech.SUCCESS) tts.setVoice(normal);
        tts.setPitch(lower ? 0.88f : 1f);
    }
}
