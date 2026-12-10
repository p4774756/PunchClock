package com.example.plugin.gb;

import eu.rekawek.coffeegb.Gameboy;
import eu.rekawek.coffeegb.sound.SoundOutput;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/**
 * 音效輸出（#1668）：預設靜音——靜音時完全不開音效裝置，{@link #play} 直接返回。
 * 開啟音效時才在模擬器執行緒開 44.1 kHz 8-bit 立體聲輸出；裝置緩衝滿了就丟樣本（不阻塞、不忙等），
 * 開不了裝置就自動維持靜音。
 */
final class GbSound implements SoundOutput {

    static final int SAMPLE_RATE = 44100;
    private static final AudioFormat FORMAT = new AudioFormat(AudioFormat.Encoding.PCM_UNSIGNED, SAMPLE_RATE, 8, 2, 2,
            SAMPLE_RATE, false);
    private static final int DIVIDER = Gameboy.TICKS_PER_SEC / SAMPLE_RATE;
    private static final int CHUNK = 2048;

    private volatile boolean enabled;
    private volatile boolean failed;
    private SourceDataLine line;
    private final byte[] buffer = new byte[CHUNK];
    private int pos;
    private int tick;
    private boolean playing;

    void setEnabled(boolean on) {
        enabled = on;
        if (on) {
            failed = false;
        }
    }

    boolean enabled() {
        return enabled;
    }

    /** 測試用：音效裝置有沒有開。 */
    boolean lineOpen() {
        return line != null;
    }

    @Override
    public void start() {
        playing = true;
    }

    @Override
    public void stop() {
        playing = false;
    }

    @Override
    public void play(int left, int right) {
        if (!enabled || failed) {
            if (line != null) {
                close();
            }
            return;
        }
        if (tick++ != 0) {
            tick %= DIVIDER;
            return;
        }
        if (line == null && !open()) {
            return;
        }
        buffer[pos++] = (byte) (playing ? left : 0);
        buffer[pos++] = (byte) (playing ? right : 0);
        if (pos >= CHUNK) {
            if (line.available() >= CHUNK) {
                line.write(buffer, 0, CHUNK);
            }
            pos = 0;
        }
    }

    private boolean open() {
        try {
            SourceDataLine l = AudioSystem.getSourceDataLine(FORMAT);
            l.open(FORMAT, CHUNK * 4);
            l.start();
            line = l;
            return true;
        } catch (Exception | LinkageError e) {
            failed = true;
            return false;
        }
    }

    /** 模擬器執行緒結束時呼叫。 */
    void close() {
        SourceDataLine l = line;
        line = null;
        pos = 0;
        if (l != null) {
            try {
                l.stop();
                l.close();
            } catch (RuntimeException ignored) {
                // 關不掉也沒關係
            }
        }
    }
}
