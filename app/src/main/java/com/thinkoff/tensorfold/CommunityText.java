package com.thinkoff.tensorfold;

import java.time.ZoneId;
import java.util.Locale;

/** Every sentence of the community that a person reads, and which one belongs to which refusal. Pure, tested. */
final class CommunityText {
    private CommunityText() {}

    /** The version of the house rules and of "What we store" that are written here. */
    static final String RULES_VERSION = "2027-01";
    static final String SUPPORT = "support@localfrontier.app";

    // ── The Rooms page ─────────────────────────────────────────────────

    static final String NAME = "LocalFrontier community", CARD_TITLE = "The LocalFrontier community",
            CARD = "One room for everybody who uses the app. The team is there too.",
            CARD_BUTTON = "Join with a nickname",
            CARD_UNDER = "On our server. The app contacts it only when you tap here.",
            LOCAL_BUTTON = "Add your local Rooms",
            LOCAL_UNDER = "Private rooms on your own computer. The community cannot see them.",
            CLOSED_ROW = "Your access is closed. Tap to read why.",
            WROTE = "The team wrote to you",
            NOT_A_LOCAL_ADDRESS = "This is the address of the community. Please use the Join button.";

    // ── Joining ────────────────────────────────────────────────────────

    static final String IN_SHORT = "In short: be kind. Nothing private about other people. No spam. Everybody in the room can read what you write.",
            AGREE = "By joining you say that you are 16 or older and agree to the house rules and terms.",
            KEEP_CODE = "Keep it safe. With it you are the same person on another phone. If you lose both this phone and the code, "
                    + "you cannot come back to your name and posts, because we do not know who you are.",
            MY_CODE = "With this code you are the same person on another phone. Never send it to anybody, not even to us.",
            NEW_CODE = "Make a new return code. Your old code stops working.",
            CODE_FORM = "A return code has 20 letters and digits. Please check it.",
            NICKNAME_FIRST = "Type a nickname first.",
            NAME_LENGTH = "Please choose a name with 2 to 30 letters.",
            BAD_NAME = "This name is not possible. Please choose another one, without @, < or >.",
            CODE_CLOSED = "The access that belongs to this code is closed. To read why, enter the code on a phone that is not in the community.",
            DOOR_CLOSED = "The room takes no new people right now. Please try again later.",
            // The server says "closed" before the opening and also when the team lets nobody in for a while: true for both.
            CLOSED_NOW = "The LocalFrontier community takes no new people right now.",
            CLOSED_LOOK = "If it has not opened yet, it opens soon. Please look in here again later. The rest of the app works as always.",
            // No answer: true before the opening and after it, because an installed app keeps these words.
            NOBODY = "The community does not answer right now.",
            NOBODY_LOOK = "It may not be open yet. If it is, check your internet connection and try again. The rest of the app works as always.",
            NOT_HERE = "The community is not open in your country yet. The app works as always.",
            ACCOUNT_GONE = "Our server does not know this phone any more. If you left without any post, your account was deleted after 30 days. "
                    + "You can join again, or enter your return code.",
            CODE_LINK = "I already have a return code", OTHER_CODE_LINK = "I have another return code",
            KEY_UNREAD = "This phone could not read its key for the community. Restart the phone and try again.",
            KEY_NOT_STORED = "This phone could not store its key for the community. Restart the phone and try again.";

    static String welcomeBack(String name) { return "Welcome back, " + name + "."; }

    /** On the page for the code, when this phone has an account already. */
    static String twoBecomeOne(String name) {
        return "On this phone you are " + name + ". If the code belongs to another account of yours, the two become one: you get the name that belongs to the code, "
                + "and you keep the posts of both. This cannot be undone.";
    }

    // ── The room ───────────────────────────────────────────────────────

    static final String EVERYBODY = "Everybody in this room can read this",
            PAUSED = "The room is paused for now. You can read, but not write.",
            AGAIN = "Not connected. Trying again\u2026",
            HIDDEN = "Hidden until a person of the team has looked at it. Only you see it.",
            NOT_SENT = "No answer from the community, so this may not have been sent. Your words are still here. Tap Send to try again.",
            LATER = "Earlier posts did not load. Tap to try again.",
            NOT_A_PERSON = "Not a person", TEAM = "Team", LEFT = "has left";

