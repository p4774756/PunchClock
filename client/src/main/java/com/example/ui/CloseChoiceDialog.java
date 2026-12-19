package com.example.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/**
 * 按視窗 ✕ 時的詢問（#1304）：結束程式，或最小化（#1640 取代收成桌鐘）。這是使用者自己按 ✕ 的回應，
 * 不是主動彈窗；沒有音效、預設停在較安全的「最小化」，Esc 或關掉視窗等於取消。
 */
public final class CloseChoiceDialog {

    /** 使用者的選擇；{@code action == null} 代表取消，什麼都不做。 */
    public static final class Result {
        public final CloseAction action;
        public final boolean remember;

        Result(CloseAction action, boolean remember) {
            this.action = action;
            this.remember = remember;
        }
    }

    private CloseChoiceDialog() {
    }

    public static final String TITLE = "關閉視窗";
    public static final String MESSAGE = "要結束程式，還是最小化讓它繼續在背景執行？";
    public static final String REMEMBER_TEXT = "記住我的選擇";

    /** 阻塞到使用者選完。必須在畫面執行緒呼叫。 */
    public static Result show(Component parent) {
        JDialog dialog = build(parent, null);
        dialog.setVisible(true);
        Result[] holder = (Result[]) dialog.getRootPane().getClientProperty("closeChoice.result");
        dialog.dispose();
        return holder == null || holder[0] == null ? new Result(null, false) : holder[0];
    }

    /** 建好但不顯示，供截圖與測試使用。 */
    public static JDialog build(Component parent, Result[] out) {
        Window owner = parent instanceof Window ? (Window) parent
                : parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog dialog = new JDialog(owner, TITLE, Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        dialog.setResizable(false);
        dialog.setAlwaysOnTop(false);
        Result[] result = out == null ? new Result[1] : out;
        dialog.getRootPane().putClientProperty("closeChoice.result", result);

        CandyCheckBox remember = new CandyCheckBox(REMEMBER_TEXT, false);
        remember.setFont(UiFonts.chinesePlain(13));
        remember.setName("closeChoice.remember");

        CandyButton exit = new CandyButton("結束", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        CandyButton mini = new CandyButton(CloseAction.MINIMIZE.label(), CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
        CandyButton cancel = new CandyButton("取消", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        exit.setName("closeChoice.exit");
        mini.setName("closeChoice.minimize");
        cancel.setName("closeChoice.cancel");
        for (CandyButton b : new CandyButton[] {exit, mini, cancel}) {
            b.setFont(UiFonts.chinesePlain(13));
        }
        exit.addActionListener(e -> finish(dialog, result, CloseAction.EXIT, remember.isSelected()));
        mini.addActionListener(e -> finish(dialog, result, CloseAction.MINIMIZE, remember.isSelected()));
        cancel.addActionListener(e -> finish(dialog, result, null, false));

        JLabel message = new JLabel(MESSAGE);
        message.setFont(UiFonts.chinesePlain(13));

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);
        actions.add(exit);
        actions.add(mini);
        actions.add(cancel);

        JPanel body = new JPanel(new BorderLayout(0, 10));
        body.setBorder(BorderFactory.createEmptyBorder(16, 18, 14, 18));
        JPanel top = new JPanel(new BorderLayout(0, 8));
        top.setOpaque(false);
        top.add(message, BorderLayout.NORTH);
        top.add(remember, BorderLayout.CENTER);
        body.add(top, BorderLayout.CENTER);
        body.add(actions, BorderLayout.SOUTH);
        NightTheme.apply(body);

        dialog.setContentPane(body);
        WindowChrome.installDialog(dialog, TITLE);
        dialog.getRootPane().setDefaultButton(mini);
        dialog.getRootPane().registerKeyboardAction(
                e -> finish(dialog, result, null, false),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                finish(dialog, result, null, false);
            }
        });
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        return dialog;
    }

    private static void finish(JDialog dialog, Result[] result, CloseAction action, boolean remember) {
        result[0] = new Result(action, remember && action != null);
        dialog.setVisible(false);
    }
}
