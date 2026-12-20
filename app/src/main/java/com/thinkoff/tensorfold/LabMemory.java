package com.thinkoff.tensorfold;

/** Android's callbacks alone do not report foreground pressure on recent releases. */
final class LabMemory {
 static final int DEFAULT=2048, EXTRA=2304;
 static boolean pressured(long free,long threshold,boolean low){
  return low || free<=Math.max(896,threshold+384);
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
