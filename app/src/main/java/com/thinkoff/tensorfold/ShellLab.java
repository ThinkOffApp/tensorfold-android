package com.thinkoff.tensorfold;

import java.io.File;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import static com.thinkoff.tensorfold.PhoneLab.require;

/** Fixture files only. No generated text is ever passed to the shell. */
final class ShellLab {
    static final String[] FILE={"sum.sh","service.conf","build.conf"};
    static final String[][] CONTENT={
        {"echo $(( $1 - $2 ))","echo $(( $1 + $2 ))","echo $(( $1 * $2 ))"},
        {"workers=4","workers=2","workers=8"},
        {"target=debug","target=test","target=release"}
    };
    static final int[] CORRECT={1,0,2};
    static final String[] GOAL={"sum.sh must add both inputs","service must use 4 workers","build target must be release"};
    static final String[] CHECK={
        "test \"$(sh sum.sh 9 4)\" = 13 && test \"$(sh sum.sh 2 3)\" = 5",
        "grep -qx 'workers=4' service.conf","grep -qx 'target=release' build.conf"
    };
    static void write(File root,int id,int action)throws Exception{
        Files.write(new File(root,FILE[id]).toPath(),(CONTENT[id][action]+"\n").getBytes(StandardCharsets.UTF_8));
    }
    static String runCheck(File root,int id)throws Exception{
        String cmd="cat "+FILE[id]+"; if "+CHECK[id]+"; then echo PASS; else echo FAIL; exit 1; fi";
        Process p=new ProcessBuilder(new File("/system/bin/sh").exists()?"/system/bin/sh":"/bin/sh","-c",cmd)
            .directory(root).redirectErrorStream(true).start();
        try {
            require(p.waitFor(3,TimeUnit.SECONDS),"shell timeout");
            String result=new String(PhoneLab.read(p.getInputStream()),StandardCharsets.UTF_8).trim();
            require(result.endsWith(p.exitValue()==0?"PASS":"FAIL"),"shell status");
            return result;
        }finally{p.destroy();}
    }
    static void run(ValueLab v)throws Exception{
        for(int i=0;i<3;i++)for(int pos=0;pos<2;pos++){
            File root=Files.createTempDirectory(v.lab.a.getCacheDir().toPath(),"lf-project").toFile();
            try {
                write(root,i,(CORRECT[i]+1)%3);
                v.begin(2,i,(i+pos)%2);
                String obs=runCheck(root,i);
                require(obs.endsWith("FAIL"),"fixture already passing");
                String[] c=CONTENT[i];
                String context="Input:\nGoal: "+GOAL[i]+".\n$ cat "+FILE[i]+"; check\n"+obs+
                    "\nChoose replacement for "+FILE[i]+".\nA. "+c[0]+"\nB. "+c[1]+"\nC. "+c[2];
                JSONArray chat=new JSONArray().put(McpLab.msg("system",ChoiceLab.ORIGINAL));
                boolean done=false;
                for(int step=0;step<3;step++){
                    String answer=null;
                    chat.put(McpLab.msg("user",context+"\nLetter only."));
                    if(v.arm==1){
                        String request="[{\"lab_choice\":true,\"variant\":0,\"cut\":59,"+chat.toString().substring(2);
                        answer=DirectAnswer.answer(v.decide(request));
                    }
                    boolean shortcut=answer!=null;
                    if(answer==null)answer=ValueLab.clean(v.text(chat.toString()));
                    v.lab.log("PROJECT task="+i+" policy="+v.arm+" step="+step+" output="+obs.replace('\n','|')+
                        " action="+(answer.matches("[ABC]")?answer:"invalid")+" shortcut="+shortcut+" reuse="+v.lab.lastPrefix);
                    if(!answer.matches("[ABC]"))break;
                    chat.put(McpLab.msg("assistant",answer));
                    int choice=answer.charAt(0)-'A';
                    if(step==0)write(root,i,choice);
                    else if(choice==0){done=true;break;}
                    else if(choice==1)write(root,i,(CORRECT[i]+1)%3);
                    obs=runCheck(root,i);
                    context="$ check\n"+obs+"\nA. Finish B. Revert C. Recheck";
                }
                boolean pass=runCheck(root,i).endsWith("PASS");
                v.end(done && pass);
            }finally{
                Files.deleteIfExists(new File(root,FILE[i]).toPath());
                Files.deleteIfExists(root.toPath());
            }
        }
    }
}
