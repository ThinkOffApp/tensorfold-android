package com.thinkoff.tensorfold;
import java.util.Arrays;

public class Requests10 {
 public static void main(String[] args){
  for(int b=0;b<TrialLab.BLOCKS;b++)
   System.err.println(b+" "+TrialLab.CREDIT[b]+" "+TrialLab.FLIP[b]+" "+Arrays.toString(TrialLab.ORDER[b]));
  for(int id=0;id<16;id++)for(int status=0;status<3;status++)for(int a=0;a<2;a++){
   if(id+status+a>0)System.out.println();
   System.out.print(TrialLab.adaptive(TrialLab.request(id,TrialLab.mode(id,a),a,false,false),status));
  }
  for(int v=0;v<4;v++){
   System.out.println();
   System.out.print(TrialLab.adaptive(TrialLab.request(7,v%2,0,true,v>=2),2));
  }
 }
}