    /** The AI label is written by the app, never left to a name. */
    static String name(String name, boolean ai) {
        String n = name.startsWith("@") ? name.substring(1) : name;
        if (n.isEmpty()) n = "Someone";
        return !ai || n.endsWith("(AI)") ? n : n + " (AI)";
    }

    static String hint(String helper) { return helper == null ? "Message" : "Message, or \"" + helper + ", ...\""; }

    /** The words begin with the helper's name, so an answer is expected. */
    static boolean calls(String words, String helper) {
        if (helper == null || helper.isEmpty()) return false;
        String w = words.trim();
        if (w.startsWith("@")) w = w.substring(1);
        return w.regionMatches(true, 0, helper, 0, helper.length()) && (w.length() == helper.length() || !Character.isLetterOrDigit(w.charAt(helper.length())));
    }

    /** The server's word for the writer's phone, as people read it. A word that this app does not know shows nothing. */
    static String phone(String kind) { return kind.equals("ios") ? "iPhone" : kind.equals("android") ? "Android" : ""; }

    static String helperBlocked(String helper) { return "You blocked " + helper + ". Unblock it to see its answers."; }

    static String count(int now, int most) { return String.format(Locale.ENGLISH, "%,d of %,d", now, most); }

    static String silenced(String until, ZoneId zone) {
        String t = HostedCore.until(until, zone);
        return t.isEmpty() ? "You cannot write right now. The reason is under \"From the team\"."
                : "You can write again on " + t + ". The reason is under \"From the team\".";
    }

    // ── Report, block, delete ──────────────────────────────────────────

    /** What the server is told, and what the person reads. */
    static final String[][] REASONS = {{"illegal", "Illegal"}, {"abuse", "Insult or threat"}, {"sexual", "Sexual"}, {"child_safety", "Harms a child"},
            {"private", "Shares or asks for private things"}, {"spam", "Spam"}, {"ai_content", "Bad AI answer"}, {"other", "Something else"}};

    static final String THANKS = "Thank you. We got it.", DELETE_TITLE = "Delete this message?", DELETE = "It goes away for everyone in the room.";

    static String receipt(String number) { return "Your number is " + number + ". A person of the team will look at it and tell you what was decided, under \"From the team\"."; }

    static String block(String name) { return "You will not see what " + name + " writes. " + name + " is not told. You can undo this at any time."; }

    /** What can be chosen: a bad AI answer only for something that an AI wrote. */
    static java.util.List<String[]> reasons(boolean ai) {
        java.util.List<String[]> all = new java.util.ArrayList<>();
        for (String[] r : REASONS) if (ai || !r[0].equals("ai_content")) all.add(r);
        return all;
    }

    static String reason(String code) {
        for (String[] r : REASONS) if (r[0].equals(code)) return r[1];
        return REASONS[REASONS.length - 1][1];
    }

    static String decision(String code) {
        switch (code) {
            case "nothing": return "We looked at it and changed nothing.";
            case "removed": return "We removed the post.";
            case "silenced": return "The person cannot write for a while.";
            case "suspended": return "We closed the access of the person.";
            case "room_deleted": return "The room was deleted.";
            default: return "Not decided yet.";
        }
    }

    // ── Leaving ────────────────────────────────────────────────────────

    static final String LEAVE = "Your own local Rooms and your chats with the AI stay as they are.",
            LEAVE_KEEP = "If you keep your posts, your name stays reserved for you, and you can come back on this phone or with your return code. "
                    + "After a year without a visit, your account and your posts are deleted. If you have no posts, your account is deleted after 30 days.",
            DELETE_ALL = "Deleting cannot be undone. Your posts disappear from the room at once and from our backups after 7 days. "
                    + "If somebody reported a post of yours, a copy stays with the report until 90 days after the decision, at most 180 days. "
                    + "If the team hid or removed a post of yours, an encrypted copy stays for 90 days. A note of what we did stays for a year. "
                    + "Somebody may have copied your posts before.",
            DELETE_ALL_ASK = "You leave the community. Your account and all your posts are deleted. This cannot be undone.",
            DELETE_OTHER_ROOMS = "You also have other rooms on our server. They, and everything you wrote in them, are deleted too.",
            LEFT_IT = "You left the community. Your posts are still there.", DELETED = "Your account and your posts are deleted.";

    // ── From the team ──────────────────────────────────────────────────

