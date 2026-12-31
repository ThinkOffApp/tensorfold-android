package com.thinkoff.tensorfold;

import java.util.HashMap;
import java.util.Map;

/** Control edition: which lines are carried out without the model, what they tap, and what "stop" is. */
public final class DirectCommandTest {
    private static int checks = 0;

    private static void is(String line, String want) {
        checks++;
        String got = DirectCommand.parse(line).toString();
        if (!got.equals(want)) throw new AssertionError("\"" + line + "\": " + got + ", not " + want);
    }

    private static void check(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }

    private static ScreenNode control(String cls, String text) {
        ScreenNode n = new ScreenNode(cls, text).bounds(0, 0, 100, 50);
        n.clickable = true;
        return n;
    }

    private static ScreenNode field(String hint) {
        ScreenNode n = new ScreenNode("android.widget.EditText", "").bounds(0, 0, 100, 50);
        n.hint = hint;
        n.editable = n.clickable = true;
        return n;
    }

    public static void main(String[] a) {
        is("Open Settings", "[open_app:Settings]");
        is("open the Camera app, please.", "[open_app:Camera]");
        is("Open Settings and tap Battery", "[open_app:Settings, tap:Battery]");
        is("open settings, then tap on the Battery button and scroll down", "[open_app:settings, tap:Battery, scroll:down]");
        is("Open Food and Drink", "[open_app:Food and Drink]");
        is("Scroll down.", "[scroll:down]");
        is("scroll", "[scroll:down]");
        is("Scroll up.", "[scroll:up]");
        is("Go back", "[back]");
        is("go home", "[home]");
        is("Press \"Wi-Fi\"", "[tap:Wi-Fi]");
        is("long press Photos", "[long_press:Photos]");
        is("type milk, bread and See You in Paris", "[type:milk, bread and See You in Paris]");
        is("tap Search and type ramen and beer", "[tap:Search, type:ramen and beer]");
        // Tier 1: Android has the answer or the switch; no model, no screen to read.
        is("What is my battery level?", "[quick:read:battery]");
        is("how much battery do I have left", "[quick:read:battery]");
        is("When is my next alarm?", "[quick:read:alarm]");
        is("what's 37 times 14?", "[quick:calc:37*14]");
        is("Use Calculator to multiply 37 by 14 and read the display.", "[quick:calc:37*14]");
        is("subtract 5 from 12", "[quick:calc:12-5]");
        is("add 3 and 4", "[quick:calc:3+4]");
        is("Turn on dark mode", "[quick:switch:dark:on]");
        is("turn the wifi off", "[quick:switch:wifi:off]");
        is("disable Bluetooth", "[quick:switch:bluetooth:off]");
        is("Bluetooth on", "[quick:switch:bluetooth:on]");
        // Common uses that went to the model before (Chuteless pass, 19 Dec 2026).
        is("timer 10 minutes", "[quick:timer:600]");
        is("set a timer 5 minutes", "[quick:timer:300]");
        is("a 10 minute timer", "[quick:timer:600]");
        is("turn on do not disturb", "[quick:switch:dnd:on]");
        is("turn off airplane mode", "[quick:switch:airplane:off]");
        is("flight mode on", "[quick:switch:airplane:on]");
        is("turn on location", "[quick:switch:location:on]");
        is("pause", "[quick:media:pause]");
        is("pause the music", "[quick:media:pause]");
        is("next song", "[quick:media:next]");
        is("skip this song", "[quick:media:next]");
        is("previous track", "[quick:media:previous]");
        is("resume the music", "[quick:media:play]");
        is("lock the screen", "[quick:lock]");
        is("next", "[]");
        // The review of 19 Dec 2026.
        is("take me home", "[]");
        // "draw a whale" is a picture for the model to draw (Sketch), not a step in another app.
        is("draw a whale", "[]");
        is("can you sketch a house", "[]");
        check(!DirectCommand.parse("take me to checkout").toString().contains("maps"), "take me to checkout is the app's");
        check(!DirectCommand.parse("navigate to my account").toString().contains("maps"), "my account is the app's");
        check(!DirectCommand.parse("find the nearest button").toString().contains("maps"), "nearest button is no place");
        check(!DirectCommand.parse("show me the history on youtube").toString().contains("youtube.com"), "YouTube history is a tab");
        check(!DirectCommand.parse("open youtube music").toString().contains("results"), "YouTube Music is an app");
        is("navigate to Alexanderplatz and go home", "[open_url:https://www.google.com/maps/dir/?api=1&destination=Alexanderplatz&travelmode=driving&dir_action=navigate, home]");
        is("directions to Marks and Spencer", "[open_url:https://www.google.com/maps/dir/?api=1&destination=Marks%20and%20Spencer]");
        is("open spotify and play jazz and then pause", "[open_url:https://open.spotify.com/search/jazz, quick:media:pause]");
        is("pause and go home", "[quick:media:pause, home]");
        is("what's the weather like in Berlin", "[web_search:weather in Berlin]");
        is("what's the weather like today", "[web_search:weather today]");
        is("ok what's the weather?", "[web_search:weather]");
        is("hey, what's the weather?", "[web_search:weather]");
        is("open spotify and play jazz", "[open_url:https://open.spotify.com/search/jazz]");
        is("open YouTube and search for cats", "[open_url:https://www.youtube.com/results?search_query=cats]");
        is("open maps and search for coffee", "[open_url:https://www.google.com/maps/search/?api=1&query=coffee]");
        is("scroll to the top", "[scroll:top]");
        is("go to the bottom of the page", "[scroll:bottom]");
        is("show my photos", "[open_app:photos]");
        is("set volume to 50 percent", "[quick:volume:50]");
        is("Set volume to 50", "[quick:volume:50]");
        is("set the volume to fifty percent", "[quick:volume:50]");
        is("turn the volume down to twenty five", "[quick:volume:25]");
        is("volume to 30", "[quick:volume:30]");
        is("set volume to one hundred percent", "[quick:volume:100]");
        is("set volume to 150", "[]");
        is("volume 3", "[]");
        check(DirectCommand.settleMs("set volume to 5") == 0 && DirectCommand.settleMs("set volume to fifty") == 0 && DirectCommand.settleMs("volume up") == 600, "volume to 5 may go on with 0");
        is("turn the volume to max", "[quick:volume:100]");
        is("record a video", "[quick:video]");
        is("increase brightness", "[quick:brightness:up]");
        is("turn down the brightness", "[quick:brightness:down]");
        is("dim the screen", "[quick:brightness:down]");
        is("full brightness", "[quick:brightness:max]");
        is("set brightness to minimum", "[quick:brightness:min]");
        is("what's 15 percent of 80", "[quick:calc:15%80]");
        is("20% of 45.50?", "[quick:calc:20%45.50]");
        // A thousands comma, or three decimals: never "1 × 5 = 5" (24 Dec 2026).
        for (String s : new String[] {"what's 1,000 times 5", "15% of 1,200", "what is 12,500 plus 300", "1.000 times 5", "multiply 5 by 1,000",
                "subtract 1,200 from 5000"}) check(QuickAction.parse(s) == null, "left to the model: " + s);
        is("what's 0,125 times 8", "[quick:calc:0.125*8]");
        is("what's 2,5 times 4", "[quick:calc:2.5*4]");
        check(QuickAction.sum("15%80").equals("15% of 80 = 12"), "percent sum");
        check(QuickAction.sum("20%45.50").equals("20% of 45.5 = 9.1"), "percent with decimals");
        is("what's the weather", "[web_search:weather]");
        is("What's the weather tomorrow in Helsinki?", "[web_search:weather tomorrow in Helsinki]");
        is("will it rain today", "[web_search:weather today]");
        is("weather for Berlin", "[web_search:weather in Berlin]");
        is("what is the weather like", "[web_search:weather]");
        is("tell me about the weather in history", "[]");
        // a reviewer's five misses on ba3d55f (19 Dec 2026).
        is("Tap first result", "[tap:#result:1]");
        is("Tap the first result please", "[tap:#result:1]");
        is("Take a photo please", "[open_app:camera, tap:shutter]");
        is("Open camera and take a photo", "[open_app:camera, tap:shutter]");
        is("Send it please", "[tap:send]");
        check(DirectCommand.parse("type thank you please").toString().contains("please"), "please stays in what is typed");
        is("skip", "[]");
        is("take me to the home screen", "[]");
        check(!DirectCommand.parse("take me to the Wi-Fi settings").toString().contains("maps"), "settings page is no place");
        check(DirectCommand.parse("stop").isEmpty() || !DirectCommand.parse("stop").toString().contains("media"), "plain stop is not a media key");
        is("navigate to Alexanderplatz", "[open_url:https://www.google.com/maps/dir/?api=1&destination=Alexanderplatz&travelmode=driving&dir_action=navigate]");
        is("directions to the airport", "[open_url:https://www.google.com/maps/dir/?api=1&destination=airport]");
        is("walk to Mauerpark", "[open_url:https://www.google.com/maps/dir/?api=1&destination=Mauerpark&travelmode=walking]");
        is("navigate home", "[open_url:https://www.google.com/maps/dir/?api=1&destination=home]");
        is("find pharmacies on the map", "[open_url:https://www.google.com/maps/search/?api=1&query=pharmacies]");
        is("find the nearest pharmacy", "[open_url:https://www.google.com/maps/search/?api=1&query=nearest%20pharmacy]");
        is("search YouTube for cats", "[open_url:https://www.youtube.com/results?search_query=cats]");
        is("play Bohemian Rhapsody on YouTube", "[open_url:https://www.youtube.com/results?search_query=Bohemian%20Rhapsody]");
        is("play Daft Punk on Spotify", "[open_url:https://open.spotify.com/search/Daft%20Punk]");
        check(DirectCommand.parse("navigate to settings").isEmpty() || !DirectCommand.parse("navigate to settings").toString().contains("maps"), "navigate to settings is no place");
        check(DirectCommand.shownUrl("https://www.google.com/maps/dir/?api=1&destination=Caf%C3%A9%20Einstein&travelmode=walking").equals("Walking to Café Einstein"), "shown walking");
        check(DirectCommand.shownUrl("https://www.youtube.com/results?search_query=Bohemian%20Rhapsody").equals("YouTube: Bohemian Rhapsody"), "shown youtube");
        check(DirectCommand.shownUrl("https://www.google.com/maps/search/?api=1&query=nearest%20pharmacy").equals("Maps: nearest pharmacy"), "shown maps");
        check(DirectCommand.shownUrl("https://example.com/a").equals("Going to example.com/a"), "shown plain address");
        check(DirectCommand.settleMs("navigate to Alexander") == 0, "a place waits for the end of the line");
        is("switch on power saving mode", "[quick:switch:saver:on]");
        is("open Settings and tell me my battery level", "[open_app:Settings, quick:read:battery]");
        // a reviewer's Fold8 list, spoken as written (18 Dec 2026)
        is("In Settings, tell me the battery percentage.", "[quick:read:battery]");
        is("In Settings, find Screen timeout and tell me the current value.", "[quick:read:timeout]");
        is("In Settings, turn on dark mode only if it’s off.", "[quick:switch:dark:on]");
        is("what is my screen timeout?", "[quick:read:timeout]");
        is("search ramen in Chrome", "[open_app:Chrome, search:ramen]");
        is("google weather in Helsinki in Chrome", "[open_app:Chrome, search:weather in Helsinki]");
        check(QuickAction.sum("37*14").equals("37 × 14 = 518"), "sum " + QuickAction.sum("37*14"));
        check(QuickAction.sum("1/3").equals("1 ÷ 3 = 0.3333333333"), "div " + QuickAction.sum("1/3"));
        check(QuickAction.sum("2/0").startsWith("I can't"), "div 0");
        check(QuickAction.sum("2.5-2.5").equals("2.5 − 2.5 = 0"), "zero " + QuickAction.sum("2.5-2.5"));
        {
            ScreenNode tPage = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
            ScreenNode tRow = control("android.widget.LinearLayout", "").bounds(0, 100, 100, 200);
            ScreenNode tSw = control("android.widget.Switch", "").bounds(80, 120, 100, 180);
            tSw.checkable = true;
            tRow.add(new ScreenNode("android.widget.TextView", "Bluetooth").bounds(0, 100, 80, 200)).add(tSw);
            tPage.add(tRow);
            ScreenDump td = ScreenDump.all(tPage, "Settings", "com.android.settings");
            int tt = DirectCommand.toggle(td, "bluetooth");
            check(tt == 1 && Boolean.FALSE.equals(DirectCommand.state(td, tt)), "bluetooth row " + tt + "\n" + td.text);
            tSw.checked = true;
            check(Boolean.TRUE.equals(DirectCommand.state(td, tt)), "now on");
            check(DirectCommand.toggle(td, "wifi") == 0, "no wifi switch on the Bluetooth page");
        }
        {   // Android 15 and later: Do Not Disturb is a row on "Modes", and its own page has a button (RedMagic, 28 Dec 2026)
            ScreenNode list = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
            list.add(new ScreenNode("android.widget.TextView", "Modes").bounds(0, 0, 100, 80));
            list.add(control("android.widget.LinearLayout", "").bounds(0, 100, 100, 200).add(new ScreenNode("android.widget.TextView", "Do Not Disturb").bounds(0, 100, 80, 150)).add(new ScreenNode("android.widget.TextView", "ON").bounds(0, 150, 80, 200)));
            list.add(control("android.widget.LinearLayout", "").bounds(0, 200, 100, 300).add(new ScreenNode("android.widget.TextView", "Bedtime").bounds(0, 200, 80, 300)));
            ScreenDump ld = ScreenDump.all(list, "Settings", "com.android.settings");
            check(DirectCommand.toggle(ld, "dnd") == 0 && DirectCommand.modeRow(ld) == 1, "dnd row " + DirectCommand.modeRow(ld) + "\n" + ld.text);
            check(DirectCommand.modeButton(ld, true) == 0 && DirectCommand.modeButton(ld, false) == 0, "no button in the list");
            ScreenNode page = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
            page.add(new ScreenNode("android.widget.TextView", "Do Not Disturb").bounds(0, 0, 100, 80));
            page.add(control("android.widget.Button", "Turn on now").bounds(0, 100, 100, 200));
            ScreenNode onPage = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
            onPage.add(new ScreenNode("android.widget.TextView", "Do Not Disturb").bounds(0, 0, 100, 80));
            onPage.add(control("android.widget.Button", "Turn off").bounds(0, 100, 100, 200));
            ScreenDump od = ScreenDump.all(onPage, "Settings", "com.android.settings");
            check(DirectCommand.modeButton(od, false) == 1 && DirectCommand.modeButton(od, true) == 0, "dnd page while on\n" + od.text);
            ScreenDump pd = ScreenDump.all(page, "Settings", "com.android.settings");
            check(DirectCommand.modeButton(pd, true) == 1 && DirectCommand.modeButton(pd, false) == 0 && DirectCommand.modeRow(pd) == 0, "dnd page\n" + pd.text);
        }
        {   // Samsung asks for how long, over its Do not disturb page (Fold, 28 Dec 2026)
            ScreenNode ask = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
            ask.add(new ScreenNode("android.widget.TextView", "Turn on Do not disturb for how long?").bounds(0, 500, 100, 560));
            ask.add(control("android.widget.RadioButton", "Until I turn it off").bounds(0, 600, 100, 650));
            ask.add(control("android.widget.Button", "Cancel").bounds(0, 800, 50, 850)).add(control("android.widget.Button", "Turn on").bounds(50, 800, 100, 850));
            ScreenDump ad = ScreenDump.all(ask, "Settings", "com.android.settings");
            check(DirectCommand.dndBox(ad) == 3, "turn on in the box " + DirectCommand.dndBox(ad) + "\n" + ad.text);
            ScreenNode clock = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
            clock.add(new ScreenNode("android.widget.TextView", "7:56").bounds(0, 100, 100, 200));
            ScreenNode cancel = control("android.widget.Button", "Cancel").bounds(0, 700, 50, 800);
            clock.add(cancel).add(control("android.widget.Button", "Pause").bounds(50, 700, 100, 800));
            ScreenDump cd = ScreenDump.all(clock, "Clock", "com.sec.android.app.clockpackage");
            check(DirectCommand.timerButton(cd) == 1 && DirectCommand.dndBox(cd) == 0, "cancel ends the timer\n" + cd.text);
            cancel.enabled = false;
            check(DirectCommand.timerButton(ScreenDump.all(clock, "Clock", "com.sec.android.app.clockpackage")) == 0, "a grey button is no running timer");
        }
        {
            ScreenNode igPage = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
            igPage.add(control("android.widget.Button", "POST").bounds(0, 800, 30, 850)).add(control("android.widget.Button", "STORY").bounds(30, 800, 60, 850))
                    .add(control("android.widget.Button", "REEL").bounds(60, 800, 90, 850));
            ScreenDump ig = ScreenDump.all(igPage, "Instagram", "com.instagram.android");
            check(DirectCommand.heardAsTap("Top story", ig).toString().equals("[tap:story]"), "top story " + DirectCommand.heardAsTap("Top story", ig));
            check(DirectCommand.heardAsTap("tab reel.", ig).toString().equals("[tap:reel]"), "tab reel");
            check(DirectCommand.heardAsTap("top stories of the day", ig).isEmpty(), "not on the screen: the model's");
            check(DirectCommand.heardAsTap("top story", null).isEmpty(), "no screen");
            check(DirectCommand.parse("Top story").isEmpty(), "without a screen it is no command");
            check(DirectCommand.makeOnScreen("Make a story", ig).toString().equals("[tap:story]"), "story tab on screen " + DirectCommand.makeOnScreen("Make a story", ig));
            ScreenNode feed = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
            feed.add(control("android.widget.Button", "Home").bounds(0, 850, 20, 900)).add(control("android.widget.Button", "Create").bounds(40, 850, 60, 900));
            ScreenDump igFeed = ScreenDump.all(feed, "Instagram", "com.instagram.android");
            check(DirectCommand.makeOnScreen("create a story", igFeed).toString().equals("[tap:Create, tap:story]"), "Create then story " + DirectCommand.makeOnScreen("create a story", igFeed));
            check(DirectCommand.makeOnScreen("make a cake for my mother", igFeed).isEmpty(), "too long: the model's");
            check(DirectCommand.makeOnScreen("create a story", ScreenDump.all(feed, "Other", "com.example.other")).isEmpty(), "only in apps it was tried in");
            check(DirectCommand.makeOnScreen("create a story", ScreenDump.all(new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 9, 9), "x", "x.y")).isEmpty(), "no Create: the model's");
        }
        {
            ScreenNode waPage = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
            ScreenNode fab = control("android.widget.ImageButton", "").bounds(80, 800, 100, 850);
            fab.desc = "New chat";
            waPage.add(control("android.widget.TextView", "Chats").bounds(0, 0, 50, 50)).add(fab);
            ScreenDump wa = ScreenDump.all(waPage, "WhatsApp", "com.whatsapp");
            check(DirectCommand.find(wa, "new message").size() == 1 && wa.node(DirectCommand.find(wa, "new message").get(0)) == fab, "new message is New chat");
            check(DirectCommand.find(wa, "new photo").isEmpty(), "no stretch beyond the list");
            check(DirectCommand.makeOnScreen("new message", wa).toString().equals("[tap:new message]"), "new message " + DirectCommand.makeOnScreen("new message", wa));
            ScreenNode searchIcon = control("android.widget.ImageButton", "").bounds(60, 0, 80, 50);
            searchIcon.desc = "Search";
            waPage.add(searchIcon);
            ScreenDump wa2 = ScreenDump.all(waPage, "WhatsApp", "com.whatsapp");
            check(wa2.node(DirectCommand.searchTarget(wa2)) == searchIcon, "search button " + DirectCommand.searchTarget(wa2));
            ScreenNode box = field("Search name or number");
            waPage.add(box);
            ScreenDump wa3 = ScreenDump.all(waPage, "WhatsApp", "com.whatsapp");
            check(wa3.node(DirectCommand.searchTarget(wa3)) == box, "the box before the button");
            check(DirectCommand.parse("search for Kim Lane").toString().equals("[search:Kim Lane]"), "search line");
            box.text = "Kim Lane";
            waPage.add(control("android.widget.LinearLayout", "Kim Lane").bounds(0, 100, 100, 150));
            ScreenDump wa4 = ScreenDump.all(waPage, "WhatsApp", "com.whatsapp");
            check(DirectCommand.find(wa4, "Kim Lane").size() == 1 && !wa4.node(DirectCommand.find(wa4, "Kim Lane").get(0)).editable, "the contact, not the box");
            box.text = "kim laine";
            ScreenDump wa5 = ScreenDump.all(waPage, "WhatsApp", "com.whatsapp");
            check(DirectCommand.find(wa5, "kim laine").size() == 1 && !wa5.node(DirectCommand.find(wa5, "kim laine").get(0)).editable, "speech's spelling finds the contact " + DirectCommand.find(wa5, "kim laine"));
            check(DirectCommand.find(wa5, "Bob Smith").isEmpty(), "not close: nothing");
            {
                ScreenNode list = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
                ScreenNode row = control("android.widget.LinearLayout", "").bounds(0, 200, 100, 260);
                ScreenNode photo = control("android.widget.ImageView", "").bounds(0, 200, 20, 260);
                photo.desc = "Kim Lane";
                row.add(photo);
                row.add(new ScreenNode("android.widget.TextView", "Kim Lane").bounds(25, 200, 100, 230));
                list.add(row);
                ScreenDump rows = ScreenDump.all(list, "WhatsApp", "com.whatsapp");
                check(DirectCommand.find(rows, "ki laine").size() == 1 && rows.node(DirectCommand.find(rows, "ki laine").get(0)) == row, "row and its photo: the row " + DirectCommand.find(rows, "ki laine"));
                check(DirectCommand.find(rows, "Kim Lane").size() == 1 && rows.node(DirectCommand.find(rows, "Kim Lane").get(0)) == row, "said right: the row too");
                ScreenNode row2 = control("android.widget.LinearLayout", "Kim Lane").bounds(0, 300, 100, 360);
                list.add(row2);
                check(DirectCommand.find(ScreenDump.all(list, "WhatsApp", "com.whatsapp"), "ki laine").isEmpty(), "two rows of that name: neither");
            }
            ScreenNode hinted = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
            hinted.add(field("Search name or number"));
            check(DirectCommand.find(ScreenDump.all(hinted, "WhatsApp", "com.whatsapp"), "search name or number").size() == 1, "a box by its hint still taps");
            waPage.add(control("android.widget.LinearLayout", "Kim Land").bounds(0, 150, 100, 200));
            ScreenDump two = ScreenDump.all(waPage, "WhatsApp", "com.whatsapp");
            check(DirectCommand.find(two, "kim laine").isEmpty(), "1 letter off and 2 off: neither (margin of 2)");
            check(DirectCommand.find(two, "kim lanx").isEmpty(), "equally close: neither");
            // a review: a chat whose last message mentions the name is not the name.
            {
                ScreenNode chats = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
                ScreenNode other = control("android.widget.LinearLayout", "").bounds(0, 0, 100, 60);
                other.add(new ScreenNode("android.widget.TextView", "Mia Berg").bounds(0, 0, 100, 30));
                other.add(new ScreenNode("android.widget.TextView", "Kim Lane says hi").bounds(0, 30, 100, 60));
                chats.add(other);
                ScreenDump cl = ScreenDump.all(chats, "WhatsApp", "com.whatsapp");
                check(DirectCommand.find(cl, "Kim Lane").isEmpty(), "a preview naming him is no match " + DirectCommand.find(cl, "Kim Lane"));
                ScreenNode named = control("android.widget.LinearLayout", "").bounds(0, 60, 100, 120);
                named.add(new ScreenNode("android.widget.TextView", "Kim Lane").bounds(0, 60, 100, 90));
                named.add(new ScreenNode("android.widget.TextView", "see you").bounds(0, 90, 100, 120));
                chats.add(named);
                ScreenDump cl2 = ScreenDump.all(chats, "WhatsApp", "com.whatsapp");
                check(DirectCommand.find(cl2, "Kim Lane").size() == 1 && cl2.node(DirectCommand.find(cl2, "Kim Lane").get(0)) == named, "his own row");
                check(DirectCommand.find(cl2, "K I M L A N E").size() == 1 && cl2.node(DirectCommand.find(cl2, "K I M L A N E").get(0)) == named, "spelled out " + DirectCommand.find(cl2, "K I M L A N E"));
            }
            check(DirectCommand.parse("send it").toString().equals("[tap:send]") && DirectCommand.parse("Send.").toString().equals("[tap:send]"), "send it " + DirectCommand.parse("send it"));
            check(DirectCommand.parse("write see you at eight, and bring cake").toString().equals("[type:see you at eight, and bring cake]"), "write " + DirectCommand.parse("write see you at eight, and bring cake"));
            check(DirectCommand.settleMs("tap Kim") == 0, "a tap waits for the end of the line");
            {
                ScreenNode cam = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
                ScreenNode sh = control("android.widget.ImageButton", "").bounds(40, 800, 60, 840);
                sh.desc = "Take picture";
                cam.add(sh);
                check(DirectCommand.find(ScreenDump.all(cam, "Camera", "com.sec.android.app.camera"), "shutter").size() == 1, "the shutter by its name");
            }
            {
                // REDMAGIC's camera on its 1216x2688 screen: the shutter has no words (25 Dec 2026).
                ScreenNode cam = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 1216, 2688);
                ScreenNode flip = control("android.widget.ImageView", "").bounds(1000, 2248, 1160, 2408), sh = control("android.view.View", "").bounds(508, 2228, 708, 2428);
                flip.desc = "switch camera front";
                cam.add(control("android.view.View", "").bounds(0, 300, 1216, 2000));   // the picture itself
                cam.add(control("android.widget.TextView", "1X").bounds(560, 2060, 660, 2160)).add(flip);
                cam.add(control("android.view.View", "").bounds(60, 2248, 220, 2408));   // the last photo
                ScreenDump none = ScreenDump.all(cam, "Camera", "com.android.camera");
                check(DirectCommand.bareShutter(none, 1216, 2688) == 0, "no button at the shutter's place");
                cam.add(control("android.view.View", "").bounds(588, 2500, 628, 2540)).add(sh);
                ScreenDump d = ScreenDump.all(cam, "Camera", "com.android.camera");
                check(DirectCommand.find(d, "shutter").isEmpty(), "it has no name to find");
                int id = DirectCommand.bareShutter(d, 1216, 2688);
                check(d.node(id) == sh && DirectCommand.bareShutter(d, 1216, 2688) == id, "the largest at the shutter's place " + id);
                Map<String, String> args = new HashMap<>();
                args.put("id", String.valueOf(id));
                PhonePlan p = PhonePlan.plan("tap", args, d);
                check(p.kind == PhonePlan.Kind.DO && p.line.equals("Tapping the shutter"), "pressed without a card: " + p.line + " " + p.reason);
                check(DirectCommand.bareShutter(ScreenDump.all(cam, "Notes", "com.example.notes"), 1216, 2688) == 0, "only in a camera");
                check(DirectCommand.bareShutter(null, 1216, 2688) == 0, "no screen");
                ScreenNode bar = control("android.widget.FrameLayout", "").bounds(0, 2200, 1216, 2600);
                bar.add(control("android.widget.TextView", "PHOTO").bounds(500, 2200, 700, 2220));
                cam.add(bar);
                check(ScreenDump.all(cam, "Camera", "com.android.camera") != null
                        && d.node(DirectCommand.bareShutter(d, 1216, 2688)) == sh, "a bar with words in it is not the shutter");
                sh.desc = "Delete";
                ScreenDump named = ScreenDump.all(cam, "Camera", "com.android.camera");
                check(named.node(DirectCommand.bareShutter(named, 1216, 2688)) != sh, "never one with words");
                sh.desc = "";
                sh.enabled = false;
                check(d.node(DirectCommand.bareShutter(d, 1216, 2688)) != sh, "not while it is off");
                sh.enabled = true;
                sh.visible = false;
                check(d.node(DirectCommand.bareShutter(d, 1216, 2688)) != sh, "not while it is hidden");
                sh.visible = true;
                sh.bounds(708, 2228, 908, 2428);   // 200 off the middle: more than 12%
                check(d.node(DirectCommand.bareShutter(d, 1216, 2688)) != sh, "not beside the middle");
            }
            check(DirectCommand.parse("tap the first result").toString().equals("[tap:#result:1]") && DirectCommand.parse("open the second link").toString().equals("[tap:#result:2]"), "nth result " + DirectCommand.parse("tap the first result"));
            {
                ScreenNode g = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
                ScreenNode q = field("Search");
                q.bounds(0, 0, 100, 40);
                g.add(q);
                g.add(control("android.view.View", "Images").bounds(0, 45, 30, 60));
                g.add(control("android.view.View", "Aman in Tokyo").bounds(0, 70, 100, 90));
                g.add(control("android.view.View", "AMIN No website found").bounds(0, 95, 100, 99));
                g.add(control("android.view.View", "Aman https://www.aman.com Best ramen in Tokyo").bounds(0, 100, 100, 140));
                g.add(control("android.view.View", "Tabelog https://s.tabelog.com Ramen guide for visitors").bounds(0, 200, 100, 240));
                g.add(control("android.view.View", "More results for you").bounds(0, 300, 100, 320));
                ScreenDump gd = ScreenDump.all(g, "Chrome", "com.android.chrome");
                check(gd.node(DirectCommand.find(gd, "#result:1").get(0)).shown.contains("aman.com"), "first result is the first with an address");
                check(gd.node(DirectCommand.find(gd, "#result:2").get(0)).shown.contains("tabelog"), "second result");
                for (String odd : new String[]{"#result:x", "#result:", "#result:99999999999", "#result:0"}) check(DirectCommand.find(gd, odd).isEmpty(), odd);
                check(DirectCommand.find(gd, "#result:3").isEmpty(), "no third");
            }
        }
        for (String model : new String[] {"", "What is my battery doing to my phone?", "what is the meaning of life?",
                "multiply my savings by two", "turn on the TV", "turn on the radio", "open a restaurant near me", "swipe", "open it",
                "Tell me about the history of Paris", "tap it", "backpacks",
                "can you open Settings?", "open my last photo", "send Anna a message", "pay the bill", "typewriters are old",
                "scroll to the comments"}) is(model, "[]");

        for (String s : new String[] {"stop", "Stop!", "no stop it", "hey stop please", "cancel that", "don't do it", "wait"})
            check(DirectCommand.hasStop(s), "stops: " + s);
        for (String s : new String[] {"", "tap Battery", "the bus stopped here", "unstoppable"}) check(!DirectCommand.hasStop(s), "goes on: " + s);
        check(DirectCommand.endsListening("Stop.") && DirectCommand.endsListening("that's all") && DirectCommand.endsListening("OK thanks"), "ends listening");
        check(!DirectCommand.endsListening("stop the music") && !DirectCommand.endsListening("tap stop"), "not an ending");

        ScreenNode root = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
        ScreenNode battery = control("android.widget.LinearLayout", "");
        battery.add(new ScreenNode("android.widget.TextView", "Battery").bounds(0, 0, 90, 20));
        battery.add(new ScreenNode("android.widget.TextView", "85%").bounds(0, 20, 90, 40));
        root.add(battery).add(control("android.widget.Button", "Battery Saver")).add(control("android.widget.Button", "Send"));
        root.add(control("android.widget.Button", "Edit")).add(control("android.widget.Button", "Edit"));
        ScreenNode icon = control("android.widget.ImageButton", "");
        icon.viewId = "action_search";
        root.add(icon);
        ScreenNode off = control("android.widget.Button", "Next");
        off.enabled = false;
        root.add(off);
        ScreenDump d = ScreenDump.all(root, "Settings", "com.example.app");
        check(DirectCommand.find(d, "battery").toString().equals("[1]"), "the exact one, not Battery Saver: " + DirectCommand.find(d, "battery"));
        check(DirectCommand.find(d, "battery saver").toString().equals("[2]"), "battery saver");
        check(DirectCommand.find(d, "saver").toString().equals("[2]"), "a word inside");
        check(DirectCommand.find(d, "edit").size() == 2, "two of them are not guessed between");
        check(DirectCommand.find(d, "search").toString().equals("[6]"), "an icon by its id");
        check(DirectCommand.find(d, "next").isEmpty() && DirectCommand.find(d, "paris").isEmpty(), "not there");

        // A direct command is asked about like any other.
        Map<String, String> send = new HashMap<>();
        send.put("id", String.valueOf(DirectCommand.find(d, "send").get(0)));
        check(PhonePlan.plan("tap", send, d).kind == PhonePlan.Kind.CONFIRM, "Send asks");
        send.put("id", "1");
        check(PhonePlan.plan("tap", send, d).kind == PhonePlan.Kind.DO, "Battery does not");

        check(DirectCommand.field(d) == 0, "no text field");
        ScreenNode name = field("Name"), secret = field("Password");
        root.add(name);
        check(DirectCommand.field(ScreenDump.all(root, "", "x.y")) == 8, "the only field");
        root.add(secret);
        check(DirectCommand.field(ScreenDump.all(root, "", "x.y")) == 0, "two fields, no cursor");
        secret.focused = secret.password = true;
        ScreenDump two = ScreenDump.all(root, "", "x.y");
        Map<String, String> typed = new HashMap<>();
        typed.put("id", String.valueOf(DirectCommand.field(two)));
        typed.put("text", "hunter2");
        check(DirectCommand.field(two) == 9 && PhonePlan.plan("type", typed, two).kind == PhonePlan.Kind.REFUSE, "never into a password field");

        ScreenNode lots = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 100, 900);
        for (int i = 0; i < 200; i++) lots.add(control("android.widget.Button", "Row number " + i));
        check(ScreenDump.render(lots, "", "x.y").cut && !ScreenDump.all(lots, "", "x.y").cut, "the model's screen is cut, the user's is not");
        check(DirectCommand.find(ScreenDump.all(lots, "", "x.y"), "row number 150").size() == 1, "far down");
        check(DirectCommand.settleMs("scroll down") == 300 && DirectCommand.settleMs("go back") == 300, "nothing can follow");
        check(DirectCommand.settleMs("open settings") == 600 && DirectCommand.settleMs("open settings and tap battery") == 0, "a name may go on; a tap waits for the line's end");
        for (String s : new String[]{"open settings and tab battery", "open settings tap battery", "Open settings in tap battery",
                "open settings and top battery"}) {
            check(DirectCommand.misheard(s).toString().matches("\\[open_app:settings, tap:battery\\]"), s + ": " + DirectCommand.misheard(s));
        }
        check(DirectCommand.misheard("open settings tab wifi and tab battery").toString().equals("[open_app:settings, tap:wifi, tap:battery]"), "two tabs");
        check(DirectCommand.misheard("open Settings").isEmpty() && DirectCommand.misheard("open Tab Player").isEmpty()
                && DirectCommand.misheard("what is the top story").isEmpty() && DirectCommand.misheard(null).isEmpty(), "nothing misheard");
        is("open chrome and go to google.com", "[open_app:chrome, open_url:https://google.com]");
        is("open chrome with localfrontier.app", "[open_app:chrome, open_url:https://localfrontier.app]");
        is("Open Chrome with local frontier dot app.", "[open_app:Chrome, open_url:https://localfrontier.app]");
        is("open chrome with local frontier.app", "[open_app:chrome, open_url:https://localfrontier.app]");
        is("open chrome with local frontier app", "[open_app:chrome, open_url:https://localfrontier.app]");
        is("Open Chrome and go to local Frontier.app", "[open_app:Chrome, open_url:https://localfrontier.app]");
        is("Open Chrome and go to local Frontier.app.", "[open_app:Chrome, open_url:https://localfrontier.app]");
        is("Open Chrome, and go to local frontier dot app.", "[open_app:Chrome, open_url:https://localfrontier.app]");
        is("go to local Frontier.app", "[open_url:https://localfrontier.app]");
        is("Open Chrome with localfrontier.app, please.", "[open_app:Chrome, open_url:https://localfrontier.app]");
        is("open chrome with localfrontier.app please", "[open_app:chrome, open_url:https://localfrontier.app]");
        is("open localfrontier.app in chrome please", "[open_app:chrome, open_url:https://localfrontier.app]");
        is("Open Chrome and go to localfrontier.app, please.", "[open_app:Chrome, open_url:https://localfrontier.app]");
        is("show index.html in the browser", "[]");
        is("show me README.md in Chrome", "[]");
        is("show me console.log in Chrome", "[]");
        is("open localfrontier.app in Chrome and type Hello there!", "[open_app:Chrome, open_url:https://localfrontier.app, type:Hello there!]");
        is("open Chrome with localfrontier.app and type Hello there!", "[open_app:Chrome, open_url:https://localfrontier.app, type:Hello there!]");
        check(DirectCommand.moreMs("open chrome on") == 2000 && DirectCommand.moreMs("open chrome showing") == 2000 && DirectCommand.moreMs("open chrome and show") == 2000
                && DirectCommand.moreMs("open chrome") == 0, "the address is still to come");
        check(DirectCommand.settleMs("open chrome with news dot ycombinator") == 0 && DirectCommand.settleMs("open chrome with bbc dot co") == 0
                && DirectCommand.settleMs("open chrome with localfrontier.app") == 600, "half an address waits for the end of the line");
        is("open chrome at localfrontier.app", "[open_app:chrome, open_url:https://localfrontier.app]");
        is("open chrome on localfrontier.app", "[open_app:chrome, open_url:https://localfrontier.app]");
        is("open chrome to localfrontier.app", "[open_app:chrome, open_url:https://localfrontier.app]");
        is("open localfrontier.app in chrome", "[open_app:chrome, open_url:https://localfrontier.app]");
        is("open local frontier dot app in chrome", "[open_app:chrome, open_url:https://localfrontier.app]");
        is("open chrome with localfrontier.app and scroll down", "[open_app:chrome, open_url:https://localfrontier.app, scroll:down]");
        is("open chrome with", "[]");
        is("open firefox with news.ycombinator.com", "[open_app:firefox, open_url:https://news.ycombinator.com]");
        is("go to local frontier dot app", "[open_url:https://localfrontier.app]");
        is("open local frontier", "[open_app:local frontier]");
        is("open local frontier app", "[open_app:local frontier]");
        is("open chrome", "[open_app:chrome]");
        is("open edge", "[open_app:edge]");
        is("Go to Google.com.", "[open_url:https://google.com]");
        is("open google dot com", "[open_url:https://google.com]");
        is("go to en.wikipedia.org/wiki/Helsinki and scroll down", "[open_url:https://en.wikipedia.org/wiki/Helsinki, scroll:down]");
        is("go to javascript:alert(1)", "[]");
        is("go to google.com?q=my secret", "[]");
        is("go to the shop", "[]");
        is("go to google", "[open_app:google]");
        is("go to next page", "[]");
        is("search for localfrontier", "[search:localfrontier]");
        is("Search for LocalFrontier.", "[search:LocalFrontier]");
        is("look up cats and dogs, then scroll down", "[search:cats and dogs, then scroll down]");
        is("open chrome and search for local ai", "[open_app:chrome, search:local ai]");
        is("go to google and search for localfrontier", "[open_app:google, search:localfrontier]");
        is("search the web for rain in berlin", "[web_search:rain in berlin]");
        is("search google for localfrontier", "[web_search:localfrontier]");
        is("google localfrontier", "[web_search:localfrontier]");
        is("search for localfrontier on google please", "[web_search:localfrontier]");
        is("search for it", "[]");
        is("search", "[]");
        is("search in my notes for milk", "[]");
        is("can you search for localfrontier?", "[]");
        check(!PhonePlan.isTool("search") && !PhonePlan.isTool("web_search"), "the model cannot send a search off the phone");
        check(DirectCommand.settleMs("search for local") == 0, "a search waits for the end of the line");
        check(DirectCommand.settleMs("go to google") == 1000, "dot com may follow");
        check(!DirectCommand.parse("search the web for rain").get(0).fromChat(), "in the chat a search stays a question");
        check(!PhonePlan.isTool("open_url"), "the model cannot open addresses");
        check(DirectCommand.misheard("open settings and tap battery").isEmpty(), "heard right");
        java.util.List<String> g = java.util.Arrays.asList("open settings and tab battery", "open settings and tap battery", "open settings");
        check(DirectCommand.pick(g).equals("open settings and tap battery"), "next guess: " + DirectCommand.pick(g));
        check(DirectCommand.pick(java.util.Arrays.asList("what is open", "open settings")).equals("what is open"), "a question stays");
        check(DirectCommand.pick(java.util.Arrays.asList("open settings and tab battery")).equals("open settings and tab battery"), "only guess");
        check(DirectCommand.pick(java.util.Arrays.asList("scroll town", "scroll down")).equals("scroll down"), "scroll");
        check(DirectCommand.pick(null).isEmpty(), "no guesses");
        check(DirectCommand.settleMs("open settings and tab") == 0, "waits for what to tab");
        check(DirectCommand.settleMs("open settings and") == 0 && DirectCommand.settleMs("open settings and tap") == 0
                && DirectCommand.settleMs("open settings and scroll") == 600 && DirectCommand.settleMs("Tap the") == 0, "half a line");
        check(DirectCommand.settleMs("type hello") == 0 && DirectCommand.settleMs("tap search and type blue") == 0, "typing waits for the end");
        check(DirectCommand.settleMs("what is the weather") == 0 && DirectCommand.settleMs("open") == 0 && DirectCommand.settleMs("") == 0, "no command");
        is("set a timer for 5 minutes", "[quick:timer:300]");
        is("stop the timer", "[quick:timer:stop]");
        is("turn off the timer", "[quick:timer:stop]");
        is("go back to the previous app", "[quick:show:last app]");
        is("switch back to the last app", "[quick:show:last app]");
        is("previous app", "[quick:show:last app]");
        is("switch apps", "[quick:show:recents]");
        is("Set a timer for one hour and thirty minutes.", "[quick:timer:5400]");
        is("start a 10 minute timer", "[quick:timer:600]");
        is("set a twenty five minute timer please", "[quick:timer:1500]");
        is("set a timer for half an hour", "[quick:timer:1800]");
        is("set a timer for 90 seconds", "[quick:timer:90]");
        is("set an alarm for 7", "[quick:alarm:07:00]");
        is("set an alarm for 7:30 p.m.", "[quick:alarm:19:30]");
        is("wake me up at six thirty", "[]");
        is("wake me at seven am", "[quick:alarm:07:00]");
        is("set an alarm for 12 am", "[quick:alarm:00:00]");
        is("set an alarm for noon", "[quick:alarm:12:00]");
        is("set an alarm for 25:00", "[]");
        is("set an alarm for 7 tomorrow", "[]");
        is("set a timer for dinner", "[]");
        is("set a timer", "[]");
        is("turn on the flashlight", "[quick:torch:on]");
        is("turn the torch off", "[quick:torch:off]");
        is("volume up", "[quick:volume:up]");
        is("mute the sound", "[quick:volume:mute]");
        is("show my notifications", "[quick:show:notifications]");
        is("take a screenshot", "[quick:screenshot]");
        is("take a photo", "[open_app:camera, tap:shutter]");
        for (String s : new String[] {"Take a photo.", "take photo", "take the photo", "Can you take a photo?", "could you please take a picture",
                "take a picture now", "take a photo with the camera", "take a photo of this", "take a photo of the Christmas tree",
                "take a new photo", "take one photo", "take another picture", "okay, take a photo please", "I want you to take a photo",
                "snap a photo", "take a quick pic for me", "Ota kuva", "ota valokuva", "ota kuva tästä", "Voitko ottaa kuvan?",
                "voisitko ottaa valokuvan", "Mach ein Foto", "mach bitte ein Foto", "Kannst du ein Foto machen?",
                "take a photo of the cat on the sofa", "take a picture of me in front of the house", "take a photo of us next to the tree",
                "let\u2019s take a photo", "I\u2019d like you to take a photo", "take a photo of this now please", "can you take a picture of my dog for me?",
                "ota kuva koirasta", "Voitko ottaa kuvan koirastani?", "otatko kuvan?", "ota siitä kuva", "OTA KUVA TÄSTÄ", "ota kuva mustasta kissasta nyt",
                "mach ein Foto von meinem Hund", "kannst du ein Foto von meinem Hund machen?", "Können Sie ein Foto machen?", "machst du ein Foto?",
                "nimm ein Foto auf", "take a photo of the dog at the door", "take a photo of me with my dog", "take a photo of me and my dog",
                "take a photo of mom and dad", "I need you to take a photo", "take a photo again", "take a picture of the post office",
                "ota kuva mun koirasta", "ota kuva meidän koirasta", "ota koirasta kuva", "ota musta kuva", "voitko sä ottaa kuvan",
                "ota kuva kissasta sohvalla", "mach ein Foto vom Hund", "mach ein Foto davon", "kannst du mir ein Foto machen",
                "mach schnell ein Foto", "mach ein Foto von dem Hund und der Katze"}) {
            is(s, "[open_app:camera, tap:shutter]");
        }
        is("open the camera and take a picture", "[open_app:camera, tap:shutter]");
        for (String s : new String[] {"take a selfie", "Can you take a selfie?", "take a photo with the front camera", "I want to take a photo",
                "ota selfie", "mach ein Selfie"}) {
            is(s, "[open_app:camera]");
        }
        is("open the camera and take a selfie", "[open_app:camera]");
        long began = System.nanoTime();
        for (String s : new String[] {"take a photo of " + new String(new char[180]).replace('\0', 'a') + " ,b",
                "take a photo of" + new String(new char[45]).replace("\0", " a") + " ,b", "please please please please please please please take a",
                "ota kuva" + new String(new char[25]).replace("\0", " asta") + ",", "mach ein foto von" + new String(new char[45]).replace("\0", " a") + "?x"}) {
            is(s, "[]");
        }
        check(System.nanoTime() - began < 500_000_000L, "a long line is read at once");
        is("take a photo and go home", "[open_app:camera, tap:shutter, home]");
        for (String s : new String[] {"don't take a photo", "did you take a photo?", "can I take a photo?", "how do I take a photo of the moon?",
                "take a photo and send it to Margit", "take the picture from my gallery", "take a photo of him to Margit", "take photo editing lessons",
                "take a picture of it and post it", "älä ota kuvaa", "take the picture down", "what is the best way to take a photo",
                "take a photo of me with instagram", "take a photo of me using snapchat", "take a photo of me tomorrow morning", "take a picture of me later",
                "take a photo of me every hour", "take a photo of that but not now", "take a photo of my screen", "take a photo of the screen",
                "take a photo of me in ten minutes", "take a photo of this for my story", "ota kuva näytöstä", "ota kuva galleriasta", "ota kuva huomenna",
                "ota kuva koirasta ja lähetä se", "mach ein Bild", "mach ein Foto von mir und schick es", "mach ein Foto vom Bildschirm",
                "take a photo of me at 5 pm", "take a photo of me at five", "take a photo of me on Friday", "take a photo of me next week",
                "take a photo of me in a moment", "take a photo of me soon", "take a photo of me once I'm ready", "take a photo of me while I jump",
                "take a photo of me if I smile", "take a photo of this website", "take a photo of our chat", "take a photo of me with my phone",
                "take a photo of me and send it", "mach ein Foto von mir in fünf Minuten", "mach ein Foto von mir heute Abend",
                "ota kuva huomisesta", "ota kuva videosta", "ota kuva illalla", "ota kuva sivusta",
                "take a photo of " + new String(new char[170]).replace('\0', 'a') + " ,b"}) {
            is(s, "[]");
        }
        is("open my email", "[open_app:email]");
        is("open the calendar", "[open_app:calendar]");
        is("open my last photo", "[]");
        is("open a browser", "[open_app:browser]");
        is("turn on the lights", "[]");
        ScreenNode row = control("android.widget.LinearLayout", "Dark theme").bounds(0, 0, 1080, 200), toggle = control("android.widget.Switch", "").bounds(900, 40, 1040, 160);
        toggle.desc = "Dark theme";
        toggle.checkable = true;
        ScreenNode page = new ScreenNode("android.widget.FrameLayout", "").bounds(0, 0, 1080, 2400);
        page.add(row);
        row.add(toggle);
        check(DirectCommand.find(ScreenDump.all(page, "Settings", "com.android.settings"), "dark theme").toString().equals("[1]"), "the row, not its switch");
        is("open Settings and tap Network and internet", "[open_app:Settings, tap:Network and internet]");
        is("open Settings, tap Network and internet, and tap Internet", "[open_app:Settings, tap:Network and internet, tap:Internet]");
        is("open Settings and tap Battery and tell me what it says", "[]");
        is("timer for the history of France", "[]");
        is("go home and set a timer for 3 minutes", "[home, quick:timer:180]");
        check(DirectCommand.settleMs("set an alarm for 7") == 0 && DirectCommand.settleMs("set a timer for 5 minutes") == 0, "30 pm may follow");
        check(DirectCommand.settleMs("turn on the flashlight") == 600, "a plain step");
        check(!PhonePlan.isTool("quick"), "the model cannot use the quick steps");
        check(QuickAction.shown("timer:5400").equals("Timer set for 1 h 30 min"), QuickAction.shown("timer:5400"));
        is("What time is it?", "[quick:read:time]");
        is("what's the time", "[quick:read:time]");
        is("current time", "[quick:read:time]");
        is("What's today's date?", "[quick:read:date]");
        is("what day is it today?", "[quick:read:date]");
        is("what is the date", "[quick:read:date]");
        is("What time is the meeting?", "[]");
        check(DirectCommand.looksLikeRequest("start the new story and create mode"), "markus's line goes to the model");
        check(DirectCommand.looksLikeRequest("Can you pick the pen and draw a cat") && DirectCommand.looksLikeRequest("now post it to my story")
                && DirectCommand.looksLikeRequest("download that picture"), "requests");
        check(!DirectCommand.looksLikeRequest("he said it's late") && !DirectCommand.looksLikeRequest("yes")
                && !DirectCommand.looksLikeRequest("that is a nice cat") && !DirectCommand.looksLikeRequest("start"), "talk waits for the tap");
        // a tester's pizza story, 28 Dec 2026.
        is("take a screenshot", "[quick:screenshot]");
        is("take a screenshot of this", "[quick:screenshot]");
        is("post a story of the screenshot", "[story:post screenshot]");
        is("Post a story of the screenshot.", "[story:post screenshot]");
        is("make a story of the screenshot", "[story:screenshot]");
        is("add the screenshot to my Instagram story", "[story:screenshot]");
        is("open Instagram and add the screenshot to my story", "[open_app:Instagram, story:screenshot]");
        is("add the screenshot to my story and type hello, is it good", "[story:screenshot, type:hello, is it good]");
        is("post the screenshot to my story and type hello", "[story:screenshot, type:hello]");
        is("post it", "[story:post]");
        is("post it to my story", "[story:post]");
        is("post it to Bob", "[]");
        is("post a story about my dog", "[]");
        is("type My local phone agent found this recipe, is it good?", "[type:My local phone agent found this recipe, is it good?]");
        is("type is it good question mark", "[type:is it good?]");
        is("Can you type this?", "[]");
        for (String y : new String[] {"do it", "Do it.", "yes", "Yes, do it!", "post it", "ok post it", "yes please"}) check(DirectCommand.answer(y, null) == 1, y);
        for (String n : new String[] {"don't", "Don\u2019t.", "no", "No, don't do it", "do not post it", "cancel"}) check(DirectCommand.answer(n, null) == -1, n);
        for (String o : new String[] {"", "do it later", "yes I made the dough", "I don't know", "did it", "no way that works"}) check(DirectCommand.answer(o, null) == 0, o);
        check(DirectCommand.answer("do it", java.util.Arrays.asList("do it", "don't")) == 0, "unsure is no yes");
        for (String p : new String[] {"tap on the first image", "open a pic", "open image", "tap a picture", "click on the first photo", "Open the picture.", "tap the first pizza"})
            is(p, p.endsWith("pizza") ? "[tap:first pizza]" : "[tap:#picture:1]");
        for (String l : new String[] {"open a link", "open the first link", "click on the first link", "open the first recipe", "open link", "open the recipe", "tap a link"}) is(l, "[tap:#result:1]");
        is("tap the second picture", "[tap:#picture:2]");
        is("open photos", "[open_app:photos]");
        is("tap the photo", "[tap:photo]");
        ScreenNode results = new ScreenNode("android.view.View", ""), card = new ScreenNode("android.view.View", ""), title = new ScreenNode("android.view.View", ""), words = new ScreenNode("android.widget.TextView", "Pizza Dough");
        card.desc = title.desc = "Pizza Dough"; card.clickable = title.clickable = true;
        card.left = 500; card.top = 400; card.right = 1200; card.bottom = 800; title.left = 500; title.top = 820; title.right = 1200; title.bottom = 1100;
        title.children.add(words); results.children.add(title); results.children.add(card);
        for (String l : new String[] {"#picture:1", "picture"}) {
            ScreenDump pd = ScreenDump.all(results, "Chrome", "com.android.chrome");
            check(DirectCommand.find(pd, l).size() == 1 && pd.node(DirectCommand.find(pd, l).get(0)) == card, "the picture, not its title: " + l);
        }
        check(DirectCommand.spot("#picture:1", card)[0] == 850 && DirectCommand.spot("#picture:1", card)[1] == 600, "a picture's middle");
        ScreenNode hit = new ScreenNode("android.view.View", ""), link = new ScreenNode("android.view.View", "The Best Pizza Dough Recipe");
        hit.desc = "Sugar Spun Run https://sugarspunrun.com"; hit.clickable = link.clickable = true; hit.children.add(link);
        hit.left = 0; hit.top = 990; hit.right = 2504; hit.bottom = 1281; link.left = 48; link.top = 1179; link.right = 2457; link.bottom = 1266;
        check(java.util.Arrays.equals(DirectCommand.spot("#result:1", hit), new int[] {208, 1222}), "a result's title");
        check(DirectCommand.spot("Battery", hit) == null, "other taps stay as they are");
        for (String m : new String[] {"show more", "Show more.", "tap on show more", "tap show more", "show more please"}) is(m, "[tap:show more]");
        is("read more", "[tap:read more]");
        for (String m : new String[] {"search Chrome for a pizza dough recipe", "Search in Chrome for a pizza dough recipe.", "please search chrome for a pizza dough recipe"})
            if (!DirectCommand.parse(m).toString().equals(DirectCommand.parse("open chrome and search for a pizza dough recipe").toString().replace("open_app:chrome", m.contains("Chrome") ? "open_app:Chrome" : "open_app:chrome")))
                throw new AssertionError(m + " -> " + DirectCommand.parse(m));
        is("show more about pizza", "[]");
        System.out.println("DirectCommandTest: " + checks + " checks passed");
    }
}
