package com.thinkoff.tensorfold;

import java.util.Arrays;
import org.json.JSONObject;
import static com.thinkoff.tensorfold.PhoneLab.require;

/** Benchmark a fixed task with changing input, separately from token replay. */
final class ChoiceLab {
 static final String[] CASES={"The parcel arrived two weeks late.","I loved every minute of this excellent show.","The box is on the table."};
 static final int[] EXPECTED={1,0,2};
 static final String SYSTEM="Decide the sentiment of the input. Reply with one letter only. A = positive, B = negative, C = neutral. Use C for a statement without sentiment.";
 static final String ORIGINAL="You are a classifier. Read the input and the question, pick the best option, and reply with that option's letter only: no words, no punctuation, no explanation.";

 static String prompt(int i,int cut,boolean gpu,boolean original){
  String input="Input:\n"+CASES[i]+(original?"\n\nOptions:\nA. positive\nB. negative\nC. neutral\n\nReply with one letter: A, B, C.":"");
  return "[{\"lab_choice\":true,\"cut\":"+cut+",\"gpu\":"+gpu+",\"role\":\"system\",\"content\":"+JSONObject.quote(original?ORIGINAL:SYSTEM)+"},{\"role\":\"user\",\"content\":"+JSONObject.quote(input)+"}]";
 }
 static int field(String row,String name){
  for(String f:row.split(" "))if(f.startsWith(name+"="))return Integer.parseInt(f.substring(name.length()+1));
  throw new IllegalStateException("missing "+name);
 }
 static final class Row {
  final String raw;
  final double[] p=new double[3];
  final int winner;
  final double mass;
  Row(String line)throws Exception{
   raw=line;
   String[] out=line.split(" ");
   require(out[0].equals("LAB"),"missing decision scores");
   int k=0;
   for(int j=0;j<3;j++){
    p[j]=Double.parseDouble(out[1+j]);
    if(p[j]>p[k])k=j;
   }
   winner=k;
   mass=Double.parseDouble(out[4].substring(5));
   require(Math.abs(p[0]+p[1]+p[2]-1)<0.00001 && mass>=0 && mass<=1.00001,"invalid probability");
  }
  boolean ok(int i){return winner==EXPECTED[i] && mass>=0.10;}
 }
 static long percentile(long[] times,int percent){
  long[] sorted=times.clone();Arrays.sort(sorted);
  return sorted[(percent*sorted.length+99)/100-1];
 }
 static String stats(String name,long[] times){
  return name+" n="+times.length+" p50_ms="+percentile(times,50)+" p95_ms="+percentile(times,95)+" samples_ms="+Arrays.toString(times);
 }
 static String compact(String input){
  return prompt(0,58,false,false).replace(JSONObject.quote("Input:\n"+CASES[0]),JSONObject.quote("Input:\n"+input));
 }
}
