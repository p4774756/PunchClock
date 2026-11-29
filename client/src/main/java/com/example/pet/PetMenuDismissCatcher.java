package com.example.pet;

import java.awt.Color;
import java.awt.Rectangle;

/**
 * 選單打開時蓋在桌面上的點擊捕捉層：算出涵蓋各螢幕的外框。
 * macOS 上全透明視窗點不到，捕捉層用極淡背景並覆寫 contains。
 */
final class PetMenuDismissCatcher {

    /** 1/255 不透明度，肉眼幾乎看不見，但可命中點擊。 */
    static final Color HIT_COLOR = new Color(0, 0, 0, 1);

    private PetMenuDismissCatcher() {
    }

    static Rectangle unionBounds(Rectangle[] screens) {
        if (screens == null || screens.length == 0) {
            return new Rectangle();
        }
        Rectangle union = null;
        for (Rectangle screen : screens) {
            if (screen == null || screen.isEmpty()) {
                continue;
            }
            if (union == null) {
                union = new Rectangle(screen);
            } else {
                union = union.union(screen);
            }
        }
        return union == null ? new Rectangle() : union;
    }

    static boolean containsPoint(Rectangle bounds, int x, int y) {
        return bounds != null && bounds.contains(x, y);
    }
}
