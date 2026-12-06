package com.hs1n.heynightlib.permission;

import com.hs1n.heynightlib.HeyNightLib;
import com.hs1n.heynightlib.config.SimpleJsonConfig;
import com.hs1n.heynightlib.util.EnvHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Universal permission, metadata, and role-scheme bridge for the heynight-mods ecosystem.
 * <p>
 * Integrates softly (via reflection) with LuckPerms v5, Fabric Permissions API v0, and NeoForge
 * PermissionAPI, falling back to {@code config/heynightlib_permissions.json} and vanilla OP levels.
 */
public final class PermissionService {
    private static final String CONFIG_FILE = "heynightlib_permissions";
    private static final Set<String> STAFF_GROUPS = Set.of("helper", "moderator", "moder", "admin", "owner");
    private static final String SENTINEL_NONE = "\0NONE";

    private static final SimpleJsonConfig<PermissionsConfig> CONFIG =
            new SimpleJsonConfig<>(CONFIG_FILE, PermissionsConfig.class, PermissionsConfig::new);

    private static final Map<String, RoleScheme> ROLE_SCHEMES = new ConcurrentHashMap<>();
    // modId -> (playerUuid -> lastResolvedRank or SENTINEL_NONE)
    private static final Map<String, Map<UUID, String>> LAST_KNOWN_RANKS = new ConcurrentHashMap<>();

    private static volatile PermissionsConfig memoryFallback;
    private static volatile boolean initialized;
    private static volatile MinecraftServer activeServer;

    private record RoleScheme(String modId, List<String> orderedRanks, RoleChangeListener listener) {
    }

    private PermissionService() {
    }

    public static void initDedicatedServer() {
        if (EnvHelper.isDedicatedServer()) {
            init();
        }
    }

    public static void init() {
        CONFIG.load();
        initialized = true;
        tryHookLuckPerms();
    }

    public static void reload() {
        CONFIG.reload();
        initialized = true;
        tryHookLuckPerms();
    }

    public static void onServerStarted(MinecraftServer server) {
        activeServer = server;
        tryHookLuckPerms();
    }

    public static void onServerStopped() {
        activeServer = null;
        LAST_KNOWN_RANKS.clear();
        LuckPermsBridge.resetSubscriptionFlag();
    }

    public static void onPlayerJoin(ServerPlayer player) {
        if (player == null) {
            return;
        }
        tryHookLuckPerms();
        UUID uuid = player.getUUID();
        for (RoleScheme scheme : ROLE_SCHEMES.values()) {
            String resolved = resolveRank(player, scheme.modId());
            Map<UUID, String> tracked = LAST_KNOWN_RANKS.computeIfAbsent(scheme.modId(), k -> new ConcurrentHashMap<>());
            tracked.put(uuid, encodeRank(resolved));
        }
    }

    public static void tryHookLuckPerms() {
        if (!getConfig().useLuckPerms) {
            return;
        }
        LuckPermsBridge.subscribeUserRecalculate(PermissionService::onLuckPermsRecalculate);
    }

