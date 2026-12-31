package com.thinkoff.tensorfold;

/**
 * Which accounts this build offers: -PTF_GOOGLE_ACCOUNTS=0, -PTF_SLACK=0 and -PTF_OUTLOOK=0 (app/build.gradle) leave one
 * out. Then no screen and no text offers it and the model gets no tool for it. A connection made with an earlier version
 * stays saved but is not used, and Settings shows a row that ends it, only on the phones that have one.
 */
final class Accounts {
    private Accounts() {}

    static final boolean GOOGLE = BuildConfig.GOOGLE_ACCOUNTS, SLACK = BuildConfig.SLACK, OUTLOOK = BuildConfig.OUTLOOK;
    /** Google and Slack are only in the Play edition. */
    static final boolean ANY = BuildConfig.FLAVOR.equals("play") && (GOOGLE || SLACK) || OUTLOOK;
    /** The page in Settings that has the accounts and web search. */
    static final String PAGE = ANY ? "Accounts and web" : "Web search";

    /** The service a tool belongs to, or null. */
    static String service(String tool) {
        return GmailCore.handles(tool) ? "Gmail" : CalendarCore.handles(tool) ? "Calendar" : DriveCore.handles(tool) ? "Google Drive"
                : OutlookCore.handles(tool) ? "Outlook" : SlackCore.handles(tool) ? "Slack" : null;
    }

    /** What this build cannot do because the service was left out of it; null when it was not. */
    static String cannot(String service) {
        if (service == null) return null;
        switch (service) {
            case "Gmail": return GOOGLE ? null : "search or read email";
            case "Calendar": return GOOGLE ? null : "look into the calendar, only add an event to it";
            case "Google Drive": return GOOGLE ? null : "search or read Google Drive";
            case "Slack": return SLACK ? null : "search, read or send in Slack";
            case "Outlook": return OUTLOOK ? null : "search or read Outlook";
            default: return null;
        }
    }

    /** Goes after the user's words, unseen, when they ask for a service that was left out; null when it was not. */
    static String hint(String service) {
        String what = cannot(service);
        return what == null ? null : "\n\n[App: this version of the app cannot " + what + ". Say that in one short sentence. "
                + "Do not say that it can be connected or bought. Do not make up any results. Answer in words, not a web page.]";
    }

    /** Why a call of such a tool is not carried out: a chat from an earlier version can still name one. */
    static String refusal(String tool) {
        String what = cannot(service(tool));
        return what == null ? null : "this version cannot " + what;
    }

    /** Under PAGE in the list of Settings. google: this edition has the Google row; slack: the Slack row. */
    static String pageLine(boolean google, boolean slack, boolean builtInSearch) {
        if (!google && !slack && !OUTLOOK) return builtInSearch ? "Built in, or with your own key" : "With your own Brave or Tavily key";
        return (google ? "Google, " : "") + (OUTLOOK ? "Outlook, " : "") + (slack ? "Slack, " : "") + "web search";
    }
}
