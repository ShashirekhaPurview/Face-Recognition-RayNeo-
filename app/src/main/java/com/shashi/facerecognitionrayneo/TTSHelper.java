package com.shashi.facerecognitionrayneo;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.util.Log;
import java.util.Locale;

public class TTSHelper implements TextToSpeech.OnInitListener {
    private static final String TAG = "RayNeoTTS"; // Search for this tag in Logcat
    private TextToSpeech tts;
    private boolean isReady = false;

    public TTSHelper(Context context) {
        Log.d(TAG, "Starting TTS Initialization...");
        tts = new TextToSpeech(context, this);
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            int result = tts.setLanguage(Locale.US);

            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.e(TAG, "ERROR: US English Language is missing or not supported on this device.");
                isReady = false;
            } else {
                Log.d(TAG, "SUCCESS: TTS Engine is ready and set to US English.");
                isReady = true;
            }
        } else {
            Log.e(TAG, "CRITICAL ERROR: TTS Initialization failed with error code: " + status);
        }
    }

    public void speak(String text) {
        Log.d(TAG, "Request to speak: [" + text + "]");

        if (!isReady) {
            Log.e(TAG, "FAILURE: TTS is not ready yet.");
            return;
        }

        if (text == null || text.isEmpty()) {
            Log.w(TAG, "WARNING: Text was empty, nothing to say.");
            return;
        }

        // QUEUE_ADD ensures it finishes the previous sentence before starting this one (smoother)
        int code = tts.speak(text, TextToSpeech.QUEUE_ADD, null, null);

        if (code == TextToSpeech.ERROR) {
            Log.e(TAG, "FAILURE: The TTS engine returned an error code.");
        } else {
            Log.d(TAG, "Sent to Audio Queue successfully.");
        }
    }

    public void shutdown() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
    }
}