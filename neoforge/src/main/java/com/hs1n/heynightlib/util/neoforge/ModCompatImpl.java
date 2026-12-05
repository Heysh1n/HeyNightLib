package com.hs1n.heynightlib.util.neoforge;

import net.neoforged.fml.ModList;

public final class ModCompatImpl {
    private ModCompatImpl() {
    }

    public static boolean isModLoaded(String modId) {
        return ModList.get().isLoaded(modId);
    }
}
