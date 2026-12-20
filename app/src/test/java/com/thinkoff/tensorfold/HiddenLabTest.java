package com.thinkoff.tensorfold;

import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class HiddenLabTest {
    @Test public void checkEveryProbeAndExpectedTotals()throws Exception{
        int requests=0,streams=0,controls=0;
        for(int rep=0;rep<2;rep++)for(int id:FocusLab.CASES_TO_PROBE)for(int cal=0;cal<4;cal++){
            List<Integer> group=HiddenLab.arms(id,cal,rep);
            assertEquals(Integer.valueOf(19),group.get(0));
            List<Integer> other=HiddenLab.arms(id,cal,1-rep);
            Collections.reverse(other.subList(1,other.size()));
            assertEquals(group,other);
            Set<Integer> masks=new HashSet<>();
            String content=null;
            for(int arm:group){
                requests++;
                if(arm>=4)streams+=id==7?8:4;
                String raw=HiddenLab.request(id,cal,arm);
                String json=TrialLab.adaptive(raw,0);
                assertEquals(json,TrialLab.adaptive(raw,2));
                JSONArray messages=new JSONArray(json);
                JSONObject m=messages.getJSONObject(0);
                assertTrue(m.getBoolean("layerProbe"));
                assertEquals(cal,m.getInt("hiddenCase"));
                assertEquals(HiddenLab.MODE[arm],m.getInt("hiddenProbe"));
                assertEquals(TrialLab.cut(id),m.getInt("cut"));
                assertEquals(HiddenLab.path(arm)%2,m.getInt("variant"));
                assertEquals(HiddenLab.path(arm)>=2?240:14,m.getInt("threshold"));
                String text=m.getString("content")+messages.getJSONObject(1).getString("content");
                if(content!=null)assertEquals(content,text);
                content=text;
                if(HiddenLab.MASK[arm]>=0){
                    assertTrue(masks.add(HiddenLab.MASK[arm]));
                    assertEquals(1,HiddenLab.path(arm));
                }
            }
            assertEquals(8,masks.size());
            assertEquals(id!=7,group.contains(10));
            assertEquals(id!=7,group.contains(11));
            controls+=3+(id==7?0:2)+(cal==0?4:0);
        }
        assertEquals(392,requests);
        assertEquals(1920,streams);
        assertEquals(128,controls);
    }

    @Test public void reportsRemainSeparate(){
        assertEquals("lab15-cold",PhoneLab.dirName("cold"));
        assertEquals("lab15-room",PhoneLab.dirName("room"));
        assertEquals("lab16-hidden",PhoneLab.dirName("hidden"));
    }

    @Test public void finiteErrorsAndMissingDataAreDifferent(){
        HiddenLab h=new HiddenLab(null);
        String line="LAB_HIDDEN lane=0 stream=3 touched=1200 roundedAway=843 changed=500 mismatch=1 bad=2";
        h.line(line);
        assertTrue(h.summary().contains("mismatches 1 · invalid 2"));
        assertTrue(h.summary().contains("[0, 0, 0, 1200]"));
        assertThrows(IllegalStateException.class,()->h.line(line));
    }
}
