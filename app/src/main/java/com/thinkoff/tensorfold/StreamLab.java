package com.thinkoff.tensorfold;

import java.util.Arrays;
import java.util.Locale;
import org.json.JSONArray;
import static com.thinkoff.tensorfold.ChoiceLab.field;
import static com.thinkoff.tensorfold.PhoneLab.require;

/** Decode only. Keep the intrusive census separate from throughput measurements. */
final class StreamLab {
    static final int CAP=256;
    static final String[] TOPICS={"ocean currents","volcanic islands","coral reefs","glacial valleys",
        "lunar eclipses","plate tectonics","river deltas","stellar evolution"};
    static final int[][] ORDER={{8,9,11,10},{9,10,8,11},{10,11,9,8},{11,8,10,9}};
    static int[] order(int block){
        int[] row=ORDER[block%4].clone();
        if(block>=4)for(int i=0;i<2;i++){int t=row[i];row[i]=row[3-i];row[3-i]=t;}
        return row;
    }
    final PhoneLab lab;
    final String[] samples=new String[320];
    final String[] outputs=new String[8];
    final long[] elapsed=new long[4],intervals=new long[4];
    final long[] idle=new long[2],equal=new long[2],count=new long[2];
    int measured,profiled,drift,shortRuns,matched;
    StreamLab(PhoneLab lab){this.lab=lab;}

    void line(String s){
        int l=field(s,"layer"),k=field(s,"stage"),t=field(s,"stream"),n=field(s,"samples");
        int i=8*l+4*k+t;
        if(l<0||l>=40||k<0||k>1||t<0||t>3||samples[i]!=null||n<=0||
            field(s,"idle")<0||field(s,"idle")>n||field(s,"equal")<0||field(s,"equal")>2048*n||
            !s.matches(".* hash=[0-9a-f]+"))throw new IllegalArgumentException("invalid stream row");
        samples[i]=s;
    }

    static String signature(String s,int n){
        for(String f:s.split(" "))if(f.matches("outputHash=[0-9a-f]+"))return n+" "+f;
        throw new IllegalArgumentException("missing output fingerprint");
    }

    void trial(int block,int arm)throws Exception{
        boolean trace=arm>=12;
        Arrays.fill(samples,null);
        String prompt="Write a detailed 1200-word science article for students about "+TOPICS[block]+
            ". Begin directly with the article and include examples in each section.";
        String input=new JSONArray().put(McpLab.msg("user",prompt)).toString();
        lab.progress((trace?"Tracing residuals":"Measuring speed")+" · "+(measured+profiled+1)+"/40");
        lab.infer("[{\"lab_decode\":"+arm+","+input.substring(2));
        int n=lab.generated,ms=lab.decodeMs;
        String s=lab.decodeRow;
        lab.log("STREAM_RUN block="+block+" cap="+lab.replyLimit+" seq="+lab.profile.sequence+
            " generated="+n+" decode_ms="+ms+" first_ms="+lab.firstMs+" total_ms="+lab.lastMs+
            " reuse="+lab.lastPrefix+" thermal="+lab.dispatchStatus+" "+s);
        boolean rank=arm==9||arm==11,skip=arm==10||arm==11||arm==13;
        require(n>1 && n<=CAP && ms>0 && lab.firstMs>=0 && lab.lastPrefix==0,"generation timing");
        require(field(s,"arm")==arm && field(s,"pf")==4 && field(s,"draft")==1 && field(s,"lru")==0 &&
            field(s,"gate")== (rank?4:3) && field(s,"skipEqual")== (skip?1:0) &&
            (field(s,"reordered")>0)==rank && field(s,"layers")>0,"unexpected policy");
        require(field(s,"issued")==field(s,"used")+field(s,"evicted")+field(s,"pending"),"credit accounting");
        String fp=signature(s,n);
        if(outputs[block]==null)outputs[block]=fp;
        if(!outputs[block].equals(fp)){drift++;lab.log("OUTPUT_DIFFERENCE block="+block+" arm="+arm);}
        if(n!=CAP)shortRuns++;
        if(trace){
            for(String row:samples){
                require(row!=null && field(row,"samples")*39==field(s,"layers")*2,"missing layer data");
                if(arm==12){
                    int k=field(row,"stage");
                    count[k]+=field(row,"samples");idle[k]+=field(row,"idle");equal[k]+=field(row,"equal");
                }
            }
            profiled++;
        }else{
            require(Arrays.stream(samples).allMatch(java.util.Objects::isNull),"timing contaminated by tracing");
            elapsed[arm-8]+=ms;intervals[arm-8]+=n-1;measured++;
        }
    }

    void run(){
        lab.replyLimit=CAP;
        try{
            for(int i=0;i<4;i++){
                final int block=i;
                lab.check((i+2)+"/14 · Residuals · "+TOPICS[i],()->{
                    trial(block,12+block%2);
                    String[] first=samples.clone();
                    trial(block,13-block%2);
                    boolean same=Arrays.equals(first,samples);
                    if(same)matched++;
                    lab.log("STREAM_MATCH block="+block+" equal="+(same?1:0));
                });
            }
            for(int i=0;i<8;i++){
                final int block=i;
                lab.check((i+6)+"/14 · Decode · "+TOPICS[i],()->{
                    for(int arm:order(block))trial(block,arm);
                });
            }
            lab.check("14/14 · Validate",()->{
                require(measured==32 && profiled==8 && lab.profile.sequence==40 && lab.budgets==40,"missing runs");
                require(lab.hmx>0 && lab.fallbacks==0 && lab.loads==1,"engine changed or Hexagon unavailable");
                require(drift==0 && matched==4 && shortRuns==0,"outputs, residuals or lengths changed");
            });
        }finally{lab.replyLimit=96;}
    }

    String summary(){
        StringBuilder b=new StringBuilder("Trace runs "+profiled+"/8 · matched pairs "+matched+"/4"+
            "\nTiming runs "+measured+"/32 · output differences "+drift+" · short "+shortRuns);
        for(int k=0;k<2;k++)if(count[k]>0)b.append(String.format(Locale.US,
            "\n%s · %.1f%% idle streams, %.1f%% equal values",k==0?"Attention":"MoE",
            100.0*idle[k]/count[k],100.0*equal[k]/(2048*count[k])));
        if(lab.failures==0 && measured==32 && matched==4 && drift==0 && shortRuns==0){
            String[] names={"Feedback","Ranked","Skip stores","Both"};
            for(int k=0;k<4;k++)b.append(String.format(Locale.US,"\n%s %.2f tok/s",names[k],1000.0*intervals[k]/elapsed[k]));
        }
        return b.toString();
    }
}
