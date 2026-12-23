package com.thinkoff.tensorfold;

import java.util.*;
import java.util.function.Consumer;

// Stand-ins for Android callbacks and UI. SpeechLoop and SpeechText are compiled from the working tree.
class SystemClock {
    static long now;
    static long elapsedRealtime(){return now;}
}
class Looper {static Looper getMainLooper(){return null;}}
class Handler {
    record Job(long when,long order,Runnable fn){}
    static long order;
    static PriorityQueue<Job> queue = new PriorityQueue<>(Comparator.comparingLong(Job::when).thenComparingLong(Job::order));
    Handler(Looper l){}
    void post(Runnable fn){postDelayed(fn,0);}
    void postDelayed(Runnable fn,long delay){queue.add(new Job(SystemClock.now+delay,order++,fn));}
    void removeCallbacks(Runnable fn){queue.removeIf(job->job.fn()==fn);}
    static void advance(long ms){
        long end=SystemClock.now+ms;
        while(!queue.isEmpty() && queue.peek().when()<=end) {
            Job job=queue.remove();
            SystemClock.now=job.when();
            job.fn().run();
        }
        SystemClock.now=end;
    }
}
class Build {static class VERSION {static int SDK_INT=36;}}
class PackageManager {static int PERMISSION_GRANTED=0;}
class Manifest {static class permission {static String RECORD_AUDIO="audio";}}
class Log {static void i(String tag,String msg){} static void w(String tag,String msg,Throwable x){}}
class Intent {Intent(String x){} void putExtra(String key,Object val){}}
class Bundle {
    String words;
    Bundle(String s){words=s;}
    ArrayList<String> getStringArrayList(String key){return new ArrayList<>(Collections.singletonList(words));}
}
class RecognizerIntent {
    static String ACTION_RECOGNIZE_SPEECH,EXTRA_LANGUAGE_MODEL,LANGUAGE_MODEL_FREE_FORM,EXTRA_PREFER_OFFLINE,
        EXTRA_LANGUAGE,EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,EXTRA_PARTIAL_RESULTS,EXTRA_MAX_RESULTS;
}
interface RecognitionListener {
    void onReadyForSpeech(Bundle b);
    void onBeginningOfSpeech();
    void onPartialResults(Bundle b);
    void onResults(Bundle b);
    void onError(int code);
}
class SpeechRecognizer {
    static final int ERROR_AUDIO=3,ERROR_INSUFFICIENT_PERMISSIONS=9,ERROR_NO_MATCH=7,ERROR_SPEECH_TIMEOUT=6,ERROR_RECOGNIZER_BUSY=8,ERROR_SERVER_DISCONNECTED=11;
    static String RESULTS_RECOGNITION="results";
    static int starts;
    static SpeechRecognizer last;
    RecognitionListener cb;
    boolean destroyed;
    static boolean isOnDeviceRecognitionAvailable(Object s){return true;}
    static SpeechRecognizer createOnDeviceSpeechRecognizer(Object s){ return last=new SpeechRecognizer(); }
    void setRecognitionListener(RecognitionListener l){cb=l;}
    void startListening(Intent i){starts++;}
    void destroy(){destroyed=true;}
}
class Activity {
    int checkSelfPermission(String s){return 0;}
    void requestPermissions(String[] p,int i){}
}
class Voice {
    boolean isNetworkConnectionRequired(){return false;}
    Locale getLocale(){return Locale.getDefault();}
    int getQuality(){return 1;}
    int getLatency(){return 0;}
}
class UtteranceProgressListener {
    public void onDone(String id){}
}
class TextToSpeech {
    static final int SUCCESS=0,ERROR=-1,QUEUE_ADD=1;
    static String id;
    static UtteranceProgressListener listener;
    TextToSpeech(Activity a,Consumer<Integer> cb){cb.accept(0);}
    void shutdown(){}
    void stop(){}
    Voice getDefaultVoice(){return new Voice();}
    List<Voice> getVoices(){return List.of(new Voice());}
    int setVoice(Voice v){return 0;}
    void setOnUtteranceProgressListener(UtteranceProgressListener l){listener=l;}
    static int getMaxSpeechInputLength(){return 4000;}
    int speak(String text,int flag,Object params,String uid){id=uid;return 0;}
}
class PhoneControl {
    static void expect(Activity a, Intent i){}
    static long settleMs(Activity a,String line){return 0;}
    static String pick(Activity a,ArrayList<String> words){return words.get(0);}
}
public class ChatMicTest implements SpeechLoop.Host {
    String status="",stage="";
    List<String> lines=new ArrayList<>();
    SpeechLoop mic=new SpeechLoop(new Activity(),this);
    public void voiceActive(boolean b){}
    public void transcript(String line){lines.add(line);}
    public void voiceStatus(String s){status=s;}
    public void stageState(String s){stage=s;}
    public void selectVoice(TextToSpeech t,Voice v){}
    static int pass,fail;
    static void test(boolean ok,String name){if(ok)pass++;else fail++;System.out.println((ok?"PASS ":"FAIL ")+name);}
    static ChatMicTest start(){
        Handler.queue.clear();SystemClock.now=0;SpeechRecognizer.starts=0;SpeechRecognizer.last=null;
        ChatMicTest h=new ChatMicTest();
        h.mic.foreground();h.mic.toggle();Handler.advance(650);return h;
    }
    static RecognitionListener r(){return SpeechRecognizer.last.cb;}
    static void ready(){r().onReadyForSpeech(null);}
    static int count(){return SpeechRecognizer.starts;}
    static void busy(){r().onError(8);Handler.advance(350);}
    public static void main(String[] args) {
        ChatMicTest h=new ChatMicTest();
        h.mic.foreground();h.mic.toggle();
        h.mic.generationStarted();h.mic.generationFinished("Before init.",true);
        Handler.advance(650);
        test(TextToSpeech.id==null && count()==1,"No speech before TTS init and mic starts after init");
        h=start();ready();RecognitionListener old=r();old.onError(7);
        Handler.advance(149);boolean held=count()==1;
        Handler.advance(1);test(held && count()==2,"No match retries at exactly 150 ms");
        ready();old.onResults(new Bundle("old"));r().onResults(new Bundle("Draw a cat"));
        test(h.lines.equals(List.of("Draw a cat")),"Only new recognizer submits after ready");
        h.mic.generationStarted();h.mic.generationFinished("Here is a cat.",true);
        TextToSpeech.listener.onDone(TextToSpeech.id);Handler.advance(649);held=count()==2;Handler.advance(1);
        test(held && count()==3,"After TTS waits 650 ms");
        h=start();r().onError(8);Handler.advance(349);held=count()==1;Handler.advance(1);
        test(held && count()==2,"Busy retries at exactly 350 ms");
        busy();busy();busy();Handler.advance(5000);
        test(count()==4 && !h.mic.active() && h.status.contains("another app"),"Four consecutive busy errors stop after three retries");
        h.mic.toggle();Handler.advance(650);int before=count();busy();
        test(h.mic.active() && count()==before+1,"Fresh Mic tap restores the retry budget after a busy pause");
        h=start();busy();busy();busy();ready();busy();
        test(count()==5 && h.mic.active(),"Ready resets busy retries");
        h=start();ready();r().onError(7);Handler.advance(150);busy();ready();r().onResults(new Bundle("make it red"));
        test(h.lines.equals(List.of("make it red")),"No match then busy then ready delivers one line");
        h=start();for(int i=0;i<3;i++){ready();Handler.advance(2500);r().onError(i==1?6:7);Handler.advance(150);}
        test(h.mic.active() && count()==4,"Three short quiet tries (about 8 s) keep listening");
        h=start();boolean on18=false;
        while(h.mic.active() && count()<40){ready();Handler.advance(2500);if(SystemClock.now<18_000)on18=h.mic.active();r().onError(7);Handler.advance(150);}
        test(on18 && !h.mic.active() && SystemClock.now>=20_000 && SystemClock.now<24_000 && h.status.contains("20 seconds"),
             "About 20 s of quiet pauses ("+count()+" tries, "+SystemClock.now+" ms)");
        h=start();for(int i=0;i<40 && h.mic.active();i++){r().onError(7);Handler.advance(150);}
        test(!h.mic.active() && count()==30,"A recognizer that fails at once stops after 30 tries ("+count()+")");
        h=start();for(int i=0;i<5;i++){ready();Handler.advance(3000);r().onError(7);Handler.advance(150);}
        ready();r().onResults(new Bundle("draw a cat"));
        h.mic.generationStarted();h.mic.generationFinished("Here is a cat.",true);
        TextToSpeech.listener.onDone(TextToSpeech.id);Handler.advance(650);
        for(int i=0;i<5;i++){ready();Handler.advance(3000);r().onError(7);Handler.advance(150);}
        test(h.mic.active() && h.lines.equals(List.of("draw a cat")),"A heard line starts the quiet clock again");
        h=start();for(int i=0;i<7 && h.mic.active();i++){ready();Handler.advance(3000);r().onError(7);Handler.advance(150);}
        boolean paused=!h.mic.active();
        h.mic.toggle();Handler.advance(650);ready();Handler.advance(3000);r().onError(7);Handler.advance(150);
        test(paused && h.mic.active(),"A fresh Mic tap after a pause starts the quiet clock again");
        h=start();r().onError(8);h.mic.background();Handler.advance(4000);
        test(!h.mic.active() && count()==1,"Background cancels pending retry");
        h=start();r().onError(7);h.mic.stop();Handler.advance(1000);
        test(!h.mic.active() && count()==1,"Stop cancels quiet retry");
        h=start();for(int i=0;i<40 && h.mic.active();i++){ready();r().onResults(new Bundle(""));Handler.advance(150);}
        test(!h.mic.active(),"Repeated blank finals eventually pause ("+count()+" starts)");
        h=start();r().onResults(null);Handler.advance(150);
        r().onResults(new Bundle(null));Handler.advance(150);
        r().onResults(new Bundle("  "));Handler.advance(150);
        test(count()==4 && h.mic.active() && h.lines.isEmpty(),"Missing and blank results count as quiet tries and keep listening");
        System.out.println("RESULT "+pass+" passed, "+fail+" failed");if(fail>0)System.exit(1);
    }
}
