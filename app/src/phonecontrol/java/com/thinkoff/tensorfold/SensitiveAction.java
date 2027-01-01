package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Decides whether an action needs the user's tap on a confirm card first: anything that may send a message, make a
 * call, buy or pay, delete, change a security setting, install, grant, or submit a form. It reads the target's words
 * (text, description, resource id), the screen's title and words, and the app it is in. English, Finnish and German
 * labels. When it cannot tell what a tap does (no words at all), it asks.
 *
 * A list of words cannot know every app: this is a gate that catches the common cases, not a proof. The service also
 * never types into a password field (PhonePlan), whatever this says.
 */
final class SensitiveAction {
    private SensitiveAction() {}

    static final class Verdict {
        final boolean confirm;
        final String reason;

        Verdict(boolean confirm, String reason) {
            this.confirm = confirm;
            this.reason = reason;
        }

        static final Verdict OK = new Verdict(false, "");
    }

    /**
     * Words on the target itself. A trailing * matches any word starting so ("lähet*" for lähetä, lähettää); the
     * rest match whole words or whole phrases.
     */
    static final String[] ACTION_WORDS = {
            // English
            "send", "pay", "payment", "buy", "purchase", "order", "place order", "checkout", "check out", "delete",
            "remove", "erase", "wipe", "call", "dial", "video call", "submit", "confirm", "install", "uninstall",
            "update", "allow", "grant", "accept", "agree", "transfer", "subscribe", "post", "publish", "share",
            "sign out", "log out", "reset", "block", "report", "forward", "reply", "donate", "book", "reserve",
            "clear data", "clear storage", "force stop", "disable", "turn off protection",
            // Other names for deleting, ending or spending (review, 24 Dec 2026: "Trash" and "Discard" went without a card)
            // Not "bin" alone: in German it is "am", so every chat with "bin gleich da" would ask.
            "trash", "recycle bin", "move to bin", "empty bin", "discard", "don t save", "dont save", "clear all",
            "clear chat", "clear history", "destroy", "overwrite", "replace", "restore", "archive", "leave group", "leave chat", "leave channel", "leave server", "leave family", "exit group",
            "unsubscribe", "unfriend", "cancel subscription", "cancel plan", "cancel membership", "end subscription",
            "cancel order", "cancel booking", "deactivate", "close account", "logout", "log off", "forget network",
            "forget device", "format card", "format storage", "format sd card", "withdraw", "top up", "add funds",
            "add card", "redeem", "bid", "place bid", "sell", "rent now", "free trial", "upgrade", "invite", "apply now",
            "sign document", "sign now", "unlock", "approve", "authorize", "authorise",
            // Instagram's story button says neither share nor post (a tester's story test, Fold8, 18 Dec 2026)
            "your story", "close friends", "go live", "upload",
            // Finnish
            "lähet*", "maksa*", "maksu*", "osta*", "tilaa", "tilaus*", "poista*", "soita*", "videopuhelu*",
            "vahvist*", "hyväksy*", "asenna*", "päivitä", "salli*", "siirrä", "jaa", "julkaise*", "kirjaudu ulos",
            "palauta*", "estä*", "vastaa", "välitä", "roskakori*", "roskiin", "hylkää", "tyhjennä*", "korvaa", "arkistoi*",
            "irtisano*", "peruuta tilaus", "peruuta varaus", "peru tilaus", "peru varaus", "poistu ryhmästä", "eroa ryhmästä",
            "sulje tili", "unohda verkko", "älä tallenna", "nollaa", "alusta kortti", "alusta muisti*", "varaa", "myy", "allekirjoita", "kutsu",
            // German
            "sende*", "absenden", "zahl*", "bezahl*", "kauf*", "kaufen", "bestell*", "lösch*", "entfern*", "anruf*",
            "videoanruf*", "bestätig*", "installier*", "deinstallier*", "aktualisier*", "zulassen", "erlaub*",
            "akzeptier*", "zustimm*", "überweis*", "teilen", "veröffentlich*", "posten", "abonnier*", "abmelden",
            "zurücksetz*", "sperr*", "weiterleit*", "antwort*", "buchen", "reservier*",
            "papierkorb", "verwerf*", "leeren", "ersetzen", "archivier*", "kündig*", "gruppe verlassen", "stornier*",
            "verkauf*", "unterschreib*", "einladen", "gruppe verlassen", "abo beenden", "konto schließen", "kostenlos testen",
            "ausloggen", "netzwerk vergessen", "nicht speichern", "genehmig*", "freigeb*", "formatieren", "abschicken",
            "blockier*", "überschreib*",
    };

