package com.thinkoff.tensorfold;

/** The Premium paywall's words, the same as the iPhone's, and Play's ISO 8601 periods in words. Pure, tested. */
final class PremiumText {
    private PremiumText() {}

    /** Only what Premium really adds: the phone tools and notes work without it. */
    static final String INTRO = "The model still runs on this phone. Chat, voice, Canvas, phone tools and notes stay free. "
            + "Web search with your own key stays free too. Premium is for web search without a key and for Bridges, your own accounts:";

    /** accounts false: this build offers none (Accounts.ANY), so Premium is the web search alone. */
    static String intro(boolean accounts) {
        return accounts ? INTRO : INTRO.replace(" and for Bridges, your own accounts:", ":");
    }

    static final String[][] FEATURES = {
            {"Web search", "300 searches a month, no key needed. The search words go through our server to Brave; our server keeps none of them."},
            {"Slack", "Find Slack messages, and send one after you tap Send."},
            {"Gmail (read-only)", "The model searches and reads your mail when you ask, straight from Google to this phone."},
            {"Google Calendar (read-only)", "The model looks up your events when you ask, straight from Google to this phone."},
            {"Google Drive (read-only)", "The model finds and reads your documents when you ask, straight from Google to this phone."},
            {"Outlook (read-only)", "The model searches your Outlook mail and reads upcoming calendar events when you ask, straight from Microsoft to this phone."},
    };

    /** Next to the price. Not shown should Play ever return a trial, for then nothing is paid today. */
    static final String PAY_TODAY = "You pay today. The free day ends by itself and never charges you.";
    static final String MANAGE = "Manage subscriptions in Google Play";

    /** The button that opens Google Play's purchase, with the price Play returned; null: not known, or a trial comes first. */
    static String subscribe(String price) {
        return price == null || price.trim().isEmpty() ? "Subscribe" : "Subscribe for " + price.trim();
    }

    /** What this build can really do: Google only where it is offered, no Slack without its client id, no Outlook without a built-in one; slackSearch: not only sending. */
    static java.util.List<String[]> features(boolean google, boolean slack, boolean outlook, boolean slackSearch) {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        for (String[] f : FEATURES)
            if ((google || !f[0].startsWith("G")) && (slack || !f[0].startsWith("Slack")) && (outlook || !f[0].startsWith("Outlook")))
                out.add(slackSearch || !f[0].startsWith("Slack") ? f : new String[] {f[0], "Send a Slack message after you tap Send."});
        return out;
    }

    /** "Web search. Bridges: Gmail, Calendar, Drive, Slack and Outlook": the same list for the Settings row. */
    static String row(boolean google, boolean slack, boolean outlook) {
        java.util.List<String> names = new java.util.ArrayList<>();
        if (google) names.addAll(java.util.Arrays.asList("Gmail", "Calendar", "Drive"));
        if (slack) names.add("Slack");
        if (outlook) names.add("Outlook");
        return names.isEmpty() ? "Web search without a key of your own" : "Web search. Bridges: " + GoogleText.names(names);
    }

    /** "P3D" → "3 days", "P1W" → "1 week", "P1M" → "1 month". */
    static String period(String iso) {
        if (iso == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("P(\\d+)([DWMY])").matcher(iso);
        if (!m.matches()) return iso;
        int n = Integer.parseInt(m.group(1));
        String unit;
        switch (m.group(2)) {
            case "D": unit = "day"; break;
            case "W": unit = "week"; break;
            case "M": unit = "month"; break;
            default: unit = "year";
        }
        return n + " " + unit + (n == 1 ? "" : "s");
    }

    /** "P1M" → "per month", "P3M" → "every 3 months". */
    static String per(String iso) {
        String p = period(iso);
        return p.startsWith("1 ") ? "per " + p.substring(2) : "every " + p;
    }
}
