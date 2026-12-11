package com.example.plugin.classicgames;

import java.util.List;

/** 外掛支援的遊戲清單（#1701）。新增遊戲：寫一個 {@link NativeGameDescriptor}，加進 {@link #all()}。 */
final class GameRegistry {

    private static final List<NativeGameDescriptor> ALL = List.of(new DevilutionXGame(), new SeriousSamGame(),
            new OpenLF2Game());

    private GameRegistry() {
    }

    static List<NativeGameDescriptor> all() {
        return ALL;
    }

    static NativeGameDescriptor byId(String id) {
        for (NativeGameDescriptor d : ALL) {
            if (d.id().equals(id)) {
                return d;
            }
        }
        return null;
    }
}
