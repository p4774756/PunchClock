package com.example.server.bbs;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * 目前連線中的 BBS 連線（#1771）：給「線上名單」列出、站長踢人，以及停權／刪帳號時讓該帳號立刻斷線。
 * 依連線先後排序。
 */
public final class BbsOnline {

    private final Set<BbsSession> sessions = new CopyOnWriteArraySet<>();

    public void add(BbsSession s) {
        if (s != null) {
            sessions.add(s);
        }
    }

    public void remove(BbsSession s) {
        if (s != null) {
            sessions.remove(s);
        }
    }

    public int count() {
        return sessions.size();
    }

    public List<BbsSession> list() {
        return new ArrayList<>(sessions);
    }

    /** 讓登入成某帳號（不分大小寫）的一般使用者連線全部斷線，回傳斷了幾條。站長與 guest 不受影響。 */
    public int kickAccount(String id, String reason) {
        int n = 0;
        for (BbsSession s : sessions) {
            String nick = s.nickname();
            if (nick != null && !s.isAdmin() && !s.isGuest() && nick.equalsIgnoreCase(id)) {
                s.kick(reason);
                n++;
            }
        }
        return n;
    }
}
