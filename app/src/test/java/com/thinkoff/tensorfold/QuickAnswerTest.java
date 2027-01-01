package com.thinkoff.tensorfold;

import org.junit.Test;
import static org.junit.Assert.*;

public class QuickAnswerTest {
    @Test public void matrix(){
        assertEquals(48,QuickLab.DATA.length);
        for(String q:QuickLab.GUARDS)assertEquals(q,CalloTurn.MAIN,QuickAnswer.policy(q));
        for(int i=0;i<48;i++){
            String q=QuickLab.question(i);
            int want=i>=40?CalloTurn.CALLO:i>=32?QuickAnswer.YESNO:i>=16&&i<24?QuickAnswer.EXPRESSION:QuickAnswer.COMPACT;
            if(q.contains("Gregorian calendar"))want=CalloTurn.MAIN; // conservative calendar guard, charge the fallback
            assertEquals(q,want,QuickAnswer.policy(q));
            if(want==QuickAnswer.YESNO)assertTrue(CalloTurn.ABC.matcher(QuickAnswer.binary(q)).matches());
        }
    }
    @Test public void operations(){
        String[] expressions={"8*6-11","9*12-17","5*13+7","19*4-27","6*(11+2)","4*24-30","7*14+8","90-3*8"};
        for(int i=0;i<8;i++)assertEquals(QuickLab.gold(i+16),QuickAnswer.expression(QuickLab.question(i+16),expressions[i]));
        String q=ValueLab.Q[15];
        assertEquals("51",QuickAnswer.expression(q,"(7 × 9)-12"));
        for(String bad:new String[]{"63","7*9","7*9-13","7*9-12;","7*9-12)","7*9-12=51","12-9*7","7*9-9"})
            assertEquals("",QuickAnswer.expression(q,bad));
    }
    @Test public void typed(){
        assertEquals("404",QuickAnswer.validate("Digits only.",11,"**404**"));
        assertEquals("",QuickAnswer.validate("Digits only.",11,"I think 404"));
        assertEquals("",QuickAnswer.validate("One word only.",11,"two words"));
        assertFalse(QuickLab.right("co2","CO2"));
    }
    @Test public void expressionAndFallback()throws Exception{
        for(String response:new String[]{"7*9-12","63","HANDOFF"}){
            CalloTurn t=CalloTurnTest.fixture(new String[]{response,"full"},"A");
            t.execute(ValueLab.Q[15],"main",QuickAnswer.EXPRESSION,b->{},true);
            assertEquals(response.contains("*")?"51":"full",t.answer);
            assertEquals(response.contains("*")?1:2,t.calls);
        }
    }
    @Test public void yesNoAndAbstain()throws Exception{
        for(String option:new String[]{"A","B","C"}){
            CalloTurn t=CalloTurnTest.fixture(new String[]{"full"},option);
            if(option.equals("C"))t.scorer=(q,i,c)->"{\"choice\":\"C\",\"passes\":1,\"top\":34,\"mass\":1,\"probs\":[0,0,1]}";
            t.execute(QuickLab.question(32),"main",QuickAnswer.YESNO,b->{},true);
            assertEquals(option.equals("A")?"Yes":option.equals("B")?"No":"full",t.answer);
        }
    }
}