    static final String AUTOMATIC = "This was done automatically. A person will look at it.",
            SUSPENDED = "Your access to the community is closed. Here you can read why, answer, and delete your account. The app works as always.",
            NO_NOTICES = "Nothing here yet. If the team hides or removes a post of yours, or decides about a report, you read it here.";

    /** The first line of a notice. */
    static String notice(HostedCore.Notice n, ZoneId zone) {
        switch (n.kind) {
            case "post_hidden": return "Your post is hidden until a person of the team has looked at it.";
            case "post_restored": return "We looked at your post. It is back in the room.";
            case "post_removed": return n.rule > 0 ? "We removed your post because it broke rule " + n.rule + "." : "We removed your post.";
            case "silenced": {
                String t = HostedCore.until(n.until, zone);
                return t.isEmpty() ? "You can read, but you cannot write for now." : "You can read, but you cannot write until " + t + ".";
            }
            case "suspended": return "Your access to the community is closed.";
            case "unsuspended": return "Your access is open again.";
            case "report_decided": return "Your report " + n.receipt + ": " + decision(n.decision);
            default: return "A message from the team.";
        }
    }

    // ── Notifications ──────────────────────────────────────────────────

    static final String ALERTS = "Answers and mentions",
            ALERTS_OFF = "Off until you switch it on. Then the phone looks about every 15 minutes, when Android allows it.",
            ALERTS_ON = "On. The phone looks about every 15 minutes, when Android allows it.",
            ALERTS_REFUSED = "Android does not show notifications of LocalFrontier. Tap here to allow them.";

    static String alertText(HostedCore.Message newest) {
        String words = newest.body.replaceAll("\\s+", " ").trim();
        return newest.who() + ": " + (words.length() > 160 ? words.substring(0, words.offsetByCodePoints(0, words.codePointCount(0, 160))) + "\u2026" : words);
    }

    static String alertTitle(int count) { return count > 1 ? count + " answers and mentions in the community" : "New for you in the community"; }

    // ── Refusals ───────────────────────────────────────────────────────

    static final String NO_ANSWER = "The community does not answer right now. Your chats and your own Rooms are not affected.",
            WRONG = "Something went wrong. Please try again.",
            NOT_KNOWN = "You are not in the community on this phone. Join, or enter your return code.",
            SIGNED_OUT = "This phone was signed out. Enter your return code to come back.",
            CODE = "We do not know this code. Please check it.",
            NOT_IN_ROOM = "You are not in this room any more.", NOT_THERE = "This is not there any more.",
            NEW_TERMS = "The terms have changed. Please accept them to go on.";

    /** No community is there for this phone: no answer, or a server without one. Not a refusal that says something else, such as an update. */
    static boolean nobodyThere(HostedApi.Problem p) {
        return p.is(HostedApi.Problem.OFFLINE) || p.is(HostedApi.Problem.ANSWER) || p.is("unavailable") || p.is("not_found");
    }

    /** {@code room}: the refusal was about the room itself, not about one post, person or notice in it. */
    static String says(HostedApi.Problem p, boolean room, ZoneId zone) {
        switch (p.code) {
            case HostedApi.Problem.OFFLINE:
            case HostedApi.Problem.ANSWER:
            case "unavailable": return NO_ANSWER;
            case HostedApi.Problem.UNREAD: return KEY_UNREAD;
            case "invalid": return WRONG;
            case "key": return NOT_KNOWN;
            case "signed_out": return SIGNED_OUT;
            case "code": return CODE;
            case "suspended": return "Your access to the community is closed.";
            case "not_found": return room ? NOT_IN_ROOM : NOT_THERE;
            case "too_long": return "This message is too long. Please make it shorter.";
            case "name_needed": return NICKNAME_FIRST;
            case "terms": return NEW_TERMS;
            case "slow": return p.retryAfter <= 90 ? "That was a lot at once. Try again in a moment." : "That is all for now. Please try again later.";
            case "silenced": return silenced(p.field("until"), zone);
            case "app_too_old": return own(p, "Please update LocalFrontier. This version cannot report or block people in the community.");
            case "not_here": return own(p, NOT_HERE);
            case "door_closed": return own(p, DOOR_CLOSED);
            case "paused": return own(p, PAUSED);
            case "link_too_early": return own(p, "New people can post links after 24 hours. Your words are still here, just remove the link.");
            case "filtered":
                switch (p.field("reason")) {
                    case "contact": return "Please leave out phone numbers, email addresses and links to other chats.";
                    case "secret": return "This looks like a secret key, so it was not sent.";
                    default: return "Some of these words are not possible here. Please write it in another way.";
                }
            default: return own(p, WRONG);
        }
    }

