package com.thinkoff.tensorfold;
import org.junit.Test;
import static org.junit.Assert.*;

public class FinalLabTest {
    @Test public void scheduleBalancesEachWorkload(){
        int[][] pos=new int[6][6],pairs=new int[6][6];
        for(int b=0;b<6;b++){
            boolean[] seen=new boolean[6];
            for(int p=0;p<6;p++){
                int i=FinalLab.armIndex(b,p);
                assertFalse(seen[i]);
                seen[i]=true;
                pos[p][i]++;
                if(p>0)pairs[FinalLab.armIndex(b,p-1)][i]++;
            }
        }
        for(int i=0;i<6;i++)for(int k=0;k<6;k++){
            assertEquals(1,pos[i][k]);
            assertEquals(i==k?0:1,pairs[i][k]);
        }
    }
    @Test public void fixedThreshold(){
        for(int id=0;id<16;id++)for(int v=0;v<2;v++){
            String input=FinalLab.decision(id,v);
            String cold=TrialLab.adaptive(input,0);
            assertTrue(cold.contains("\"variant\":"+v+","));
            assertTrue(cold.contains("\"threshold\":14,"));
            assertEquals(cold,TrialLab.adaptive(input,4));
        }
    }
}
