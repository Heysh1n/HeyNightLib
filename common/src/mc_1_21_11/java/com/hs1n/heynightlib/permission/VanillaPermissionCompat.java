package com.hs1n.heynightlib.permission;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;

final class VanillaPermissionCompat {
    private VanillaPermissionCompat() {}

    static boolean hasOpLevel(ServerPlayer player, int opLevel) {
        if (opLevel <= 0) return true;
        PermissionLevel level = PermissionLevel.byId(Math.min(opLevel, PermissionLevel.OWNERS.id()));
        return player.permissions().hasPermission(new Permission.HasCommandLevel(level));
    }
}
