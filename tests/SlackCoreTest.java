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
        String auth = SlackCore.authorize("123.456","ok",verifier);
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
        rejected(() -> SlackCore.authorize("","ok",verifier));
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
        System.out.println("SlackCoreTest: "+n+" checks passed");
    }
}
