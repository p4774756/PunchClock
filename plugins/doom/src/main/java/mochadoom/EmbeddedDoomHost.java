package mochadoom;

import doom.DoomMain;
import doom.event_t;
import doom.evtype_t;
import g.Signals;
import s.AbstractDoomAudio;

import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Host bridge for running Mocha Doom embedded inside a Swing JPanel.
 * Handles framebuffer callbacks, mute-by-default audio, auto-pause,
 * keyboard forwarding, redirected save files, and clean stop/restart.
 */
public final class EmbeddedDoomHost {

    private static volatile EmbeddedDoomHost currentHost;

    private final Path saveDir;
    private final Consumer<BufferedImage> frameConsumer;
    private final Runnable onQuit;
    private final Consumer<String> onError;

    private final AtomicBoolean stopRequested = new AtomicBoolean(false);
    private volatile boolean paused = false;
    private volatile boolean muted = true;
    private volatile boolean running = false;
    private volatile DoomMain<?, ?> doomMain;
    private volatile Thread gameThread;
    private BufferedImage frameBuffer;

    public EmbeddedDoomHost(Path saveDir,
                            Consumer<BufferedImage> frameConsumer,
                            Runnable onQuit,
                            Consumer<String> onError) {
        this.saveDir = Objects.requireNonNull(saveDir, "saveDir");
        this.frameConsumer = Objects.requireNonNull(frameConsumer, "frameConsumer");
        this.onQuit = onQuit;
        this.onError = onError;
    }

    public static EmbeddedDoomHost current() {
        return currentHost;
    }

    static void setCurrent(EmbeddedDoomHost host) {
        currentHost = host;
    }

    public static boolean isCurrentMuted() {
        EmbeddedDoomHost h = currentHost;
        return h != null && h.isMuted();
    }

    public static String resolveTranmapFile() {
        EmbeddedDoomHost h = currentHost;
        if (h == null) {
            return "tranmap.dat";
        }
        Path dir = h.saveDir.getParent() != null ? h.saveDir.getParent().resolve("config") : h.saveDir;
        try {
            Files.createDirectories(dir);
        } catch (IOException ignored) {
        }
        return dir.resolve("tranmap.dat").toAbsolutePath().toString();
    }

    public static String resolveSaveFile(int slot) {
        EmbeddedDoomHost h = currentHost;
        if (h == null) {
            return "doomsav" + slot + ".dsg";
        }
        try {
            Files.createDirectories(h.saveDir);
        } catch (IOException ignored) {
        }
        return h.saveDir.resolve("doomsav" + slot + ".dsg").toAbsolutePath().toString();
    }

    public synchronized void start(List<String> args) {
        if (running) {
            throw new IllegalStateException("Doom session already running");
        }
        stopRequested.set(false);
        paused = false;
        running = true;
        String[] argv = args.toArray(new String[0]);
        Thread t = new Thread(() -> runSession(argv), "syshelper-doom-engine");
        t.setDaemon(true);
        this.gameThread = t;
        t.start();
    }

    private void runSession(String[] argv) {
        String errorMessage = null;
        try {
            Engine.startEmbedded(this, argv);
        } catch (DoomExitException ex) {
            if (ex.getExitCode() != 0 && !stopRequested.get()) {
                errorMessage = ex.getMessage();
            }
        } catch (Throwable t) {
            if (!stopRequested.get()) {
                errorMessage = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            }
        } finally {
            running = false;
            doomMain = null;
            if (currentHost == this) {
                currentHost = null;
            }
            if (errorMessage != null) {
                if (onError != null) {
                    onError.accept(errorMessage);
                }
            } else if (onQuit != null) {
                onQuit.run();
            }
        }
    }

    void attachDoom(DoomMain<?, ?> doom) {
        this.doomMain = doom;
        applyMuteToAudio();
    }

    void onFrame(Image screenImage) {
        if (screenImage == null || stopRequested.get()) {
            return;
        }
        int w = screenImage.getWidth(null);
        int h = screenImage.getHeight(null);
        if (w <= 0 || h <= 0) {
            return;
        }
        BufferedImage copy = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = copy.createGraphics();
        try {
            g.drawImage(screenImage, 0, 0, null);
        } finally {
            g.dispose();
        }
        this.frameBuffer = copy;
        frameConsumer.accept(copy);
    }

    public BufferedImage getLatestFrame() {
        return frameBuffer;
    }

    public void postKeyDown(Signals.ScanCode sc) {
        DoomMain<?, ?> dm = this.doomMain;
        if (dm == null || sc == null || sc == Signals.ScanCode.SC_NULL || paused || stopRequested.get()) {
            return;
        }
        dm.PostEvent(new event_t.keyevent_t(evtype_t.ev_keydown, sc));
    }

    public void postKeyUp(Signals.ScanCode sc) {
        DoomMain<?, ?> dm = this.doomMain;
        if (dm == null || sc == null || sc == Signals.ScanCode.SC_NULL || stopRequested.get()) {
            return;
        }
        dm.PostEvent(new event_t.keyevent_t(evtype_t.ev_keyup, sc));
    }

    public boolean isMuted() {
        return muted;
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
        applyMuteToAudio();
    }

    private void applyMuteToAudio() {
        DoomMain<?, ?> dm = this.doomMain;
        if (dm != null && dm.doomSound instanceof AbstractDoomAudio) {
            ((AbstractDoomAudio) dm.doomSound).setHostMuted(muted);
        }
    }

    public boolean isPaused() {
        return paused;
    }

    public void setPaused(boolean paused) {
        if (this.paused == paused) {
            return;
        }
        this.paused = paused;
        DoomMain<?, ?> dm = this.doomMain;
        if (dm != null && dm.doomSound != null) {
            try {
                if (paused) {
                    dm.doomSound.PauseSound();
                } else if (!muted) {
                    dm.doomSound.ResumeSound();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public boolean isStopRequested() {
        return stopRequested.get();
    }

    public boolean isRunning() {
        return running;
    }

    public void requestStop() {
        stopRequested.set(true);
        paused = false;
        Thread t = this.gameThread;
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
            try {
                t.join(2500L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