    private static String own(HostedApi.Problem p, String otherwise) {
        String m = p.getMessage();
        return m == null || m.trim().isEmpty() ? otherwise : m;
    }

    // ── House rules ────────────────────────────────────────────────────

    /** {what it says in bold, the rest}. The number is the one in the team's notices. */
    static final String[][] RULES = {
            {"Be kind.", "You can disagree without attacking anybody. No insults, no hate, no threats."},
            {"Keep private things private.", "Do not post names, addresses, pictures or messages of other people without their yes. Take care with your own, too. "
                    + "Do not ask anybody for their age, photo, address or number, and do not invite people to other chats."},
            {"Nothing illegal and nothing sexual.", "What harms children we remove as soon as we see it, and it goes to the police where the law says so."},
            {"No spam, no tricks, no harmful programs.", "You may show your own project. Once is enough."},
            {"Do not pretend to be somebody else,", "and do not pretend to be the team. Team members have a badge."},
            {"AI is always marked as AI.", "Do not let a program write as if it were a person."},
            {"You must be 16 or older.", ""}};

    static final String[] AFTER_RULES = {
            "You can report any message. A person of the team looks at it and tells you what was decided. We can remove a post, ask somebody to pause for a day, "
                    + "or close their access, and we tell them why.",
            "Two things happen by machine. A simple filter stops some words, links and phone numbers before they appear. And a post can be hidden after reports "
                    + "until a person of the team has looked. Only a person removes a post for good or closes somebody's access.",
            "Please do not post phone numbers, email addresses or links to other chats. A filter stops many of them, but not all.",
            "If you think we were wrong, answer under \"From the team\" or write to us, and we look again.",
            "You can block anybody except the team. You no longer see their posts, and they are not told.",
            "We are a small team. We look in every day, so an answer can take a while.",
            "Questions, also from authorities and from people who are not in the room: " + SUPPORT};

    // ── What we store ──────────────────────────────────────────────────

    /** {a small heading, the words}. */
    static final String[][] STORED = {
            {"", "This is about the community only. Your chats with the AI on your phone and your own local Rooms never come here."},
            {"We store", "\u2022 your nickname and a number that belongs to it\n\u2022 what you write, when, and whether from an iPhone or an Android phone. The others see this too\n\u2022 whom you blocked, and your reports\n"
                    + "\u2022 which phones you use here, without their model\n\u2022 if you were stopped from writing, had a slow start or were closed out\n"
                    + "\u2022 what the team wrote to you, and your answers\n\u2022 when you accepted the rules, and when you were last here"},
            {"", "We do not ask for your email, your phone number or your real name. No advertising, no tracking in the room, and we do not train AI with your posts."},
            {"The filter", "It looks at a post before it appears. What it refuses is not stored."},
            {"Who can read it", "Everybody in the community, and our team. Posts are encrypted in our database, but we hold the key. "
                    + "So please treat this as a public place."},
            {"How long", "Your posts stay until you delete them, or until you have not been here for a year. If you leave and have no posts, your account is deleted after 30 days. A copy of a reported post is deleted 90 days after the decision, "
                    + "and after 180 days at the latest. If the team hid or removed a post of yours, an encrypted copy stays for 90 days, and a note of what we did "
                    + "for a year, also when you delete your account, but then without your name. What the team wrote to you, and your answers, are deleted after 180 days. The message about a closed access stays as long as "
                    + "the access is closed. Backups are kept for 7 days."},
            {"Your network address", "We use it to stop floods and abuse, to count reports fairly, and to hold back new people for a while when somebody in the same network was "
                    + "just stopped from writing or closed out. For this it is kept scrambled for at most 2 days. If the community is open only in some countries, we also look at it when you open the card or join, "
                    + "to see which country you are in. We do not store the country."},
            {"If your access was closed", "If you then delete your account, we keep a fingerprint of this phone's key for 90 days, so that it cannot join again at once. The key itself stays on your phone. "
                    + "If you delete it while you cannot write, we keep it until that time is over."},
            {"Your rights", "You can see, correct, copy or delete your data, and complain to the data protection authority. Write to " + SUPPORT
                    + ". Please never send us your return code."},
            {"", "The full privacy page says where our server is and who is responsible."}};
}
