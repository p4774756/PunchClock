package com.example.plugin.peers;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;

/**
 * 本機有沒有網路（#1307）：只看網卡狀態，不對外連線、不送任何識別資料。
 * 用來分辨「本機沒網路」與「伺服器連不上」，兩者的日誌與重連策略不同。
 */
@FunctionalInterface
interface LocalNetworkProbe {

    /** @return false 表示本機沒有可用網路；查不出來時回 true（寧可照舊當作伺服器問題）。 */
    boolean isUp();

    static LocalNetworkProbe system() {
        return LocalNetworkProbe::systemHasUsableInterface;
    }

    /** 有任何「啟用中、非 loopback、帶可路由位址（非 169.254／fe80）」的網卡就算有網路。 */
    static boolean systemHasUsableInterface() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) {
                return false;
            }
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (!address.isLoopbackAddress()
                            && !address.isLinkLocalAddress()
                            && !address.isAnyLocalAddress()
                            && !address.isMulticastAddress()) {
                        return true;
                    }
                }
            }
            return false;
        } catch (Exception e) {
            return true;
        }
    }
}
