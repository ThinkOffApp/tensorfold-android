package com.thinkoff.tensorfold;
public class Requests {
 public static void main(String[] args) {
  for(int t=0;t<=2;t++) for(int i=0;i<8;i++) for(int v=0;v<8;v++)
    System.out.println(TrialLab.adaptive(TrialLab.request(i,v),t));
 }
}
