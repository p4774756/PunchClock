package jdos.hardware;

import jdos.misc.Program;

import javax.sound.midi.MidiDevice;
import javax.sound.midi.MidiSystem;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;

public class AudioLayer {
    static private byte[] audioBuffer;
    static public SourceDataLine line;
    static private volatile boolean audioThreadExit = false;
    public static volatile boolean hostMuted = true;


    static private Thread audioThread;

    public static boolean open(int bufferSize, int freq) {
        AudioFormat format = new AudioFormat(freq, 16, 2, true, false);
        try {
            DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
            line = (SourceDataLine) AudioSystem.getLine(info);
            line.open(format, bufferSize);
            line.start();
            audioThreadExit = false;
            audioThread = new Thread() {
                public void run() {
                    while (!audioThreadExit) {
                        boolean result;
                        synchronized (Mixer.audioMutex) {
                            result = Mixer.MIXER_CallBack(0, audioBuffer, audioBuffer.length);
                        }
                        if (result) {
                            if (hostMuted || jdos.gui.MainBase.hostPaused) {
                                java.util.Arrays.fill(audioBuffer, (byte) 0);
                            }
                            line.write(audioBuffer, 0, audioBuffer.length);
                        }
                        else {
                            try {Thread.sleep(20);} catch (Exception e){}
                        }
                    }
                }
            };
            audioBuffer = new byte[512]; // this needs to be smaller than buffer size passed into open other line.write will block
            audioThread.start();
            return true;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    public static void stop() {
        audioThreadExit = true;
        Thread t = audioThread;
        if (t != null) {
            try { t.join(2000); } catch (Exception e) {}
            audioThread = null;
        }
        SourceDataLine l = line;
        if (l != null) {
            try { l.drain(); } catch (Exception e) {}
            try { l.stop(); } catch (Exception e) {}
            try { l.close(); } catch (Exception e) {}
            line = null;
        }
    }

    public static void listMidi(Program program) {
        MidiDevice.Info[] devices = MidiSystem.getMidiDeviceInfo();

        for (int i=0;i<devices.length;i++) {
            program.WriteOut("%2d\t \"%s\"\n",new Object[]{new Integer(i),devices[i].getName()});
        }
    }
}
