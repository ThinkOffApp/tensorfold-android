package com.thinkoff.tensorfold;

import org.json.JSONObject;
import static com.thinkoff.tensorfold.ChoiceLab.*;

/** One shared-weight decision. This class never calls a tool. */
final class DecisionRouter {
    static final int DIRECT=0, MAIN=1, TOOL=2;
    static final int LEGACY=0, QUESTION=1, COMPACT=2;
    static final int[] CUT={75,59,87};
    static final String[] OPTIONS={
        "Simple greeting, single static fact or one arithmetic operation",
        "Writing, planning, comparison, explanation, multiple steps or uncertain",
        "Requires live external data or a current lookup"
    };
    static final String QUESTION_TEXT="Which type of request is this?";
    static final String END="Reply with one letter: A, B, C.";

    static int semantic(int rotation,int letter){return (letter+rotation)%3;}

    static String request(String input,int format,int rotation) {
        if(format<0||format>2||rotation<0||rotation>2||(format==LEGACY && rotation!=0))
            throw new IllegalArgumentException("invalid format or label order");
        String system=RouteCases.SYSTEM, user="Input:\n"+input;
        if(format!=LEGACY){
            StringBuilder options=new StringBuilder("Options:");
            for(int i=0;i<3;i++)
                options.append('\n').append((char)('A'+i)).append(". ").append(OPTIONS[semantic(rotation,i)]);
            String question="Question: "+QUESTION_TEXT+"\n\n"+options;
            if(format==QUESTION){
                // Callosum's single-question layout, including its final answer cue.
                system=ORIGINAL;
                user+="\n\n"+question+"\n\n"+END;
            }else{
                system="Classify the quoted request. Do not perform it.\n"+question;
                user+="\n\n"+END;
            }
        }
        // Separate final step even for short HMX suffixes. No direct scoring here.
        return "[{\"lab_choice\":true,\"variant\":0,\"cut\":"+CUT[format]+",\"role\":\"system\",\"content\":"+
            JSONObject.quote(system)+"},{\"role\":\"user\",\"content\":"+JSONObject.quote(user)+"}]";
    }

    static final class Result {
        final int raw, route;
        final boolean fallback;
        Result(Row row,int rotation) {
            raw=semantic(rotation,row.winner);
            double runner=Math.max(row.p[(row.winner+1)%3],row.p[(row.winner+2)%3]);
            // A large conditional score can come from almost no label mass.
            // Only validate literal A/B/C at the answer slot for a shortcut.
            fallback=field(row.raw,"top")!=32+row.winner || field(row.raw,"depth")!=0 ||
                !(row.mass>=.50 && row.p[row.winner]>=.65 && row.p[row.winner]-runner>=.25);
            route=fallback?MAIN:raw;
        }
    }
}
