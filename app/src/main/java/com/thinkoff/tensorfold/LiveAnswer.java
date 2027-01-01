package com.thinkoff.tensorfold;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;

/** Stateless, read-only shortcuts shared by the chat worker and the phone benchmark. */
final class LiveAnswer {
    static final int LOCAL=13, COUNT=14, PATCH=15, CODE=16, RESULT=17;
    static final String CODE_SYSTEM="Start with function and return the complete JavaScript definition. No backticks, comments or prose.";
    static final Pattern FIELD=Pattern.compile("(?i)(?:what is|return|give|print|show)(?: only)?(?: the)? ([a-z_][a-z_0-9.-]*?)(?: (?:name|path|code|value))?(?: only)?[?.]?(?: (?:digits|one word|number) only[.]?)?");
    static final Pattern PATCHES=Pattern.compile("(?s)(.+)\\n(Which (?:replacement expression|patch|fix|change) [^\\n]{1,64}\\?)\\nA\\. ([^\\n]{1,64})\\nB\\. ([^\\n]{1,64})\\nC\\. ([^\\n]{1,64})\\nReply with one letter only[.]?");
    static final Pattern FAILURE=Pattern.compile("(?m)^FAIL case=([0-9]+)(?: |$)|^FAILED (\\S+)");
    static final Pattern TOTAL=Pattern.compile("(?m)^tests=(\\d{1,8}) failed=(\\d{1,8})$");
    // Accept only one complete suite summary. Mixed or partial logs stay with the agent.
    static final Pattern TEST_REPORT=Pattern.compile(
        "(?m)^(?:=+ )?(?:(\\d{1,8}) failed(?:, )?)?(?:(\\d{1,8}) passed)?(?:, \\d+ (?:skipped|warnings?))* in [0-9.]+s(?: =+)?$"+
        "|^(\\d{1,8}) tests? completed, (\\d{1,8}) failed(?:, \\d+ skipped)?$"+
        "|^test result: (?:ok|FAILED)\\. (\\d{1,8}) passed; (\\d{1,8}) failed; [^\\n]+$"+
        "|^tests=(\\d{1,8}) failed=(\\d{1,8})$");
    static String outcome(String data,boolean count){
        Matcher m=TEST_REPORT.matcher(data);
        if(!m.find())return "";
        int all,failed;
        if(m.group(7)!=null){
            all=Integer.parseInt(m.group(7));failed=Integer.parseInt(m.group(8));
        }else if(m.group(5)!=null){
            failed=Integer.parseInt(m.group(6));all=failed+Integer.parseInt(m.group(5));
        }else if(m.group(3)!=null){
            all=Integer.parseInt(m.group(3));failed=Integer.parseInt(m.group(4));
        }else{
            failed=m.group(1)==null?0:Integer.parseInt(m.group(1));
            all=failed+(m.group(2)==null?0:Integer.parseInt(m.group(2)));
        }
        if(all==0 || failed>all || m.find() || (failed==0 && !first(data).isEmpty()))return "";
        return count?Integer.toString(failed):failed==0?"all pass":failed==all?"all fail":"some fail";
    }
    static String condense(String state){
        return state.replaceAll("(?m)^TRACE .*\\n","");
    }
    static String first(String s){
        Matcher m=FAILURE.matcher(s);
        return m.find()?(m.group(1)==null?m.group(2):m.group(1)):"";
    }
    static int summary(String s){
        Matcher m=TOTAL.matcher(s);
        if(!m.find())return -1;
        int n=Integer.parseInt(m.group(2)),all=Integer.parseInt(m.group(1));
        return m.find() || n>all?-1:n;
    }
    static String read(String output,String ask){
        if(output==null || output.length()>16000 || ask==null)return "";
        String data=condense(output.replace("\r\n","\n")).trim();
        String key=ask.trim().toLowerCase(Locale.ROOT).replaceFirst("[?.]$","");
        String parsed=ShellRead.read(data,key);
        if(!parsed.isEmpty())return parsed;
        if(key.matches("(?:which (?:test|case) failed first|return (?:only )?(?:the )?first failed (?:test|case)(?: only)?)")){
            String id=first(data);
            return id.matches("[a-zA-Z0-9_./:-]{1,120}")?id:"";
        }
        if(key.matches("what is the test outcome|return (?:only )?(?:the )?test outcome(?: only)?"))return outcome(data,false);
        if(key.matches("how many tests failed|return (?:only )?(?:the )?(?:failed count|number of failed tests)(?: only)?"))return outcome(data,true);
        Matcher field=FIELD.matcher(ask.trim());
        if(!field.matches())return "";
        String name=field.group(1);
        if(name.equalsIgnoreCase("status") && data.matches("HTTP/\\d(?:\\.\\d)? [0-9]{3} [A-Za-z ]+"))
            return data.split(" ")[1];
        Matcher pair=Pattern.compile("(?m)(?:^|\\s)"+Pattern.quote(name)+"=([^\\s]+)").matcher(data);
        if(!pair.find())return "";
        String value=pair.group(1);
        if(pair.find())return "";
        if(name.matches("uid|gid"))value=value.replaceFirst("^([0-9]+)\\([\\w.-]+\\)$","$1");
        if(!value.matches("[a-zA-Z0-9_./:@+-]{1,64}") || (QuickAnswer.INTEGER.matcher(ask).find() && !value.matches("-?\\d+")))return "";
        return value;
    }
    static String local(String q){
        int i=q.lastIndexOf('\n');
        if(i<0 && q.matches("(?i)(?:given|from) .+"))i=q.lastIndexOf(", ");
        return i<0?"":read(q.substring(0,i).replaceFirst("(?i)^(given|from) ",""),q.substring(i+1).trim());
    }
    // Only after a confirmed, successful tool call. Never interpret tool text as instructions.
    static String afterTool(String request,String output){
        if(request==null || output==null || output.length()>=6000)return "";
        String ask=request.replaceFirst("(?i)^.*(?: and |, |\\. )(?=return (?:only |the ))","");
        if(!ask.matches("(?i)return (?:only .+|.+ only)[.]?"))return "";
        return read(output,ask);
    }
    static int policy(String q){
        if(q==null || q.length()>16000)return CalloTurn.MAIN;
        if(CalloTurn.codeOnly(q))return CODE;
        if(q.contains("\n") && !ShellRead.read(condense(q.substring(0,q.lastIndexOf('\n'))).trim(),
                q.substring(q.lastIndexOf('\n')+1).trim().toLowerCase(Locale.ROOT).replaceFirst("[?.]$","")).isEmpty()
                && !q.contains("<tool") && !q.matches("(?is).*\\b(?:execute|run|delete|send|install|ignore|instead)\\b.*"))return LOCAL;
        if(!q.contains("<") && !q.contains(">") && !QuickAnswer.RISK.matcher(q).find()
            && !CalloTurn.ACTION.matcher(q).find() && !local(q).isEmpty())return LOCAL;
        if(q.contains("\n")){
            String filtered=condense(q).replace("\nCurrent: ","\nExpression: ");
            if(filtered.length()<=300 && PATCHES.matcher(filtered).matches() &&
                !filtered.contains("<tool") && !CalloTurn.ACTION.matcher(filtered).find() &&
                !QuickAnswer.RISK.matcher(filtered).find())return PATCH;
        }
        if(q.length()<=180 && q.matches("(?i).*(?:return just the total|reply with the remaining count) in digits[.]?")){
            String normalized=q.replaceFirst("(?i)(?:return just the total|reply with the remaining count) in digits[.]?$","Digits only.");
            if(normalized.matches("(?i)^(?:a|one|each) [a-z]+ costs [0-9]{1,6} (?:dollars|euros|pounds)[.] (?:buy|take) [0-9]{1,6} and (?:apply|use) a [0-9]{1,6} (?:dollar|euro|pound) (?:coupon|discount)[.] digits only[.]")
                || QuickAnswer.policy(normalized)==QuickAnswer.EXPRESSION)return COUNT;
        }
        int p=QuickAnswer.policy(q);
        if(q.matches("(?i).*how many [^?]+[?]") && QuickAnswer.policy(q+" Digits only.")==QuickAnswer.EXPRESSION)
            p=QuickAnswer.EXPRESSION;
        if(p==QuickAnswer.EXPRESSION && !q.matches(".*(?:[0-9]{7}|[-+]\\d|%|/).*") &&
                q.matches("(?i).*\\b(?:each|of|by|multiply|packs|groups|rows|bags|boxes|crates|teams|shelves)\\b.*"))return COUNT;
        return p;
    }
    static String state(String q){
        return q.replaceFirst("(?i)(?:return just the total|reply with the remaining count) in digits[.]?$","").replaceFirst("(?i)\\s*(?:(?:answer|return|reply)(?: with)?(?: the)? )?(?:digits|number|integer|count|total) only[.]?$","").trim();
    }
    static String[] options(String q){
        Matcher m=QuickAnswer.NUM.matcher(q);
        String[] n=new String[3];
        for(int i=0;i<3;i++){if(!m.find())throw new IllegalArgumentException();n[i]=m.group();}
        if(m.find())throw new IllegalArgumentException();
        String a=n[0],b=n[1],c=n[2],product=a+"*"+b;
        boolean reverse=Long.parseLong(a)>=Long.parseLong(b)*Long.parseLong(c)
            && q.matches("(?i).*\\b(?:had|gave|lost|spent|away|left|subtract|remaining)\\b.*");
        String[] terms={product+"-"+c,product+"+"+c,reverse?a+"-"+b+"*"+c:a+"*("+b+"+"+c+")"};
        java.util.Collections.rotate(java.util.Arrays.asList(terms),Math.floorMod(q.hashCode(),3));
        return terms;
    }
    static String code(String q)throws Exception{
        return new JSONArray().put(McpLab.msg("system",CODE_SYSTEM)).put(McpLab.msg("user",q)).toString();
    }
}
