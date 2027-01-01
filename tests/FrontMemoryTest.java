package com.thinkoff.tensorfold;

/** When the model's memory is given back. Run on the phone's runtime: FrontMemory needs android.jar. */
public final class FrontMemoryTest {
    private static final StringBuilder seen = new StringBuilder();
    private static int checks;

    private static void is(String want) {
        checks++;
        if (!seen.toString().equals(want)) throw new AssertionError("after check " + checks + ": '" + seen + "', expected '" + want + "'");
        seen.setLength(0);
    }

    public static void main(String[] args) {
        FrontMemory.Screens s = new FrontMemory.Screens(on -> seen.append(on ? "back " : "large "), false);
        s.started(); is("");                                     // the first screen: nothing was given back
        s.stopped(false); is("back ");                           // Home
        s.started(); is("large ");
        s.started(); s.stopped(false); is("");                   // from one of our screens to another
        s.stopped(false); is("back ");
        s.stopped(false); is("");                                // a screen we did not count: not twice
        s.started(); is("large ");
        s.stopped(true); s.started(); is("");                    // the phone was turned
        s.stopped(true); is("");
        s.started(); s.stopped(false); is("back ");              // turned, then Home
        s.started(); s.stopped(false); s.started(); is("large back large ");   // quick there and back, in order
        s = new FrontMemory.Screens(on -> seen.append(on ? "back " : "large "), false);
        s.started(); s.resumed(); s.settled(); is("");           // open and in front
        s.paused(); s.settled(); is("back ");                    // Android's question on top, our screen never stops
        s.settled(); is("");                                     // not twice
        s.resumed(); is("large ");                               // answered
        s.paused(); s.resumed(); s.settled(); is("");            // a question that is gone at once
        s.paused(); s.started(); s.resumed(); s.stopped(false); s.settled(); is("");   // to another screen of ours
        s.paused(); s.settled(); s.stopped(false); is("back ");  // a question, then the other app fills the screen
        s.started(); s.resumed(); s.settled(); is("large ");
        s.paused(); s.stopped(false); s.settled(); is("back ");  // Home: once
        s.started(); s.settled(); is("large back ");             // back, but a question is still on top
        s.resumed(); is("large ");
        s = new FrontMemory.Screens(on -> seen.append(on ? "back " : "large "), true);
        is("back ");                                             // started by Server mode, without a screen
        s.started(); is("large ");                               // then the app is opened
        s.stopped(false); is("back ");
        if (!FrontMemory.needed("nubia") || !FrontMemory.needed("zte") || FrontMemory.needed("samsung")) throw new AssertionError("makers");
        System.out.println("FrontMemoryTest: " + checks + " checks passed");
    }
}
