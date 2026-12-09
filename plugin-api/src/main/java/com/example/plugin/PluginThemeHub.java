package com.example.plugin;

import javax.swing.SwingUtilities;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * 主題通知中心（#1581，外掛 API v5）：核心持有一個，主題裝好或切換時 {@link #publish}；
 * 外掛透過 {@link PluginContext#addThemeListener} 掛上的監聽器都在 EDT 收到新主題。
 * 主題沒變就不通知。監聽器丟例外只寫日誌，不影響其他監聽器。
 */
public final class PluginThemeHub {

    private final List<Consumer<PluginTheme>> listeners = new CopyOnWriteArrayList<>();
    private final Consumer<String> log;
    private volatile PluginTheme current;

    public PluginThemeHub(PluginTheme initial, Consumer<String> log) {
        this.current = Objects.requireNonNull(initial, "initial");
        this.log = log == null ? s -> { } : log;
    }

    public PluginTheme current() {
        return current;
    }

    public void addListener(Consumer<PluginTheme> listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeListener(Consumer<PluginTheme> listener) {
        listeners.remove(listener);
    }

    public int listenerCount() {
        return listeners.size();
    }

    /** 換成新主題；和目前相同就什麼都不做。可在任何執行緒呼叫，通知一律在 EDT。 */
    public void publish(PluginTheme theme) {
        Objects.requireNonNull(theme, "theme");
        if (theme.equals(current)) {
            return;
        }
        current = theme;
        Runnable fire = () -> {
            for (Consumer<PluginTheme> l : listeners) {
                try {
                    l.accept(theme);
                } catch (RuntimeException e) {
                    log.accept("[錯誤] [外掛] 主題切換通知失敗：" + e);
                }
            }
        };
        if (SwingUtilities.isEventDispatchThread()) {
            fire.run();
        } else {
            SwingUtilities.invokeLater(fire);
        }
    }
}
