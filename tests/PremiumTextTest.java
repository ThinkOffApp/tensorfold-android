package com.thinkoff.tensorfold;

public class PremiumTextTest {
    static int n;
    static void check(boolean ok, String what) { n++; if (!ok) throw new AssertionError(what); }

    public static void main(String[] a) {
        check(PremiumText.period("P3D").equals("3 days") && PremiumText.period("P1D").equals("1 day"), "days");
        check(PremiumText.period("P1W").equals("1 week") && PremiumText.period("P1M").equals("1 month")
                && PremiumText.period("P1Y").equals("1 year"), "units");
        check(PremiumText.per("P1M").equals("per month") && PremiumText.per("P3M").equals("every 3 months"), "per");
        check(PremiumText.period("bad").equals("bad") && PremiumText.period(null).isEmpty(), "odd input");
        check(PremiumText.FEATURES.length == 6 && PremiumText.FEATURES[0][0].equals("Web search") && PremiumText.FEATURES[0][1].contains("300"),
                "web search and the five bridges, nothing that is free");
        check(PremiumText.FEATURES[3][0].equals("Google Calendar (read-only)") && PremiumText.FEATURES[4][0].equals("Google Drive (read-only)"),
                "Calendar and Drive listed after Gmail");
        check(PremiumText.features(true, true).size() == 6 && PremiumText.features(false, true).size() == 5
                && PremiumText.features(true, false).size() == 5 && PremiumText.features(false, false).size() == 4, "only what this build can connect");
        check(!PremiumText.row(true, false).contains("Outlook") && PremiumText.row(true, true).endsWith("Slack and Outlook")
                && PremiumText.row(false, false).equals("Web search. Bridges: Gmail, Calendar and Drive"), "the row names the same");
        check(PremiumText.INTRO.contains("own key stays free"), "a key of one's own needs no Premium");
        check(PremiumText.subscribe("4,99 €").equals("Subscribe for 4,99 €") && PremiumText.subscribe("$4.99").equals("Subscribe for $4.99"),
                "the button has Play's price");
        check(PremiumText.subscribe(null).equals("Subscribe") && PremiumText.subscribe(" ").equals("Subscribe"), "no price, no \"for\"");
        check(PremiumText.PAY_TODAY.equals("You pay today. The free day ends by itself and never charges you.")
                && PremiumText.MANAGE.equals("Manage subscriptions in Google Play"), "what is paid when, and where to cancel");
        System.out.println("PremiumTextTest: " + n + " checks passed");
    }
}
