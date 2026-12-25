package com.thinkoff.tensorfold;

import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.thinkoff.tensorfold.DecisionRouter.*;

public class FocusLabTest {
    private Result result(String scores,int top,int depth,int rotation)throws Exception {
        return new Result(new ChoiceLab.Row("LAB "+scores+" top="+top+" depth="+depth),rotation);
    }

    @Test public void priorFailuresAndGuard()throws Exception {
        // Raw answer A on the grant and factory cases failed the label gate.
        for(Result d:new Result[]{
            result("0.9995932 0.0002034 0.0002034 mass=0.0915745",55956,5,0),
            result("0.775 0.1265 0.0985 mass=0.2033",760,0,0),
            result("0.55 0.36 0.09 mass=0.99",32,0,0),
            result("0.99 0.01 0 mass=0.99",32,1,0)
        }){
            assertEquals(DIRECT,d.raw);
            assertEquals(MAIN,d.route);
            assertTrue(d.fallback);
        }
        // The old meal plan score passes a confidence gate, so always report raw handoffs.
        assertFalse(result("0.822 0.1629 0.0151 mass=0.8839",32,0,0).fallback);
        assertEquals(MAIN,result("0.001 0.003 0.996 mass=0.49",34,0,0).route);
    }

    @Test public void rotationDoesNotChangeMeaning()throws Exception {
        for(int r=0;r<3;r++)for(int letter=0;letter<3;letter++){
            String probs=new String[]{"1 0 0","0 1 0","0 0 1"}[letter];
            Result d=result(probs+" mass=1",32+letter,0,r);
            assertFalse(d.fallback);
            assertEquals((r+letter)%3,d.route);
            for(int f=1;f<=2;f++){
                String prompt=request("test",f,r);
                JSONArray messages=new JSONArray(prompt);
                String text=messages.getJSONObject(0).getString("content")+" "+messages.getJSONObject(1).getString("content");
                assertTrue(text.contains((char)('A'+letter)+". "+OPTIONS[d.route]));
                assertTrue(text.endsWith(END));
                assertEquals(0,messages.getJSONObject(0).getInt("variant"));
                if(f==QUESTION)assertEquals(ChoiceLab.ORIGINAL,messages.getJSONObject(0).getString("content"));
            }
        }
    }

    @Test public void arithmeticConclusions(){
        assertTrue(FocusLab.correctNumber(1,"17 plus 25 equals **42**."));
        assertTrue(FocusLab.correctNumber(17,"17 + 25 = 42\n42 × 3 = 126\n126 - 26 = 100\n\n100"));
        assertTrue(FocusLab.correctNumber(1,"42."));
        assertFalse(FocusLab.correctNumber(1,"142"));
        assertFalse(FocusLab.correctNumber(17,"100\n101"));
        assertFalse(FocusLab.correctNumber(1,"42 or 43"));
    }

    @Test public void balanced()throws Exception {
        for(int r=0;r<3;r++){
            int[] order=FocusLab.order(r), counts=new int[3];
            for(int id:order)counts[RouteSuite.expected(id)]++;
            Arrays.sort(order);
            for(int i=0;i<24;i++)assertEquals(i,order[i]);
            assertArrayEquals(new int[]{8,8,8},counts);
        }
        assertEquals(RouteSuite.COUNT,FocusLab.LENGTH.length);
        assertEquals("What is the current UTC time? Use mcp_time.",RouteSuite.input(23));
    }

    @Test public void probesAndTrim()throws Exception {
        for(int id:FocusLab.CASES_TO_PROBE)for(int variant=0;variant<4;variant++){
            String s=TrialLab.request(id,variant%2,0,true,variant>=2);
            for(int status=-1;status<=2;status++){
                JSONObject o=new JSONArray(TrialLab.adaptive(s,status)).getJSONObject(0);
                assertEquals(variant<2?14:240,o.getInt("threshold"));
                assertTrue(o.getBoolean("layerProbe"));
                assertEquals(variant%2,o.getInt("variant"));
            }
        }
        String before="budgetMiB=2048 slots=2184 expertSubsetKiB=2096665";
        String after="budgetMiB=2048 slots=1092 expertSubsetKiB=1258009";
        assertTrue(FocusLab.validAllocation(before,false));
        assertTrue(FocusLab.validAllocation(after,true));
        assertFalse(FocusLab.validAllocation(before,true));
        assertFalse(FocusLab.validAllocation(after,false));
        assertFalse(FocusLab.validAllocation(after.replace("1258009","2096665"),true));
    }
}