    /** A security setting: on the target, or in the title of a Settings page (then every change there asks). */
    static final String[] SECURITY_WORDS = {
            "screen lock", "lock screen", "password*", "pin", "pattern", "fingerprint*", "face unlock", "biometric*",
            "security", "developer options", "usb debugging", "wireless debugging", "unknown apps", "install unknown",
            "device admin*", "accessibility", "factory reset", "reset options", "encryption", "credential*",
            "certificate*", "vpn", "private dns", "permission*", "find my", "sim lock", "smart lock", "app pinning",
            // Finnish
            "suojaus", "tietoturva", "salasana*", "näytön lukitus", "lukitusnäyttö", "sormenjälki*", "kasvo*",
            "biometri*", "kehittäjäasetukset", "usb-virheenkorjaus", "tuntemattomat sovellukset", "esteettömyys",
            "käyttöoikeu*", "tehdasasetu*", "salaus",
            // German
            "sicherheit", "passwort*", "kennwort*", "bildschirmsperre", "sperrbildschirm", "fingerabdr*",
            "gesichtserkennung", "biometri*", "entwickleroptionen", "usb-debugging", "unbekannte apps",
            "bedienungshilfen", "berechtigung*", "zurücksetzen", "werkseinstellung*", "verschlüsselung",
    };

    /** Yes-words: harmless alone, but on a screen that talks about deleting, paying or sending they confirm it. */
    static final String[] AFFIRM_WORDS = {
            "ok", "yes", "continue", "done", "next", "proceed", "got it",
            "kyllä", "jatka", "valmis", "seuraava",
            "ja", "weiter", "fertig", "fortfahren",
    };

    /** Apps where a tap or typing may call, message, pay, install or grant: every action there asks. */
    static final String[] SENSITIVE_PACKAGES = {
            "com.android.vending",                                       // Play Store: install, buy
            "com.google.android.packageinstaller", "com.android.packageinstaller",
            "com.google.android.permissioncontroller", "com.android.permissioncontroller",
            "com.android.dialer", "com.google.android.dialer", "com.samsung.android.dialer",
            "com.android.server.telecom", "com.android.incallui", "com.samsung.android.incallui",
            "com.android.contacts", "com.google.android.contacts", "com.samsung.android.app.contacts",
            "com.android.mms", "com.google.android.apps.messaging", "com.samsung.android.messaging",
            "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thoughtcrime.securesms",
            "com.facebook.orca", "com.facebook.katana", "com.instagram.android", "com.twitter.android",
            "com.discord", "com.Slack", "com.microsoft.teams", "com.viber.voip", "jp.naver.line.android",
            "com.google.android.gm", "com.microsoft.office.outlook", "com.samsung.android.email.provider",
            "com.android.email", "ch.protonmail.android",
            "com.google.android.apps.walletnfcrel", "com.samsung.android.spay", "com.paypal.android.p2pmobile",
            "com.revolut.revolut", "de.number26.android", "com.klarna.android", "fi.op.android.opmobiili",
            "com.amazon.mShop.android.shopping",
    };

    /** Package name parts that mark banking, payment and messaging apps not in the list. */
    static final String[] SENSITIVE_PACKAGE_PARTS = {
            "bank", "banking", "pay", "wallet", "finanz", "finance", "mobilepay", "vipps", "swish", "nordea",
            "sparkasse", "crypto", "coinbase", "binance", "messenger", "messaging", "dialer", "incallui", "telecom",
            "sms", "mms", "mail",
    };

