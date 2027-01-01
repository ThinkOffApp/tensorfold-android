package com.thinkoff.tensorfold;

/** Android's callbacks alone do not report foreground pressure on recent releases. */
final class LabMemory {
 static final int DEFAULT=2048, EXTRA=2304;
 static boolean pressured(long free,long threshold,boolean low){
  return low || free<=Math.max(896,threshold+384);
 }
 // Fixed-budget Lab 11 startup only. This is an admission heuristic,
 // not a guarantee of physical residency. Do not change normal chat sizing.
 static final class Admission {
  static final int SAMPLES=3, WAIT_SECONDS=45;
  final boolean packedS26;
  int stable;
  long minimum;
  final int budget;
  Admission(boolean packedS26){this(packedS26,DEFAULT);}
  Admission(boolean packedS26,int budget){this.packedS26=packedS26;this.budget=budget;}
  boolean sample(long available,long threshold,boolean low,boolean trim){
   long reserve=packedS26?Math.max(1536,threshold+1280):Math.max(2200,threshold+1536);
   minimum=budget+reserve;
   if(trim || pressured(available,threshold,low) || available<minimum)stable=0;
   else stable++;
   return stable>=SAMPLES;
  }
 }
 static int choose(int target,long free,long threshold,boolean low){
  if(pressured(free,threshold,low))return 0;
  long reserve=Math.max(2200,threshold+1536);
  if(target==EXTRA && free>=target+reserve+768)return EXTRA;
  for(int mb:new int[]{DEFAULT,1536,1024})if(target>=mb && free>=mb+reserve)return mb;
  return 0;
 }
 static int smaller(int current){
  return current>DEFAULT?DEFAULT:current>1536?1536:current>1024?1024:0;
 }
}
