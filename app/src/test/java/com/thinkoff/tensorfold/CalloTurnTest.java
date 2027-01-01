package com.thinkoff.tensorfold;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import org.junit.Test;
import static org.junit.Assert.*;

public class CalloTurnTest {
    static CalloTurn fixture(String[] replies,String choice){
        int[] next={0};
        CalloTurn t=new CalloTurn(null,96,(input,c)->c.token(replies[next[0]++].getBytes(StandardCharsets.UTF_8)),()->false);
        t.scorer=(q,instructions,criteria)->"{\"choice\":\""+choice+"\",\"passes\":1,\"top\":"+
            (32+"ABC".indexOf(choice))+",\"mass\":0.97,\"probs\":"+
            (choice.equals("A")?"[0.9,0.07,0.03]":"[0.1,0.85,0.05]")+"}";
        return t;
    }
    @Test public void checkpointBudget(){
        assertEquals(512,EngineSetup.expertBudget(0,true,1024));
        assertEquals(1024,EngineSetup.expertBudget(0,false,1024));
        assertEquals(2048,EngineSetup.expertBudget(2048,true,1024));
        assertTrue(AnswerLab.service(0,10).endsWith("Requested job=110"));
        assertFalse(AnswerLab.service(0,10).equals(AnswerLab.service(1,10)));
    }
    @Test public void eligibilityAndFixtures(){
        for(int i=0;i<12;i++){
            assertNotNull(AnswerLab.openGold(i));
            assertTrue(CalloTurn.eligible(AnswerLab.abc(i)));
        }
        assertTrue(CalloTurn.eligible("What is 2 plus 3?"));
        assertFalse(CalloTurn.eligible("What is the current time?"));
        assertFalse(CalloTurn.eligible("Send a message to Alex."));
        assertTrue(CalloTurn.codeOnly("Return only the function in JavaScript"));
        assertFalse(CalloTurn.codeOnly("Explain a JavaScript function."));
    }
    @Test public void closedChoiceNeedsNoGeneration()throws Exception{
        CalloTurn t=fixture(new String[0],"B");
        t.execute(AnswerLab.abc(1),"main",1,b->{},true);
        assertEquals("B",t.answer);
        assertEquals("choice",t.path);
        assertEquals(0,t.tokens);
    }
    @Test public void directAndFallbackAreExclusive()throws Exception{
        for(String first:new String[]{"42","HANDOFF","<tool_call>","first\nsecond"}){
            CalloTurn t=fixture(new String[]{first,"regular answer"},"A");
            ArrayList<String> displayed=new ArrayList<>();
            t.execute("What is 6 times 7?","main",1,b->displayed.add(new String(b,StandardCharsets.UTF_8)),true);
            assertEquals(1,displayed.size());
            assertEquals(first.equals("42")?"42":"regular answer",displayed.get(0));
        }
    }
    @Test public void uncertaintyAndBackendFailureUseMain()throws Exception{
        for(boolean error:new boolean[]{false,true}){
            CalloTurn t=fixture(new String[]{"regular answer"},"A");
            t.scorer=(q,i,c)->{
                if(error)throw new IllegalStateException();
                return "{\"choice\":\"A\",\"passes\":1,\"top\":32,\"mass\":0.9,\"probs\":[0.689,0.287,0.024]}";
            };
            t.execute("What is 6 times 7?","main",1,b->{},!error);
            assertEquals("regular answer",t.answer);
            assertEquals(error?"error_main":"abstain",t.path);
        }
    }
    @Test public void finishedCode(){
        String f="function f(x){if(x){return '}';}return false;}";
        assertNull(CalloTurn.completeCode(f.substring(0,f.length()-1)));
        assertEquals(f,CalloTurn.completeCode(f+"\nWait"));
        String block="```javascript\n"+f+"\n```";
        assertEquals(block,CalloTurn.completeCode(block+"\nExplanation"));
        assertNull(CalloTurn.completeCode("Analysis\n"+block));
        assertNull(CalloTurn.completeCode("function f(){return /}/;}"));
        assertNull(CalloTurn.completeCode("```js\nfunction f(){\n```"));
    }
    @Test public void noClassificationForMain()throws Exception{
        CalloTurn t=fixture(new String[]{"usual"},"B");
        t.scorer=(q,i,c)->{throw new AssertionError();};
        t.execute("test","main",CalloTurn.MAIN,b->{},true);
        assertEquals("usual",t.answer);
    }
    @Test public void adaptiveRetriesOnlyBelowThreshold()throws Exception{
        for(String option:new String[]{"A","B"}){
            CalloTurn turn=fixture(new String[0],option);
            turn.adaptive=true;
            CalloTurn.Scorer initial=turn.scorer;
            turn.scorer=(q,i,c)->turn.budget==0?initial.read(q,i,c):fixture(new String[0],"A").scorer.read(q,i,c);
            turn.execute(AnswerLab.abc(0),"main",CalloTurn.CALLO,b->{},true);
            assertEquals("A",turn.answer);
            assertEquals(option.equals("A")?0:16,turn.budget);
            assertEquals(option.equals("B"),turn.fast!=null);
        }
    }
    @Test public void freshQuestionsUseChatEligibility(){
        for(String[] f:AnswerLab.FRESH)
            assertTrue(CalloTurn.eligible(f[0]+"\nA. "+f[1]+"\nB. "+f[2]+"\nC. "+f[3]+"\nReply with one letter only."));
        assertArrayEquals(new int[]{3,0},AnswerLab.policies(2,1));
    }
    @Test public void sharedFixturesChangeEarlyAndKeepTail(){
        for(int i=0;i<2;i++){
            String a=AnswerLab.document(i,false),b=AnswerLab.document(i,true);
            assertFalse(a.equals(b));
            assertEquals(a.substring(a.indexOf('\n',a.indexOf('\n')+1)),
                    b.substring(b.indexOf('\n',b.indexOf('\n')+1)));
            assertFalse(AnswerLab.query(i,10).equals(AnswerLab.query(i,15)));
        }
        LabMemory.Admission gate=new LabMemory.Admission(true,1024);
        assertFalse(gate.sample(2800,216,false,false));
        assertFalse(gate.sample(2800,216,false,false));
        assertTrue(gate.sample(2800,216,false,false));
    }
}
