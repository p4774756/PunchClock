package com.example.plugin.peers;

import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.service.HeartbeatService;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.List;

final class PeerStarredSectionsTestSupport {

    private PeerStarredSectionsTestSupport() {
    }

    static FriendsController controller() {
        Object host = Proxy.newProxyInstance(PeerStarredSectionsTestSupport.class.getClassLoader(),
                new Class<?>[]{com.example.plugin.host.PeerHost.class}, new InvocationHandler() {
                    final HeartbeatService hb = new HeartbeatService();
                    final CloudConfig config = new CloudConfig();

                    @Override
                    public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
                        switch (method.getName()) {
                            case "heartbeatService":
                                return hb;
                            case "config":
                                return config;
                            case "cloudChecked":
                                return Boolean.TRUE;
                            case "suppressConfigSave":
                                return Boolean.FALSE;
                            case "serverRefs":
                                return new com.example.ui.PanelFactory.ServerConfigRefs();
                            case "tasks":
                                return (java.util.function.Supplier<?>) List::of;
                            case "baseIcons":
                                return List.of();
                            default:
                                Class<?> rt = method.getReturnType();
                                if (rt == boolean.class) {
                                    return Boolean.FALSE;
                                }
                                if (rt == int.class) {
                                    return 0;
                                }
                                return null;
                        }
                    }
                });
        FriendsController c = new FriendsController((com.example.plugin.host.PeerHost) host);
        c.heartbeatService.setClientId("me");
        return c;
    }
}
