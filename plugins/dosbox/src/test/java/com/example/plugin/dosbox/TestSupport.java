package com.example.plugin.dosbox;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 測試共用：同步背景工作、小 .COM 程式、ZIP 產生器。 */
final class TestSupport {

    private TestSupport() {
    }

    /** 在呼叫的執行緒直接跑（測試在 EDT 呼叫時，回呼也在 EDT）。 */
    static final DosPanel.Background SYNC = new DosPanel.Background() {
        @Override
        public <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError) {
            T v;
            try {
                v = work.call();
            } catch (Throwable t) {
                if (onError != null) {
                    onError.accept(t);
                }
                return;
            }
            if (onDone != null) {
                onDone.accept(v);
            }
        }
    };

    /** 印出一行字就結束的 DOS .COM 程式（INT 21h AH=09h）。 */
    static byte[] helloCom(String text) {
        byte[] msg = (text + "\r\n$").getBytes(StandardCharsets.US_ASCII);
        byte[] code = {(byte) 0xB4, 0x09, (byte) 0xBA, 0x08, 0x01, (byte) 0xCD, 0x21, (byte) 0xC3};
        byte[] out = new byte[code.length + msg.length];
        System.arraycopy(code, 0, out, 0, code.length);
        System.arraycopy(msg, 0, out, code.length, msg.length);
        return out;
    }

    static void zip(Path zip, String[] names, byte[][] contents) throws IOException {
        try (OutputStream os = Files.newOutputStream(zip); ZipOutputStream zos = new ZipOutputStream(os)) {
            for (int i = 0; i < names.length; i++) {
                zos.putNextEntry(new ZipEntry(names[i]));
                if (contents[i] != null) {
                    zos.write(contents[i]);
                }
                zos.closeEntry();
            }
        }
    }
}
