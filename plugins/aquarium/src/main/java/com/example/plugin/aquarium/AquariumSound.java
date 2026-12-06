package com.example.plugin.aquarium;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.LongSupplier;

/**
 * #1475 水族箱療癒合成音效（對齊網頁 pixel-aquarium-audio.js）：不載入音檔，全部即時合成。
 * <ul>
 *   <li><b>預設靜音</b>：只有使用者手動打開「音效」才會出聲；畫面看不到（切走分頁、視窗縮小、外掛關閉）立刻安靜。</li>
 *   <li>打開且看得到時才開一條音訊輸出與一條背景執行緒；關掉或看不到時淡出後釋放。</li>
 *   <li>各短音有節流；環境水聲音量很低並淡入淡出。</li>
 * </ul>
 */
final class AquariumSound {

    static final int RATE = 22_050;
    static final double AMBIENT_GAIN = 0.042;
    static final long FADE_MS = 380;
    static final long BUBBLE_THROTTLE_MS = 120;
    static final long SCRUB_THROTTLE_MS = 140;
    static final long FEED_THROTTLE_MS = 90;
    static final long POKE_THROTTLE_MS = 80;
    static final long TORPEDO_THROTTLE_MS = 200;
    /** 每次寫給音效卡的區塊（約 46 ms）。 */
    static final int CHUNK = 1024;
    static final int MAX_VOICES = 8;

    /** 音訊輸出（測試可換成假的）。 */
    interface Output {
        /** 打開輸出；失敗（沒有音效裝置、無頭環境）回 false，之後保持安靜。 */
        boolean open(int rate);

        void write(byte[] pcm, int len);

        void close();
    }

    /** 實際用 Java Sound 輸出 16-bit 單聲道。 */
    static final class JavaSoundOutput implements Output {
        private SourceDataLine line;

        @Override
        public boolean open(int rate) {
            try {
                AudioFormat fmt = new AudioFormat(rate, 16, 1, true, false);
                line = AudioSystem.getSourceDataLine(fmt);
                line.open(fmt, CHUNK * 2 * 4);
                line.start();
                return true;
            } catch (Exception | LinkageError e) {
                line = null;
                return false;
            }
        }

        @Override
        public void write(byte[] pcm, int len) {
            if (line != null) {
                line.write(pcm, 0, len);
            }
        }

        @Override
        public void close() {
            SourceDataLine l = line;
            line = null;
            if (l != null) {
                try {
                    l.stop();
                    l.flush();
                    l.close();
                } catch (Exception ignored) {
                    // 關不掉也不影響畫面
                }
            }
        }
    }

    private final java.util.function.Supplier<Output> outputs;
    private final LongSupplier clockMs;
    private final Random rnd = new Random();
    private final ConcurrentLinkedQueue<float[]> pending = new ConcurrentLinkedQueue<>();

    private volatile boolean enabled;
    private volatile boolean shown;
    private volatile boolean closed;
    private Thread worker;
    private long lastBubble = Long.MIN_VALUE;
    private long lastScrub = Long.MIN_VALUE;
    private long lastFeed = Long.MIN_VALUE;
    private long lastPoke = Long.MIN_VALUE;
    private long lastTorpedo = Long.MIN_VALUE;
    /** 測試用：記下排進去的短音名稱。 */
    final List<String> played = new ArrayList<>();

    AquariumSound() {
        this(JavaSoundOutput::new, System::currentTimeMillis);
    }

    AquariumSound(java.util.function.Supplier<Output> outputs, LongSupplier clockMs) {
        this.outputs = outputs;
        this.clockMs = clockMs;
    }

    boolean isEnabled() {
        return enabled;
    }

    /** 使用者的「音效」開關。 */
    synchronized void setEnabled(boolean on) {
        enabled = on;
        refresh();
    }

    /** 畫面看得到嗎（看不到就安靜並釋放資源）。 */
    synchronized void setShown(boolean visible) {
        shown = visible;
        refresh();
    }

    /** 外掛關閉：停掉並釋放，之後不再出聲。 */
    synchronized void close() {
        closed = true;
        enabled = false;
        refresh();
    }

    boolean canPlay() {
        return enabled && shown && !closed;
    }