    static final String[] SETTINGS_PACKAGES = {
            "com.android.settings", "com.google.android.settings", "com.samsung.android.settings",
            "com.android.settings.intelligence",
    };

    /**
     * @param action  tap, long_press, type, scroll, open_app, back, home, wait, read_screen
     * @param target  the node acted on (null for whole-screen actions)
     * @param pkg     the app on screen
     * @param title   the screen's first text (page title)
     * @param screen  all words on screen
     */
    static Verdict check(String action, ScreenNode target, String pkg, String title, String screen) {
        switch (action) {
            case "read_screen": case "wait": case "back": case "home": case "scroll": case "open_app":
                // Reading, moving around and opening an app change nothing by themselves; what is done inside the
                // app is checked on its own action.
                return Verdict.OK;
            case "tap": case "long_press": case "type":
                break;
            default:
                return new Verdict(true, "unknown action " + action);
        }
        if (target == null) return new Verdict(true, "no target to check");
        String label = (target.password ? "" : target.text + " " + target.shown) + " " + target.desc + " " + target.hint
                + " " + idWords(target.viewId);
        String p = pkg == null ? "" : pkg;

        // Messaging apps: moving around (New chat, Search, opening a chat, typing) goes without a card; what reaches
        // someone (send, call, attach, pay, a held button that records) still asks, and so does an unlabeled control
        // below. a tester, 18 Dec 2026, after a WhatsApp message took six cards. Banks, stores, the dialer and contacts
        // keep a card on every tap.
        if (messagingPackage(p)) {
            if (action.equals("long_press")) return new Verdict(true, "holding a button in " + p + " can record and send");
            // Instagram's camera, stickers and GIFs are the story being made, not a message reaching someone; its
            // Send, Share and Your story are caught by the action words below (a tester's story demo, 19 Dec 2026).
            String reach = p.equals("com.instagram.android") ? null : match(label, REACH_WORDS);
            if (reach != null) return new Verdict(true, "in " + p + " the control says \"" + reach + "\"");
        } else if (sensitivePackage(p)) return new Verdict(true, "in " + p + ", where a tap can call, message, pay or install");
        String hit = match(label, ACTION_WORDS);
        if (hit != null) return new Verdict(true, "the control says \"" + hit + "\"");
        // The words may be on a label while the press lands on the button around it: that button's own words count too.
        ScreenNode around = pressed(target, action);
        // With the row's text (shown): "Allow from this source" stands beside the switch, not on it.
        String outer = around == target ? "" : ownWords(around) + " " + around.shown;
        hit = match(outer, ACTION_WORDS);
        if (hit != null) return new Verdict(true, "the button around it says \"" + hit + "\"");
        if (!action.equals("type") && target.scrollable && !around.clickable && !around.longClickable) {
            return new Verdict(true, "it is a whole list, so the tap lands on whatever is in its middle");
        }
        if (isSettings(p)) {
            String sec = match(label + " " + outer, SECURITY_WORDS);
            if (sec == null) sec = match(title == null ? "" : title, SECURITY_WORDS);
            if (sec != null) return new Verdict(true, "a security setting (\"" + sec + "\")");
        }
        String yes = match(label, AFFIRM_WORDS);
        if (yes != null) {
            String why = match(screen == null ? "" : screen, ACTION_WORDS);
            if (why != null) return new Verdict(true, "\"" + yes + "\" on a screen that says \"" + why + "\"");
        }
        if (ScreenNode.clean(label).isEmpty() && !"type".equals(action)) {
            return new Verdict(true, "the control has no label, so what it does is unknown");
        }
        return Verdict.OK;
    }

