package com.thinkoff.tensorfold;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.telephony.TelephonyManager;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Phone calls by name (23 Dec 2026). CallCore decides who is meant; this reads the contacts, asks when it is
 * not clear, and calls. Contacts are read at the moment of the request and kept nowhere; the log never has a name or a
 * number. Without access to the contacts Android's own contact list opens instead, and without the permission to call
 * the phone app with the number in it. Google Play has both permissions too since a tester's "add contacts" (26 Dec 2026).
 */
final class PhoneCalls {
    static final int PERMISSION_REQUEST = 4713, PICK_REQUEST = 4714;
    private static final String ASKED = "calls_access_asked", NOT_NOW = "calls_notice_not_now";

    interface Host {
        /** The line under the user's, and what the voice says ("" says nothing). */
        void callLine(String prompt, String shown, String spoken);
        /** No call after all: the model gets the line. */
        void callForModel(String prompt);
        /** A call starts: the microphone is the call's until it is over. False: it did not start after all. */
        void callVoiceCall(boolean started);
        /** The spoken conversation waits while Android asks something on its own screen. */
        void callVoiceHold(boolean on);
    }

    private final Activity activity;
    private final Host host;
    private CallCore.Ask waiting;
    private String waitingPrompt;
    private boolean waitingModel;
    private AlertDialog card, notice;
    private boolean noticeUp;
    private List<CallCore.Entry> choices = Collections.emptyList();

    PhoneCalls(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
    }

