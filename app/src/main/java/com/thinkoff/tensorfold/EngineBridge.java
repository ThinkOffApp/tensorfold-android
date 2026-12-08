package com.thinkoff.tensorfold;
final class EngineBridge {
 interface Stream { void token(byte[] text); }
 private static final boolean loaded; static {boolean ok=false;try{System.loadLibrary("tensorfold_chat");ok=true;}catch(UnsatisfiedLinkError e){}loaded=ok;}
 static boolean ready(){return loaded;}
 static void generate(String model,String prompt,Stream stream){if(!loaded)throw new IllegalStateException("Native engine unavailable");generateNative(model,prompt.getBytes(java.nio.charset.StandardCharsets.UTF_8),stream);}
 static void stop(){if(loaded)stopNative();} static void reset(){if(loaded)resetNative();}
 private static native void generateNative(String model,byte[] prompt,Stream stream);private static native void stopNative();private static native void resetNative();
}