    /** The node Android will press: the target, or the nearest one around it that takes the press. */
    static ScreenNode pressed(ScreenNode target, String action) {
        if (action.equals("type")) return target;
        if (action.equals("long_press")) {
            for (ScreenNode n = target; n != null; n = n.parent) if (n.longClickable) return n;
            // Nothing takes a long press: the touch is held, and on release the button around it is clicked.
        }
        for (ScreenNode n = target; n != null; n = n.parent) if (n.clickable) return n;
        return target;
    }

    /**
     * True when a control is no longer the one that was checked: a word that asks is on it now and was not before, or,
     * after the user's OK, words the card was about are gone (a recycled list row, Edit that became Delete).
     */
    static boolean changed(ScreenNode before, ScreenNode now, boolean approved) {
        String was = allWords(before), is = allWords(now);
        for (String[] terms : new String[][] {ACTION_WORDS, SECURITY_WORDS}) {
            for (String t : terms) {
                String[] one = {t};
                if (match(is, one) != null && match(was, one) == null) return true;
            }
        }
        return approved && !words(is).containsAll(words(was));
    }

    private static String allWords(ScreenNode n) {
        StringBuilder s = new StringBuilder(ownWords(n));
        for (ScreenNode c : n.children) if (c.visible) s.append(" | ").append(allWords(c));
        return s.toString();
    }

    private static String ownWords(ScreenNode n) {
        return (n.password ? "" : n.text) + " " + n.desc + " " + n.hint + " " + idWords(n.viewId);
    }

    static boolean isSettings(String pkg) {
        for (String s : SETTINGS_PACKAGES) if (s.equals(pkg)) return true;
        return false;
    }

    /** In a messaging app, what reaches someone, on top of ACTION_WORDS. */
    static final String[] REACH_WORDS = {
            "attach", "attachment", "camera", "voice message", "record", "voice call", "audio call", "money", "gift",
            "location", "live location", "contact", "poll", "sticker", "gif",
    };

    static final String[] MESSAGING_PACKAGES = {
            "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thoughtcrime.securesms",
            "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms",
            "com.facebook.orca",
            // Instagram: Create, the pen and the gallery go without a card; Share, Your story, Send and Call still ask
            // (a tester's story demo, 19 Dec 2026: "Tapping Create" took a card).
            "com.instagram.android",
    };

    static boolean messagingPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        for (String s : MESSAGING_PACKAGES) if (s.equalsIgnoreCase(pkg)) return true;
        return false;
    }

    static boolean sensitivePackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        for (String s : SENSITIVE_PACKAGES) if (s.equalsIgnoreCase(pkg)) return true;
        for (String part : pkg.toLowerCase(Locale.ROOT).split("[._]")) {
            for (String s : SENSITIVE_PACKAGE_PARTS) {
                if (part.equals(s) || (s.length() >= 4 && part.contains(s))) return true;
            }
        }
        return false;
    }

    /** "send_button" and "btnSendMessage" read as "send button" and "btn send message". */
    static String idWords(String id) {
        if (id == null) return "";
        return id.replaceAll("([a-z])([A-Z])", "$1 $2").replace('_', ' ').replace('-', ' ');
    }

    static List<String> words(String s) {
        List<String> out = new ArrayList<>();
        for (String w : s.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}-]+")) if (!w.isEmpty()) out.add(w);
        return out;
    }

    /** The first listed term found in {@code s}, or null. */
    static String match(String s, String[] terms) {
        List<String> w = words(s);
        if (w.isEmpty()) return null;
        for (String term : terms) {
            boolean prefix = term.endsWith("*");
            String[] tw = (prefix ? term.substring(0, term.length() - 1) : term).toLowerCase(Locale.ROOT).split(" ");
            for (int i = 0; i + tw.length <= w.size(); i++) {
                boolean ok = true;
                for (int k = 0; k < tw.length && ok; k++) {
                    String have = w.get(i + k);
                    boolean last = k == tw.length - 1;
                    ok = last && prefix ? have.startsWith(tw[k]) : have.equals(tw[k]);
                }
                if (ok) return term.replace("*", "");
            }
        }
        return null;
    }
}
