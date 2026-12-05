package com.hs1n.heynightlib.util;

import dev.architectury.platform.Platform;
import dev.architectury.utils.Env;

public final class EnvHelper {
    private EnvHelper() {}

    public static boolean isDedicatedServer() {
        return Platform.getEnvironment() == Env.SERVER;
    }

    public static boolean isClient() {
        return Platform.getEnvironment() == Env.CLIENT;
    }

    public static void runOnClient(Runnable action) {
        if (isClient()) {
            action.run();
        }
    }

    public static void runOnDedicatedServer(Runnable action) {
        if (isDedicatedServer()) {
            action.run();
        }
    }
}