    /** 背景執行緒還在嗎（測試用）。 */
    synchronized boolean isRunning() {
        return worker != null && worker.isAlive();
    }

    private void refresh() {
        if (canPlay()) {
            if (worker == null || !worker.isAlive()) {
                Thread t = new Thread(this::run, "pixel-aquarium-sound");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                worker = t;
                t.start();
            }
        } else {
            pending.clear();
            Thread t = worker;
            if (t != null) {
                t.interrupt();
            }
        }
    }

    // ---------------------------------------------------------------- 短音（沒打開就完全無聲）

    void playFeed() {
        long now = clockMs.getAsLong();
        if (!canPlay() || throttled(lastFeed, now, FEED_THROTTLE_MS)) {
            return;
        }
        lastFeed = now;
        queue("feed", renderFeed(rnd));
    }

    void playBubble() {
        long now = clockMs.getAsLong();
        if (!canPlay() || throttled(lastBubble, now, BUBBLE_THROTTLE_MS)) {
            return;
        }
        lastBubble = now;
        queue("bubble", renderBubble(rnd));
    }

    void playPoke() {
        long now = clockMs.getAsLong();
        if (!canPlay() || throttled(lastPoke, now, POKE_THROTTLE_MS)) {
            return;
        }
        lastPoke = now;
        queue("poke", renderPoke());
    }

    void playScrub() {
        long now = clockMs.getAsLong();
        if (!canPlay() || throttled(lastScrub, now, SCRUB_THROTTLE_MS)) {
            return;
        }
        lastScrub = now;
        queue("scrub", renderScrub(rnd));
    }

    /** 魚雷發射（#1468 接上）。 */
    void playTorpedo() {
        long now = clockMs.getAsLong();
        if (!canPlay() || throttled(lastTorpedo, now, TORPEDO_THROTTLE_MS)) {
            return;
        }
        lastTorpedo = now;
        queue("torpedo", renderTorpedo(rnd));
    }

    /** 魚雷命中（泡泡炸開）。 */
    void playTorpedoHit() {
        if (!canPlay()) {
            return;
        }
        queue("torpedo-hit", renderBubble(rnd));
    }

    static boolean throttled(long last, long now, long interval) {
        return last != Long.MIN_VALUE && now - last < interval;
    }

    private void queue(String name, float[] pcm) {
        synchronized (played) {
            played.add(name);
        }
        if (pending.size() < MAX_VOICES) {
            pending.add(pcm);
        }
    }

    // ---------------------------------------------------------------- 背景輸出

    private void run() {
        Output out = outputs.get();
        if (out == null || !out.open(RATE)) {
            return;
        }
        List<float[]> voices = new ArrayList<>();
        List<Integer> pos = new ArrayList<>();
        byte[] buf = new byte[CHUNK * 2];
        double amb = 0;
        double lp = 0;
        double lp2 = 0;
        double plinkIn = 3 + rnd.nextDouble() * 6;
        double fadeStep = 1.0 / (FADE_MS / 1000.0 * RATE);
        boolean fadingOut = false;
        try {
            while (true) {
                boolean want = canPlay() && !Thread.currentThread().isInterrupted();
                if (!want) {
                    fadingOut = true;
                }
                float[] v;
                while (!fadingOut && (v = pending.poll()) != null) {
                    if (voices.size() < MAX_VOICES) {
                        voices.add(v);
                        pos.add(0);
                    }
                }
                plinkIn -= CHUNK / (double) RATE;
                if (!fadingOut && plinkIn <= 0) {
                    plinkIn = 6 + rnd.nextDouble() * 10;
                    voices.add(renderPlink(rnd));
                    pos.add(0);
                }
                for (int i = 0; i < CHUNK; i++) {
                    double target = fadingOut ? 0 : 1;
                    amb += Math.max(-fadeStep, Math.min(fadeStep, target - amb));
                    // 柔和的低頻水聲：白噪音過兩次低通
                    double n = rnd.nextDouble() * 2 - 1;
                    lp += (n - lp) * 0.06;
                    lp2 += (lp - lp2) * 0.08;
                    double s = lp2 * 3.2 * AMBIENT_GAIN * amb;
                    for (int k = voices.size() - 1; k >= 0; k--) {
                        float[] vv = voices.get(k);
                        int p = pos.get(k);
                        if (p >= vv.length) {
                            voices.remove(k);
                            pos.remove(k);
                            continue;
                        }
                        s += vv[p] * amb;
                        pos.set(k, p + 1);
                    }
                    int pcm = (int) Math.round(Math.max(-1, Math.min(1, s)) * 32767);
                    buf[i * 2] = (byte) pcm;
                    buf[i * 2 + 1] = (byte) (pcm >> 8);
                }
                out.write(buf, buf.length);
                if (fadingOut && amb <= 0) {
                    return;
                }
            }
        } finally {
            out.close();
            synchronized (this) {
                if (worker == Thread.currentThread()) {
                    worker = null;
                }
            }
            if (canPlay()) {
                // 淡出途中又被打開：再起一次
                synchronized (this) {
                    refresh();
                }
            }
        }
    }

