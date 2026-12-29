package com.thinkoff.tensorfold;

import java.util.*;

public final class RemotePhrasesTest {
    static final class Case {
        final String phrase;
        final String wantPrefix; // "" means must NOT match (empty), otherwise prefix of DirectCommand.parse(phrase).toString()
        final String category;
        Case(String c, String p, String w) { category = c; phrase = p; wantPrefix = w; }
    }

    public static void main(String[] args) {
        List<Case> cases = Arrays.asList(
            // Open apps (14)
            new Case("open", "open Chrome", "[open_app:Chrome]"),
            new Case("open", "Open Chrome", "[open_app:Chrome]"),
            new Case("open", "please open Chrome", "[open_app:Chrome]"),
            new Case("open", "can you open Chrome", "[open_app:Chrome]"),
            new Case("open", "could you launch Settings", "[open_app:Settings]"),
            new Case("open", "launch Calculator", "[open_app:Calculator]"),
            new Case("open", "start Chrome", "[open_app:Chrome]"),
            new Case("open", "open the calculator", "[open_app:calculator]"),
            new Case("open", "open Settings app", "[open_app:Settings]"),
            new Case("open", "go to Chrome", "[open_app:Chrome]"),
            new Case("open", "open Chrome please", "[open_app:Chrome]"),
            new Case("open", "hey open Clock", "[open_app:Clock]"),
            new Case("open", "switch to Chrome", "[open_app:Chrome]"),
            new Case("open", "open my camera", "[open_app:camera]"),

            // Scroll (14)
            new Case("scroll", "scroll down", "[scroll:down]"),
            new Case("scroll", "swipe up", "[scroll:down]"),
            new Case("open", "open Fire TV", "[open_app:Fire TV]"),
            new Case("open", "open Space Invaders", "[open_app:Space Invaders]"),
            new Case("talk", "open source is useful", "[]"),
            new Case("talk", "Search for", "[]"),
            new Case("scroll", "move the page down", "[scroll:down]"),
            new Case("scroll", "swipe to the left", "[scroll:right]"),
            new Case("edit", "select all", "[quick:edit:select_all]"),
            new Case("sys", "Close notifications", "[quick:show:nothing]"),
            new Case("sys", "hide the notification shade", "[quick:show:nothing]"),
            new Case("sys", "close quick settings", "[quick:show:nothing]"),
            new Case("nav", "Close this app", "[home]"),
            new Case("nav", "exit this app", "[home]"),
            new Case("nav", "quit the app", "[home]"),
            new Case("nav", "close recent apps", "[back]"),
            new Case("nav", "hide keyboard", "[back]"),
            new Case("nav", "dismiss popup", "[back]"),
            new Case("edit", "clear text", "[quick:edit:clear]"),
            new Case("edit", "delete last word", "[quick:edit:delete_word]"),
            new Case("edit", "cut text", "[quick:edit:cut]"),
            new Case("edit", "deselect", "[quick:edit:deselect]"),
            new Case("browser", "open a new tab", "[quick:browser:new_tab]"),
            new Case("browser", "close this tab", "[quick:browser:close_tab]"),
            new Case("sys", "dismiss alarm", "[quick:alarm:stop]"),
            new Case("sys", "snooze the alarm", "[quick:alarm:snooze]"),
            new Case("sys", "show my timers", "[quick:timer:show]"),
            new Case("sys", "sound off", "[quick:volume:mute]"),
            new Case("sys", "sound on", "[quick:volume:unmute]"),
            new Case("sys", "stop playing", "[quick:media:pause]"),
            new Case("talk", "close the door", "[]"),
            new Case("talk", "cut the cake", "[]"),
            new Case("talk", "clear sky today", "[]"),
            new Case("sys", "Said brightness to 40%", "[quick:brightness:40]"),
            new Case("sys", "set brightness to 40", "[quick:brightness:40]"),
            new Case("talk", "brightness matters", "[]"),
            new Case("talk", "will you go home", "[]"),
            new Case("talk", "just go home", "[]"),
            new Case("talk", "wipe down", "[]"),
            new Case("talk", "enter the room", "[]"),
            new Case("type", "enter hello", "[type:hello]"),
            new Case("edit", "paste", "[quick:edit:paste]"),
            new Case("edit", "undo that", "[quick:edit:undo]"),
            new Case("browser", "next tab", "[quick:browser:next_tab]"),
            new Case("browser", "reload the page", "[quick:browser:reload]"),
            new Case("timer", "cancel the timer", "[quick:timer:stop]"),
            new Case("scroll", "Swag up", "[scroll:down]"),
            new Case("scroll", "swipe down", "[scroll:up]"),
            new Case("scroll", "swipe left", "[scroll:right]"),
            new Case("scroll", "scroll up", "[scroll:up]"),
            new Case("scroll", "scroll left", "[scroll:left]"),
            new Case("scroll", "scroll right", "[scroll:right]"),
            new Case("scroll", "please scroll down", "[scroll:down]"),
            new Case("scroll", "can you scroll down", "[scroll:down]"),
            new Case("scroll", "scroll down please", "[scroll:down]"),
            new Case("scroll", "scroll down a bit", "[scroll:down]"),
            new Case("scroll", "scroll up a little", "[scroll:up]"),
            new Case("scroll", "scroll more", "[scroll:down]"),
            new Case("scroll", "page down", "[scroll:down]"),
            new Case("scroll", "page up", "[scroll:up]"),
            new Case("scroll", "scroll to the top", "[scroll:top]"),
            new Case("scroll", "scroll to top", "[scroll:top]"),
            new Case("scroll", "scroll to the bottom", "[scroll:bottom]"),
            new Case("scroll", "scroll to bottom", "[scroll:bottom]"),

            // Back & Home (12)
            new Case("nav", "back", "[back]"),
            new Case("nav", "go back", "[back]"),
            new Case("nav", "please go back", "[back]"),
            new Case("nav", "can you go back", "[back]"),
            new Case("nav", "navigate back", "[back]"),
            new Case("nav", "previous page", "[back]"),
            new Case("nav", "home", "[home]"),
            new Case("nav", "go home", "[home]"),
            new Case("nav", "go to home", "[home]"),
            new Case("nav", "return home", "[home]"),
            new Case("nav", "home screen", "[home]"),
            new Case("nav", "please go home", "[home]"),
            new Case("nav", "can you go home", "[home]"),

            // Recents / App switcher (11)
            new Case("recents", "recent apps", "[quick:show:recents]"),
            new Case("recents", "open recent apps", "[quick:show:recents]"),
            new Case("recents", "show recent apps", "[quick:show:recents]"),
            new Case("recents", "recents", "[quick:show:recents]"),
            new Case("recents", "app switcher", "[quick:show:recents]"),
            new Case("recents", "open app switcher", "[quick:show:recents]"),
            new Case("recents", "show app switcher", "[quick:show:recents]"),
            new Case("recents", "switch apps", "[quick:show:recents]"),
            new Case("recents", "switch app", "[quick:show:recents]"),
            new Case("recents", "previous app", "[quick:show:last app]"),
            new Case("recents", "last app", "[quick:show:last app]"),

            // Notifications (10)
            new Case("notif", "notifications", "[quick:show:notifications]"),
            new Case("notif", "open notifications", "[quick:show:notifications]"),
            new Case("notif", "show notifications", "[quick:show:notifications]"),
            new Case("notif", "show my notifications", "[quick:show:notifications]"),
            new Case("notif", "open the notifications", "[quick:show:notifications]"),
            new Case("notif", "open the notification panel", "[quick:show:notifications]"),
            new Case("notif", "open notification shade", "[quick:show:notifications]"),
            new Case("notif", "pull down notifications", "[quick:show:notifications]"),
            new Case("notif", "check notifications", "[quick:show:notifications]"),
            new Case("notif", "notification panel", "[quick:show:notifications]"),

            // Quick settings (8)
            new Case("quick", "quick settings", "[quick:show:quick settings]"),
            new Case("quick", "open quick settings", "[quick:show:quick settings]"),
            new Case("quick", "show quick settings", "[quick:show:quick settings]"),
            new Case("quick", "pull down quick settings", "[quick:show:quick settings]"),
            new Case("quick", "open the quick settings", "[quick:show:quick settings]"),
            new Case("quick", "control center", "[quick:show:quick settings]"),
            new Case("quick", "open control center", "[quick:show:quick settings]"),
            new Case("quick", "open the control center", "[quick:show:quick settings]"),

            // Type (8)
            new Case("type", "type hello", "[type:hello]"),
            new Case("type", "type hello world", "[type:hello world]"),
            new Case("type", "please type hello", "[type:hello]"),
            new Case("type", "can you type hello", "[type:hello]"),
            new Case("type", "write hello", "[type:hello]"),
            new Case("type", "type in hello", "[type:hello]"),
            new Case("type", "enter hello", "[type:hello]"),
            new Case("type", "type localfrontier.app", "[type:localfrontier.app]"),

            // Search (9)
            new Case("search", "search for pizza recipe", "[search:pizza recipe]"),
            new Case("search", "search pizza recipe", "[search:pizza recipe]"),
            new Case("search", "please search for pizza recipe", "[search:pizza recipe]"),
            new Case("search", "can you search for pizza recipe", "[search:pizza recipe]"),
            new Case("search", "look up sushi near me", "[search:sushi near me]"),
            new Case("search", "google coffee shops", "[web_search:coffee shops]"),
            new Case("search", "search the web for ramen", "[web_search:ramen]"),
            new Case("search", "search ramen in Chrome", "[open_app:Chrome, search:ramen]"),
            new Case("search", "open Chrome and search for ramen", "[open_app:Chrome, search:ramen]"),

            // Tap / Click (9)
            new Case("tap", "tap Done", "[tap:Done]"),
            new Case("tap", "click Done", "[tap:Done]"),
            new Case("tap", "press Done", "[tap:Done]"),
            new Case("tap", "please tap Done", "[tap:Done]"),
            new Case("tap", "can you tap Done", "[tap:Done]"),
            new Case("tap", "tap on Battery", "[tap:Battery]"),
            new Case("tap", "click on Settings", "[tap:Settings]"),
            new Case("tap", "long press Share", "[long_press:Share]"),
            new Case("tap", "tap the first result", "[tap:#result:1]"),

            // Everyday QuickActions (12)
            new Case("sys", "take a screenshot", "[quick:screenshot]"),
            new Case("sys", "screenshot", "[quick:screenshot]"),
            new Case("sys", "volume up", "[quick:volume:up]"),
            new Case("sys", "volume down", "[quick:volume:down]"),
            new Case("sys", "turn up volume", "[quick:volume:up]"),
            new Case("sys", "mute", "[quick:volume:mute]"),
            new Case("sys", "pause", "[quick:media:pause]"),
            new Case("sys", "play", "[quick:media:play]"),
            new Case("sys", "turn on flashlight", "[quick:torch:on]"),
            new Case("sys", "turn off flashlight", "[quick:torch:off]"),
            new Case("sys", "brighter", "[quick:brightness:up]"),
            new Case("sys", "dimmer", "[quick:brightness:down]"),
            new Case("sys", "Set brightness to fifty percent", "[quick:brightness:50]"),
            new Case("sys", "Set brightness to fifty", "[quick:brightness:50]"),
            new Case("sys", "brightness 50%", "[quick:brightness:50]"),
            new Case("sys", "brightness 75%", "[quick:brightness:75]"),
            new Case("sys", "brightness eighty percent", "[quick:brightness:80]"),
            new Case("sys", "brightness 0%", "[quick:brightness:0]"),
            new Case("sys", "brightness 100%", "[quick:brightness:max]"),
            new Case("sys", "brightness 150%", "[]"),
            new Case("sys", "brightness -10%", "[]"),
            new Case("sys", "Show my alarms", "[quick:alarm:show]"),
            new Case("sys", "open alarms", "[quick:alarm:show]"),
            new Case("sys", "lock screen", "[quick:lock]"),

            // Negatives / False-positive guards (10)
            new Case("neg", "do not open Chrome", "[]"),
            new Case("neg", "don't open Chrome", "[]"),
            new Case("neg", "I said open Chrome", "[]"),
            new Case("neg", "open source", "[]"),
            new Case("neg", "open minded", "[]"),
            new Case("neg", "don't go home", "[]"),
            new Case("neg", "my home is nice", "[]"),
            new Case("neg", "notifications are annoying", "[]"),
            new Case("neg", "what is the capital of France?", "[]"),
            new Case("neg", "how are you doing today", "[]")
        );

        int pass = 0, fail = 0;
        for (Case c : cases) {
            String got = DirectCommand.parse(c.phrase).toString();
            if (got.equals(c.wantPrefix)) {
                pass++;
            } else {
                fail++;
                System.out.printf("FAIL [%-7s] %-36s => got %-32s (want %s)%n", c.category, "\"" + c.phrase + "\"", got, c.wantPrefix);
            }
        }
        System.out.printf("%nTOTAL: %d | PASSED: %d | FAILED: %d%n", cases.size(), pass, fail);
        if (fail > 0) throw new AssertionError(fail + " phrase checks failed");
    }
}
