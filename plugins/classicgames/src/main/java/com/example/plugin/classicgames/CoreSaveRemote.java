package com.example.plugin.classicgames;

import com.example.plugin.PluginContext;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * 接主程式的雲端存檔 API（#1661，{@code PluginContext.cloudSaves()}）。全部用反射呼叫：
 * 外掛 jar 裡不直接參照新 API，舊主程式（沒有這個 API）照樣能載入外掛、通過相容檢查，只是 {@link SaveRemote#from}
 * 回傳 {@link SaveRemote#NONE}。
 */
final class CoreSaveRemote implements SaveRemote {

    static final String API_CLASS = "com.example.plugin.CloudSaves";
    static final String INFO_CLASS = "com.example.plugin.CloudSaveInfo";

    private final PluginContext context;
    private final Method cloudSaves;
    private final Method isAvailable;
    private final Method list;
    private final Method download;
    private final Method upload;
    private final Method slot;
    private final Method sizeBytes;
    private final Method updatedAt;
    private final Method sha256;
    /** 主程式的 {@code CloudSaves.forAccount}（存檔槽）；沒有時為 null。 */
    private final Method forAccount;
    /** 存檔槽名稱；null 為預設槽。 */
    private final String profile;

    private CoreSaveRemote(CoreSaveRemote base, String profile) {
        this.context = base.context;
        this.cloudSaves = base.cloudSaves;
        this.isAvailable = base.isAvailable;
        this.list = base.list;
        this.download = base.download;
        this.upload = base.upload;
        this.slot = base.slot;
        this.sizeBytes = base.sizeBytes;
        this.updatedAt = base.updatedAt;
        this.sha256 = base.sha256;
        this.forAccount = base.forAccount;
        this.profile = profile;
    }

    private CoreSaveRemote(PluginContext context) throws ReflectiveOperationException {
        this.context = context;
        this.profile = null;
        ClassLoader core = PluginContext.class.getClassLoader();
        Class<?> api = Class.forName(API_CLASS, false, core);
        Class<?> info = Class.forName(INFO_CLASS, false, core);
        this.cloudSaves = PluginContext.class.getMethod("cloudSaves");
        this.isAvailable = api.getMethod("isAvailable");
        this.list = api.getMethod("list");
        this.download = api.getMethod("download", String.class);
        this.upload = api.getMethod("upload", String.class, byte[].class);
        this.slot = info.getMethod("slot");
        this.sizeBytes = info.getMethod("sizeBytes");
        this.updatedAt = info.getMethod("updatedAt");
        this.sha256 = info.getMethod("sha256");
        Method fa;
        try {
            fa = api.getMethod("forAccount", String.class);
        } catch (NoSuchMethodException e) {
            fa = null;
        }
        this.forAccount = fa;
    }

    @Override
    public SaveRemote forProfile(String name) {
        return new CoreSaveRemote(this, name);
    }

    /** 主程式沒有雲端存檔 API 時回傳 {@link SaveRemote#NONE}。 */
    static SaveRemote of(PluginContext context) {
        try {
            return new CoreSaveRemote(context);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return NONE;
        }
    }

    private Object saves() throws IOException {
        Object s = call(context, cloudSaves);
        if (s == null) {
            throw new IOException("未啟用雲端連線");
        }
        if (profile != null && forAccount != null) {
            Object scoped = call(s, forAccount, profile);
            if (scoped != null) {
                return scoped;
            }
        }
        return s;
    }

    private static Object call(Object target, Method m, Object... args) throws IOException {
        try {
            return m.invoke(target, args);
        } catch (InvocationTargetException e) {
            Throwable c = e.getCause();
            if (c instanceof IOException) {
                throw (IOException) c;
            }
            throw new IOException(c == null ? e.toString() : String.valueOf(c.getMessage()), c);
        } catch (IllegalAccessException | RuntimeException e) {
            throw new IOException("雲端存檔無法使用：" + e, e);
        }
    }

    @Override
    public boolean available() {
        try {
            return Boolean.TRUE.equals(call(saves(), isAvailable));
        } catch (IOException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    @Override
    public Meta info(String wanted) throws IOException {
        Object all = call(saves(), list);
        if (all instanceof Iterable) {
            for (Object i : (Iterable<?>) all) {
                if (i != null && wanted.equals(call(i, slot))) {
                    return meta(i);
                }
            }
        }
        return null;
    }

    @Override
    public byte[] download(String s) throws IOException {
        return (byte[]) call(saves(), download, s);
    }

    @Override
    public Meta upload(String s, byte[] zip) throws IOException {
        return meta(call(saves(), upload, s, zip));
    }

    private Meta meta(Object i) throws IOException {
        if (i == null) {
            throw new IOException("雲端回應格式不正確");
        }
        return new Meta(((Number) call(i, sizeBytes)).longValue(), ((Number) call(i, updatedAt)).longValue(),
                (String) call(i, sha256));
    }
}
