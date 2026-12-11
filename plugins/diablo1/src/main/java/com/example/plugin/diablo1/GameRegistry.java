package com.example.plugin.diablo1;

import java.util.List;

/** 這個外掛只有《暗黑破壞神 1》（#1736）；沿用經典遊戲的描述介面，方便日後維護。 */
final class GameRegistry {

    private static final List<NativeGameDescriptor> ALL = List.of(new DevilutionXGame());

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
