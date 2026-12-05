package com.hs1n.heynightlib.permission;

import com.hs1n.heynightlib.HeyNightLib;
import com.hs1n.heynightlib.util.ModCompat;

import java.lang.reflect.Method;
import java.util.UUID;

final class LuckPermsBridge {
    private static volatile boolean reflectionChecked;
    private static volatile boolean available;
    private static Method providerGet;
    private static Method getUserManager;
    private static Method getUser;
    private static Method getCachedData;
    private static Method getPermissionData;
    private static Method checkPermission;

    private LuckPermsBridge() {}

    static Boolean check(UUID uuid, String node) {
        if (uuid == null || node == null || node.isEmpty()) return null;
        if (!ModCompat.isModLoaded("luckperms")) return null;
        if (!ensureInitialized()) return null;

        try {
            Object api = providerGet.invoke(null);
            if (api == null) return null;
            Object userManager = getUserManager.invoke(api);
            if (userManager == null) return null;
            Object user = getUser.invoke(userManager, uuid);
            if (user == null) return null;
            Object cachedData = getCachedData.invoke(user);
            if (cachedData == null) return null;
            Object permData = getPermissionData.invoke(cachedData);
            if (permData == null) return null;
            Object triState = checkPermission.invoke(permData, node);
            if (triState == null) return null;
            String stateName = triState.toString();
            if ("TRUE".equalsIgnoreCase(stateName)) return Boolean.TRUE;
            if ("FALSE".equalsIgnoreCase(stateName)) return Boolean.FALSE;
            return null;
        } catch (IllegalStateException notLoadedYet) {
            return null;
        } catch (Throwable t) {
            HeyNightLib.LOGGER.debug("LuckPerms permission lookup failed for {}: {}", node, t.getMessage());
            return null;
        }
    }

    private static boolean ensureInitialized() {
        if (reflectionChecked) return available;
        synchronized (LuckPermsBridge.class) {
            if (reflectionChecked) return available;
            try {
                Class<?> providerClass = Class.forName("net.luckperms.api.LuckPermsProvider");
                Class<?> apiClass = Class.forName("net.luckperms.api.LuckPerms");
                Class<?> userManagerClass = Class.forName("net.luckperms.api.model.user.UserManager");
                Class<?> userClass = Class.forName("net.luckperms.api.model.user.User");
                Class<?> cachedDataClass = Class.forName("net.luckperms.api.cacheddata.CachedDataManager");
                Class<?> permDataClass = Class.forName("net.luckperms.api.cacheddata.CachedPermissionData");

                providerGet = providerClass.getMethod("get");
                getUserManager = apiClass.getMethod("getUserManager");
                getUser = userManagerClass.getMethod("getUser", UUID.class);
                getCachedData = userClass.getMethod("getCachedData");
                getPermissionData = cachedDataClass.getMethod("getPermissionData");
                checkPermission = permDataClass.getMethod("checkPermission", String.class);
                available = true;
            } catch (Throwable t) {
                available = false;
                HeyNightLib.LOGGER.debug("LuckPerms API classes unavailable, using JSON/OP fallback.");
            } finally {
                reflectionChecked = true;
            }
            return available;
        }
    }
}
