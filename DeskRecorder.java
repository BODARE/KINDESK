package app.kindesk;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.function.Supplier;

/**
 * Local meeting recording on Windows: what this meeting window shows plus what you hear
 * (everyone's voices and your own microphone), saved as an .avi video (Motion-JPEG + PCM sound)
 * that plays in VLC, Windows Media Player and most editors. Nothing is uploaded anywhere.
 *
 * Very long meetings are split into parts of about 1.8 GB.
 */
final class DeskRecorder {

    static final int FPS = 5;
    private static final int SAMPLE_RATE = Room.SAMPLE_RATE;   // 16 kHz, 16-bit, mono
    private static final int BYTES_PER_SEC = SAMPLE_RATE * 2;
    private static final long PART_LIMIT = 1_800_000_000L;

    interface Listener {
        void onRecordingProblem(String message);
    }

    private final Supplier<BufferedImage> frames;
    private final Listener listener;
    private final File folder;
    private final String baseName;
    private final List<File> files = new ArrayList<>();
    private final ArrayDeque<byte[]> micFrames = new ArrayDeque<>();
    private final ByteBufferOut audio = new ByteBufferOut();

    private volatile boolean running;
    private Thread thread;
    private AviWriter writer;
    private int width;
    private int height;
    private long started;
    private long audioWritten;
    private int part = 1;

    /** @param frames called on the recorder thread; returns the current picture of the meeting window */
    DeskRecorder(Supplier<BufferedImage> frames, Listener listener) {
        this.frames = frames;
        this.listener = listener;
        String home = System.getProperty("user.home", ".");
        File videos = new File(home, "Videos");
        if (!videos.isDirectory()) videos = new File(home);
        this.folder = new File(videos, "Kindesk recordings");
        this.baseName = "Kindesk meeting " + new SimpleDateFormat("yyyy-MM-dd HH.mm.ss").format(new Date());
    }

    File folder() {
        return folder;
    }

    List<File> files() {
        return files;
    }

    boolean isRunning() {
        return running;
    }

    void start() throws IOException {
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Could not create " + folder);
        BufferedImage first = frames.get();
        if (first == null) throw new IOException("Nothing to record yet");
        width = Math.max(2, first.getWidth() & ~1);
        height = Math.max(2, first.getHeight() & ~1);
        openPart();
        running = true;
        started = System.currentTimeMillis();
        thread = new Thread(this::loop, "kindesk-recorder");
        thread.setDaemon(true);
        thread.start();
    }

    private void openPart() throws IOException {
        String name = baseName + (part > 1 ? " part " + part : "") + ".avi";
        File f = new File(folder, name);
        writer = new AviWriter(f, width, height, FPS);
        files.add(f);
    }

