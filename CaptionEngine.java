package app.kindesk;

import android.content.Context;
import android.content.Intent;
import android.media.AudioFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;

/**
 * Live captions for what I say, made ON THE PHONE (Android's on-device speech recognition,
 * Android 13+). It listens to the same microphone sound the meeting already uses, so the
 * microphone is not opened twice and no sound is sent anywhere for captions. Only the
 * resulting text goes to the people in my meeting room.
 */
final class CaptionEngine {

    interface Listener {
        void onCaption(String text, boolean isFinal);

        void onCaptionsUnavailable(String reason);
    }

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private volatile OutputStream sink;
    private volatile boolean running;
    private int failures;

    CaptionEngine(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    /** True when this phone can make captions without sending sound to the internet. */
    static boolean supported(Context c) {
        return Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(c);
    }

    boolean isRunning() {
        return running;
    }

    /** Must be called on the main thread. */
    void start() {
        if (running) return;
        if (!supported(context)) {
            listener.onCaptionsUnavailable("Captions need Android 13 or newer with on-device speech recognition.");
            return;
        }
        running = true;
        failures = 0;
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
            }

            @Override
            public void onBeginningOfSpeech() {
            }

            @Override
            public void onRmsChanged(float rmsdB) {
            }

            @Override
            public void onBufferReceived(byte[] buffer) {
            }

            @Override
            public void onEndOfSpeech() {
            }

            @Override
            public void onError(int error) {
                if (!running) return;
                if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) failures++;
                if (failures >= 5) {
                    stop();
                    listener.onCaptionsUnavailable("Captions stopped: speech recognition is not working on this phone.");
                    return;
                }
                main.postDelayed(CaptionEngine.this::listen, 400);
            }

            @Override
            public void onResults(Bundle results) {
                String t = best(results);
                if (t != null && !t.isEmpty()) listener.onCaption(t, true);
                failures = 0;
                if (running) main.post(CaptionEngine.this::listen);
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                String t = best(partialResults);
                if (t != null && !t.isEmpty()) listener.onCaption(t, false);
            }

            @Override
            public void onEvent(int eventType, Bundle params) {
            }
        });
        listen();
    }

    private static String best(Bundle b) {
        if (b == null) return null;
        ArrayList<String> list = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    /** One listening session, fed from our own microphone sound through a pipe. */
    private void listen() {
        if (!running || recognizer == null) return;
        try {
            closeSink();
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
            sink = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]);
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0]);
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1);
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, Room.SAMPLE_RATE);
            recognizer.startListening(i);
            pipe[0].close(); // the recognizer keeps its own copy
        } catch (Exception e) {
            failures++;
            if (failures < 5) main.postDelayed(this::listen, 1000);
        }
    }

    /** Microphone sound (16 kHz, 16-bit mono). Called from the mic thread. */
    void feed(byte[] pcm, int length) {
        OutputStream s = sink;
        if (!running || s == null) return;
        try {
            s.write(pcm, 0, length);
        } catch (IOException e) {
            // The recognizer finished this session; the next one opens a new pipe.
        }
    }

    private void closeSink() {
        OutputStream s = sink;
        sink = null;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
                // Already closed.
            }
        }
    }

    /** Must be called on the main thread. */
    void stop() {
        running = false;
        closeSink();
        SpeechRecognizer r = recognizer;
        recognizer = null;
        if (r != null) {
            try {
                r.cancel();
                r.destroy();
            } catch (Exception ignored) {
                // Already gone.
            }
        }
    }
}