    public static boolean isLuckPermsAvailable() {
        return getConfig().useLuckPerms && LuckPermsBridge.isAvailable();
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

    // ==================== Role Schemes ====================

    /**
     * Registers an ordered role scheme for {@code modId} (from lowest rank to highest rank,
     * e.g. {@code List.of("moder", "admin", "owner")}).
     * <p>
     * Ranks are resolved via {@code <modId>.role.<rank>}, fallback {@code heynightlib.<modId>.role.<rank>},
     * and LuckPerms group names ({@code group.<rank>} / primary group).
     */
    public static void registerRoleScheme(String modId, List<String> orderedRanks, RoleChangeListener listener) {
        if (modId == null || modId.isBlank() || orderedRanks == null || orderedRanks.isEmpty()) {
            return;
        }
        String normalizedMod = modId.trim().toLowerCase(Locale.ROOT);
        List<String> normalizedRanks = new ArrayList<>(orderedRanks.size());
        for (String rank : orderedRanks) {
            if (rank != null && !rank.isBlank()) {
                normalizedRanks.add(rank.trim().toLowerCase(Locale.ROOT));
            }
        }
        if (normalizedRanks.isEmpty()) {
            return;
        }
        ROLE_SCHEMES.put(normalizedMod, new RoleScheme(normalizedMod, Collections.unmodifiableList(normalizedRanks), listener));
        LAST_KNOWN_RANKS.computeIfAbsent(normalizedMod, k -> new ConcurrentHashMap<>());
        tryHookLuckPerms();
    }

    public static void unregisterRoleScheme(String modId) {
        if (modId == null || modId.isBlank()) {
            return;
        }
        String normalizedMod = modId.trim().toLowerCase(Locale.ROOT);
        ROLE_SCHEMES.remove(normalizedMod);
        LAST_KNOWN_RANKS.remove(normalizedMod);
    }

    /**
     * Resolves the highest matching rank for {@code player} in the registered {@code modId} role scheme.
     */
    public static String resolveRank(ServerPlayer player, String modId) {
        if (player == null) {
            return null;
        }
        return resolveRankInternal(player.getUUID(), player, modId);
    }

    /**
     * Resolves the highest matching rank for {@code playerId} in the registered {@code modId} role scheme.
     */
    public static String resolveRank(UUID playerId, String modId) {
        if (playerId == null) {
            return null;
        }
        MinecraftServer server = activeServer;
        ServerPlayer online = server != null ? server.getPlayerList().getPlayer(playerId) : null;
        return resolveRankInternal(playerId, online, modId);
    }

    private static String resolveRankInternal(UUID playerId, ServerPlayer onlinePlayer, String modId) {
        if (playerId == null || modId == null || modId.isBlank()) {
            return null;
        }
        RoleScheme scheme = ROLE_SCHEMES.get(modId.trim().toLowerCase(Locale.ROOT));
        if (scheme == null) {
            return null;
        }
        PermissionsConfig cfg = getConfig();
        boolean useLp = cfg.useLuckPerms;
        String primaryGroup = useLp ? LuckPermsBridge.getPrimaryGroup(playerId) : null;

        return resolveRankFromInputs(
                scheme.modId(),
                scheme.orderedRanks(),
                primaryGroup,
                node -> {
                    if (node.startsWith("group.")) {
                        return useLp && Boolean.TRUE.equals(LuckPermsBridge.check(playerId, node));
                    }
                    return matchesRoleNode(playerId, onlinePlayer, cfg, node);
                }
        );
    }

    /**
     * Pure deterministic rank resolver evaluating {@code <modId>.group.<rank>}, {@code <modId>.role.<rank>},
     * {@code heynightlib.<modId>.role.<rank>}, LuckPerms {@code group.<rank>}, and LuckPerms primary group
     * from highest rank down to lowest rank.
     */
    public static String resolveRankFromInputs(
            String modId,
            List<String> orderedRanks,
            String primaryGroup,
            Predicate<String> hasPermissionNode
    ) {
        if (modId == null || modId.isBlank() || orderedRanks == null || orderedRanks.isEmpty()) {
            return null;
        }
        String normMod = modId.trim().toLowerCase(Locale.ROOT);
        String normPrimary = primaryGroup == null ? null : primaryGroup.trim().toLowerCase(Locale.ROOT);
        for (int i = orderedRanks.size() - 1; i >= 0; i--) {
            String rank = orderedRanks.get(i);
            if (rank == null || rank.isBlank()) {
                continue;
            }
            String normRank = rank.trim().toLowerCase(Locale.ROOT);
            if (hasPermissionNode != null) {
                if (hasPermissionNode.test(groupNode(normMod, normRank))) {
                    return normRank;
                }
                String primaryRoleNode = roleNode(normMod, normRank);
                if (hasPermissionNode.test(primaryRoleNode)) {
                    return normRank;
                }
                if (hasPermissionNode.test("heynightlib." + primaryRoleNode)) {
                    return normRank;
                }
                if (hasPermissionNode.test("group." + normRank)) {
                    return normRank;
                }
                if ("moder".equals(normRank) && hasPermissionNode.test("group.moderator")) {
                    return normRank;
                }
            }
            if (normPrimary != null) {
                if (normPrimary.equals(normRank)) {
                    return normRank;
                }
                if ("moder".equals(normRank) && "moderator".equals(normPrimary)) {
                    return normRank;
                }
            }
        }
        return null;
    }

    private static boolean matchesRoleNode(UUID playerId, ServerPlayer onlinePlayer, PermissionsConfig cfg, String node) {
        if (cfg.useLuckPerms) {
            Boolean lp = LuckPermsBridge.check(playerId, node);
            if (lp != null) {
                return lp;
            }
        }
        if (onlinePlayer != null) {
            Boolean platform = PlatformPermissionBridge.check(onlinePlayer, node);
            if (platform != null) {
                return platform;
            }
        }
        Boolean json = checkJsonConfigNode(cfg, playerId, onlinePlayer != null ? onlinePlayer.getScoreboardName() : null, node);
        return Boolean.TRUE.equals(json);
    }

    /**
     * Records the player's current rank in the change-tracker cache (useful after mod-initiated
     * role assignments so external LuckPerms updates compute accurate {@code oldRank -> newRank} diffs).
     */
    public static void trackPlayerRank(UUID playerId, String modId, String rank) {
        if (playerId == null || modId == null || modId.isBlank()) {
            return;
        }
        String normalizedMod = modId.trim().toLowerCase(Locale.ROOT);
        Map<UUID, String> tracked = LAST_KNOWN_RANKS.computeIfAbsent(normalizedMod, k -> new ConcurrentHashMap<>());
        String normalizedRank = (rank == null || rank.isBlank()) ? null : rank.trim().toLowerCase(Locale.ROOT);
        tracked.put(playerId, encodeRank(normalizedRank));
    }

    /**
     * Recalculates all registered role schemes for {@code playerId} and notifies listeners on change.
     */
    public static void recalculateRoles(UUID playerId) {
        if (playerId == null || ROLE_SCHEMES.isEmpty()) {
            return;
        }
        MinecraftServer server = activeServer;
        Runnable task = () -> {
            ServerPlayer online = server != null ? server.getPlayerList().getPlayer(playerId) : null;
            for (RoleScheme scheme : ROLE_SCHEMES.values()) {
                String newRank = resolveRankInternal(playerId, online, scheme.modId());
                Map<UUID, String> tracked = LAST_KNOWN_RANKS.computeIfAbsent(scheme.modId(), k -> new ConcurrentHashMap<>());
                String prevEncoded = tracked.put(playerId, encodeRank(newRank));
                String oldRank = decodeRank(prevEncoded);
                if (!Objects.equals(oldRank, newRank) && scheme.listener() != null) {
                    try {
                        scheme.listener().onRoleChanged(playerId, oldRank, newRank);
                    } catch (Throwable t) {
                        HeyNightLib.LOGGER.warn("RoleChangeListener for '{}' failed on {}: {}", scheme.modId(), playerId, t.getMessage());
                    }
                }
            }
        };

        if (server != null && !server.isStopped() && !server.isSameThread()) {
            server.execute(task);
        } else {
            task.run();
        }
    }

    private static void onLuckPermsRecalculate(UUID playerId) {
        recalculateRoles(playerId);
    }

    // ==================== LuckPerms Metadata & Sync ====================

    public static String getPrefix(UUID playerId) {
        if (playerId == null || !getConfig().useLuckPerms) {
            return null;
        }
        tryHookLuckPerms();
        return LuckPermsBridge.getPrefix(playerId);
    }

    public static String getSuffix(UUID playerId) {
        if (playerId == null || !getConfig().useLuckPerms) {
            return null;
        }
        tryHookLuckPerms();
        return LuckPermsBridge.getSuffix(playerId);
    }

    public static String getPrimaryGroup(UUID playerId) {
        if (playerId == null || !getConfig().useLuckPerms) {
            return null;
        }
        tryHookLuckPerms();
        return LuckPermsBridge.getPrimaryGroup(playerId);
    }

    public static String getMetaValue(UUID playerId, String key) {
        if (playerId == null || key == null || key.isBlank() || !getConfig().useLuckPerms) {
            return null;
        }
        tryHookLuckPerms();
        return LuckPermsBridge.getMetaValue(playerId, key);
    }

    /**
     * Synchronizes the {@code <modId>.role.<rank>} node back into LuckPerms (no-op if LuckPerms is absent).
     */
    public static boolean setRoleNode(UUID playerId, String modId, String rank, boolean value) {
        if (playerId == null || modId == null || modId.isBlank() || rank == null || rank.isBlank()) {
            return false;
        }
        if (!getConfig().useLuckPerms) {
            return false;
        }
        tryHookLuckPerms();
        String normalizedMod = modId.trim().toLowerCase(Locale.ROOT);
        String normalizedRank = rank.trim().toLowerCase(Locale.ROOT);
        String node = roleNode(normalizedMod, normalizedRank);
        if (value) {
            trackPlayerRank(playerId, normalizedMod, normalizedRank);
        }
        return LuckPermsBridge.setNode(playerId, node, value);
    }

    /**
     * Synchronizes a player's exclusive role inside {@code modId}'s registered scheme in LuckPerms,
     * clearing other {@code <modId>.role.*} / {@code <modId>.group.*} nodes and parent groups,
     * and granting {@code <modId>.role.<newRank>}, {@code <modId>.group.<newRank>}, and the
     * corresponding LuckPerms parent group (when it exists in LuckPerms).
     */
    public static boolean syncExclusiveRole(UUID playerId, String modId, String newRank) {
        if (playerId == null || modId == null || modId.isBlank() || !getConfig().useLuckPerms) {
            return false;
        }
        tryHookLuckPerms();
        String normalizedMod = modId.trim().toLowerCase(Locale.ROOT);
        String normalizedRank = (newRank == null || newRank.isBlank()) ? null : newRank.trim().toLowerCase(Locale.ROOT);
        trackPlayerRank(playerId, normalizedMod, normalizedRank);

        RoleScheme scheme = ROLE_SCHEMES.get(normalizedMod);
        List<String> clearKeys = new ArrayList<>();
        List<String> schemeGroups = new ArrayList<>();
        if (scheme != null) {
            for (String rank : scheme.orderedRanks()) {
                clearKeys.add(roleNode(normalizedMod, rank));
                clearKeys.add(groupNode(normalizedMod, rank));
                schemeGroups.add(rank);
            }
        } else if (normalizedRank != null) {
            clearKeys.add(roleNode(normalizedMod, normalizedRank));
            clearKeys.add(groupNode(normalizedMod, normalizedRank));
            schemeGroups.add(normalizedRank);
        }
        if (clearKeys.isEmpty()) {
            return false;
        }
        List<String> grantKeys = normalizedRank != null
                ? List.of(roleNode(normalizedMod, normalizedRank), groupNode(normalizedMod, normalizedRank))
                : List.of();
        return LuckPermsBridge.syncExclusiveRoleAndGroup(playerId, clearKeys, grantKeys, schemeGroups, normalizedRank);
    }

    public static String roleNode(String modId, String rank) {
        return modId.trim().toLowerCase(Locale.ROOT) + ".role." + rank.trim().toLowerCase(Locale.ROOT);
    }

    public static String groupNode(String modId, String rank) {
        return modId.trim().toLowerCase(Locale.ROOT) + ".group." + rank.trim().toLowerCase(Locale.ROOT);
    }

    // ==================== Permission Node Checks ====================

    public static boolean hasPermission(ServerPlayer player, String node, int fallbackOpLevel) {
        if (player == null) {
            return false;
        }
        String normalized = node == null ? "" : node.trim().toLowerCase(Locale.ROOT);
        PermissionsConfig cfg = getConfig();

        if (cfg.useLuckPerms && !normalized.isEmpty()) {
            tryHookLuckPerms();
            Boolean lpResult = LuckPermsBridge.check(player.getUUID(), normalized);
            if (lpResult != null) {
                return lpResult;
            }
        }

        if (!normalized.isEmpty()) {
            Boolean platformResult = PlatformPermissionBridge.check(player, normalized);
            if (platformResult != null) {
                return platformResult;
            }
        }

        String groupName = resolveGroupName(cfg, player.getUUID(), player.getScoreboardName());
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
        if (player == null) {
            return false;
        }
        PermissionsConfig cfg = getConfig();

        if (cfg.useLuckPerms) {
            tryHookLuckPerms();
            Boolean lpStaff = LuckPermsBridge.check(player.getUUID(), "heynightlib.staff");
            if (lpStaff != null) {
                return lpStaff;
            }
        }

        Boolean platformStaff = PlatformPermissionBridge.check(player, "heynightlib.staff");
        if (platformStaff != null) {
            return platformStaff;
        }

        String groupName = resolveGroupName(cfg, player.getUUID(), player.getScoreboardName());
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

    private static Boolean checkJsonConfigNode(PermissionsConfig cfg, UUID uuid, String playerName, String node) {
        String groupName = resolveGroupName(cfg, uuid, playerName);
        if (groupName == null || cfg.groups == null) {
            return null;
        }
        PermissionsConfig.GroupEntry group = findGroup(cfg.groups, groupName);
        return group == null ? null : matchNodes(group.nodes, node);
    }

    private static String resolveGroupName(PermissionsConfig cfg, UUID uuid, String playerName) {
        if (cfg.players == null || cfg.players.isEmpty()) {
            return null;
        }
        String uuidStr = uuid != null ? uuid.toString() : null;
        if (uuidStr != null) {
            String byUuid = cfg.players.get(uuidStr);
            if (byUuid != null && !byUuid.isBlank()) {
                return byUuid;
            }
        }
        if (playerName != null && !playerName.isBlank()) {
            String byName = cfg.players.get(playerName);
            if (byName != null && !byName.isBlank()) {
                return byName;
            }
        }
        for (Map.Entry<String, String> entry : cfg.players.entrySet()) {
            String key = entry.getKey();
            if (key == null) {
                continue;
            }
            boolean matchUuid = uuidStr != null && key.equalsIgnoreCase(uuidStr);
            boolean matchName = playerName != null && !playerName.isBlank() && key.equalsIgnoreCase(playerName);
            if (matchUuid || matchName) {
                String val = entry.getValue();
                if (val != null && !val.isBlank()) {
                    return val;
                }
            }
        }
        return null;
    }

    private static PermissionsConfig.GroupEntry findGroup(Map<String, PermissionsConfig.GroupEntry> groups, String name) {
        PermissionsConfig.GroupEntry exact = groups.get(name);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, PermissionsConfig.GroupEntry> entry : groups.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    static Boolean matchNodes(List<String> nodes, String target) {
        if (nodes == null || nodes.isEmpty()) {
            return null;
        }
        boolean matchedAllow = false;
        for (String raw : nodes) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String pattern = raw.trim().toLowerCase(Locale.ROOT);
            boolean negate = pattern.startsWith("-");
            if (negate) {
                pattern = pattern.substring(1);
            }
            if (matchesPattern(pattern, target)) {
                if (negate) {
                    return Boolean.FALSE;
                }
                matchedAllow = true;
            }
        }
        return matchedAllow ? Boolean.TRUE : null;
    }

    private static boolean matchesPattern(String pattern, String target) {
        if (pattern.equals("*") || pattern.equals(target)) {
            return true;
        }
        if (pattern.endsWith(".*")) {
            String prefix = pattern.substring(0, pattern.length() - 2);
            return target.equals(prefix) || target.startsWith(prefix + ".");
        }
        return false;
    }

    private static String encodeRank(String rank) {
        return rank == null || rank.isBlank() ? SENTINEL_NONE : rank;
    }

    private static String decodeRank(String encoded) {
        return encoded == null || SENTINEL_NONE.equals(encoded) ? null : encoded;
    }
}
