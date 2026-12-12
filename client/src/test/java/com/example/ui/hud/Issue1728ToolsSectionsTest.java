package com.example.ui.hud;

import com.example.plugin.PluginCategory;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1728 「工具」頁依分類分區：只顯示有外掛的分類、分區內維持順序、卡片不與標題重疊。 */
public class Issue1728ToolsSectionsTest {

    private static AnimeShell.ExtraNavItem item(String id, int tab) {
        if ("demo-game".equals(id)) {
            return new AnimeShell.ExtraNavItem(id, id, "說明 " + id, "plugin", tab, PluginCategory.GAMES);
        }
        return new AnimeShell.ExtraNavItem(id, id, "說明 " + id, "plugin", tab);
    }

    private static void layoutAll(Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) {
            if (k instanceof Container) {
                layoutAll((Container) k);
            }
        }
    }

    private static ToolsLauncherPanel panel(int width, List<AnimeShell.ExtraNavItem> items) throws Exception {
        ToolsLauncherPanel[] holder = new ToolsLauncherPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            ToolsLauncherPanel p = new ToolsLauncherPanel();
            p.setItems(items, i -> { });
            p.setSize(width, 700);
            layoutAll(p);
            layoutAll(p);
            holder[0] = p;
        });
        return holder[0];
    }

    @Test
    public void groupsByCategoryKeepingOrderWithinSection() throws Exception {
        ToolsLauncherPanel p = panel(640, List.of(
                item("quote", 1), item("bbs", 2), item("demo-game", 3), item("pdf-tagger", 4),
                item("peer-transfer", 5)));
        assertEquals(List.of("#工具", "quote", "pdf-tagger", "#社群", "bbs", "peer-transfer", "#遊戲", "demo-game"),
                p.orderForTests());
        assertEquals(List.of("工具", "社群", "遊戲"), p.sectionTitlesForTests());
    }

    @Test
    public void emptyCategoriesTakeNoSpace() throws Exception {
        ToolsLauncherPanel toolsOnly = panel(640, List.of(item("quote", 1), item("pdf-tagger", 2)));
        assertEquals(List.of("工具"), toolsOnly.sectionTitlesForTests());
        ToolsLauncherPanel gamesOnly = panel(640, List.of(item("demo-game", 1)));
        assertEquals(List.of("遊戲"), gamesOnly.sectionTitlesForTests());
        ToolsLauncherPanel none = panel(640, List.of());
        assertEquals(List.of(), none.sectionTitlesForTests());
        assertEquals(0, none.cardCountForTests());
    }

    @Test
    public void explicitCategoryOverridesIdDefaultAndUnknownIdsAreTools() throws Exception {
        ToolsLauncherPanel p = panel(640, List.of(
                new AnimeShell.ExtraNavItem("bbs", "BBS", "", "plugin", 1, PluginCategory.TOOLS),
                new AnimeShell.ExtraNavItem("demo-game", "示範遊戲", "", "plugin", 2, PluginCategory.GAMES),
                item("brand-new-plugin", 3)));
        assertEquals(List.of("#工具", "bbs", "brand-new-plugin", "#遊戲", "demo-game"), p.orderForTests());
    }

    @Test
    public void sectionsLayOutTopToBottomWithoutOverlap() throws Exception {
        for (int width : new int[] {300, 640, 980}) {
            ToolsLauncherPanel p = panel(width, List.of(
                    item("quote", 1), item("pdf-tagger", 2), item("git-tools", 3), item("bbs", 4),
                    item("demo-game", 5)));
            Component last = null;
            int prevBottom = -1;
            // 依元件順序：每個標題與卡片都不能跟前面已擺好的重疊
            Container grid = p.cardForTests(0).getParent();
            for (Component c : grid.getComponents()) {
                assertTrue("擺在格子內 w=" + width, c.getX() >= 0 && c.getX() + c.getWidth() <= grid.getWidth());
                for (Component other : grid.getComponents()) {
                    if (other != c && c.getBounds().intersects(other.getBounds())) {
                        throw new AssertionError("重疊 w=" + width + "：" + c.getBounds() + " vs " + other.getBounds());
                    }
                }
                prevBottom = Math.max(prevBottom, c.getY() + c.getHeight());
                last = c;
            }
            assertTrue(last != null);
            assertEquals("格子高度剛好容納最後一列 w=" + width, prevBottom, grid.getPreferredSize().height);
        }
    }

    @Test
    public void cardsStillOpenAndKeepFixedSize() throws Exception {
        List<String> opened = new java.util.ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            ToolsLauncherPanel p = new ToolsLauncherPanel();
            p.setItems(List.of(item("quote", 7), item("bbs", 9)), i -> opened.add(i.id() + ":" + i.tabIndex()));
            p.setSize(640, 400);
            layoutAll(p);
            layoutAll(p);
            assertEquals(2, p.cardCountForTests());
            assertEquals(ToolsLauncherPanel.CARD_W, p.cardForTests(1).getWidth());
            assertEquals(ToolsLauncherPanel.CARD_H, p.cardForTests(1).getHeight());
            for (java.awt.event.MouseListener l : p.cardForTests(1).getMouseListeners()) {
                l.mouseReleased(new java.awt.event.MouseEvent(p.cardForTests(1),
                        java.awt.event.MouseEvent.MOUSE_RELEASED, 0, 0, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON1));
            }
        });
        assertTrue(opened.toString(), opened.contains("bbs:9"));
    }
}
