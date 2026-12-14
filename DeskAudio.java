package app.kindesk;

import java.util.function.Consumer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;

/** Voice for the Windows app: microphone in, mixed meeting voices out. */
final class DeskAudio {

    /** Below this loudness we treat the mic as silent and send nothing (saves Wi-Fi). */
    private static final int SILENCE = 300;
    private static final long KEEP_SENDING_MS = 400;

    final AudioMixer mixer = new AudioMixer();

    private final AudioFormat format = new AudioFormat(Room.SAMPLE_RATE, 16, 1, true, false);
    private volatile boolean speakerOn;
    /** Optional listeners for recording: what is played and what the mic sends. */
    volatile java.util.function.Consumer<byte[]> heardTap;
    volatile java.util.function.Consumer<byte[]> micTap;
    private volatile boolean micOn;
    private volatile int micLevel;
    private SourceDataLine speaker;
    private TargetDataLine mic;

    /** Starts the speaker. Returns false if this computer has no sound output. */
    boolean startSpeaker() {
        try {
            SourceDataLine line = AudioSystem.getSourceDataLine(format);
            line.open(format, Room.FRAME_BYTES * 8);
            line.start();
            speaker = line;
            speakerOn = true;
            Thread t = new Thread(() -> {
                while (speakerOn) {
                    byte[] out = mixer.mix();
                    java.util.function.Consumer<byte[]> tap = heardTap;
                    if (tap != null) tap.accept(out);
                    line.write(out, 0, out.length); // waits ~20 ms, keeping time
                }
            }, "kindesk-desk-speaker");
            t.setDaemon(true);
            t.start();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    boolean isMicOn() {
        return micOn;
    }

    /** 0..100 for the little level meter. */
    int micLevel() {
        return micLevel;
    }

    /** Turns the microphone on or off. Returns false if no microphone could be opened. */
    boolean setMic(boolean on, Consumer<byte[]> send) {
        if (!on) {
            micOn = false;
            TargetDataLine m = mic;
            mic = null;
            if (m != null) {
                m.stop();
                m.close();
            }
            micLevel = 0;
            return true;
        }
        if (micOn) return true;
        try {
            TargetDataLine line = AudioSystem.getTargetDataLine(format);
            line.open(format, Room.FRAME_BYTES * 8);
            line.start();
            mic = line;
            micOn = true;
            Thread t = new Thread(() -> {
                byte[] buf = new byte[Room.FRAME_BYTES];
                long lastLoud = 0;
                while (micOn) {
                    int n = line.read(buf, 0, buf.length);
                    if (n <= 0) continue;
                    int level = Room.loudness(buf, n);
                    micLevel = Math.min(100, level / 40);
                    long now = System.currentTimeMillis();
                    if (level >= SILENCE) lastLoud = now;
                    if (now - lastLoud <= KEEP_SENDING_MS) {
                        byte[] packet = new byte[n];
                        System.arraycopy(buf, 0, packet, 0, n);
                        send.accept(packet);
                        java.util.function.Consumer<byte[]> tap = micTap;
                        if (tap != null) tap.accept(packet);
                    }
                }
            }, "kindesk-desk-mic");
            t.setDaemon(true);
            t.start();
            return true;
        } catch (Exception e) {
            micOn = false;
            return false;
        }
    }

    void stop() {
        setMic(false, null);
        speakerOn = false;
        SourceDataLine s = speaker;
        speaker = null;
        if (s != null) {
            s.stop();
            s.close();
        }
    }
}
