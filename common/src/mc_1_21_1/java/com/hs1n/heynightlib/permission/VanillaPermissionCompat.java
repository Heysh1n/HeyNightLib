package com.hs1n.heynightlib.permission;

import net.minecraft.server.level.ServerPlayer;

final class VanillaPermissionCompat {
    private VanillaPermissionCompat() {}

    static boolean hasOpLevel(ServerPlayer player, int opLevel) {
        if (opLevel <= 0) return true;
        return player.hasPermissions(opLevel);
    }
}
