package com.example.server.pdftagger;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * PDF 標籤工具的工作階段（#1251）。每份上傳一個隨機 token，綁定登入 session 的雜湊；
 * PDF 只在記憶體，下載、結束、閒置逾時或關機時立即釋放，不寫任何檔案。
 */
public final class PdfTaggerStore {

    /** 上傳上限。 */
    public static final int MAX_UPLOAD_BYTES = 40 * 1024 * 1024;
    /** 全站同時開啟的份數上限（Render 512 MB）；超過時淘汰最久沒動的那份。 */
    public static final int MAX_ACTIVE_SESSIONS = 3;
    /** 閒置多久自動清除。 */
    public static final long IDLE_TTL_MS = 15L * 60L * 1000L;

    private final SecureRandom random = new SecureRandom();
    private final LongSupplier clock;
    private final int maxSessions;
    private final long idleTtlMs;
    private final Map<String, Slot> slots = new LinkedHashMap<>();
    private ScheduledExecutorService sweeper;

    /** 一份開著的 PDF。畫頁時不佔住整個 store 的鎖。 */
    public static final class Slot {
        final String token;
        final String owner;
        final PdfSession session;
        final Object docLock = new Object();
        volatile long lastUsed;
        boolean closed;

        Slot(String token, String owner, PdfSession session, long now) {
            this.token = token;
            this.owner = owner;
            this.session = session;
            this.lastUsed = now;
        }

        public String token() {
            return token;
        }

        public PdfSession session() {
            return session;
        }

        public Object docLock() {
            return docLock;
        }
    }

    public PdfTaggerStore() {
        this(System::currentTimeMillis, MAX_ACTIVE_SESSIONS, IDLE_TTL_MS);
    }

    public PdfTaggerStore(LongSupplier clock, int maxSessions, long idleTtlMs) {
        this.clock = clock;
        this.maxSessions = Math.max(1, maxSessions);
        this.idleTtlMs = idleTtlMs;
    }

    /** 每分鐘清一次閒置逾時；關機時全部釋放。 */
    public synchronized void startSweeper() {
        if (sweeper != null) {
            return;
        }
        sweeper = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "pdf-tagger-sweeper");
            t.setDaemon(true);
            return t;
        });
        sweeper.scheduleAtFixedRate(this::evictIdle, 1, 1, TimeUnit.MINUTES);
        Runtime.getRuntime().addShutdownHook(new Thread(this::closeAll, "pdf-tagger-shutdown"));
    }

    public synchronized void stopSweeper() {
        if (sweeper != null) {
            sweeper.shutdownNow();
            sweeper = null;
        }
    }

    /** 開一份新的；回傳 token。 */
    public Slot open(String owner, String fileName, byte[] bytes) throws IOException {
        if (owner == null || owner.isEmpty()) {
            throw new IllegalArgumentException("請先登入");
        }
        evictIdle();
        PdfSession session = PdfSession.open(fileName, bytes, "");
        List<Slot> evicted = new ArrayList<>();
        Slot slot;
        synchronized (this) {
            while (slots.size() >= maxSessions) {
                Slot oldest = oldestLocked();
                slots.remove(oldest.token);
                evicted.add(oldest);
            }
            slot = new Slot(newToken(), owner, session, clock.getAsLong());
            slots.put(slot.token, slot);
        }
        evicted.forEach(PdfTaggerStore::release);
        return slot;
    }

    /** 取得同一登入 session 的那份；找不到、別人的或已關閉都視為不存在。 */
    public Slot require(String owner, String token) {
        if (owner == null || token == null || token.isEmpty()) {
            throw new IllegalArgumentException("請先上傳一份 PDF");
        }
        synchronized (this) {
            Slot slot = slots.get(token);
            if (slot == null || !slot.owner.equals(owner) || expiredLocked(slot)) {
                throw new IllegalArgumentException("這份 PDF 已經結束或逾時，請重新上傳");
            }
            slot.lastUsed = clock.getAsLong();
            return slot;
        }
    }

    /** 結束並立即釋放；回傳是否真的有關掉一份。 */
    public boolean close(String owner, String token) {
        if (owner == null || token == null) {
            return false;
        }
        Slot slot;
        synchronized (this) {
            slot = slots.get(token);
            if (slot == null || !slot.owner.equals(owner)) {
                return false;
            }
            slots.remove(token);
        }
        release(slot);
        return true;
    }

    public void evictIdle() {
        List<Slot> expired = new ArrayList<>();
        synchronized (this) {
            Iterator<Slot> it = slots.values().iterator();
            while (it.hasNext()) {
                Slot slot = it.next();
                if (expiredLocked(slot)) {
                    it.remove();
                    expired.add(slot);
                }
            }
        }
        expired.forEach(PdfTaggerStore::release);
    }

    public void closeAll() {
        List<Slot> all;
        synchronized (this) {
            all = new ArrayList<>(slots.values());
            slots.clear();
        }
        all.forEach(PdfTaggerStore::release);
    }

    public synchronized int activeCount() {
        return slots.size();
    }

    private boolean expiredLocked(Slot slot) {
        return clock.getAsLong() - slot.lastUsed > idleTtlMs;
    }

    private Slot oldestLocked() {
        Slot oldest = null;
        for (Slot slot : slots.values()) {
            if (oldest == null || slot.lastUsed < oldest.lastUsed) {
                oldest = slot;
            }
        }
        return oldest;
    }

    private static void release(Slot slot) {
        synchronized (slot.docLock) {
            if (slot.closed) {
                return;
            }
            slot.closed = true;
            try {
                slot.session.close();
            } catch (IOException ignored) {
                // 記憶體裡的文件，關閉失敗也不會留下檔案。
            }
        }
    }

    private String newToken() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 給路由用：同一份文件的操作要先拿 docLock，再檢查是否已被關閉。 */
    public static void ensureOpen(Slot slot) {
        if (slot.closed) {
            throw new IllegalArgumentException("這份 PDF 已經結束或逾時，請重新上傳");
        }
    }
}
