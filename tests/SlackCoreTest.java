package com.thinkoff.tensorfold;

import org.json.JSONObject;
import org.json.JSONArray;

public class SlackCoreTest {
    static int n;
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("Slack test " + (n+1));
        n++;
    }
    interface Action { void call() throws Exception; }
    static void rejected(Action a) {
        try { a.call(); throw new AssertionError("Unexpected success"); }
        catch (Exception expected) { n++; }
    }
    public static void main(String[] args) throws Exception {
        String verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        String auth = SlackCore.authorize("123.456","ok",verifier,true);
        check(auth.startsWith("https://slack.com/oauth/v2/authorize?"));
        check(auth.contains("code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"));
        check(auth.contains("user_scope=search%3Aread.public") && auth.contains("&scope=&"));
        check(!auth.contains("client_secret") && !auth.contains(verifier));
        check(SlackCore.random().length()==43);
        // Sending: the scope, the channel forms, the text limit, the request body.
        check(auth.contains("chat%3Awrite") && !auth.contains("chat%3Awrite.public"));
        check("#team".equals(SlackCore.channel("#Team")) && "#launch-2027".equals(SlackCore.channel(" launch-2027 ")));
        check("C0123ABCD".equals(SlackCore.channel("C0123ABCD")));
        for (String team : new String[] {"my team", "our team", "The team", "#team."}) check("#team".equals(SlackCore.channel(team)));
        check(SlackCore.channel("")==null && SlackCore.channel(null)==null && SlackCore.channel("#team; drop")==null
                && SlackCore.channel("the whole team")==null);
        check(SlackCore.sendText("  \n ")==null && "hi".equals(SlackCore.sendText(" hi ")));
        check(SlackCore.sendText(new String(new char[5000]).replace('\0','a')).length()==3000);
        check("{\"channel\":\"#team\",\"text\":\"hi\"}".equals(SlackCore.sendBody("#team","hi").toString()));
        check(SlackCore.handles("slack_send"));
        rejected(() -> SlackCore.authorize("","ok",verifier,true));
        check("a+b".equals(SlackCore.code("localfrontier://slack?code=a%2Bb&state=ok","ok")));
        for (String bad : new String[]{"localfrontier://other?code=a&state=ok","localfrontier://slack/path?code=a&state=ok",
                "localfrontier://slack?code=a&state=x","localfrontier://slack?code=a&state=ok&state=ok",
                "localfrontier://slack?error=denied&state=ok","https://slack?code=a&state=ok"})
            check(SlackCore.code(bad,"ok")==null);
        JSONObject user = new JSONObject().put("access_token","test").put("refresh_token","next")
                .put("expires_in",43200).put("token_type","user");
        JSONObject nested = new JSONObject().put("ok",true).put("authed_user",user);
        check(SlackCore.session(nested,false,"123.456",5).getLong("expires")==43200005L);
        user.put("ok",true);
        check(SlackCore.session(user,true,"123.456",0).getString("refresh").equals("next"));
        rejected(() -> SlackCore.session(user,false,"123.456",0));
        rejected(() -> SlackCore.session(user.put("token_type","bot"),true,"123.456",0));
        rejected(() -> SlackCore.searchBody("  "));
        String q = "😄".repeat(220);
        check(SlackCore.searchBody(q).getString("query").length()==400);
        check(SlackCore.searchBody(q).getInt("limit")==5);
        JSONObject row = new JSONObject().put("content",q+"tail")
                .put("context_messages",new JSONObject().put("before",new JSONArray().put(new JSONObject().put("content","before"))));
        JSONArray messages = new JSONArray();
        for (int i=0;i<8;i++) messages.put(row);
        SlackCore.Hits hits = new SlackCore.Hits(new JSONObject().put("ok",true).put("results",
                new JSONObject().put("messages",messages)),0);
        check(!hits.summary.contains("tail"));
        check(hits.summary.split("id=").length==6);
        String id = hits.summary.split("id=")[1].substring(0,8);
        check(hits.read(id,1).contains("tail") && hits.read(id,1).contains("before"));
        check(hits.read(id,300001)==null && hits.read("unknown",1)==null);
        check(SlackCore.handles("slack_read") && !SlackCore.handles("slack_post"));
        check("access_denied".equals(SlackCore.refusal("localfrontier://slack?error=access_denied&state=ok")));
        check("invalid_team_for_non_distributed_app".equals(SlackCore.refusal("localfrontier://slack?error=invalid_team_for_non_distributed_app&state=ok")));
        check(SlackCore.refusal("localfrontier://slack?code=a&state=ok")==null);
        check(SlackCore.refusal("localfrontier://slack?error=%3Cscript%3E&state=ok")==null);
        check(SlackCore.refusalMessage("invalid_team_for_non_distributed_app").contains("LocalFrontier workspace"));
        check(SlackCore.refusalMessage("odd_reason").equals("Slack refused the sign-in (odd_reason)."));
        check(SlackCore.isStale("localfrontier://slack?code=a&state=old","new"));
        check(!SlackCore.isStale("localfrontier://slack?code=a&state=new","new"));
        check("a".equals(SlackCore.code("localfrontier://slack/?code=a&state=ok","ok")));
        check(SlackCore.shape("localfrontier://slack/?code=SECRET&state=ALSO#x").equals("localfrontier://slack path=\"/\" params=[code,state] fragment=yes"));
        check(SlackCore.sendProblem(false,"Slack could not be reached. Try again.").equals("Not sent to Slack: Slack could not be reached. Try again."));
        String unclear = SlackCore.sendProblem(true,"Slack could not be reached. Try again.");
        check(unclear.contains("may have been sent") && !unclear.contains("Not sent") && !unclear.contains("ry again"));
        // A build without Slack's search: sending only, in the sign-in, the model's tools and every text.
        String send = SlackCore.authorize("123.456","ok",verifier,false);
        check(send.contains("&user_scope=chat%3Awrite&scope=&") && !send.contains("search"));
        check(SlackCore.scopes(true).equals("search:read.public,search:read.private,search:read.im,search:read.mpim,chat:write"));
        check(SlackCore.scopes(false).equals("chat:write"));
        check(SlackCore.tools(true).contains("\nslack_search: ") && SlackCore.tools(true).contains("\nslack_read: ") && SlackCore.tools(true).contains("\nslack_send: "));
        check(SlackCore.tools(false).startsWith("\nslack_send: ") && !SlackCore.tools(false).contains("slack_search") && !SlackCore.tools(false).contains("slack_read"));
        check(SlackCore.row(true).startsWith("Search messages") && !SlackCore.row(false).toLowerCase().contains("search"));
        check(SlackCore.about(true).startsWith("Find Slack messages") && SlackCore.about(false).startsWith("Send Slack messages")
                && SlackCore.about(false).contains("cannot search or read") && !SlackCore.about(false).contains("Find"));
        for (boolean search : new boolean[]{true,false}) check(SlackCore.about(search).contains("only when you tap Send"));
        String nudge = "a search tool (gmail_search, slack_search, calendar_events); slack_send";
        check(SlackCore.nudge(nudge,true).equals(nudge) && SlackCore.nudge(nudge,false).equals("a search tool (gmail_search, calendar_events); slack_send"));
        java.time.LocalDate today = java.time.LocalDate.of(2026, 12, 29);
        String[][] days = {   // the model's text, the user's request, what goes on the card
            {"I'm flying to China on Thursday 12 March 2027 at 10:40.", "Tell my team on Slack when I fly", "I'm flying to China on Friday 12 March 2027 at 10:40."},
            {"Flight LF718, Friday, 12 March 2027.", "tell my team", "Flight LF718, Friday, 12 March 2027."},
            {"Thu, March 12th, 2027 and Mon 15 March", "tell my team", "Fri, March 12th, 2027 and Mon 15 March"},
            {"On Sunday the 1st of January", "tell my team", "On Friday the 1st of January"},
            {"It was Monday 1 December.", "tell my team", "It was Tuesday 1 December."},
            {"See you Thursday 12 March.", "Tell my team I fly on Thursday 12 March", "See you Thursday 12 March."},
            {"Monday 31 June 2027, Monday 29 February", "tell my team", "Monday 31 June 2027, Monday 29 February"},
            {"Monday at 10, then 12 March. Sunday may be fine.", "tell my team", "Monday at 10, then 12 March. Sunday may be fine."},
            {"Costs $5 on Thursday 12 March 2027 \\o/", "tell my team", "Costs $5 on Friday 12 March 2027 \\o/"},
        };
        for (String[] d : days) {
            String got = SlackCore.rightWeekdays(d[0], d[1], today);
            if (!d[2].equals(got)) System.out.println("got: " + got + "\nnot: " + d[2]);
            check(d[2].equals(got));
        }
        check(SlackCore.rightWeekdays(null, "x", today) == null);
        System.out.println("SlackCoreTest: "+n+" checks passed");
    }
}
