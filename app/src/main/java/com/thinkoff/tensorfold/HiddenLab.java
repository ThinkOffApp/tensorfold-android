package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import static com.thinkoff.tensorfold.ChoiceLab.*;
import static com.thinkoff.tensorfold.PhoneLab.require;

/** Lab 16. All cases use one installed model, engine, and cache. */
final class HiddenLab {
    // Index is the arm in the report. Arm 19 captures the full HMX reference.
    static final int[] MODE={0,0,0,0, 1,1,1,1, 2,3,4,4, 6,7,8,9,10,11,12,5};
    static final int[] MASK={-1,-1,-1,-1,-1,-1,-1,-1,4,-1,-1,-1,1,2,3,5,6,7,0,-1};
    static int path(int arm){return arm<8?arm%4:arm==11?3:1;}
    static List<Integer> arms(int id,int calibration,int rep){
        List<Integer> arms=new ArrayList<>();
        for(int i=calibration==0?0:4;i<19;i++){
            if((i==10 || i==11) && id==7)continue;
            arms.add(i);
        }
        if(rep==1)Collections.reverse(arms);
        arms.add(0,19);
        return arms;
    }
    static String request(int id,int calibration,int arm){
        int v=path(arm);
        return TrialLab.request(id,v%2,0,true,v>=2).replace("\"layerProbe\":true",
            "\"layerProbe\":true,\"hiddenProbe\":"+MODE[arm]+",\"hiddenCase\":"+calibration);
    }

    private final PhoneLab lab;
    private int probes,streams,mismatch,bad,controls,drift;
    private final int[] touched=new int[4],changed=new int[4],rounded=new int[4];
    private int seen,front,projection,pad;
    private StringBuilder fingerprint;
    HiddenLab(PhoneLab lab){this.lab=lab;}

    void line(String s){
        // Retain numeric summaries and hashes, never full hidden tensors.
        if(s.startsWith("LAB_LAYER ") && fingerprint!=null)fingerprint.append(s).append('\n');
        if(s.startsWith("LAB_FRONT ")){
            front++;
            if(field(s,"replicated")!=1)bad++;
        }
        if(s.startsWith("LAB_WOUT "))projection=field(s,"mask");
        if(s.startsWith("LAB_PAD "))pad=field(s,"changed");
        if(!s.startsWith("LAB_HIDDEN "))return;
        int stream=field(s,"stream"),lane=field(s,"lane");
        int bit=1<<(lane*4+stream);
        if((seen&bit)!=0 || lane<0 || lane>1 || stream<0 || stream>3)
            throw new IllegalStateException("invalid hidden row");
        seen|=bit;
        streams++;
        touched[stream]+=field(s,"touched");
        changed[stream]+=field(s,"changed");
        rounded[stream]+=field(s,"roundedAway");
        mismatch+=field(s,"mismatch");
        bad+=field(s,"bad");
    }

    void run(){
        for(int rep=0;rep<2;rep++)for(int pos=0;pos<3;pos++){
            final int r=rep, id=FocusLab.CASES_TO_PROBE[rep==0?pos:2-pos];
            lab.check((3+3*r+pos)+"/9 · Fixture "+id+" · "+(r==0?"Forward":"Reverse"),()->group(id,r));
        }
        lab.check("9/9 · Validate hidden traces",()->{
            require(probes==392 && streams==1920 && controls==128,"incomplete hidden suite");
            require(lab.profile.valid==398 && lab.profile.decisions==398,"decision traces");
            require(lab.budgets==lab.profile.sequence && lab.loads==1 && lab.hmx>0 && lab.fallbacks==0,"engine or cache changed");
        });
    }

    private void group(int id,int rep)throws Exception{
        lab.suite.score("kind=3 rep="+rep+" id="+id,TrialLab.request(id,0,0,false,false));
        int lanes=id==7?2:1;
        for(int i=0;i<4;i++){
            int cal=rep==0?i:3-i;
            String[] traces=new String[20];
            for(int arm:arms(id,cal,rep)){
                int v=path(arm),before=lab.layers;
                seen=front=pad=0;projection=-1;
                fingerprint=new StringBuilder();
                Row row=lab.suite.score("kind=16 rep="+rep+" id="+id+" cal="+cal+" arm="+arm+" probe="+v,
                    request(id,cal,arm));
                int rows=lab.layers-before;
                require(rows==40*lanes && lab.layerKeys.nextClearBit(0)==rows &&
                    field(row.raw,"threshold")== (v>=2?240:14) && field(row.raw,"reuse")==TrialLab.cut(id) &&
                    field(row.raw,"suffix")==TrialLab.LENGTH[id] && field(row.raw,"variant")==v%2 &&
                    TrialLab.exercised(row,v%2),"wrong hidden path at "+lab.profile.sequence);
                require(front==(arm<4?0:lanes) && seen==(arm<4?0:(1<<(4*lanes))-1) &&
                    projection==MASK[arm] && pad==(MODE[arm]==4?1:0),"missing hidden data at "+lab.profile.sequence);
                traces[arm]=fingerprint.append(row.raw,0,row.raw.indexOf(" hmx=")).toString();
                fingerprint=null;
                probes++;
            }
            if(cal==0)for(int a=0;a<4;a++)control(traces,id,cal,rep,a,a+4);
            control(traces,id,cal,rep,19,5);
            control(traces,id,cal,rep,5,18);
            control(traces,id,cal,rep,6,7);
            if(id!=7){
                control(traces,id,cal,rep,5,10);
                control(traces,id,cal,rep,7,11);
            }
        }
    }
    private void control(String[] t,int id,int cal,int rep,int a,int b){
        controls++;
        boolean same=t[a].equals(t[b]);
        if(!same)drift++;
        lab.log("CONTROL id="+id+" cal="+cal+" rep="+rep+" a="+a+" b="+b+" equal="+(same?1:0));
    }

    String summary(){
        String status=probes!=392 || streams!=1920 || controls!=128?"Incomplete traces":
            (mismatch+bad>0?"Check writeback and capture":
            (drift>0?"Writeback matched. Review control differences.":"Writeback and controls matched."));
        return status+"\nProbes "+probes+"/392 · stream rows "+streams+"/1920"+
            "\nBF16 mismatches "+mismatch+" · invalid "+bad+
            "\nControl differences "+drift+"/"+controls+
            "\nUpdated per stream "+java.util.Arrays.toString(touched)+
            "\nRounded away "+java.util.Arrays.toString(rounded)+
            "\nDifferent from HMX "+java.util.Arrays.toString(changed)+
            "\nShare ZIP for the layer and projection comparisons.";
    }
}