    /** Mixed meeting sound (20 ms packets) from the speaker. */
    void addHeard(byte[] pcm) {
        if (!running) return;
        byte[] mic;
        synchronized (micFrames) {
            mic = micFrames.pollFirst();
        }
        byte[] mixed = pcm;
        if (mic != null) {
            mixed = new byte[pcm.length];
            int n = Math.min(pcm.length, mic.length) / 2;
            for (int i = 0; i < pcm.length / 2; i++) {
                int a = (short) ((pcm[2 * i] & 0xFF) | (pcm[2 * i + 1] << 8));
                int b = i < n ? (short) ((mic[2 * i] & 0xFF) | (mic[2 * i + 1] << 8)) : 0;
                int s = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, a + b));
                mixed[2 * i] = (byte) s;
                mixed[2 * i + 1] = (byte) (s >> 8);
            }
        }
        audio.write(mixed);
    }

    /** My own microphone (20 ms packets), mixed into the recording. */
    void addMic(byte[] pcm) {
        if (!running) return;
        synchronized (micFrames) {
            micFrames.addLast(pcm.clone());
            while (micFrames.size() > 25) micFrames.pollFirst();
        }
    }

    private void loop() {
        long frameNo = 0;
        try {
            while (running) {
                long due = started + (frameNo * 1000L) / FPS;
                long wait = due - System.currentTimeMillis();
                if (wait > 0) Thread.sleep(wait);
                BufferedImage img = frames.get();
                if (img != null) {
                    byte[] jpeg = DeskShare.jpeg(fit(img), 0.55f);
                    writer.addVideo(jpeg);
                }
                frameNo++;
                // Sound up to now, padded with silence if the speaker had nothing, so picture and sound stay in sync.
                long shouldHave = ((System.currentTimeMillis() - started) * BYTES_PER_SEC / 1000) & ~1L;
                int need = (int) Math.max(0, shouldHave - audioWritten);
                if (need > 0) {
                    byte[] chunk = audio.take(need);
                    writer.addAudio(chunk);
                    audioWritten += chunk.length;
                }
                if (writer.size() > PART_LIMIT) {
                    writer.close();
                    part++;
                    openPart();
                }
            }
        } catch (InterruptedException ignored) {
            // Stopped.
        } catch (Exception e) {
            running = false;
            listener.onRecordingProblem("Recording stopped: " + e.getMessage());
        } finally {
            try {
                if (writer != null) writer.close();
            } catch (IOException ignored) {
                // Already closed.
            }
        }
    }

    /** Every frame has the same size: the window picture is scaled into it with black edges. */
    private BufferedImage fit(BufferedImage src) {
        if (src.getWidth() == width && src.getHeight() == height && src.getType() == BufferedImage.TYPE_INT_RGB) return src;
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        double k = Math.min(width / (double) src.getWidth(), height / (double) src.getHeight());
        int w = (int) Math.round(src.getWidth() * k);
        int h = (int) Math.round(src.getHeight() * k);
        g.drawImage(src, (width - w) / 2, (height - h) / 2, w, h, null);
        g.dispose();
        return out;
    }

    /** Stops and finishes the file(s). Waits briefly for the last frame. */
    void stop() {
        running = false;
        Thread t = thread;
        if (t != null) {
            t.interrupt();
            try {
                t.join(3000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Thread-safe growing byte buffer for sound. */
    private static final class ByteBufferOut {
        private byte[] buf = new byte[BYTES_PER_SEC * 4];
        private int len;

        synchronized void write(byte[] b) {
            if (len + b.length > buf.length) {
                if (len + b.length > BYTES_PER_SEC * 20) { // more than 20 s behind: drop the oldest
                    int drop = len + b.length - BYTES_PER_SEC * 10;
                    drop = Math.min(drop, len) & ~1;
                    System.arraycopy(buf, drop, buf, 0, len - drop);
                    len -= drop;
                }
                if (len + b.length > buf.length) {
                    byte[] bigger = new byte[Math.max(buf.length * 2, len + b.length)];
                    System.arraycopy(buf, 0, bigger, 0, len);
                    buf = bigger;
                }
            }
            System.arraycopy(b, 0, buf, len, b.length);
            len += b.length;
        }

        /** Exactly n bytes: what is there, then silence. */
        synchronized byte[] take(int n) {
            byte[] out = new byte[n];
            int k = Math.min(n, len);
            System.arraycopy(buf, 0, out, 0, k);
            System.arraycopy(buf, k, buf, 0, len - k);
            len -= k;
            return out;
        }
    }

    // ------------------------------------------------------------------ AVI file

    /** Minimal AVI 1.0 writer: one Motion-JPEG video stream and one 16 kHz mono PCM sound stream. */
    static final class AviWriter {
        private final RandomAccessFile f;
        private final int width;
        private final int height;
        private final int fps;
        private final List<long[]> index = new ArrayList<>(); // {type 0/1, offset from movi, size}
        private long moviStart;
        private int videoFrames;
        private long audioBytes;
        private int maxChunk;

        AviWriter(File file, int width, int height, int fps) throws IOException {
            this.width = width;
            this.height = height;
            this.fps = fps;
            f = new RandomAccessFile(file, "rw");
            f.setLength(0);
            writeHeaders();
        }

        long size() throws IOException {
            return f.length();
        }

        private static byte[] fourcc(String s) {
            return s.getBytes(StandardCharsets.US_ASCII);
        }

        private ByteBuffer le(int n) {
            return ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN);
        }

        private void writeHeaders() throws IOException {
            ByteBuffer b = le(12 + 12 + 64 + 12 + 64 + 48 + 12 + 64 + 26 + 12);
            b.put(fourcc("RIFF")).putInt(0).put(fourcc("AVI "));
            int hdrlSize = 4 + 64 + 12 + 64 + 48 + 12 + 64 + 26;
            b.put(fourcc("LIST")).putInt(hdrlSize).put(fourcc("hdrl"));
            // avih
            b.put(fourcc("avih")).putInt(56);
            b.putInt(1_000_000 / fps).putInt(0).putInt(0).putInt(0x10) // has index
                    .putInt(0).putInt(0).putInt(2).putInt(0).putInt(width).putInt(height)
                    .putInt(0).putInt(0).putInt(0).putInt(0);
            // video stream
            b.put(fourcc("LIST")).putInt(4 + 64 + 48).put(fourcc("strl"));
            b.put(fourcc("strh")).putInt(56).put(fourcc("vids")).put(fourcc("MJPG"))
                    .putInt(0).putShort((short) 0).putShort((short) 0).putInt(0)
                    .putInt(1).putInt(fps).putInt(0).putInt(0).putInt(0).putInt(-1).putInt(0)
                    .putShort((short) 0).putShort((short) 0).putShort((short) width).putShort((short) height);
            b.put(fourcc("strf")).putInt(40).putInt(40).putInt(width).putInt(height)
                    .putShort((short) 1).putShort((short) 24).put(fourcc("MJPG"))
                    .putInt(width * height * 3).putInt(0).putInt(0).putInt(0).putInt(0);
            // sound stream
            b.put(fourcc("LIST")).putInt(4 + 64 + 26).put(fourcc("strl"));
            b.put(fourcc("strh")).putInt(56).put(fourcc("auds")).putInt(0)
                    .putInt(0).putShort((short) 0).putShort((short) 0).putInt(0)
                    .putInt(2).putInt(BYTES_PER_SEC).putInt(0).putInt(0).putInt(0).putInt(-1).putInt(2)
                    .putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0);
            b.put(fourcc("strf")).putInt(18).putShort((short) 1).putShort((short) 1)
                    .putInt(SAMPLE_RATE).putInt(BYTES_PER_SEC).putShort((short) 2).putShort((short) 16)
                    .putShort((short) 0);
            // movi list
            b.put(fourcc("LIST")).putInt(0).put(fourcc("movi"));
            f.write(b.array(), 0, b.position());
            moviStart = f.getFilePointer() - 4; // offsets in idx1 count from the "movi" word
        }

        private void chunk(String id, int type, byte[] data) throws IOException {
            long offset = f.getFilePointer() - moviStart;
            ByteBuffer h = le(8);
            h.put(fourcc(id)).putInt(data.length);
            f.write(h.array());
            f.write(data);
            if ((data.length & 1) == 1) f.write(0);
            index.add(new long[]{type, offset, data.length});
            maxChunk = Math.max(maxChunk, data.length);
        }

        void addVideo(byte[] jpeg) throws IOException {
            chunk("00dc", 0, jpeg);
            videoFrames++;
        }

        void addAudio(byte[] pcm) throws IOException {
            if (pcm.length == 0) return;
            chunk("01wb", 1, pcm);
            audioBytes += pcm.length;
        }

        void close() throws IOException {
            long moviEnd = f.getFilePointer();
            ByteBuffer idx = le(8 + index.size() * 16);
            idx.put(fourcc("idx1")).putInt(index.size() * 16);
            for (long[] e : index) {
                idx.put(fourcc(e[0] == 0 ? "00dc" : "01wb")).putInt(0x10).putInt((int) e[1]).putInt((int) e[2]);
            }
            f.write(idx.array());
            long end = f.getFilePointer();
            // Patch sizes and counts.
            patch(4, (int) (end - 8));                       // RIFF size
            patch(moviStart - 4, (int) (moviEnd - moviStart)); // movi LIST size
            patch(12 + 12 + 8 + 16, videoFrames);            // avih total frames
            patch(12 + 12 + 8 + 28, maxChunk);               // avih suggested buffer
            long vStrh = 12 + 12 + 64 + 12 + 8;
            patch(vStrh + 32, videoFrames);                  // video length
            patch(vStrh + 36, maxChunk);
            long aStrh = 12 + 12 + 64 + 12 + 64 + 48 + 12 + 8;
            patch(aStrh + 32, (int) (audioBytes / 2));       // sound length in samples
            patch(aStrh + 36, maxChunk);
            f.close();
        }

        private void patch(long pos, int value) throws IOException {
            f.seek(pos);
            ByteBuffer b = le(4);
            b.putInt(value);
            f.write(b.array());
            f.seek(f.length());
        }
    }
}