    static boolean possible(Context c) {
        return c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY);
    }

    private boolean granted(String permission) {
        return activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    /** This build's manifest has the permission, so Android can grant it. */
    private boolean declared(String permission) {
        try {
            PackageInfo own = activity.getPackageManager().getPackageInfo(activity.getPackageName(), PackageManager.GET_PERMISSIONS);
            return own.requestedPermissions != null && Arrays.asList(own.requestedPermissions).contains(permission);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** The permissions of this build that are still open, of the two that calling by name uses. */
    private String[] missing() {
        List<String> out = new ArrayList<>();
        for (String p : new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE})
            if (declared(p) && !granted(p)) out.add(p);
        return out.toArray(new String[0]);
    }

    /**
     * The user's own line. True: taken here, the model does not run. {@code answering}: the app has just asked what to
     * write to somebody, so the line may be that text. Then nobody is phoned without a yes on the card, and a name that
     * can't be looked up at once, or fits nobody, is the text.
     */
    boolean order(String prompt, boolean answering) {
        CallCore.Ask ask = CallCore.asked(prompt);
        if (ask == null || !possible(activity)) return false;
        closeCard();
        // A number needs no contacts, and 112 must not wait for two questions.
        if (ask.number != null) return go(ask, prompt, answering);
        if ((!ask.likely || answering) && !granted(Manifest.permission.READ_CONTACTS)) return false;
        if (!answering && askAccess(ask, prompt, false)) return true;
        return go(ask, prompt, answering);
    }

    /** Asks once for contacts and calls; the order goes on when the user has answered. */
    private boolean askAccess(CallCore.Ask ask, String prompt, boolean model) {
        if (missing().length == 0 || prefs().getBoolean(ASKED, false)) return false;
        if (noticeUp && !waitingModel && waitingPrompt != null) host.callLine(waitingPrompt, "Nobody was called.", "");
        waiting = ask;
        waitingPrompt = prompt;
        waitingModel = model;
        host.callVoiceHold(true);
        showNotice();
        return true;
    }

    private android.content.SharedPreferences prefs() {
        return activity.getPreferences(0);
    }

    /** Said before Android's own question, as Google Play's user data policy wants it. Back or a tap beside it is a no. */
    private void showNotice() {
        closeNotice();
        noticeUp = true;
        notice = new AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Call people by name?")
                .setMessage(NOTICE)
                .setPositiveButton("Continue", (d, w) -> {
                    noticeUp = false;
                    prefs().edit().putBoolean(ASKED, true).apply();
                    String[] missing = missing();
                    if (missing.length == 0) permissionResult();
                    else activity.requestPermissions(missing, PERMISSION_REQUEST);
                })
                .setNegativeButton("Not now", (d, w) -> notNow())
                .setOnCancelListener(d -> notNow())
                .show();
    }

    /** "Not now" can be a slip or mean later: the next call order asks once more, then never again by itself. */
    private void notNow() {
        noticeUp = false;
        int no = prefs().getInt(NOT_NOW, 0) + 1;
        prefs().edit().putInt(NOT_NOW, no).putBoolean(ASKED, no >= 2).apply();
        permissionResult();
    }

    static final String NOTICE = "When you ask for a call, LocalFrontier reads your contacts to find the person and their "
            + "number, and starts the call.\n\nYour contact list is read only at that moment. The list is not saved by the "
            + "app or sent anywhere. The name of the person you call stays in your chat, like everything you write.\n\n"
            + "Android asks you next. If you say no, you can still pick the person from Android's own list.";

    private void closeNotice() {
        if (notice != null && notice.isShowing()) notice.dismiss();
        notice = null;
    }

    /** Android can rebuild the chat screen behind its own question; the order must not get lost with it. */
    void save(android.os.Bundle to) {
        if (waiting == null) return;
        to.putString("call_prompt", waitingPrompt);
        to.putString("call_order", waitingModel || waitingPrompt == null ? "call " + waiting.who : waitingPrompt);
        to.putBoolean("call_model", waitingModel);
        to.putBoolean("call_notice", noticeUp);
    }

    void restore(android.os.Bundle from) {
        String order = from == null ? null : from.getString("call_order");
        if (order == null) return;
        waiting = CallCore.asked(order);
        waitingPrompt = from.getString("call_prompt");
        waitingModel = from.getBoolean("call_model");
        // After onCreate: the window is not there yet.
        if (from.getBoolean("call_notice")) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            if (waiting != null && !activity.isDestroyed() && !activity.isFinishing()) showNotice();
        });
    }

    boolean asking() {
        return card != null && card.isShowing();
    }

    /** Runs once the chat is in front again: the voice says nothing before that. */
    private void backInFront(Runnable then) {
        activity.getWindow().getDecorView().post(() -> {
            if (activity.isDestroyed()) return;
            host.callVoiceHold(false);
            then.run();
        });
    }

    void permissionResult() {
        if (waiting != null) backInFront(this::accessAnswered);
    }

    private void accessAnswered() {
        CallCore.Ask ask = waiting;
        if (ask == null) return;
        waiting = null;
        if (waitingModel) {
            if (!granted(Manifest.permission.READ_CONTACTS)) {
                if (!pickInList(ask, null)) host.callLine(null, "⚠️ No access to the contacts, so nobody was called.", "I can't see your contacts.");
                return;
            }
            CallCore.Found f = CallCore.find(ask, contacts());
            if (f.call == null && f.ask.isEmpty()) host.callLine(null, nobody(ask), nobody(ask));
            else host.callLine(null, null, ask(f.call != null ? Collections.singletonList(f.call) : f.ask));
        } else if (!go(ask, waitingPrompt, false)) host.callForModel(waitingPrompt);
    }

    private static String nobody(CallCore.Ask ask) {
        return "I didn't find " + ask.who + " in your contacts.";
    }

    private boolean go(CallCore.Ask ask, String prompt, boolean answering) {
        if (ask.number != null) {
            CallCore.Entry e = new CallCore.Entry("", ask.number, "", ask.number, "", false);
            // One misheard digit phones a stranger, so a number is read back first. 112 opens the phone app at once.
            if (!CallCore.mayCallAtOnce(ask.number)) place(prompt, e);
            else {
                String spoken = ask(Collections.singletonList(e));
                host.callLine(prompt, "📞 Call " + e.label() + "?", spoken);
            }
            return true;
        }
        if (!granted(Manifest.permission.READ_CONTACTS)) {
            return ask.likely && pickInList(ask, prompt);
        }
        CallCore.Found f = CallCore.find(ask, contacts());
        Log.i("TensorFold", "call: " + (f.call != null ? "one match" : f.ask.size() + " to choose from"));
        if (f.call != null) {
            if (answering) card(prompt, f.call);
            else place(prompt, f.call);
            return true;
        }
        if (f.ask.isEmpty()) {
            if (!ask.certain || answering) return false;
            host.callLine(prompt, nobody(ask), nobody(ask));
            return true;
        }
        String spoken = ask(f.ask);
        host.callLine(prompt, "📞 " + CallCore.question(f.ask), spoken);
        return true;
    }

    /** No access to the contacts: Android's own list opens and the person taps who it is. */
    private boolean pickInList(CallCore.Ask ask, String prompt) {
        waiting = ask;
        waitingPrompt = prompt;
        waitingModel = false;
        Log.i("TensorFold", "call: no contacts access, Android's contact list opened");
        host.callVoiceHold(true);
        try {
            activity.startActivityForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), PICK_REQUEST);
        } catch (RuntimeException e) {
            waiting = null;
            host.callVoiceHold(false);
            return false;
        }
        return true;
    }

    /** The question under the user's line, and the card with it: only a yes there phones this one person. */
    private void card(String prompt, CallCore.Entry e) {
        List<CallCore.Entry> one = Collections.singletonList(e);
        String spoken = ask(one);
        host.callLine(prompt, "📞 " + CallCore.question(one), spoken);
    }

    /** The person tapped in Android's own list; that number may be read without the contacts permission. */
    void picked(int resultCode, Intent data) {
        if (waiting != null) backInFront(() -> pickedPerson(resultCode, data));
    }

    private void pickedPerson(int resultCode, Intent data) {
        CallCore.Ask ask = waiting;
        waiting = null;
        if (ask == null) return;
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            host.callLine(waitingPrompt, "Nobody was called." + (missing().length == 0 ? "" : " To call by name, allow Contacts and Phone for this app in Android's settings."), "Nobody was called.");
            return;
        }
        try (Cursor q = activity.getContentResolver().query(data.getData(), new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null)) {
            if (q != null && q.moveToFirst()) {
                place(waitingPrompt, new CallCore.Entry("", q.getString(0), "", q.getString(1), "", false));
                return;
            }
        } catch (RuntimeException ignored) {
        }
        host.callLine(waitingPrompt, "⚠️ That contact could not be read.", "That contact could not be read.");
    }

    /** The model asked for a call. Always a card: a mail or web page it read must never phone anyone. */
    AgentTools.Result propose(String name, String userText, String before) {
        if (!possible(activity)) return AgentTools.Result.refused("this device cannot make phone calls");
        String who = name == null ? "" : name.trim();
        CallCore.Ask ask = CallCore.asked("call " + who);
        if (ask == null) return AgentTools.Result.refused("give the name of one person in the user's contacts");
        // A yes to the model's own "Should I call Margit?" counts too.
        if (!CallCore.userMeantCall(who, userText)
                && !(BridgesCore.reading(userText, "Call") == BridgesCore.Answer.YES && CallCore.userMeantCall(who, before))) return AgentTools.Result.refused("the user did not ask for a call; ask them first");
        if (ask.number != null) {
            if (!CallCore.userSaid(ask.number, userText)) return AgentTools.Result.refused("only a number the user gave can be called; use the person's name");
            ask(Collections.singletonList(new CallCore.Entry("", ask.number, "", ask.number, "", false)));
        } else if (!granted(Manifest.permission.READ_CONTACTS)) {
            if (!askAccess(ask, "", true)) return AgentTools.Result.refused(declared(Manifest.permission.READ_CONTACTS)
                    ? "the app has no access to the contacts. The user can say \"call\" and the name, or allow contacts in Android's settings"
                    : "this edition cannot look up contacts by itself. Say \"call\" and the name, and Android's contact list opens");
            return new AgentTools.Result("NOT called yet: the app asks the user about their contacts first. Do not say that the call was made.",
                    "📞 Call " + who + ": answer the question about your contacts first", false);
        } else {
            CallCore.Found f = CallCore.find(ask, contacts());
            if (f.call == null && f.ask.isEmpty())
                return new AgentTools.Result("Not done: no contact is called " + who + ". Tell the user.", "📞 No contact called " + who, true);
            ask(f.call != null ? Collections.singletonList(f.call) : f.ask);
        }
        return new AgentTools.Result("NOT called yet: the app asks the user first. Do not say that the call was made.",
                "📞 Call " + who + ": tap or say yes to call", false);
    }

    /** The open card's question for the voice, or "". */
    String question() {
        return card != null && card.isShowing() ? CallCore.spoken(choices) : "";
    }

    /** Shows the card and returns what the voice should ask. */
    private String ask(List<CallCore.Entry> of) {
        closeCard();
        choices = of;
        AlertDialog.Builder b = new AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)
                .setNegativeButton("Cancel", null);
        if (of.size() == 1) {
            CallCore.Entry e = of.get(0);
            b.setTitle("Call " + e.label() + "?").setMessage(e.number).setPositiveButton("Call", (d, w) -> place(null, e));
        } else {
            String[] rows = new String[of.size()];
            for (int i = 0; i < rows.length; i++) rows[i] = of.get(i).label() + "\n" + of.get(i).number;
            b.setTitle("Who should I call?").setItems(rows, (d, w) -> place(null, of.get(w)));
        }
        card = b.show();
        return CallCore.spoken(of);
    }

    /** Another question comes up in the chat: this one goes. */
    void closeQuestion() {
        closeCard();
    }

    private void closeCard() {
        if (card != null && card.isShowing()) card.dismiss();
        card = null;
    }

    /** A spoken line while the card is up. True: it answered the card. */
    boolean heard(String said) {
        if (card == null || !card.isShowing()) return false;
        BridgesCore.Answer a = BridgesCore.reading(said, "Call");
        // One suggestion needs a clear yes, not just the name: that could be the app's own question, heard.
        CallCore.Entry e = a == BridgesCore.Answer.NO || choices.size() == 1 ? null : CallCore.pick(choices, said);
        if (choices.size() == 1 && (a == BridgesCore.Answer.YES || said.trim().matches("(?i)(?:yes,? )?call(?: (?:her|him|them|now|please))+[.!]?"))) e = choices.get(0);
        if (e != null) {
            closeCard();
            place(null, e);
            return true;
        }
        if (a == BridgesCore.Answer.NO) {
            closeCard();
            host.callLine(null, null, "Cancelled.");
            return true;
        }
        if (said.trim().split("\\s+").length <= 2 && CallCore.asked(said) == null) {
            host.callLine(null, null, choices.size() == 1 ? "Say yes, or cancel." : "Say the name, first or second, or cancel.");
            return true;
        }
        closeCard();
        return false;
    }

    void destroy() {
        closeNotice();
        closeCard();
    }

    private void place(String prompt, CallCore.Entry e) {
        String n = CallCore.dialable(e.number);
        boolean now = granted(Manifest.permission.CALL_PHONE) && CallCore.mayCallAtOnce(n) && !emergency(n);
        Intent i = new Intent(now ? Intent.ACTION_CALL : Intent.ACTION_DIAL, Uri.fromParts("tel", n, null));
        boolean ok;
        host.callVoiceCall(true);   // the microphone is the call's now
        try {
            activity.startActivity(i);
            ok = true;
        } catch (RuntimeException x) {
            ok = false;
            host.callVoiceCall(false);
        }
        Log.i("TensorFold", "call: " + (!ok ? "no phone app" : now ? "started" : "phone app opened with the number"));
        host.callLine(prompt, !ok ? "⚠️ No phone app could be opened." : now ? "📞 Calling " + e.label()
                : "📞 " + e.label() + ": press the call button in the phone app", "");
    }

    private boolean emergency(String n) {
        try {
            TelephonyManager t = activity.getSystemService(TelephonyManager.class);
            return android.os.Build.VERSION.SDK_INT >= 29 && t != null && t.isEmergencyNumber(n);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private List<CallCore.Entry> contacts() {
        List<CallCore.Entry> out = new ArrayList<>();
        Map<Long, String> nicks = new HashMap<>();
        try (Cursor q = activity.getContentResolver().query(ContactsContract.Data.CONTENT_URI,
                new String[]{ContactsContract.Data.CONTACT_ID, ContactsContract.CommonDataKinds.Nickname.NAME},
                ContactsContract.Data.MIMETYPE + "=?", new String[]{ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE}, null)) {
            while (q != null && q.moveToNext()) if (q.getString(1) != null) nicks.put(q.getLong(0), q.getString(1));
        } catch (RuntimeException ignored) {
        }
        try (Cursor q = activity.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.TYPE,
                        ContactsContract.CommonDataKinds.Phone.LABEL, ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY}, null, null, null)) {
            while (q != null && q.moveToNext()) {
                out.add(new CallCore.Entry(String.valueOf(q.getLong(0)), q.getString(1), nicks.get(q.getLong(0)), q.getString(2),
                        kind(q.getInt(3), q.getString(4)), q.getInt(5) != 0));
            }
        } catch (RuntimeException e) {
            Log.i("TensorFold", "call: the contacts could not be read");
        }
        return out;
    }

    private static String kind(int type, String own) {
        switch (type) {
            case ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE: case ContactsContract.CommonDataKinds.Phone.TYPE_MAIN: return "mobile";
            case ContactsContract.CommonDataKinds.Phone.TYPE_WORK: case ContactsContract.CommonDataKinds.Phone.TYPE_WORK_MOBILE:
            case ContactsContract.CommonDataKinds.Phone.TYPE_COMPANY_MAIN: return "work";
            case ContactsContract.CommonDataKinds.Phone.TYPE_HOME: return "home";
            default: return CallCore.kindOf(own);
        }
    }
}
