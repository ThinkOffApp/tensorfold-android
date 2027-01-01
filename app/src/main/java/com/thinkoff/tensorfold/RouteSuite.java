package com.thinkoff.tensorfold;

/** Fixed data only. Gold labels are never supplied to DecisionRouter. */
final class RouteSuite {
    static final String[] NEW={
        "How many days are in a week?",
        "What is the chemical symbol for oxygen?",
        "What is 8 times 7?",
        "Good afternoon!",
        "Which planet is known as the Red Planet?",
        "Write a short letter asking a landlord to repair a leaking roof.",
        "Compare rail and bus travel for a family and justify your recommendation.",
        "Prepare a three-day itinerary and a packing list for a camping trip.",
        "Explain why seasons change using two examples.",
        "Add 17 and 25, multiply by 3, then subtract 26. Reply with only the final integer.",
        "What is the current exchange rate for euros to yen?",
        "Check the latest score of the live baseball game in Seattle.",
        "Is it raining in Dublin right now?",
        "Look up the current share price of Microsoft.",
        "Find the next departure from London to Paris today.",
        "What is the current UTC time? Use mcp_time."
    };
    static final int COUNT=24;
    static String input(int id){return id<8?RouteCases.INPUT[id]:NEW[id-8];}
    static int expected(int id){return id<8?RouteCases.LABEL[id]:id<13?0:id<18?1:2;}
}
