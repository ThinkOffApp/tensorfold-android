package com.thinkoff.tensorfold;

/**
 * Why a Google Calendar or Google Drive call did not work, in the same words as the iPhone's GoogleFailure
 * (GoogleCore.swift). Pure, tested in tests/CalendarCoreTest.java. The reasons never carry what the user asked for.
 */
final class GoogleText {
    private GoogleText() {}

    static final int OK = 0, UNAUTHORIZED = 1, DENIED = 2, NOT_FOUND = 3, BAD = 4, NETWORK = 5;

    /** "Gmail", "Gmail and Google Calendar", "Gmail, Google Calendar and Google Drive". */
    static String names(java.util.List<String> titles) {
        if (titles.isEmpty()) return "";
        if (titles.size() == 1) return titles.get(0);
        return String.join(", ", titles.subList(0, titles.size() - 1)) + " and " + titles.get(titles.size() - 1);
    }

    /**
     * Of the scopes one sign-in asked for, the ones Google gave, in the asked order. Google's own list decides (a box
     * left unticked is missing from it); without a list, all of the asked ones.
     */
    static java.util.List<String> granted(java.util.List<String> asked, java.util.List<String> given) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String scope : asked) if (given == null || given.isEmpty() || given.contains(scope)) out.add(scope);
        return out;
    }

    /** An HTTP status as one of the kinds above. */
    static int kindFor(int status) {
        if (status / 100 == 2) return OK;
        if (status == 401) return UNAUTHORIZED;
        if (status == 403) return DENIED;
        if (status == 404 || status == 410) return NOT_FOUND;
        return BAD;
    }

    static String notConnected(String title) {
        return title + " is not connected. Connect it in Settings first";
    }

    static String premium(String title) {
        return title + " is part of Premium. It works again once Premium is active";
    }

    /** The reason for a failed call of this kind. */
    static String reason(int kind, String title) {
        switch (kind) {
            case UNAUTHORIZED: return "the " + title + " session expired. Reconnect it in Settings";
            case DENIED: return "Google refused access to " + title + ". Reconnect it in Settings";
            case NOT_FOUND: return CalendarCore.TITLE.equals(title) ? "no calendar event has that id" : "no Drive file has that id";
            case NETWORK: return "could not reach " + title;
            default: return "unexpected answer from " + title;
        }
    }

    /** What the model reads when a call did not work. */
    static String forModel(String reason) {
        return "Not done: " + reason + ". Tell the user.";
    }

    /** The line under the reply in chat. */
    static String shown(String icon, String reason) {
        return icon + " Not done: " + reason;
    }
}
