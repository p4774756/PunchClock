package com.example.plugin.peers;

import com.example.ui.CandyTheme;
import java.awt.Color;
import javax.swing.BorderFactory;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.plaf.basic.BasicMenuItemUI;
import javax.swing.plaf.basic.BasicPopupMenuSeparatorUI;
import javax.swing.plaf.basic.BasicPopupMenuUI;

/**
 * 聊天視窗右鍵選單的外觀（#1899）。
 *
 * <p>Windows 的 Look and Feel 會用系統的淺色畫選單項目，跟 App 的白字撞在一起（反白項目淺藍底白字、
 * 其他項目淺字淺底）。這裡改用 Basic UI，並明確指定一般、滑過（armed）、停用三種狀態的前景與背景，
 * 不依賴各平台 L&amp;F 的預設；L&amp;F 重新套用時也會再套回來。
 * 自給自足，不依賴新版主程式才有的 API，外掛單獨更新就能生效。
 */
final class ChatMenuStyle {

    private ChatMenuStyle() {}

    static Color background() {
        return CandyTheme.FIELD;
    }

    static Color foreground() {
        return CandyTheme.INK;
    }

    static Color hoverBackground() {
        return CandyTheme.ROW_SELECT;
    }

    static Color hoverForeground() {
        return Color.WHITE;
    }

    static Color disabledForeground() {
        return CandyTheme.MUTED;
    }

    static Color edge() {
        return CandyTheme.EDGE;
    }

    /** 新的右鍵選單：明確的底色與邊框。 */
    static JPopupMenu popup() {
        return new StyledPopup();
    }

    /** 新的選單項目：一般、滑過、停用三種狀態的字色底色都明確指定。 */
    static JMenuItem item(String text) {
        return new StyledItem(text);
    }

    private static final class StyledPopup extends JPopupMenu {
        StyledPopup() {
            updateUI();
        }

        @Override
        public void updateUI() {
            setUI(new BasicPopupMenuUI());
            setOpaque(true);
            setBackground(background());
            setForeground(foreground());
            setBorder(BorderFactory.createLineBorder(edge()));
        }

        @Override
        public void addSeparator() {
            add(new StyledSeparator());
        }
    }

    private static final class StyledSeparator extends JPopupMenu.Separator {
        @Override
        public void updateUI() {
            setUI(new BasicPopupMenuSeparatorUI());
            setForeground(edge());
            setBackground(background());
        }
    }

    private static final class StyledItem extends JMenuItem {
        StyledItem(String text) {
            super(text);
        }

        @Override
        public void updateUI() {
            setUI(new ItemUi());
            setOpaque(true);
            setBackground(background());
            setForeground(foreground());
            setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
        }
    }

    private static final class ItemUi extends BasicMenuItemUI {
        @Override
        protected void installDefaults() {
            super.installDefaults();
            selectionBackground = hoverBackground();
            selectionForeground = hoverForeground();
            disabledForeground = ChatMenuStyle.disabledForeground();
            acceleratorForeground = foreground();
            acceleratorSelectionForeground = hoverForeground();
            menuItem.setOpaque(true);
            menuItem.setBackground(background());
            menuItem.setForeground(foreground());
        }
    }
}
