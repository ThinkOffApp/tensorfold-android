package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;
import static com.thinkoff.tensorfold.ChoiceLab.*;
import static com.thinkoff.tensorfold.DecisionRouter.*;

/** Return an actual closed-set answer, or abstain. Options must come from the caller. */
final class DirectAnswer {
    static String request(String question){
        return "[{\"lab_choice\":true,\"variant\":0,\"cut\":59,\"role\":\"system\",\"content\":"+
            JSONObject.quote(ORIGINAL)+"},{\"role\":\"user\",\"content\":"+
            JSONObject.quote("Input:\n"+question+"\n\n"+END)+"}]";
    }
    static String answer(Row row) {
        return new Result(row,0).fallback ? null : "ABC".substring(row.winner,row.winner+1);
    }
    // A separate, generative alternative for open text. Never execute actions here.
    static String shortRequest(String user)throws Exception{
        return new JSONArray().put(McpLab.msg("system","Answer a simple static question directly with only its short answer. "+
            "For live data, tools, multiple steps or uncertainty reply only HANDOFF."))
            .put(McpLab.msg("user",user)).toString();
    }
    static boolean handoff(String s){
        s=s.trim();
        return s.isEmpty() || s.toUpperCase(java.util.Locale.ROOT).contains("HANDOFF") ||
            s.contains("<") || s.contains("function=") || s.length()>64;
    }
}
