package com.hs1n.heynightlib.permission;

import com.hs1n.heynightlib.config.SimpleJsonConfig;
import com.hs1n.heynightlib.util.EnvHelper;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class PermissionService {
    private static final String CONFIG_FILE = "heynightlib_permissions";
    private static final Set<String> STAFF_GROUPS = Set.of("helper", "moderator", "admin");

    private static final SimpleJsonConfig<PermissionsConfig> CONFIG =
            new SimpleJsonConfig<>(CONFIG_FILE, PermissionsConfig.class, PermissionsConfig::new);

    private static volatile PermissionsConfig memoryFallback;
    private static volatile boolean initialized;

    private PermissionService() {}

    public static void initDedicatedServer() {
        if (EnvHelper.isDedicatedServer()) {
            init();
        }
    }

    public static void init() {
        CONFIG.load();
        initialized = true;
    }

    public static void reload() {
        CONFIG.reload();
        initialized = true;
    }

    public static PermissionsConfig getConfig() {
        if (initialized || EnvHelper.isDedicatedServer() || Files.exists(CONFIG.getPath())) {
            initialized = true;
            return CONFIG.get();
        }
        PermissionsConfig fallback = memoryFallback;
        if (fallback == null) {
            fallback = new PermissionsConfig();
            memoryFallback = fallback;
        }
        return fallback;
    }

    public static boolean hasPermission(ServerPlayer player, String node, int fallbackOpLevel) {
        if (player == null) return false;
        String normalized = node == null ? "" : node.trim().toLowerCase(Locale.ROOT);
        PermissionsConfig cfg = getConfig();

        if (cfg.useLuckPerms && !normalized.isEmpty()) {
            Boolean lpResult = LuckPermsBridge.check(player.getUUID(), normalized);
            if (lpResult != null) {
                return lpResult;
            }
        }

        String groupName = resolveGroupName(cfg, player);
        if (groupName != null && cfg.groups != null) {
            PermissionsConfig.GroupEntry group = findGroup(cfg.groups, groupName);
            if (group != null) {
                if (!normalized.isEmpty()) {
                    Boolean nodeMatch = matchNodes(group.nodes, normalized);
                    if (nodeMatch != null) {
                        return nodeMatch;
                    }
                } else if (group.opLevel >= fallbackOpLevel) {
                    return true;
                }
            }
        }

        return VanillaPermissionCompat.hasOpLevel(player, fallbackOpLevel);
    }

    public static boolean isStaff(ServerPlayer player) {
        if (player == null) return false;
        PermissionsConfig cfg = getConfig();

        if (cfg.useLuckPerms) {
            Boolean lpStaff = LuckPermsBridge.check(player.getUUID(), "heynightlib.staff");
            if (lpStaff != null) {
                return lpStaff;
            }
        }

        String groupName = resolveGroupName(cfg, player);
        if (groupName != null) {
            if (STAFF_GROUPS.contains(groupName.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
            if (cfg.groups != null) {
                PermissionsConfig.GroupEntry group = findGroup(cfg.groups, groupName);
                if (group != null && group.opLevel >= 2) {
                    return true;
                }
            }
        }

        return VanillaPermissionCompat.hasOpLevel(player, 2);
    }

    private static String resolveGroupName(PermissionsConfig cfg, ServerPlayer player) {
        if (cfg.players == null || cfg.players.isEmpty()) return null;
        String uuidStr = player.getUUID().toString();
        String byUuid = cfg.players.get(uuidStr);
        if (byUuid != null && !byUuid.isBlank()) return byUuid;

        String name = player.getScoreboardName();
        String byName = cfg.players.get(name);
        if (byName != null && !byName.isBlank()) return byName;

        for (Map.Entry<String, String> entry : cfg.players.entrySet()) {
            String key = entry.getKey();
            if (key != null && (key.equalsIgnoreCase(uuidStr) || key.equalsIgnoreCase(name))) {
                String val = entry.getValue();
                if (val != null && !val.isBlank()) return val;
            }
        }
        return null;
    }

    private static PermissionsConfig.GroupEntry findGroup(Map<String, PermissionsConfig.GroupEntry> groups, String name) {
        PermissionsConfig.GroupEntry exact = groups.get(name);
        if (exact != null) return exact;
        for (Map.Entry<String, PermissionsConfig.GroupEntry> entry : groups.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    static Boolean matchNodes(List<String> nodes, String target) {
        if (nodes == null || nodes.isEmpty()) return null;
        boolean matchedAllow = false;
        for (String raw : nodes) {
            if (raw == null || raw.isBlank()) continue;
            String pattern = raw.trim().toLowerCase(Locale.ROOT);
            boolean negate = pattern.startsWith("-");
            if (negate) {
                pattern = pattern.substring(1);
            }
            if (matchesPattern(pattern, target)) {
                if (negate) return Boolean.FALSE;
                matchedAllow = true;
            }
        }
        return matchedAllow ? Boolean.TRUE : null;
    }

    private static boolean matchesPattern(String pattern, String target) {
        if (pattern.equals("*") || pattern.equals(target)) return true;
        if (pattern.endsWith(".*")) {
            String prefix = pattern.substring(0, pattern.length() - 2);
            return target.equals(prefix) || target.startsWith(prefix + ".");
        }
        return false;
    }
}
