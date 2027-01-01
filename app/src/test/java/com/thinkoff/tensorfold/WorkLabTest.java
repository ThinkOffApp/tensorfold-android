package com.thinkoff.tensorfold;
import org.junit.Test;
import static org.junit.Assert.*;

public class WorkLabTest {
    @Test public void shell()throws Exception{
        for(int i=0;i<2*WorkLab.FIX.length;i++){
            int passing=0;
            for(int j=0;j<4;j++){
                String out=WorkLab.run(i,j);
                if(i>=6){
                    assertTrue(out.contains("TRACE "));
                    assertEquals(WorkLab.run(i-6,j),LiveAnswer.condense(out));
                }
                int n=LiveAnswer.summary(out);
                assertTrue(out,n>=0);
                assertEquals(n,LiveAnswer.condense(out).split("FAIL case=",-1).length-1);
                if(n==0){passing++;assertEquals(i%3+1,j);}
                else assertFalse(LiveAnswer.first(out).isEmpty());
            }
            assertEquals(1,passing);
        }
        assertEquals(-1,LiveAnswer.summary("tests=3 failed=4"));
        assertEquals(-1,LiveAnswer.summary("tests=3 failed=1\ntests=3 failed=0"));
    }
    @Test public void operations(){
        for(int i=16;i<24;i++){
            String q=QuickLab.question(i);
            int hits=0;
            for(String term:LiveAnswer.options(q))if(QuickAnswer.expression(q,term).equals(QuickLab.gold(i)))hits++;
            assertEquals(q,1,hits);
        }
    }
}
