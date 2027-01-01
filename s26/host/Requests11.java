package com.thinkoff.tensorfold;
public class Requests11 {
    public static void main(String[] args){
        for(int format=0;format<3;format++)for(int rot=0;rot<(format==0?1:3);rot++)
            for(int id=0;id<RouteSuite.COUNT;id++)
                System.out.println(DecisionRouter.request(RouteSuite.input(id),format,rot));
    }
}
