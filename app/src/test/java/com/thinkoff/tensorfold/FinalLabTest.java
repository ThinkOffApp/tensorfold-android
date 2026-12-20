package com.thinkoff.tensorfold;
import org.junit.Test;
import static org.junit.Assert.*;

public class FinalLabTest {
    @Test public void scheduleBalancesEachWorkload(){
        int[][] pos=new int[3][3],pairs=new int[3][3];
        for(int b=0;b<8;b++){
            boolean[] seen=new boolean[3];
            for(int p=0;p<3;p++){
                int i=FinalLab.armIndex(b,p);
                assertFalse(seen[i]);
                seen[i]=true;
                pos[p][i]++;
                if(p>0)pairs[FinalLab.armIndex(b,p-1)][i]++;
            }
            if(b==5)for(int i=0;i<3;i++)for(int k=0;k<3;k++){
                assertEquals(2,pos[i][k]);
                assertEquals(i==k?0:2,pairs[i][k]);
            }
        }
        for(int[] row:pos)for(int count:row)assertTrue(count==2 || count==3);
    }
    @Test public void fixedThreshold(){
        for(int id=0;id<24;id++)for(int v=0;v<2;v++){
            String input=FinalLab.decision(id,v);
            String cold=TrialLab.adaptive(input,0);
            assertTrue(cold.contains("\"variant\":"+v+","));
            assertTrue(cold.contains("\"threshold\":14,"));
            assertTrue(cold.contains("\"cut\":87,"));
            assertTrue(cold.contains("Classify the quoted request"));
            assertEquals(cold,TrialLab.adaptive(input,4));
        }
    }
    @Test public void separateMeaningAndFormat(){
        String gold="[54,31,17]";
        assertTrue(FinalLab.pidFormat("[ 54, 31, 17 ]"));
        assertFalse(FinalLab.pidFormat("[54,031,17]"));
        String fenced="```json\n[{\"pid\":54,\"cpu\":72},{\"PID\":31},{\"pid\":17}]\n```";
        assertFalse(FinalLab.pidFormat(fenced));
        assertTrue(FinalLab.pidOrder(fenced,gold));
        assertFalse(FinalLab.pidOrder("[54,31,17,51]",gold));
        assertFalse(FinalLab.pidOrder("[31,54,17]",gold));
        assertFalse(FinalLab.pidOrder("[54,31,17.1]",gold));
        assertFalse(FinalLab.pidOrder("truncated",gold));
        assertTrue(FinalLab.pidOrder(gold,gold));
    }
    @Test public void upgradeKeepsOptOut(){
        assertEquals(0,EngineSetup.modeIndex(null,true));
        assertEquals(2,EngineSetup.modeIndex(null,false));
        assertEquals(1,EngineSetup.modeIndex("performance",false));
        assertEquals(2,EngineSetup.modeIndex("fidelity",true));
        assertEquals(0,EngineSetup.modeIndex("adaptive",false));
    }
}
