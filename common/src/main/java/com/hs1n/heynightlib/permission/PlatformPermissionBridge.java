package com.hs1n.heynightlib.permission;

import com.hs1n.heynightlib.HeyNightLib;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.Collection;

/**
 * Soft reflection bridge for Fabric Permissions API v0 ({@code me.lucko.fabric.api.permissions.v0.Permissions})
 * and NeoForge {@code PermissionAPI} without hard compile or runtime dependencies.
 */
final class PlatformPermissionBridge {
    private static volatile boolean fabricChecked;
    private static volatile boolean fabricAvailable;
    private static Method fabricGetPermValue;

    private static volatile boolean neoForgeChecked;
    private static volatile boolean neoForgeAvailable;
    private static Method neoGetRegisteredNodes;
    private static Method neoGetPermission;
    private static Method neoNodeGetName;
    private static Class<?> neoDynamicContextArrayType;

    private PlatformPermissionBridge() {
    }

    static Boolean check(ServerPlayer player, String node) {
        if (player == null || node == null || node.isBlank()) {
            return null;
        }
        Boolean fabric = checkFabric(player, node);
        if (fabric != null) {
            return fabric;
        }
        return checkNeoForge(player, node);
    }

    private static Boolean checkFabric(ServerPlayer player, String node) {
        if (!ensureFabric()) {
            return null;
        }
        try {
            Object triState = fabricGetPermValue.invoke(null, player, node);
            if (triState == null) {
                return null;
            }
            String state = triState.toString();
            if ("TRUE".equalsIgnoreCase(state)) {
                return Boolean.TRUE;
            }
            if ("FALSE".equalsIgnoreCase(state)) {
                return Boolean.FALSE;
            }
            return null;
        } catch (Throwable t) {
            HeyNightLib.LOGGER.debug("Fabric Permissions API check failed for {}: {}", node, t.getMessage());
            return null;
        }
    }

    private static Boolean checkNeoForge(ServerPlayer player, String node) {
        if (!ensureNeoForge()) {
            return null;
        }
        try {
            Object nodesObj = neoGetRegisteredNodes.invoke(null);
            if (!(nodesObj instanceof Collection<?> nodes) || nodes.isEmpty()) {
                return null;
            }
            for (Object permNode : nodes) {
                if (permNode == null) {
                    continue;
                }
                Object nameObj = neoNodeGetName.invoke(permNode);
                if (nameObj != null && node.equalsIgnoreCase(nameObj.toString())) {
                    Object emptyContexts = Array.newInstance(neoDynamicContextArrayType.getComponentType(), 0);
                    Object result = neoGetPermission.invoke(null, player, permNode, emptyContexts);
                    if (result instanceof Boolean b) {
                        return b;
                    }
                    return null;
                }
            }
            return null;
        } catch (Throwable t) {
            HeyNightLib.LOGGER.debug("NeoForge PermissionAPI check failed for {}: {}", node, t.getMessage());
            return null;
        }
    }

    private static boolean ensureFabric() {
        if (fabricChecked) {
            return fabricAvailable;
        }
        synchronized (PlatformPermissionBridge.class) {
            if (fabricChecked) {
                return fabricAvailable;
            }
            try {
                Class<?> permsClass = Class.forName("me.lucko.fabric.api.permissions.v0.Permissions");
                fabricGetPermValue = permsClass.getMethod("getPermissionValue", Entity.class, String.class);
                fabricAvailable = true;
            } catch (Throwable ignored) {
                fabricAvailable = false;
            } finally {
                fabricChecked = true;
            }
            return fabricAvailable;
        }
    }

    private static boolean ensureNeoForge() {
        if (neoForgeChecked) {
            return neoForgeAvailable;
        }
        synchronized (PlatformPermissionBridge.class) {
            if (neoForgeChecked) {
                return neoForgeAvailable;
            }
            try {
                Class<?> apiClass = Class.forName("net.neoforged.neoforge.server.permission.PermissionAPI");
                Class<?> nodeClass = Class.forName("net.neoforged.neoforge.server.permission.nodes.PermissionNode");
                Class<?> ctxClass = Class.forName("net.neoforged.neoforge.server.permission.nodes.PermissionDynamicContext");
                neoDynamicContextArrayType = Array.newInstance(ctxClass, 0).getClass();

                neoGetRegisteredNodes = apiClass.getMethod("getRegisteredNodes");
                neoGetPermission = apiClass.getMethod("getPermission", ServerPlayer.class, nodeClass, neoDynamicContextArrayType);
                neoNodeGetName = nodeClass.getMethod("getNodeName");
                neoForgeAvailable = true;
            } catch (Throwable ignored) {
                neoForgeAvailable = false;
            } finally {
                neoForgeChecked = true;
            }
            return neoForgeAvailable;
        }
    }
}
