package com.hs1n.heynightlib.util;

import dev.architectury.injectables.annotations.ExpectPlatform;

public final class ModCompat {
    private ModCompat() {
    }

    @ExpectPlatform
    public static boolean isModLoaded(String modId) {
        throw new AssertionError();
    }

    public static void ifLoaded(String modId, Runnable action) {
        if (isModLoaded(modId)) {
            action.run();
        }
    }
}
