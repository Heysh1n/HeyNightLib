package com.hs1n.heynightlib.permission;

import java.util.UUID;

/**
 * Callback invoked when a player's resolved role changes for a registered mod role scheme
 * (for example, after a LuckPerms {@code UserDataRecalculateEvent}).
 */
@FunctionalInterface
public interface RoleChangeListener {
    /**
     * @param playerId player UUID
     * @param oldRank  previous highest rank name (lowercase) or {@code null} if none
     * @param newRank  new highest rank name (lowercase) or {@code null} if revoked
     */
    void onRoleChanged(UUID playerId, String oldRank, String newRank);
}
