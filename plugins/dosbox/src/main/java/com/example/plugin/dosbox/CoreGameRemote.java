package com.example.plugin.dosbox;

import com.example.plugin.PluginContext;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * 接主程式的私人雲端遊戲庫 API（#1665，{@code PluginContext.cloudGames()}）。全部用反射呼叫：
 * 外掛 jar 裡不直接參照新 API，舊主程式照樣能載入外掛，只是 {@link GameRemote#from} 回傳 {@link GameRemote#NONE}。
 */
final class CoreGameRemote implements GameRemote {

    static final String API_CLASS = "com.example.plugin.CloudGames";
    static final String INFO_CLASS = "com.example.plugin.CloudGameInfo";

    private final PluginContext context;
    private final String platform;
    private final Method cloudGames;
    private final Method isAvailable;
    private final Method list;
    private final Method download;
    private final Method upload;
    private final Method delete;
    private final Method id;
    private final Method name;
    private final Method ext;
    private final Method sizeBytes;
    private final Method sha256;
    private final Method updatedAt;

    private CoreGameRemote(PluginContext context, String platform) throws ReflectiveOperationException {
        this.context = context;
        this.platform = platform;
        ClassLoader core = PluginContext.class.getClassLoader();
        Class<?> api = Class.forName(API_CLASS, false, core);
        Class<?> info = Class.forName(INFO_CLASS, false, core);
        this.cloudGames = PluginContext.class.getMethod("cloudGames");
        this.isAvailable = api.getMethod("isAvailable");
        this.list = api.getMethod("list", String.class);
        this.download = api.getMethod("download", String.class, String.class, Path.class, BiConsumer.class);
        this.upload = api.getMethod("upload", String.class, String.class, String.class, Path.class, BiConsumer.class);
        this.delete = api.getMethod("delete", String.class, String.class);
        this.id = info.getMethod("id");
        this.name = info.getMethod("name");
        this.ext = info.getMethod("ext");
        this.sizeBytes = info.getMethod("sizeBytes");
        this.sha256 = info.getMethod("sha256");
        this.updatedAt = info.getMethod("updatedAt");
    }

    /** 主程式沒有雲端遊戲庫 API 時回傳 {@link GameRemote#NONE}。 */
    static GameRemote of(PluginContext context, String platform) {
        try {
            return new CoreGameRemote(context, platform);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return NONE;
        }
    }

    private Object games() throws IOException {
        Object g = call(context, cloudGames);
        if (g == null) {
            throw new IOException("未啟用雲端連線");
        }
        return g;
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
            throw new IOException("雲端遊戲庫無法使用：" + e, e);
        }
    }

    @Override
    public boolean available() {
        try {
            return Boolean.TRUE.equals(call(games(), isAvailable));
        } catch (IOException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    @Override
    public List<Game> list() throws IOException {
        Object all = call(games(), list, platform);
        List<Game> out = new ArrayList<>();
        if (all instanceof Iterable) {
            for (Object i : (Iterable<?>) all) {
                if (i != null) {
                    out.add(game(i));
                }
            }
        }
        return out;
    }

    @Override
    public Game download(String gameId, Path target, BiConsumer<Long, Long> progress) throws IOException {
        Object i = call(games(), download, platform, gameId, target, progress);
        return i == null ? null : game(i);
    }

    @Override
    public Game upload(String gameId, String displayName, Path source, BiConsumer<Long, Long> progress)
            throws IOException {
        Object i = call(games(), upload, platform, gameId, displayName, source, progress);
        if (i == null) {
            throw new IOException("雲端回應格式不正確");
        }
        return game(i);
    }

    @Override
    public boolean delete(String gameId) throws IOException {
        return Boolean.TRUE.equals(call(games(), delete, platform, gameId));
    }

    private Game game(Object i) throws IOException {
        return new Game((String) call(i, id), (String) call(i, name), (String) call(i, ext),
                ((Number) call(i, sizeBytes)).longValue(), (String) call(i, sha256),
                ((Number) call(i, updatedAt)).longValue());
    }
}
