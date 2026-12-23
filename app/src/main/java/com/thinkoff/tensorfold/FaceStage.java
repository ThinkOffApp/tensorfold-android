package com.thinkoff.tensorfold;

import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;

/** The chat animation (assets/stage.html), as face to face drives it. ChatActivity implements it. */
interface FaceStage {
    /** state: listening, thinking, speaking or idle. text: the whole reply so far; null keeps it, "" clears it. Any thread. */
    void faceStage(String state, String text);

    /** This phone's own voice as its microphone hears it: loudness per `stepMs`, any scale, so the face moves with it. */
    default void stageLevels(int[] levels, int stepMs) {}

    /** Before speech, on the main thread: HAL's voice when HAL is the face, else normal (this phone's offline voice). */
    void stageVoice(TextToSpeech tts, Voice normal);
}
