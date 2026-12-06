package com.hs1n.heynightlib.util;

import dev.architectury.platform.Platform;
import dev.architectury.utils.Env;

public final class EnvHelper {
    private EnvHelper() {}

    public static boolean isDedicatedServer() {
        try {
            return Platform.getEnvironment() == Env.SERVER;
        } catch (AssertionError | LinkageError ignored) {
            return false;
        }
    }

    public static boolean isClient() {
        try {
            return Platform.getEnvironment() == Env.CLIENT;
        } catch (AssertionError | LinkageError ignored) {
            return false;
        }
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
