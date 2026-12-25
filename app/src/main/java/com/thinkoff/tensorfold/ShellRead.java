package com.thinkoff.tensorfold;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Read a single unambiguous field from a known command output format. */
final class ShellRead {
    static String unique(String data,String pattern){
        Matcher m=Pattern.compile(pattern,Pattern.MULTILINE).matcher(data);
        if(!m.find())return "";
        String value=m.group(1);
        return m.find() || value.length()>128?"":value;
    }
    static String read(String data,String ask){
        String key=ask.replaceFirst("^(?:return|what is|which is) (?:only )?(?:the )?","").replaceFirst(" only$","");
        switch(key){
            case "branch":case "git branch":case "current branch":
                return unique(data,"^(?:## |# branch.head |On branch |\\* )([\\w/-]+(?:\\.[\\w/-]+)*)(?:\\.\\.\\.\\S+(?: \\[.*\\])?)?$");
            case "error line":case "compiler error line":
                return unique(data,"^[\\w./-]+:(\\d+)(?::\\d+)?: (?:fatal )?error: .+$");
            case "exception type":case "python exception":
                return data.contains("Traceback (most recent call last):")?
                    unique(data,"^([\\w.]+(?:Error|Exception)):.+$"):"";
            case "npm error code":
                return unique(data,"^npm (?:ERR!|error) code ([A-Z0-9_]+)$");
            case "package version":
                return unique(data,"^Version: ([\\w.+:~-]+)$");
            case "file size":case "file size in bytes":
                return unique(data,"^-[rwxstST-]{9}\\s+\\d+\\s+\\S+\\s+\\S+\\s+(\\d+)\\s+.+$");
            case "process id":case "pid":
                if(data.matches("(?s)^PID[ \\t]+(?:COMMAND|CMD|ARGS)\\n.+"))
                    return unique(data,"^[ \\t]*(\\d+)[ \\t]+\\S.*$");
                return "";
            default:return "";
        }
    }
}
