package com.hs1n.heynightlib.util.fabric;

import net.fabricmc.loader.api.FabricLoader;

public final class ModCompatImpl {
    private ModCompatImpl() {
    }

    public static boolean isModLoaded(String modId) {
        return FabricLoader.getInstance().isModLoaded(modId);
    }
}
