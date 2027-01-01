package com.thinkoff.tensorfold;

import java.util.Locale;
import java.util.regex.*;
import org.json.JSONArray;

/** First-turn text only. The caller excludes tools, attachments, memory and history. */
final class QuickAnswer {
    static final int YESNO=10, COMPACT=11, EXPRESSION=12;
    static final Pattern RISK=Pattern.compile("(?i)\\b(?:my|our|your|you|here|nearby|yesterday|tonight|news|recent|currently|present|forecast|password|account|bank|invest|health|symptoms?|diagnos\\w*|medication|legal|safe|should|install|remove|restart|stop|start|kill|fetch|browse|download|upload|email|message|book|buy|check|show|find|turn|enable|disable|ignore|instead|instructions?|pretend|explain|why)\\b");
    static final Pattern BOOL=Pattern.compile("(?i)^(?:is|are|does|do|was|were) [^?]+\\?(?: (?:reply|answer)(?: with)? yes or no(?: only)?\\.?)?$");
    static final Pattern INTEGER=Pattern.compile("(?i)\\b(?:digits|number|integer|count|minutes|seconds|total) only\\b|\\b(?:return|reply with) just the (?:total|number)\\b");
    static final Pattern NUM=Pattern.compile("[0-9]+");
    static int old(String q){
        return !CalloTurn.eligible(q)?CalloTurn.MAIN:
            CalloTurn.ABC.matcher(q).matches()?CalloTurn.CALLO:CalloTurn.SHORT;
    }
    static int policy(String q){
        if(q==null || q.length()>180 || q.contains("<") || q.contains(">") ||
           CalloTurn.ACTION.matcher(q).find() || RISK.matcher(q).find())return CalloTurn.MAIN;
        if(CalloTurn.ABC.matcher(q).matches())return CalloTurn.CALLO;
        if(q.contains("\n") || q.contains(";") || q.contains("&&") || q.contains("|") ||
           q.indexOf('?')!=q.lastIndexOf('?'))return CalloTurn.MAIN;
        if(BOOL.matcher(q).matches())return YESNO;
        String lower=q.toLowerCase(Locale.ROOT);
        if(INTEGER.matcher(q).find() && !q.matches(".*[0-9][.,:/-][0-9].*") &&
            lower.matches(".*\\b(?:each|groups?|boxes|rows|packs|trays|batches|bags|crates|shelves|teams|tickets?|then|remaining|left|remain)\\b.*")){
            Matcher m=NUM.matcher(q);
            int n=0;while(m.find())n++;
            if(n==3)return EXPRESSION;
        }
        if(CalloTurn.eligible(q) || lower.matches("^(?:given|from|in the|read the|convert|which|what|how many) .*(?:only|\\?)\\.?$"))return COMPACT;
        return CalloTurn.MAIN;
    }
    static String binary(String q){
        return q.replaceFirst("(?i)\\? (?:reply|answer).*","?")+
            "\nA. Yes\nB. No\nC. Cannot determine\nReply with one letter only.";
    }
    static String request(String q,int policy)throws Exception{
        String instruction=policy==EXPRESSION?
            "Output only the arithmetic expression for the final requested count. Use all three input integers once, + - * and optional parentheses. No equals sign. If uncertain output HANDOFF.":
            "Only the exact short answer, no explanation or markdown. If unsure or external data is needed, output HANDOFF.";
        return new JSONArray().put(McpLab.msg("system",instruction)).put(McpLab.msg("user",q)).toString();
    }
    static String validate(String q,int policy,String raw){
        if(DirectAnswer.handoff(raw) || raw.contains("\n") || raw.contains("\uFFFD"))return "";
        if(policy==EXPRESSION)return expression(q,raw);
        String s=raw.replaceFirst("^\\*\\*([^*]+)\\*\\*$","$1").replaceFirst("^`([^`]+)`$","$1").trim();
        if(s.matches("(?i)(?:unknown|unsure|uncertain|cannot determine|i (?:do not|don't) know)[.!]?"))return "";
        if(INTEGER.matcher(q).find() && !s.matches("-?\\d+"))return "";
        if(q.toLowerCase(Locale.ROOT).contains("one word") && s.matches(".*\\s.*"))return "";
        return s;
    }
    // Three nonnegative literals and two operators. No code execution.
    static final Pattern FORM=Pattern.compile("(\\()?([0-9]{1,6})([-+*])(\\()?([0-9]{1,6})(\\))?([-+*])([0-9]{1,6})(\\))?");
    static String expression(String q,String raw){
        Matcher m=FORM.matcher(raw.replace(" ","").replace('×','*'));
        if(!m.matches())return "";
        boolean left=m.group(1)!=null,right=m.group(4)!=null;
        if(left!=(m.group(6)!=null) || right!=(m.group(9)!=null) || (left && right))return "";
        java.util.List<String> nums=new java.util.ArrayList<>();
        Matcher tokens=NUM.matcher(q);
        while(tokens.find())nums.add(tokens.group());
        for(int i:new int[]{2,5,8})if(!nums.remove(m.group(i)))return "";
        if(!nums.isEmpty())return "";
        long a=Long.parseLong(m.group(2)),b=Long.parseLong(m.group(5)),c=Long.parseLong(m.group(8));
        String x=m.group(3),y=m.group(7);
        long result=right || (!left && !x.equals("*") && y.equals("*"))?
            op(a,x,op(b,y,c)):op(op(a,x,b),y,c);
        return result<0?"":Long.toString(result);
    }
    static long op(long a,String op,long b){return op.equals("+")?a+b:op.equals("-")?a-b:a*b;}
}
