package com.hs1n.heynightlib.permission;

import com.hs1n.heynightlib.HeyNightLib;
import com.hs1n.heynightlib.util.ModCompat;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Pure-reflection soft-hook bridge to LuckPerms v5 API (zero compile/runtime dependency).
 * Supports permission checks, {@code CachedMetaData} reads, {@code UserDataRecalculateEvent}
 * subscription, and asynchronous role node + parent group synchronization via {@code UserManager#modifyUser}.
 */
public final class LuckPermsBridge {
    private static volatile boolean reflectionChecked;
    private static volatile boolean available;
    private static final AtomicBoolean EVENT_SUBSCRIBED = new AtomicBoolean(false);

    private static Method providerGet;
    private static Method getUserManager;
    private static Method getGroupManager;
    private static Method groupManagerGetGroup;
    private static Method getUser;
    private static Method modifyUser;
    private static Method userGetUniqueId;
    private static Method userGetPrimaryGroup;
    private static Method userSetPrimaryGroup;
    private static Method userGetCachedData;
    private static Method userData;
    private static Method getPermissionData;
    private static Method getMetaData;
    private static Method checkPermission;
    private static Method metaGetPrefix;
    private static Method metaGetSuffix;
    private static Method metaGetPrimaryGroup;
    private static Method metaGetMetaValue;

    private static Method nodeBuilderMethod;
    private static Method nodeBuilderValue;
    private static Method nodeBuilderBuild;
    private static Method nodeGetKey;
    private static Method nodeMapAdd;
    private static Method nodeMapClear;

    private static Method getEventBus;
    private static Method eventBusSubscribe;
    private static Class<?> recalculateEventClass;
    private static Method recalculateGetUser;

    private LuckPermsBridge() {
    }

    public static boolean isAvailable() {
        return getApi() != null;
    }

    public static Boolean check(UUID uuid, String node) {
        if (uuid == null || node == null || node.isBlank()) {
            return null;
        }
        Object user = getLoadedUser(uuid);
        if (user == null) {
            return null;
        }
        try {
            Object cachedData = userGetCachedData.invoke(user);
            if (cachedData == null) {
                return null;
            }
            Object permData = getPermissionData.invoke(cachedData);
            if (permData == null) {
                return null;
            }
            Object triState = checkPermission.invoke(permData, node);
            if (triState == null) {
                return null;
            }
            String stateName = triState.toString();
            if ("TRUE".equalsIgnoreCase(stateName)) {
                return Boolean.TRUE;
            }
            if ("FALSE".equalsIgnoreCase(stateName)) {
                return Boolean.FALSE;
            }
            return null;
        } catch (Throwable t) {
            HeyNightLib.LOGGER.debug("LuckPerms permission lookup failed for {}: {}", node, t.getMessage());
            return null;
        }
    }

    static String getPrefix(UUID uuid) {
        return readMeta(uuid, metaGetPrefix);
    }

    static String getSuffix(UUID uuid) {
        return readMeta(uuid, metaGetSuffix);
    }

    public static String getPrimaryGroup(UUID uuid) {
        String fromMeta = readMeta(uuid, metaGetPrimaryGroup);
        if (fromMeta != null && !fromMeta.isBlank()) {
            return fromMeta;
        }
        Object user = getLoadedUser(uuid);
        if (user == null || userGetPrimaryGroup == null) {
            return null;
        }
        try {
            Object val = userGetPrimaryGroup.invoke(user);
            if (val instanceof String s && !s.isBlank()) {
                return s;
            }
        } catch (Throwable t) {
            HeyNightLib.LOGGER.debug("LuckPerms primaryGroup lookup failed: {}", t.getMessage());
        }
        return null;
    }

    static String getMetaValue(UUID uuid, String key) {
        if (uuid == null || key == null || key.isBlank()) {
            return null;
        }
        Object meta = getCachedMetaData(uuid);
        if (meta == null || metaGetMetaValue == null) {
            return null;
        }
        try {
            Object val = metaGetMetaValue.invoke(meta, key);
            return val instanceof String s && !s.isBlank() ? s : null;
        } catch (Throwable t) {
            HeyNightLib.LOGGER.debug("LuckPerms meta lookup failed for {}: {}", key, t.getMessage());
            return null;
        }
    }

    static boolean setNode(UUID uuid, String nodeKey, boolean value) {
        if (uuid == null || nodeKey == null || nodeKey.isBlank()) {
            return false;
        }
        Object api = getApi();
        if (api == null || modifyUser == null || nodeBuilderMethod == null || nodeMapAdd == null || nodeMapClear == null) {
            return false;
        }
        String normalizedKey = nodeKey.trim().toLowerCase(Locale.ROOT);
        try {
            Object userManager = getUserManager.invoke(api);
            if (userManager == null) {
                return false;
            }
            Consumer<Object> mutator = user -> {
                try {
                    Object dataMap = userData.invoke(user);
                    if (dataMap == null) {
                        return;
                    }
                    Predicate<Object> matches = existing -> {
                        try {
                            Object k = nodeGetKey.invoke(existing);
                            return k != null && normalizedKey.equalsIgnoreCase(k.toString());
                        } catch (Throwable ignored) {
                            return false;
                        }
                    };
                    nodeMapClear.invoke(dataMap, matches);
                    if (value) {
                        Object builder = nodeBuilderMethod.invoke(null, normalizedKey);
                        builder = nodeBuilderValue.invoke(builder, Boolean.TRUE);
                        Object builtNode = nodeBuilderBuild.invoke(builder);
                        nodeMapAdd.invoke(dataMap, builtNode);
                    }
                } catch (Throwable t) {
                    HeyNightLib.LOGGER.warn("Failed to mutate LuckPerms node '{}' for {}: {}", normalizedKey, uuid, t.getMessage());
                }
            };
            modifyUser.invoke(userManager, uuid, mutator);
            return true;
        } catch (Throwable t) {
            HeyNightLib.LOGGER.debug("LuckPerms setNode '{}' failed for {}: {}", normalizedKey, uuid, t.getMessage());
            return false;
        }
    }

    public static boolean syncExclusiveNodes(UUID uuid, List<String> clearNodeKeys, String grantNodeKey) {
        List<String> grantKeys = (grantNodeKey == null || grantNodeKey.isBlank()) ? List.of() : List.of(grantNodeKey);
        return syncExclusiveRoleAndGroup(uuid, clearNodeKeys, grantKeys, List.of(), null);
    }

    /**
     * Synchronizes both exclusive permission nodes ({@code <modId>.role.*}, {@code <modId>.group.*})
     * and LuckPerms parent group inheritance / primary group so {@code /setstaff} and
     * {@code /lp user <nick> parent set <group>} remain consistent without conflicts.
     */
    public static boolean syncExclusiveRoleAndGroup(
            UUID uuid,
            List<String> clearNodeKeys,
            List<String> grantNodeKeys,
            List<String> schemeGroupNames,
            String targetGroupName
    ) {
        if (uuid == null) {
            return false;
        }
        Object api = getApi();
        if (api == null || modifyUser == null || nodeBuilderMethod == null || nodeMapAdd == null || nodeMapClear == null) {
            return false;
        }
        String normalizedTargetGroup = (targetGroupName == null || targetGroupName.isBlank())
                ? null
                : targetGroupName.trim().toLowerCase(Locale.ROOT);
        try {
            Object userManager = getUserManager.invoke(api);
            if (userManager == null) {
                return false;
            }
            Object groupManager = getGroupManager != null ? getGroupManager.invoke(api) : null;
            boolean lpTargetGroupExists = normalizedTargetGroup != null
                    && groupManager != null
                    && groupManagerGetGroup != null
                    && groupManagerGetGroup.invoke(groupManager, normalizedTargetGroup) != null;

            Consumer<Object> mutator = user -> {
                try {
                    Object dataMap = userData.invoke(user);
                    if (dataMap == null) {
                        return;
                    }
                    Predicate<Object> matchesAny = existing -> {
                        try {
                            Object k = nodeGetKey.invoke(existing);
                            if (k == null) {
                                return false;
                            }
                            String keyStr = k.toString();
                            if (clearNodeKeys != null) {
                                for (String candidate : clearNodeKeys) {
                                    if (candidate != null && candidate.equalsIgnoreCase(keyStr)) {
                                        return true;
                                    }
                                }
                            }
                            if (schemeGroupNames != null) {
                                for (String grp : schemeGroupNames) {
                                    if (grp == null || grp.isBlank()) {
                                        continue;
                                    }
                                    String grpKey = "group." + grp.trim().toLowerCase(Locale.ROOT);
                                    if (grpKey.equalsIgnoreCase(keyStr)
                                            && (normalizedTargetGroup == null || !grp.equalsIgnoreCase(normalizedTargetGroup))) {
                                        return true;
                                    }
                                }
                            }
                            return false;
                        } catch (Throwable ignored) {
                            return false;
                        }
                    };
                    nodeMapClear.invoke(dataMap, matchesAny);

                    if (grantNodeKeys != null) {
                        for (String grantKey : grantNodeKeys) {
                            if (grantKey == null || grantKey.isBlank()) {
                                continue;
                            }
                            addTrueNode(dataMap, grantKey.trim().toLowerCase(Locale.ROOT));
                        }
                    }

                    if (lpTargetGroupExists) {
                        addTrueNode(dataMap, "group." + normalizedTargetGroup);
                        if (userSetPrimaryGroup != null) {
                            try {
                                userSetPrimaryGroup.invoke(user, normalizedTargetGroup);
                            } catch (Throwable ignored) {
                            }
                        }
                    } else if (normalizedTargetGroup == null && schemeGroupNames != null && userGetPrimaryGroup != null && userSetPrimaryGroup != null) {
                        try {
                            Object currentPrimary = userGetPrimaryGroup.invoke(user);
                            if (currentPrimary instanceof String cur) {
                                for (String grp : schemeGroupNames) {
                                    if (grp != null && grp.equalsIgnoreCase(cur)) {
                                        addTrueNode(dataMap, "group.default");
                                        userSetPrimaryGroup.invoke(user, "default");
                                        break;
                                    }
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                } catch (Throwable t) {
                    HeyNightLib.LOGGER.warn("Failed to sync exclusive LuckPerms role/group for {}: {}", uuid, t.getMessage());
                }
            };
            modifyUser.invoke(userManager, uuid, mutator);
            return true;
        } catch (Throwable t) {
            HeyNightLib.LOGGER.debug("LuckPerms syncExclusiveRoleAndGroup failed for {}: {}", uuid, t.getMessage());
            return false;
        }
    }

    private static void addTrueNode(Object dataMap, String key) throws Throwable {
        Object builder = nodeBuilderMethod.invoke(null, key);
        builder = nodeBuilderValue.invoke(builder, Boolean.TRUE);
        Object builtNode = nodeBuilderBuild.invoke(builder);
        nodeMapAdd.invoke(dataMap, builtNode);
    }

    static boolean subscribeUserRecalculate(Consumer<UUID> onRecalculate) {
        if (onRecalculate == null) {
            return false;
        }
        if (EVENT_SUBSCRIBED.get()) {
            return true;
        }
        Object api = getApi();
        if (api == null || getEventBus == null || eventBusSubscribe == null || recalculateEventClass == null || recalculateGetUser == null) {
            return false;
        }
        if (!EVENT_SUBSCRIBED.compareAndSet(false, true)) {
            return true;
        }
        try {
            Object bus = getEventBus.invoke(api);
            if (bus == null) {
                EVENT_SUBSCRIBED.set(false);
                return false;
            }
            Consumer<Object> listener = event -> {
                try {
                    Object user = recalculateGetUser.invoke(event);
                    if (user != null) {
                        Object uuidObj = userGetUniqueId.invoke(user);
                        if (uuidObj instanceof UUID uuid) {
                            onRecalculate.accept(uuid);
                        }
                    }
                } catch (Throwable t) {
                    HeyNightLib.LOGGER.debug("LuckPerms UserDataRecalculateEvent handler failed: {}", t.getMessage());
                }
            };
            eventBusSubscribe.invoke(bus, recalculateEventClass, listener);
            HeyNightLib.LOGGER.info("Hooked LuckPerms UserDataRecalculateEvent for HeyNightLib role sync.");
            return true;
        } catch (Throwable t) {
            EVENT_SUBSCRIBED.set(false);
            HeyNightLib.LOGGER.debug("Failed to subscribe to LuckPerms UserDataRecalculateEvent: {}", t.getMessage());
            return false;
        }
    }

    static void resetSubscriptionFlag() {
        EVENT_SUBSCRIBED.set(false);
    }

    private static String readMeta(UUID uuid, Method getter) {
        if (uuid == null || getter == null) {
            return null;
        }
        Object meta = getCachedMetaData(uuid);
        if (meta == null) {
            return null;
        }
        try {
            Object val = getter.invoke(meta);
            return val instanceof String s && !s.isBlank() ? s : null;
        } catch (Throwable t) {
            HeyNightLib.LOGGER.debug("LuckPerms metadata read failed: {}", t.getMessage());
            return null;
        }
    }

    private static Object getCachedMetaData(UUID uuid) {
        Object user = getLoadedUser(uuid);
        if (user == null || getMetaData == null) {
            return null;
        }
        try {
            Object cachedData = userGetCachedData.invoke(user);
            return cachedData == null ? null : getMetaData.invoke(cachedData);
        } catch (Throwable t) {
            HeyNightLib.LOGGER.debug("LuckPerms getMetaData failed: {}", t.getMessage());
            return null;
        }
    }

    private static Object getLoadedUser(UUID uuid) {
        if (uuid == null) {
            return null;
        }
        Object api = getApi();
        if (api == null) {
            return null;
        }
        try {
            Object userManager = getUserManager.invoke(api);
            return userManager == null ? null : getUser.invoke(userManager, uuid);
        } catch (Throwable t) {
            HeyNightLib.LOGGER.debug("LuckPerms getUser failed: {}", t.getMessage());
            return null;
        }
    }

    private static Object getApi() {
        try {
            if (!ModCompat.isModLoaded("luckperms")) {
                return null;
            }
        } catch (Throwable ignored) {
            // Headless / test environment without platform @ExpectPlatform transform
        }
        if (!ensureInitialized()) {
            return null;
        }
        try {
            return providerGet.invoke(null);
        } catch (IllegalStateException notLoadedYet) {
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean ensureInitialized() {
        if (reflectionChecked) {
            return available;
        }
        synchronized (LuckPermsBridge.class) {
            if (reflectionChecked) {
                return available;
            }
            try {
                Class<?> providerClass = Class.forName("net.luckperms.api.LuckPermsProvider");
                Class<?> apiClass = Class.forName("net.luckperms.api.LuckPerms");
                Class<?> userManagerClass = Class.forName("net.luckperms.api.model.user.UserManager");
                Class<?> groupManagerClass = Class.forName("net.luckperms.api.model.group.GroupManager");
                Class<?> userClass = Class.forName("net.luckperms.api.model.user.User");
                Class<?> cachedDataClass = Class.forName("net.luckperms.api.cacheddata.CachedDataManager");
                Class<?> permDataClass = Class.forName("net.luckperms.api.cacheddata.CachedPermissionData");
                Class<?> metaDataClass = Class.forName("net.luckperms.api.cacheddata.CachedMetaData");
                Class<?> nodeClass = Class.forName("net.luckperms.api.node.Node");
                Class<?> nodeBuilderClass = Class.forName("net.luckperms.api.node.NodeBuilder");
                Class<?> nodeMapClass = Class.forName("net.luckperms.api.model.data.NodeMap");
                Class<?> eventBusClass = Class.forName("net.luckperms.api.event.EventBus");

                providerGet = providerClass.getMethod("get");
                getUserManager = apiClass.getMethod("getUserManager");
                getGroupManager = apiClass.getMethod("getGroupManager");
                groupManagerGetGroup = groupManagerClass.getMethod("getGroup", String.class);
                getUser = userManagerClass.getMethod("getUser", UUID.class);
                modifyUser = userManagerClass.getMethod("modifyUser", UUID.class, Consumer.class);

                userGetUniqueId = userClass.getMethod("getUniqueId");
                userGetPrimaryGroup = userClass.getMethod("getPrimaryGroup");
                userSetPrimaryGroup = userClass.getMethod("setPrimaryGroup", String.class);
                userGetCachedData = userClass.getMethod("getCachedData");
                userData = userClass.getMethod("data");

                getPermissionData = cachedDataClass.getMethod("getPermissionData");
                getMetaData = cachedDataClass.getMethod("getMetaData");
                checkPermission = permDataClass.getMethod("checkPermission", String.class);

                metaGetPrefix = metaDataClass.getMethod("getPrefix");
                metaGetSuffix = metaDataClass.getMethod("getSuffix");
                metaGetPrimaryGroup = metaDataClass.getMethod("getPrimaryGroup");
                metaGetMetaValue = metaDataClass.getMethod("getMetaValue", String.class);

                nodeBuilderMethod = nodeClass.getMethod("builder", String.class);
                nodeBuilderValue = nodeBuilderClass.getMethod("value", boolean.class);
                nodeBuilderBuild = nodeBuilderClass.getMethod("build");
                nodeGetKey = nodeClass.getMethod("getKey");
                nodeMapAdd = nodeMapClass.getMethod("add", nodeClass);
                nodeMapClear = nodeMapClass.getMethod("clear", Predicate.class);

                getEventBus = apiClass.getMethod("getEventBus");
                eventBusSubscribe = eventBusClass.getMethod("subscribe", Class.class, Consumer.class);
                recalculateEventClass = Class.forName("net.luckperms.api.event.user.UserDataRecalculateEvent");
                recalculateGetUser = recalculateEventClass.getMethod("getUser");

                available = true;
            } catch (Throwable t) {
                available = false;
                HeyNightLib.LOGGER.debug("LuckPerms API classes unavailable, using platform/JSON/OP fallback.");
            } finally {
                reflectionChecked = true;
            }
            return available;
        }
    }
}