    // ---------------------------------------------------------------- 合成（純函式，方便測試）

    /** 正弦／三角波，頻率指數滑到 freqEnd，帶快起慢收的包絡。 */
    static void addTone(float[] out, String type, double freq, double freqEnd, double glide, double dur,
                        double peak, double attack) {
        int n = Math.min(out.length, (int) (dur * RATE));
        double phase = 0;
        for (int i = 0; i < n; i++) {
            double t = i / (double) RATE;
            double f = freqEnd > 0 && glide > 0
                    ? freq * Math.pow(freqEnd / freq, Math.min(1, t / glide)) : freq;
            phase += 2 * Math.PI * f / RATE;
            double w = "triangle".equals(type)
                    ? 2 / Math.PI * Math.asin(Math.sin(phase)) : Math.sin(phase);
            out[i] += (float) (w * envelope(t, attack, dur) * peak);
        }
    }

    /** 柔和噪音（帶通近似），短短一下。 */
    static void addNoise(float[] out, Random r, double dur, double peak, double smooth) {
        int n = Math.min(out.length, (int) (dur * RATE));
        double acc = 0;
        double hp = 0;
        for (int i = 0; i < n; i++) {
            double t = i / (double) RATE;
            acc += ((r.nextDouble() * 2 - 1) - acc) * smooth;
            double band = acc - hp;
            hp += (acc - hp) * 0.05;
            out[i] += (float) (band * 3 * envelope(t, 0.005, dur) * peak);
        }
    }

    static double envelope(double t, double attack, double dur) {
        if (t < attack) {
            return t / attack;
        }
        double rel = Math.max(1e-3, dur - attack);
        return Math.max(0, Math.exp(-4.5 * (t - attack) / rel) - Math.exp(-4.5));
    }

    static float[] renderFeed(Random r) {
        float[] o = new float[(int) (0.22 * RATE)];
        addNoise(o, r, 0.09, 0.05, 0.35);
        addTone(o, "sine", 240, 110, 0.16, 0.2, 0.09, 0.01);
        return o;
    }

    static float[] renderBubble(Random r) {
        float[] o = new float[(int) (0.16 * RATE)];
        addTone(o, "sine", 420 + r.nextDouble() * 180, 760 + r.nextDouble() * 200, 0.1, 0.14, 0.07, 0.008);
        return o;
    }

    static float[] renderPoke() {
        float[] o = new float[(int) (0.15 * RATE)];
        addTone(o, "triangle", 620, 880, 0.08, 0.12, 0.05, 0.006);
        addTone(o, "sine", 980, 520, 0.1, 0.13, 0.04, 0.006);
        return o;
    }

    static float[] renderScrub(Random r) {
        float[] o = new float[(int) (0.08 * RATE)];
        addNoise(o, r, 0.05, 0.07, 0.6);
        return o;
    }

    static float[] renderTorpedo(Random r) {
        float[] o = new float[(int) (0.3 * RATE)];
        addNoise(o, r, 0.22, 0.04, 0.25);
        addTone(o, "sine", 320, 140, 0.25, 0.28, 0.06, 0.01);
        return o;
    }

    static float[] renderPlink(Random r) {
        float[] o = new float[(int) (0.34 * RATE)];
        addTone(o, "sine", 380 + r.nextDouble() * 260, 240 + r.nextDouble() * 80, 0.2, 0.32, 0.025, 0.01);
        return o;
    }
}
