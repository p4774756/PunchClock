package com.example.plugin.fixture;

import com.example.plugin.PluginApi;
import com.example.plugin.PluginContext;
import com.example.plugin.PluginDescriptor;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;

import javax.swing.JComponent;
import javax.swing.JLabel;
import java.io.InputStream;

/** 測試用外部外掛：id、名稱讀自所在 jar 的清單（測試把它打進臨時 jar，並對父載入器隱藏）。 */
public final class FixturePlugin implements SysHelperPlugin {

    private final PluginDescriptor descriptor;

    public FixturePlugin() {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(PluginApi.MANIFEST_PATH)) {
            descriptor = PluginDescriptor.parse(in);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        if (descriptor.name().contains("boom")) {
            throw new IllegalStateException("boom");
        }
    }

    @Override
    public String id() {
        return descriptor.id();
    }

    @Override
    public String displayName() {
        return descriptor.name();
    }

    @Override
    public int tabOrder() {
        return TabOrder.EXTERNAL_START;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        return new JLabel(descriptor.name());
    }
}
