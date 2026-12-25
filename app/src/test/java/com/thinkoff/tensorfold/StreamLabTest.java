package com.thinkoff.tensorfold;

import org.junit.Test;
import static org.junit.Assert.*;

public class StreamLabTest {
    @Test public void scheduleBalancesPositionsAndPredecessors(){
        int[][] positions=new int[4][4],pairs=new int[4][4];
        for(int i=0;i<8;i++){
            int[] order=StreamLab.order(i);
            int seen=0;
            for(int j=0;j<4;j++){
                int a=order[j]-8;
                seen|=1<<a;
                positions[a][j]++;
                if(j>0)pairs[order[j-1]-8][a]++;
            }
            assertEquals(15,seen);
        }
        for(int i=0;i<4;i++)for(int j=0;j<4;j++){
            assertEquals(2,positions[i][j]);
            assertEquals(i==j?0:2,pairs[i][j]);
        }
        assertEquals("lab17-streams",PhoneLab.dirName("streams"));
    }

    @Test public void streamBoundsAndDuplicates(){
        StreamLab suite=new StreamLab(null);
        String line="LAB_STREAM layer=39 stage=1 stream=3 samples=100 idle=12 equal=77777 hash=a51";
        suite.line(line);
        assertEquals(line,suite.samples[319]);
        assertThrows(IllegalArgumentException.class,()->suite.line(line));
        assertThrows(IllegalArgumentException.class,()->suite.line(line.replace("39","40")));
        assertThrows(IllegalArgumentException.class,()->suite.line(line.replace("39","0").replace("77777","204801")));
    }

    @Test public void fingerprintsIncludeLength(){
        String s="outputHash=fe0 reordered=456";
        assertNotEquals(StreamLab.signature(s,256),StreamLab.signature(s,255));
        assertThrows(IllegalArgumentException.class,()->StreamLab.signature("no hash",256));
    }
}
