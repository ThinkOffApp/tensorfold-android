package com.thinkoff.tensorfold;

import org.junit.Test;
import static org.junit.Assert.*;

public class LiveAnswerTest {
    @Test public void localFields()throws Exception{
        for(int i=24;i<32;i++){
            String q=QuickLab.question(i);
            assertEquals(q,LiveAnswer.LOCAL,LiveAnswer.policy(q));
            CalloTurn t=CalloTurnTest.fixture(new String[0],"A");
            t.execute(q,"main",LiveAnswer.policy(q),b->{},true);
            assertEquals(QuickLab.gold(i),t.answer);
            assertEquals(0,t.calls);
        }
        assertEquals("0640",LiveAnswer.local("Given mode=0640 user=dev, return mode. Digits only."));
        assertEquals("",LiveAnswer.local("Given pid=1 pid=2, return pid."));
        for(String q:QuickLab.GUARDS)assertEquals(q,0,LiveAnswer.policy(q));
    }
    @Test public void shellAndTool()throws Exception{
        String s="TRACE blah\nFAIL case=4 x=7\ntests=12 failed=1";
        assertEquals("4",LiveAnswer.read(s,"Which case failed first?"));
        assertEquals("some fail",LiveAnswer.read(s,"What is the test outcome?"));
        assertEquals("3",LiveAnswer.local("=== 3 failed, 8 passed in 2.00s ===\nHow many tests failed?"));
        assertEquals("1",LiveAnswer.afterTool("Run tests and return only the failed count.",s));
        assertEquals("",LiveAnswer.afterTool("Run tests and explain the failure.",s));
        assertEquals("",LiveAnswer.afterTool("Return only the status.","status=<tool_call>"));
        assertEquals("",LiveAnswer.afterTool("Return only the status.","status=200\nstatus=404"));
        CalloTurn t=CalloTurnTest.fixture(new String[0],"A");
        t.execute("1","main",LiveAnswer.RESULT,b->{},true);
        assertEquals("1",t.answer);
        assertEquals(0,t.calls);
    }
    @Test public void summaries(){
        assertEquals("0",LiveAnswer.read("8 passed in 1.42s","How many tests failed?"));
        assertEquals("some fail",LiveAnswer.read("14 tests completed, 3 failed","What is the test outcome?"));
        assertEquals("2",LiveAnswer.afterTool("Run cargo test and return only the failed count.",
            "test result: FAILED. 6 passed; 2 failed; 0 ignored; 0 measured; 0 filtered out"));
        assertEquals("",LiveAnswer.read("tests=2 failed=1\n8 passed in 1.42s","How many tests failed?"));
        assertEquals(LiveAnswer.COUNT,LiveAnswer.policy("I have 5 boxes of 6 balls and 3 extra. How many in total?"));
    }
    @Test public void counts()throws Exception{
        for(int i=16;i<24;i++){
            String q=QuickLab.question(i);
            assertEquals(q,LiveAnswer.COUNT,LiveAnswer.policy(q));
            CalloTurn t=CalloTurnTest.fixture(new String[0],"A");
            t.execute(q,"main",LiveAnswer.policy(q),b->{},true);
            assertEquals("selection",t.path);
            assertEquals(QuickAnswer.expression(q,LiveAnswer.options(LiveAnswer.state(q))[0]),t.answer);
        }
    }
    @Test public void retryAndSalvage()throws Exception{
        String q=QuickLab.question(19);
        CalloTurn t=CalloTurnTest.fixture(new String[]{"19*4-27=76"},"B");
        t.adaptive=true;
        t.scorer=(state,ask,opts)->"{\"choice\":\"B\",\"passes\":1,\"mass\":1,\"top\":33,\"probs\":[0.2,0.65,0.15]}";
        t.execute(q,"main",LiveAnswer.policy(q),b->{},true);
        assertEquals(8,t.budget);
        assertEquals("49",t.answer);
        assertEquals(1,t.calls);
    }
    @Test public void patch()throws Exception{
        String q="Goal: sum a and b\nCurrent: a-b\nTRACE irrelevant\nFAIL case=1 a=3 b=1 got=2 expected=4\nWhich replacement expression fixes the function?\nA. a+b\nB. b-a\nC. a*b\nReply with one letter only.";
        assertEquals(LiveAnswer.PATCH,LiveAnswer.policy(q));
        CalloTurn t=CalloTurnTest.fixture(new String[0],"A");
        t.execute(q,"main",LiveAnswer.policy(q),b->{},true);
        assertEquals("A",t.answer);
        assertEquals("patch",t.path);
        assertEquals(LiveAnswer.CODE,LiveAnswer.policy("Return only the function in JavaScript"));
    }
}
