package com.thinkoff.tensorfold;
import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.file.*;

public class SprintTest {
    @Test public void reports()throws Exception{
        Path file=Files.createTempFile("fixture",".sh");
        try(LoopMcp server=new LoopMcp()){
            server.report="";
            Remote remote=new Remote(server.url,"fixture-only");
            Remote.Operation op=remote.list().get(0);
            for(int i=0;i<4;i++){
                int ok=0;
                for(int choice=0;choice<4;choice++){
                    server.report=SessionLab.test(file,i,choice);
                    String data=remote.invoke(op,"{}");
                    assertEquals(server.report,data);
                    if(LiveAnswer.summary(data)==0){assertTrue(choice>0);ok++;}
                    assertEquals(Integer.toString(LiveAnswer.summary(data)),LiveAnswer.afterTool("Run tests and return only the failed count.",data));
                }
                assertEquals(1,ok);
            }
            assertEquals(16,server.calls);
            assertTrue(server.authenticated>=16);
        }finally{Files.deleteIfExists(file);}
    }
    @Test public void parsing(){
        String[][] examples={{"## feature/ui...origin/feature/ui","branch","feature/ui"},
            {"src/main.c:87:12: error: missing type","compiler error line","87"},
            {"Traceback (most recent call last):\nTypeError: invalid","exception type","TypeError"},
            {"npm error code ERESOLVE","npm error code","ERESOLVE"},
            {"Package: zip\nVersion: 3.0-1","package version","3.0-1"},
            {"-rw-r--r-- 1 dev dev 314 Dec 11 source.c","file size","314"},
            {"PID CMD\n412 java","process id","412"}};
        for(String[] f:examples){
            String q=f[0]+"\nReturn only the "+f[1]+".";
            assertEquals(q,LiveAnswer.LOCAL,LiveAnswer.policy(q));
            assertEquals(f[2],LiveAnswer.local(q));
            assertEquals(f[2],LiveAnswer.afterTool("Use MCP and return only the "+f[1]+".",f[0]));
        }
        assertEquals("",ShellRead.read("PID CMD\n1 sh\n2 bash","pid"));
        assertEquals("function x(){}",CodeLab.normalize("`function x(){}`"));
        assertEquals("x",CodeLab.normalize("x"));
    }
    @Test public void regression(){
        for(String q:new String[]{"A ticket costs 18 dollars. Buy 3 and apply a 7 dollar coupon. Return just the total in digits.",
                "There were 7 trays of 9 rolls. We sold 12 rolls. Reply with the remaining count in digits."}){
            assertEquals(LiveAnswer.COUNT,LiveAnswer.policy(q));
            assertFalse(LiveAnswer.state(q).contains("digits"));
        }
    }
    @Test public void patchRetryUsesItsOwnAcceptanceFloor()throws Exception{
        String[] labels={"a","b","c"};
        for(boolean patch:new boolean[]{true,false}){
            CalloTurn t=CalloTurnTest.fixture(new String[0],"A");
            t.adaptive=true;
            t.scorer=(state,question,criteria)->t.budget==0
                ? "{\"choice\":\"A\",\"top\":32,\"passes\":1,\"mass\":0.97,\"probs\":[0.5254,0.2,0.2746]}"
                : "{\"choice\":\"C\",\"top\":34,\"passes\":1,\"mass\":0.97,\"probs\":[0.2,0.0999733,0.7000266857531401]}";
            assertEquals(patch?2:-1,t.select("example","pick",labels,patch));
            assertEquals(8,t.budget);
        }
    }

    @Test public void tuningDoesNotOverrideValidityChecks()throws Exception{
        String[] labels={"a","b","c"};
        CalloTurn t=CalloTurnTest.fixture(new String[0],"A");
        t.scorer=(state,q,c)->"{\"choice\":\"A\",\"top\":32,\"passes\":1,\"tokens\":225,\"mass\":0.51,\"probs\":[0.67,0.2,0.13]}";
        assertEquals(0,t.select("example","pick",labels,true));
        assertNull(t.fast);
        t.adaptive=true;
        t.options.callo.put(ChatOptions.Callo.PATCH,70);
        assertEquals(-1,t.select("example","pick",labels,true));
        assertNull(t.fast);
        t.options.callo.put(ChatOptions.Callo.PATCH,65);
        t.options.callo.put(ChatOptions.Callo.MASS,60);
        t.options.callo.put(ChatOptions.Callo.LIMIT,256);
        t.options.callo.put(ChatOptions.Callo.BUDGET,16);
        assertEquals(-1,t.select("example","pick",labels,true));
        assertEquals(16,t.budget);
    }

    @Test public void threshold()throws Exception{
        for(double threshold:new double[]{.75,.80,.85,.90}){
            CalloTurn t=CalloTurnTest.fixture(new String[0],"B");
            t.adaptive=true;t.threshold=threshold;
            assertEquals(1,t.select("example","pick",new String[]{"a","b","c"}));
            assertEquals(threshold>.85?8:0,t.budget);
        }
    }
}
