package com.hs1n.heynightlib.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.hs1n.heynightlib.HeyNightLib;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Asynchronous player skin and skull profile resolver with non-blocking caching
 * and a 6-source lookup cascade:
 * <ol>
 *     <li>Local server online player {@link GameProfile} (zero network I/O)</li>
 *     <li>Mojang Official API</li>
 *     <li>Ely.by Skin System (signed, then unsigned JSON -&gt; Base64)</li>
 *     <li>TLauncher Skin API (JSON -&gt; Base64)</li>
 *     <li>LittleSkin Yggdrasil API</li>
 *     <li>Minotar HTTP 200 fallback (URL -&gt; Base64)</li>
 * </ol>
 * While an asynchronous lookup is in progress or when all sources miss, callers
 * immediately receive a vanilla Steve or Alex {@link Items#PLAYER_HEAD} fallback.
 */
public final class SkinResolver {
    public static final long POSITIVE_CACHE_TTL_MS = TimeUnit.HOURS.toMillis(24);
    public static final long NEGATIVE_CACHE_TTL_MS = TimeUnit.MINUTES.toMillis(30);
    public static final int HTTP_TIMEOUT_MS = 3000;

    private static final int MAX_CACHE_ENTRIES = 4096;
    private static final int MAX_JSON_BYTES = 128 * 1024;
    private static final int MAX_IMAGE_BYTES = 256 * 1024;
    private static final int MAX_BASE64_LENGTH = 64 * 1024;
    private static final int MAX_REDIRECTS = 5;
    private static final int WORKER_THREADS = 4;
    private static final String USER_AGENT = "HeyNightLib-SkinResolver/1.0";

    private static final List<String> TRUSTED_TEXTURE_DOMAINS = List.of(
            "textures.minecraft.net",
            "ely.by",
            "tlauncher.org",
            "littleskin.cn",
            "minotar.net"
    );

    private static final Set<String> BLOCKED_HOSTNAMES = Set.of(
            "localhost",
            "localhost.localdomain",
            "ip6-localhost",
            "ip6-loopback",
            "metadata.google.internal",
            "metadata.goog",
            "metadata"
    );

    // Even hashCode (6) -> Steve in both legacy parity check and MC 1.19.3+ DefaultPlayerSkin (index 6).
    public static final UUID STEVE_FALLBACK_UUID = new UUID(0L, 6L);
    // Odd hashCode (9) -> Alex in both legacy parity check and MC 1.19.3+ DefaultPlayerSkin (index 9).
    public static final UUID ALEX_FALLBACK_UUID = new UUID(0L, 9L);

    private static final String MOJANG_PROFILE_URL = "https://api.mojang.com/users/profiles/minecraft/%s";
    private static final String MOJANG_SESSION_URL = "https://sessionserver.mojang.com/session/minecraft/profile/%s?unsigned=false";
    private static final String ELY_SIGNED_URL = "http://skinsystem.ely.by/textures/signed/%s";
    private static final String ELY_UNSIGNED_URL = "http://skinsystem.ely.by/textures/%s";
    private static final String TLAUNCHER_URL = "https://auth.tlauncher.org/skin/profile/texture/login/%s";
    private static final String LITTLESKIN_PROFILES_URL = "https://littleskin.cn/api/yggdrasil/api/profiles/minecraft";
    private static final String LITTLESKIN_SESSION_URL = "https://littleskin.cn/api/yggdrasil/sessionserver/session/minecraft/profile/%s?unsigned=false";
    private static final String MINOTAR_SKIN_URL = "https://minotar.net/skin/%s";

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Duration REQUEST_TIMEOUT = Duration.ofMillis(HTTP_TIMEOUT_MS);

    private static final ExecutorService RESOLVER_EXECUTOR =
            Executors.newFixedThreadPool(WORKER_THREADS, daemonThreadFactory("HeyNightLib-SkinResolver"));
    private static final ExecutorService HTTP_IO_EXECUTOR =
            Executors.newCachedThreadPool(daemonThreadFactory("HeyNightLib-SkinHttp"));

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(REQUEST_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .executor(HTTP_IO_EXECUTOR)
            .build();

    private static final ConcurrentHashMap<String, CacheEntry> CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, CompletableFuture<Optional<ResolvedSkin>>> IN_FLIGHT =
            new ConcurrentHashMap<>();

    private SkinResolver() {
    }

    public record ResolvedSkin(
            UUID profileId,
            String profileName,
            String textureValue,
            String textureSignature,
            String source
    ) {
        public Property toProperty() {
            if (textureSignature != null && !textureSignature.isBlank()) {
                return new Property("textures", textureValue, textureSignature);
            }
            return new Property("textures", textureValue);
        }

        public GameProfile toGameProfile() {
            return SkinProfileCompat.createGameProfile(profileId, profileName, toProperty());
        }

        public ResolvableProfile toResolvableProfile() {
            return SkinProfileCompat.toResolvableProfile(toGameProfile());
        }

        public ItemStack toHeadItem() {
            return createHeadItem(toGameProfile());
        }
    }

    private record CacheEntry(ResolvedSkin skin, long expiresAtMs) {
        boolean isExpired(long now) {
            return now >= expiresAtMs;
        }
    }

    /**
     * Returns a player head {@link ItemStack} immediately without blocking the server tick.
     * If the skin is not yet cached (or available on an online player), a vanilla Steve/Alex
     * fallback head is returned immediately and {@code onResolved} is invoked on the server
     * thread once background resolution completes.
     */
    public static ItemStack getPlayerHead(MinecraftServer server, String playerName, Consumer<ItemStack> onResolved) {
        return getPlayerHead(server, playerName, null, onResolved);
    }

    /**
     * Returns a player head {@link ItemStack} immediately without blocking the server tick.
     * On cache miss, starts background cascade resolution and delivers the updated head to
     * {@code onResolved} on the server thread (or directly if {@code server == null}).
     */
    public static ItemStack getPlayerHead(
            MinecraftServer server,
            String playerName,
            UUID knownUuid,
            Consumer<ItemStack> onResolved
    ) {
        return applyToHead(server, new ItemStack(Items.PLAYER_HEAD), playerName, knownUuid, onResolved);
    }

    /**
     * Convenience overload for an online {@link ServerPlayer}. Checks the player's current
     * {@link GameProfile} first before falling back to the async lookup cascade.
     */
    public static ItemStack getPlayerHead(ServerPlayer player, Consumer<ItemStack> onResolved) {
        if (player == null) {
            return createRandomDefaultHead();
        }
        GameProfile profile = player.getGameProfile();
        String name = SkinProfileCompat.getProfileName(profile);
        UUID uuid = SkinProfileCompat.getProfileId(profile);
        MinecraftServer server = resolveServer(player);
        ResolvedSkin direct = extractFromGameProfile(profile, name, uuid, "server");
        if (direct != null) {
            putCache(normalizeKey(name), direct);
            return direct.toHeadItem();
        }
        return getPlayerHead(server, name, uuid, onResolved);
    }

    /**
     * Applies the resolved or fallback skull profile onto {@code baseHead}, preserving
     * existing components (custom name, lore, glint, etc.). If resolution runs asynchronously,
     * a copy of {@code baseHead} with the final profile is passed to {@code onResolved} on the
     * server thread once background resolution finishes.
     */
    public static ItemStack applyToHead(
            MinecraftServer server,
            ItemStack baseHead,
            String playerName,
            Consumer<ItemStack> onResolved
    ) {
        return applyToHead(server, baseHead, playerName, null, onResolved);
    }

    /**
     * Applies the resolved or fallback skull profile onto {@code baseHead}, preserving
     * existing components (custom name, lore, glint, etc.).
     */
    public static ItemStack applyToHead(
            MinecraftServer server,
            ItemStack baseHead,
            String playerName,
            UUID knownUuid,
            Consumer<ItemStack> onResolved
    ) {
        ItemStack target = baseHead == null || baseHead.isEmpty()
                ? new ItemStack(Items.PLAYER_HEAD)
                : baseHead;

        String cleanName = playerName == null ? "" : playerName.trim();
        if (cleanName.isEmpty()) {
            return SkinProfileCompat.applyProfile(target, createFallbackProfile(null));
        }

        // 1. Synchronous non-blocking local check (online player -> in-memory cache)
        ResolvedSkin online = tryResolveFromOnlinePlayer(server, cleanName, knownUuid);
        if (online != null) {
            putCache(normalizeKey(cleanName), online);
            return SkinProfileCompat.applyProfile(target, online.toGameProfile());
        }

        String key = normalizeKey(cleanName);
        CacheEntry cached = getValidCacheEntry(key);
        if (cached != null) {
            GameProfile profile = cached.skin != null
                    ? cached.skin.toGameProfile()
                    : createFallbackProfile(cleanName);
            return SkinProfileCompat.applyProfile(target, profile);
        }

        // Immediate Steve/Alex fallback while background lookup runs
        GameProfile fallbackProfile = createFallbackProfile(cleanName);
        SkinProfileCompat.applyProfile(target, fallbackProfile);

        // Snapshot target components on calling thread before moving to background
        ItemStack snapshot = onResolved != null ? target.copy() : null;

        CompletableFuture<Optional<ResolvedSkin>> future = startBackgroundLookup(key, cleanName, knownUuid);
        if (onResolved != null) {
            future.whenComplete((result, err) -> {
                GameProfile finalProfile = (err == null && result != null && result.isPresent())
                        ? result.get().toGameProfile()
                        : fallbackProfile;
                Runnable deliver = () -> {
                    ItemStack updated = SkinProfileCompat.applyProfile(snapshot.copy(), finalProfile);
                    try {
                        onResolved.accept(updated);
                    } catch (Throwable t) {
                        HeyNightLib.LOGGER.warn("SkinResolver GUI callback failed for '{}': {}", cleanName, t.getMessage());
                    }
                };
                if (server != null) {
                    if (!server.isStopped()) {
                        server.execute(deliver);
                    }
                } else {
                    deliver.run();
                }
            });
        }

        return target;
    }

    /**
     * Resolves a player's skin asynchronously without touching the main server tick.
     */
    public static CompletableFuture<Optional<ResolvedSkin>> resolveAsync(MinecraftServer server, String playerName) {
        return resolveAsync(server, playerName, null);
    }

    /**
     * Resolves a player's skin asynchronously using the 6-source cascade and 24h/30m cache.
     */
    public static CompletableFuture<Optional<ResolvedSkin>> resolveAsync(
            MinecraftServer server,
            String playerName,
            UUID knownUuid
    ) {
        String cleanName = playerName == null ? "" : playerName.trim();
        if (cleanName.isEmpty()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }

        ResolvedSkin online = tryResolveFromOnlinePlayer(server, cleanName, knownUuid);
        if (online != null) {
            putCache(normalizeKey(cleanName), online);
            return CompletableFuture.completedFuture(Optional.of(online));
        }

        String key = normalizeKey(cleanName);
        CacheEntry cached = getValidCacheEntry(key);
        if (cached != null) {
            return CompletableFuture.completedFuture(Optional.ofNullable(cached.skin));
        }

        return startBackgroundLookup(key, cleanName, knownUuid);
    }

    /**
     * Validates a custom skin source parameter (either a trusted whitelisted texture URL
     * or a safe player/cache skin name). Strictly blocks SSRF schemes, private IPs, and untrusted domains.
     */
    public static boolean isValidCustomSkinSource(String skinSource) {
        if (skinSource == null || skinSource.isBlank()) {
            return false;
        }
        String trimmed = skinSource.trim();
        if (looksLikeUrl(trimmed)) {
            String normalized = trimmed.startsWith("//") ? "https:" + trimmed : trimmed;
            return isTrustedTextureUrl(normalized);
        }
        return isQuerySafeName(trimmed);
    }

    /**
     * Resolves a skin from a custom source: either a trusted whitelisted texture URL
     * ({@code textures.minecraft.net}, {@code ely.by}, {@code tlauncher.org}, {@code littleskin.cn}, {@code minotar.net})
     * verified with SSRF/DNS guards, or a cached/licensed username lookup.
     */
    public static CompletableFuture<Optional<ResolvedSkin>> resolveFromCustomSourceAsync(
            MinecraftServer server,
            String skinSource,
            UUID fallbackUuid
    ) {
        if (skinSource == null || skinSource.isBlank()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        String trimmed = skinSource.trim();
        if (looksLikeUrl(trimmed)) {
            String normalizedUrl = trimmed.startsWith("//") ? "https:" + trimmed : trimmed;
            if (!isTrustedTextureUrl(normalizedUrl)) {
                return CompletableFuture.completedFuture(Optional.empty());
            }
            String cacheKey = "url:" + normalizedUrl.toLowerCase(Locale.ROOT);
            CacheEntry cached = getValidCacheEntry(cacheKey);
            if (cached != null) {
                return CompletableFuture.completedFuture(Optional.ofNullable(cached.skin));
            }
            try {
                return IN_FLIGHT.computeIfAbsent(cacheKey, k -> {
                    CompletableFuture<Optional<ResolvedSkin>> future = CompletableFuture.supplyAsync(() -> {
                        if (!isTrustedTextureUrl(normalizedUrl) || !httpCheckValidImage(normalizedUrl)) {
                            return Optional.empty();
                        }
                        UUID id = fallbackUuid != null ? fallbackUuid : fallbackUuidForName(normalizedUrl);
                        String safeName = sanitizeProfileName("CustomSkin", false);
                        JsonObject texturesObj = buildSimpleSkinTexturesObject(normalizedUrl, null);
                        String encodedValue = encodeTexturesPayload(id, safeName, texturesObj);
                        return Optional.of(new ResolvedSkin(id, safeName, encodedValue, null, "custom-url"));
                    }, RESOLVER_EXECUTOR);
                    future.whenComplete((res, err) -> {
                        IN_FLIGHT.remove(k, future);
                        putCache(k, (err == null && res != null) ? res.orElse(null) : null);
                    });
                    return future;
                });
            } catch (RejectedExecutionException e) {
                IN_FLIGHT.remove(cacheKey);
                return CompletableFuture.completedFuture(Optional.empty());
            }
        }
        Optional<ResolvedSkin> cached = getCached(trimmed);
        if (cached.isPresent()) {
            return CompletableFuture.completedFuture(cached);
        }
        return resolveAsync(server, trimmed, fallbackUuid);
    }

    private static boolean looksLikeUrl(String raw) {
        String lower = raw.toLowerCase(Locale.ROOT);
        return lower.contains("://") || lower.startsWith("//") || lower.startsWith("file:") || lower.startsWith("jar:") || lower.startsWith("gopher:");
    }

    /**
     * Triggers a fire-and-forget cache warm-up for {@code playerName}.
     */
    public static void preload(MinecraftServer server, String playerName, UUID knownUuid) {
        resolveAsync(server, playerName, knownUuid);
    }

    /**
     * Non-blocking peek into the positive skin cache.
     */
    public static Optional<ResolvedSkin> getCached(String playerName) {
        if (playerName == null || playerName.isBlank()) {
            return Optional.empty();
        }
        CacheEntry entry = getValidCacheEntry(normalizeKey(playerName));
        return entry == null ? Optional.empty() : Optional.ofNullable(entry.skin);
    }

    /**
     * Removes a single player's cached entry (positive or negative).
     */
    public static void invalidate(String playerName) {
        if (playerName != null && !playerName.isBlank()) {
            CACHE.remove(normalizeKey(playerName));
        }
    }

    /**
     * Clears all cached skin entries.
     */
    public static void clearCache() {
        CACHE.clear();
    }

    /**
     * Shuts down background executors (daemon threads do not block JVM shutdown even if not called).
     */
    public static void shutdown() {
        RESOLVER_EXECUTOR.shutdownNow();
        HTTP_IO_EXECUTOR.shutdownNow();
    }

    /**
     * Creates a default vanilla Steve or Alex {@link Items#PLAYER_HEAD}, deterministically
     * chosen by {@code playerName} (or randomly when {@code playerName} is null/blank).
     */
    public static ItemStack createDefaultHead(String playerName) {
        return createHeadItem(createFallbackProfile(playerName));
    }

    /**
     * Creates a default vanilla Steve ({@code alex == false}) or Alex ({@code alex == true}) head.
     */
    public static ItemStack createDefaultHead(boolean alex) {
        UUID uuid = alex ? ALEX_FALLBACK_UUID : STEVE_FALLBACK_UUID;
        String name = alex ? "Alex" : "Steve";
        return createHeadItem(SkinProfileCompat.createGameProfile(uuid, name, null));
    }

    /**
     * Creates a default vanilla player head randomly choosing Steve or Alex.
     */
    public static ItemStack createRandomDefaultHead() {
        return createDefaultHead(ThreadLocalRandom.current().nextBoolean());
    }

    /**
     * Creates a vanilla Steve or Alex fallback {@link GameProfile} using canonical even/odd UUIDs.
     */
    public static GameProfile createFallbackProfile(String playerName) {
        boolean alex = isAlexFallback(playerName);
        UUID uuid = alex ? ALEX_FALLBACK_UUID : STEVE_FALLBACK_UUID;
        String safeName = sanitizeProfileName(playerName, alex);
        return SkinProfileCompat.createGameProfile(uuid, safeName, null);
    }

    /**
     * Creates a resolved vanilla Steve or Alex {@link ResolvableProfile} without network lookups.
     */
    public static ResolvableProfile createFallbackResolvableProfile(String playerName) {
        return SkinProfileCompat.toResolvableProfile(createFallbackProfile(playerName));
    }

    private static ItemStack createHeadItem(GameProfile profile) {
        return SkinProfileCompat.applyProfile(new ItemStack(Items.PLAYER_HEAD), profile);
    }

    private static CompletableFuture<Optional<ResolvedSkin>> startBackgroundLookup(
            String key,
            String cleanName,
            UUID knownUuid
    ) {
        if (!isQuerySafeName(cleanName)) {
            putCache(key, null);
            return CompletableFuture.completedFuture(Optional.empty());
        }

        try {
            return IN_FLIGHT.computeIfAbsent(key, k -> {
                CompletableFuture<Optional<ResolvedSkin>> future = CompletableFuture.supplyAsync(
                        () -> runCascade(cleanName, knownUuid),
                        RESOLVER_EXECUTOR
                );
                future.whenComplete((result, err) -> {
                    IN_FLIGHT.remove(k, future);
                    if (err != null) {
                        HeyNightLib.LOGGER.debug("SkinResolver background error for '{}': {}", cleanName, err.getMessage());
                        putCache(k, null);
                    } else {
                        putCache(k, result != null ? result.orElse(null) : null);
                    }
                });
                return future;
            });
        } catch (RejectedExecutionException e) {
            IN_FLIGHT.remove(key);
            return CompletableFuture.completedFuture(Optional.empty());
        }
    }

    private static Optional<ResolvedSkin> runCascade(String name, UUID knownUuid) {
        // Source 2: Mojang Official API
        ResolvedSkin skin = tryMojang(name);
        if (skin != null) {
            return Optional.of(skin);
        }

        // Source 3: Ely.by Skin System (signed -> unsigned JSON)
        skin = tryElyBy(name, knownUuid);
        if (skin != null) {
            return Optional.of(skin);
        }

        // Source 4: TLauncher Skin API
        skin = tryTLauncher(name, knownUuid);
        if (skin != null) {
            return Optional.of(skin);
        }

        // Source 5: LittleSkin (Yggdrasil API)
        skin = tryLittleSkin(name);
        if (skin != null) {
            return Optional.of(skin);
        }

        // Source 6: Minotar HTTP 200 fallback
        skin = tryMinotar(name, knownUuid);
        if (skin != null) {
            return Optional.of(skin);
        }

        return Optional.empty();
    }

    // --- Source 1: Local Server / Online Player ---

    private static ResolvedSkin tryResolveFromOnlinePlayer(MinecraftServer server, String playerName, UUID knownUuid) {
        ServerPlayer online = SkinProfileCompat.findOnlinePlayer(server, playerName, knownUuid);
        if (online == null) {
            return null;
        }
        GameProfile profile = online.getGameProfile();
        return extractFromGameProfile(profile, playerName, knownUuid, "server");
    }

    private static ResolvedSkin extractFromGameProfile(
            GameProfile profile,
            String fallbackName,
            UUID fallbackUuid,
            String source
    ) {
        if (profile == null) {
            return null;
        }
        Property prop = SkinProfileCompat.extractTextures(profile);
        if (prop == null || prop.value() == null || prop.value().isBlank() || !hasSkinTextureInBase64(prop.value())) {
            return null;
        }
        UUID id = SkinProfileCompat.getProfileId(profile);
        if (id == null) {
            id = fallbackUuid != null ? fallbackUuid : fallbackUuidForName(fallbackName);
        }
        String profileName = SkinProfileCompat.getProfileName(profile);
        String safeName = sanitizeProfileName(
                profileName != null && !profileName.isBlank() ? profileName : fallbackName,
                isAlexFallback(fallbackName)
        );
        return new ResolvedSkin(id, safeName, prop.value(), prop.signature(), source);
    }

    // --- Source 2: Mojang Official API ---

    private static ResolvedSkin tryMojang(String name) {
        String encoded = urlEncodeSegment(name);
        String profileBody = httpGetString(String.format(MOJANG_PROFILE_URL, encoded));
        if (profileBody == null) {
            return null;
        }
        JsonObject profileJson = parseObject(profileBody);
        if (profileJson == null) {
            return null;
        }
        String rawId = getString(profileJson, "id");
        UUID uuid = parseUuidFlexible(rawId);
        if (uuid == null) {
            return null;
        }
        String canonicalName = getString(profileJson, "name");
        String undashed = uuid.toString().replace("-", "");

        String sessionBody = httpGetString(String.format(MOJANG_SESSION_URL, undashed));
        if (sessionBody == null) {
            return null;
        }
        return parseYggdrasilSession(sessionBody, uuid, canonicalName != null ? canonicalName : name, "mojang");
    }

    // --- Source 3: Ely.by Skin System ---

    private static ResolvedSkin tryElyBy(String name, UUID knownUuid) {
        String encoded = urlEncodeSegment(name);

        // 3a. Signed textures endpoint
        String signedBody = httpGetString(String.format(ELY_SIGNED_URL, encoded));
        if (signedBody != null) {
            ResolvedSkin signed = parseYggdrasilSession(signedBody, knownUuid, name, "ely.by");
            if (signed != null) {
                return signed;
            }
        }

        // 3b. Unsigned textures JSON endpoint -> Base64 encode
        String unsignedBody = httpGetString(String.format(ELY_UNSIGNED_URL, encoded));
        if (unsignedBody == null) {
            return null;
        }
        JsonObject json = parseObject(unsignedBody);
        if (json == null) {
            return null;
        }
        JsonObject texturesObj = extractTexturesObject(json);
        if (texturesObj == null) {
            return null;
        }
        UUID id = knownUuid != null ? knownUuid : fallbackUuidForName(name);
        String safeName = sanitizeProfileName(name, isAlexFallback(name));
        String encodedValue = encodeTexturesPayload(id, safeName, texturesObj);
        return new ResolvedSkin(id, safeName, encodedValue, null, "ely.by-unsigned");
    }

    // --- Source 4: TLauncher Skin API ---

    private static ResolvedSkin tryTLauncher(String name, UUID knownUuid) {
        String encoded = urlEncodeSegment(name);
        String body = httpGetString(String.format(TLAUNCHER_URL, encoded));
        if (body == null) {
            return null;
        }
        JsonObject json = parseObject(body);
        if (json == null) {
            return null;
        }

        JsonObject texturesObj = extractTexturesObject(json);
        if (texturesObj == null) {
            String directUrl = firstValidHttpUrl(getString(json, "skinUrl"), getString(json, "url"));
            if (directUrl == null) {
                return null;
            }
            texturesObj = buildSimpleSkinTexturesObject(directUrl, null);
        }

        UUID id = knownUuid != null ? knownUuid : fallbackUuidForName(name);
        String safeName = sanitizeProfileName(name, isAlexFallback(name));
        String encodedValue = encodeTexturesPayload(id, safeName, texturesObj);
        return new ResolvedSkin(id, safeName, encodedValue, null, "tlauncher");
    }

    // --- Source 5: LittleSkin (Yggdrasil API) ---

    private static ResolvedSkin tryLittleSkin(String name) {
        JsonArray payload = new JsonArray();
        payload.add(name);
        String profilesBody = httpPostJsonString(LITTLESKIN_PROFILES_URL, GSON.toJson(payload));
        if (profilesBody == null) {
            return null;
        }
        JsonArray arr = parseArray(profilesBody);
        if (arr == null || arr.isEmpty()) {
            return null;
        }

        JsonObject matched = null;
        for (JsonElement elem : arr) {
            if (!elem.isJsonObject()) {
                continue;
            }
            JsonObject obj = elem.getAsJsonObject();
            String entryName = getString(obj, "name");
            if (entryName != null && entryName.equalsIgnoreCase(name)) {
                matched = obj;
                break;
            }
            if (matched == null) {
                matched = obj;
            }
        }
        if (matched == null) {
            return null;
        }

        String rawId = getString(matched, "id");
        UUID uuid = parseUuidFlexible(rawId);
        if (uuid == null) {
            return null;
        }
        String canonicalName = getString(matched, "name");
        String undashed = uuid.toString().replace("-", "");

        String sessionBody = httpGetString(String.format(LITTLESKIN_SESSION_URL, undashed));
        if (sessionBody == null) {
            return null;
        }
        return parseYggdrasilSession(sessionBody, uuid, canonicalName != null ? canonicalName : name, "littleskin");
    }

    // --- Source 6: Minotar HTTP 200 fallback ---

    private static ResolvedSkin tryMinotar(String name, UUID knownUuid) {
        String encoded = urlEncodeSegment(name);
        String skinUrl = String.format(MINOTAR_SKIN_URL, encoded);
        if (!isTrustedTextureUrl(skinUrl) || !httpCheckValidImage(skinUrl)) {
            return null;
        }
        UUID id = knownUuid != null ? knownUuid : fallbackUuidForName(name);
        String safeName = sanitizeProfileName(name, isAlexFallback(name));
        JsonObject texturesObj = buildSimpleSkinTexturesObject(skinUrl, null);
        String encodedValue = encodeTexturesPayload(id, safeName, texturesObj);
        return new ResolvedSkin(id, safeName, encodedValue, null, "minotar");
    }

    // --- Yggdrasil & Texture JSON helpers ---

    private static ResolvedSkin parseYggdrasilSession(
            String body,
            UUID fallbackUuid,
            String fallbackName,
            String source
    ) {
        JsonObject json = parseObject(body);
        if (json == null) {
            return null;
        }

        UUID uuid = parseUuidFlexible(getString(json, "id"));
        if (uuid == null) {
            uuid = fallbackUuid != null ? fallbackUuid : fallbackUuidForName(fallbackName);
        }
        String jsonName = getString(json, "name");
        String safeName = sanitizeProfileName(
                jsonName != null && !jsonName.isBlank() ? jsonName : fallbackName,
                isAlexFallback(fallbackName)
        );

        String value = null;
        String signature = null;

        JsonElement propsElem = json.get("properties");
        if (propsElem != null && propsElem.isJsonArray()) {
            for (JsonElement elem : propsElem.getAsJsonArray()) {
                if (!elem.isJsonObject()) {
                    continue;
                }
                JsonObject prop = elem.getAsJsonObject();
                if ("textures".equals(getString(prop, "name"))) {
                    String candidate = getString(prop, "value");
                    if (candidate != null && !candidate.isBlank()) {
                        value = candidate;
                        signature = getString(prop, "signature");
                        break;
                    }
                }
            }
        } else {
            // Fallback for single-property signed responses
            String directVal = getString(json, "value");
            if (directVal != null && !directVal.isBlank()) {
                value = directVal;
                signature = getString(json, "signature");
            }
        }

        if (value == null || value.isBlank() || !hasSkinTextureInBase64(value)) {
            return null;
        }
        return new ResolvedSkin(uuid, safeName, value, signature, source);
    }

    private static boolean hasSkinTextureInBase64(String base64Value) {
        if (base64Value == null || base64Value.isBlank() || base64Value.length() > MAX_BASE64_LENGTH) {
            return false;
        }
        try {
            byte[] decoded = Base64.getMimeDecoder().decode(base64Value);
            if (decoded.length > MAX_JSON_BYTES) {
                return false;
            }
            String json = new String(decoded, StandardCharsets.UTF_8);
            JsonObject root = parseObject(json);
            return extractTexturesObject(root) != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static JsonObject extractTexturesObject(JsonObject root) {
        if (root == null) {
            return null;
        }
        JsonObject container = root;
        JsonElement nested = root.get("textures");
        if (nested != null && nested.isJsonObject()) {
            container = nested.getAsJsonObject();
        }

        JsonElement skinElem = container.has("SKIN") ? container.get("SKIN") : container.get("skin");
        if (skinElem == null || !skinElem.isJsonObject()) {
            return null;
        }
        JsonObject skinObj = skinElem.getAsJsonObject();
        String skinUrl = firstValidHttpUrl(getString(skinObj, "url"));
        if (skinUrl == null) {
            return null;
        }

        String model = null;
        JsonElement metaElem = skinObj.get("metadata");
        if (metaElem != null && metaElem.isJsonObject()) {
            model = getString(metaElem.getAsJsonObject(), "model");
        }

        JsonObject texturesOut = buildSimpleSkinTexturesObject(skinUrl, model);

        JsonElement capeElem = container.has("CAPE") ? container.get("CAPE") : container.get("cape");
        if (capeElem != null && capeElem.isJsonObject()) {
            String capeUrl = firstValidHttpUrl(getString(capeElem.getAsJsonObject(), "url"));
            if (capeUrl != null) {
                JsonObject capeOut = new JsonObject();
                capeOut.addProperty("url", capeUrl);
                texturesOut.add("CAPE", capeOut);
            }
        }
        return texturesOut;
    }

    private static JsonObject buildSimpleSkinTexturesObject(String skinUrl, String model) {
        JsonObject skinOut = new JsonObject();
        skinOut.addProperty("url", skinUrl);
        if (model != null && !model.isBlank()) {
            JsonObject meta = new JsonObject();
            meta.addProperty("model", model);
            skinOut.add("metadata", meta);
        }
        JsonObject texturesOut = new JsonObject();
        texturesOut.add("SKIN", skinOut);
        return texturesOut;
    }

    private static String encodeTexturesPayload(UUID profileId, String profileName, JsonObject texturesObj) {
        JsonObject root = new JsonObject();
        root.addProperty("timestamp", System.currentTimeMillis());
        root.addProperty("profileId", profileId.toString().replace("-", ""));
        root.addProperty("profileName", profileName);
        root.add("textures", texturesObj);
        String json = GSON.toJson(root);
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    // --- SSRF, Redirect & Trusted Domain Validation ---

    /**
     * Checks whether {@code uri} uses strictly {@code http} or {@code https}.
     * Explicitly rejects {@code file://}, {@code jar://}, {@code gopher://}, and all other schemes.
     */
    public static boolean isAllowedScheme(URI uri) {
        if (uri == null || uri.getScheme() == null) {
            return false;
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        return "http".equals(scheme) || "https".equals(scheme);
    }

    /**
     * Returns {@code true} if {@code addr} points to loopback, private RFC1918, link-local / cloud metadata,
     * multicast, CGNAT, ULA, unspecified, or IPv4-mapped/NAT64-embedded private space.
     */
    public static boolean isBlockedAddress(InetAddress addr) {
        if (addr == null) {
            return true;
        }
        if (addr.isAnyLocalAddress()
                || addr.isLoopbackAddress()
                || addr.isLinkLocalAddress()
                || addr.isSiteLocalAddress()
                || addr.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = addr.getAddress();
        if (bytes.length == 4) {
            return isBlockedIpv4Bytes(bytes[0] & 0xFF, bytes[1] & 0xFF, bytes[2] & 0xFF, bytes[3] & 0xFF);
        }
        if (bytes.length == 16) {
            return isBlockedIpv6Bytes(bytes);
        }
        return true;
    }

    private static boolean isBlockedIpv4Bytes(int b0, int b1, int b2, int b3) {
        // 0.0.0.0/8 (unspecified / "this" network)
        if (b0 == 0) return true;
        // 10.0.0.0/8 (RFC 1918 private)
        if (b0 == 10) return true;
        // 100.64.0.0/10 (Carrier-Grade NAT RFC 6598)
        if (b0 == 100 && (b1 & 0xC0) == 64) return true;
        // 127.0.0.0/8 (loopback)
        if (b0 == 127) return true;
        // 169.254.0.0/16 (link-local & AWS/GCP/Azure cloud metadata 169.254.169.254)
        if (b0 == 169 && b1 == 254) return true;
        // 172.16.0.0/12 (RFC 1918 private)
        if (b0 == 172 && (b1 & 0xF0) == 16) return true;
        // 192.0.0.0/24 (IETF protocol assignments) & 192.0.2.0/24 (TEST-NET-1)
        if (b0 == 192 && b1 == 0 && (b2 == 0 || b2 == 2)) return true;
        // 192.168.0.0/16 (RFC 1918 private)
        if (b0 == 192 && b1 == 168) return true;
        // 198.18.0.0/15 (benchmarking)
        if (b0 == 198 && (b1 == 18 || b1 == 19)) return true;
        // 198.51.100.0/24 (TEST-NET-2) & 203.0.113.0/24 (TEST-NET-3)
        if (b0 == 198 && b1 == 51 && b2 == 100) return true;
        if (b0 == 203 && b1 == 0 && b2 == 113) return true;
        // 224.0.0.0/4 (multicast) and 240.0.0.0/4 (reserved / broadcast 255.255.255.255)
        return b0 >= 224;
    }

    private static boolean isBlockedIpv6Bytes(byte[] b) {
        int b0 = b[0] & 0xFF;
        int b1 = b[1] & 0xFF;

        // Unspecified (::) and Loopback (::1)
        boolean first15Zero = true;
        for (int i = 0; i < 15; i++) {
            if (b[i] != 0) {
                first15Zero = false;
                break;
            }
        }
        if (first15Zero && (b[15] == 0 || b[15] == 1)) {
            return true;
        }
        // Link-local fe80::/10
        if (b0 == 0xFE && (b1 & 0xC0) == 0x80) return true;
        // Site-local fec0::/10 (deprecated)
        if (b0 == 0xFE && (b1 & 0xC0) == 0xC0) return true;
        // Unique Local Addresses (ULA) fc00::/7
        if ((b0 & 0xFE) == 0xFC) return true;
        // Multicast ff00::/8
        if (b0 == 0xFF) return true;

        // IPv4-mapped ::ffff:0:0/96 or IPv4-compatible ::/96
        boolean first10Zero = true;
        for (int i = 0; i < 10; i++) {
            if (b[i] != 0) {
                first10Zero = false;
                break;
            }
        }
        if (first10Zero) {
            boolean mapped = (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF;
            boolean compat = b[10] == 0 && b[11] == 0;
            if (mapped || compat) {
                return isBlockedIpv4Bytes(b[12] & 0xFF, b[13] & 0xFF, b[14] & 0xFF, b[15] & 0xFF);
            }
        }

        // NAT64 well-known prefix 64:ff9b::/96
        if (b0 == 0x00 && b1 == 0x64 && (b[2] & 0xFF) == 0xFF && (b[3] & 0xFF) == 0x9B) {
            boolean midZero = true;
            for (int i = 4; i < 12; i++) {
                if (b[i] != 0) {
                    midZero = false;
                    break;
                }
            }
            if (midZero) {
                return isBlockedIpv4Bytes(b[12] & 0xFF, b[13] & 0xFF, b[14] & 0xFF, b[15] & 0xFF);
            }
        }

        // 6to4 2002::/16 (embedded IPv4 at bytes 2..5)
        if (b0 == 0x20 && b1 == 0x02) {
            return isBlockedIpv4Bytes(b[2] & 0xFF, b[3] & 0xFF, b[4] & 0xFF, b[5] & 0xFF);
        }

        return false;
    }

    private static String normalizeHost(URI uri) {
        if (uri == null) {
            return null;
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return null;
        }
        String h = host.trim().toLowerCase(Locale.ROOT);
        if (h.startsWith("[") && h.endsWith("]") && h.length() > 2) {
            h = h.substring(1, h.length() - 1);
        }
        while (h.endsWith(".")) {
            h = h.substring(0, h.length() - 1);
        }
        return h.isEmpty() ? null : h;
    }

    private static boolean isBlockedHostName(String normalizedHost) {
        if (normalizedHost == null || normalizedHost.isEmpty()) {
            return true;
        }
        if (BLOCKED_HOSTNAMES.contains(normalizedHost)) {
            return true;
        }
        return normalizedHost.endsWith(".localhost")
                || normalizedHost.endsWith(".local")
                || normalizedHost.endsWith(".internal")
                || normalizedHost.endsWith(".arpa");
    }

    /**
     * Validates an outbound HTTP/HTTPS URI before opening any network connection:
     * enforces scheme, rejects userinfo and non-standard ports, blocks local/metadata hostnames,
     * and resolves all DNS records via {@link InetAddress#getAllByName(String)} to reject any
     * loopback, private, link-local, or cloud-metadata IP.
     */
    public static boolean isSafeOutboundUri(URI uri) {
        if (!isAllowedScheme(uri)) {
            return false;
        }
        if (uri.getRawUserInfo() != null) {
            return false;
        }
        int port = uri.getPort();
        if (port != -1 && port != 80 && port != 443) {
            return false;
        }
        String host = normalizeHost(uri);
        if (isBlockedHostName(host)) {
            return false;
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses == null || addresses.length == 0) {
                return false;
            }
            for (InetAddress addr : addresses) {
                if (isBlockedAddress(addr)) {
                    return false;
                }
            }
            return true;
        } catch (UnknownHostException | SecurityException e) {
            return false;
        }
    }

    /**
     * Validates an HTTP redirect {@code Location} header against {@code currentUri}:
     * forbids non-HTTP/HTTPS schemes ({@code file://}, {@code jar://}, {@code gopher://}, etc.),
     * blocks HTTPS-&gt;HTTP downgrades, and verifies target host &amp; DNS {@link InetAddress} safety.
     */
    public static URI validateRedirectTarget(URI currentUri, String locationHeader) {
        if (currentUri == null || locationHeader == null || locationHeader.isBlank()) {
            return null;
        }
        String trimmed = locationHeader.trim();
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c <= 0x1F || c == 0x7F) {
                return null;
            }
        }
        URI resolved;
        try {
            URI raw = URI.create(trimmed);
            resolved = raw.isAbsolute() ? raw : currentUri.resolve(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (!isAllowedScheme(resolved)) {
            return null;
        }
        // Prevent HTTPS -> HTTP downgrade on redirects
        if ("https".equalsIgnoreCase(currentUri.getScheme()) && !"https".equalsIgnoreCase(resolved.getScheme())) {
            return null;
        }
        if (!isSafeOutboundUri(resolved)) {
            return null;
        }
        return resolved;
    }

    /**
     * Validates a final skin or cape texture URL strictly against the trusted domains whitelist
     * ({@code textures.minecraft.net}, {@code ely.by}, {@code tlauncher.org},
     * {@code littleskin.cn}, {@code minotar.net}).
     */
    public static boolean isTrustedTextureUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return false;
        }
        String trimmed = rawUrl.trim();
        if (trimmed.length() > 2048) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c <= 0x1F || c == 0x7F || Character.isWhitespace(c)) {
                return false;
            }
        }
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (!isAllowedScheme(uri) || uri.getRawUserInfo() != null) {
            return false;
        }
        int port = uri.getPort();
        if (port != -1 && port != 80 && port != 443) {
            return false;
        }
        String host = normalizeHost(uri);
        if (isBlockedHostName(host)) {
            return false;
        }
        for (String trusted : TRUSTED_TEXTURE_DOMAINS) {
            if (host.equals(trusted) || host.endsWith("." + trusted)) {
                return true;
            }
        }
        return false;
    }

    // --- HTTP helpers (strict 3000 ms timeout + SSRF-safe manual redirects) ---

    private static HttpResponse<InputStream> sendWithSafeRedirects(
            URI initialUri,
            String method,
            String acceptHeader,
            String jsonBody
    ) throws IOException, InterruptedException {
        URI currentUri = initialUri;
        String currentMethod = method;
        String currentBody = jsonBody;

        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!isSafeOutboundUri(currentUri)) {
                HeyNightLib.LOGGER.warn("SkinResolver blocked unsafe outbound URI: {}", currentUri);
                return null;
            }

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(currentUri)
                    .timeout(REQUEST_TIMEOUT)
                    .header("User-Agent", USER_AGENT);
            if (acceptHeader != null) {
                reqBuilder.header("Accept", acceptHeader);
            }
            if ("POST".equals(currentMethod) && currentBody != null) {
                reqBuilder.header("Content-Type", "application/json; charset=UTF-8")
                        .POST(HttpRequest.BodyPublishers.ofString(currentBody, StandardCharsets.UTF_8));
            } else {
                reqBuilder.GET();
            }

            HttpResponse<InputStream> response = HTTP_CLIENT.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                closeQuietly(response.body());
                if (hop == MAX_REDIRECTS) {
                    return null;
                }
                String location = response.headers().firstValue("Location").orElse(null);
                URI nextUri = validateRedirectTarget(currentUri, location);
                if (nextUri == null) {
                    HeyNightLib.LOGGER.warn("SkinResolver blocked unsafe redirect from {} to '{}'", currentUri, location);
                    return null;
                }
                if (status == 301 || status == 302 || status == 303) {
                    currentMethod = "GET";
                    currentBody = null;
                }
                currentUri = nextUri;
                continue;
            }
            return response;
        }
        return null;
    }

    private static void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static String httpGetString(String url) {
        try {
            HttpResponse<InputStream> response = sendWithSafeRedirects(URI.create(url), "GET", "application/json", null);
            if (response == null) {
                return null;
            }
            try (InputStream in = response.body()) {
                if (response.statusCode() != 200 || in == null) {
                    return null;
                }
                byte[] bytes = readBounded(in, MAX_JSON_BYTES);
                if (bytes == null || bytes.length == 0) {
                    return null;
                }
                String body = new String(bytes, StandardCharsets.UTF_8);
                return body.isBlank() ? null : body;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            HeyNightLib.LOGGER.debug("SkinResolver GET {} failed: {}", url, e.getMessage());
            return null;
        }
    }

    private static String httpPostJsonString(String url, String jsonBody) {
        try {
            HttpResponse<InputStream> response = sendWithSafeRedirects(URI.create(url), "POST", "application/json", jsonBody);
            if (response == null) {
                return null;
            }
            try (InputStream in = response.body()) {
                if (response.statusCode() != 200 || in == null) {
                    return null;
                }
                byte[] bytes = readBounded(in, MAX_JSON_BYTES);
                if (bytes == null || bytes.length == 0) {
                    return null;
                }
                String body = new String(bytes, StandardCharsets.UTF_8);
                return body.isBlank() ? null : body;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            HeyNightLib.LOGGER.debug("SkinResolver POST {} failed: {}", url, e.getMessage());
            return null;
        }
    }

    private static boolean httpCheckValidImage(String url) {
        try {
            HttpResponse<InputStream> response = sendWithSafeRedirects(URI.create(url), "GET", null, null);
            if (response == null) {
                return false;
            }
            try (InputStream in = response.body()) {
                if (response.statusCode() != 200 || in == null) {
                    return false;
                }
                byte[] bytes = readBounded(in, MAX_IMAGE_BYTES);
                if (bytes == null || bytes.length < 8) {
                    return false;
                }
                // PNG magic header: 89 50 4E 47 0D 0A 1A 0A
                boolean isPng = (bytes[0] & 0xFF) == 0x89
                        && bytes[1] == 0x50
                        && bytes[2] == 0x4E
                        && bytes[3] == 0x47;
                if (isPng) {
                    return true;
                }
                String contentType = response.headers().firstValue("Content-Type").orElse("");
                return contentType.toLowerCase(Locale.ROOT).startsWith("image/");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            HeyNightLib.LOGGER.debug("SkinResolver image check {} failed: {}", url, e.getMessage());
            return false;
        }
    }

    private static byte[] readBounded(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(4096, maxBytes));
        byte[] buf = new byte[4096];
        int total = 0;
        int read;
        while ((read = in.read(buf)) != -1) {
            total += read;
            if (total > maxBytes) {
                return null;
            }
            out.write(buf, 0, read);
        }
        return out.toByteArray();
    }

    // --- Cache & Utility helpers ---

    private static CacheEntry getValidCacheEntry(String key) {
        CacheEntry entry = CACHE.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.isExpired(System.currentTimeMillis())) {
            CACHE.remove(key, entry);
            return null;
        }
        return entry;
    }

    private static void putCache(String key, ResolvedSkin skin) {
        if (key == null || key.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        long ttl = skin != null ? POSITIVE_CACHE_TTL_MS : NEGATIVE_CACHE_TTL_MS;
        CACHE.put(key, new CacheEntry(skin, now + ttl));
        if (CACHE.size() > MAX_CACHE_ENTRIES) {
            evictExpired(now);
        }
    }

    private static void evictExpired(long now) {
        CACHE.entrySet().removeIf(e -> e.getValue().isExpired(now));
        if (CACHE.size() > MAX_CACHE_ENTRIES) {
            int toRemove = CACHE.size() - (MAX_CACHE_ENTRIES * 3 / 4);
            for (Map.Entry<String, CacheEntry> entry : CACHE.entrySet()) {
                if (toRemove <= 0) {
                    break;
                }
                if (CACHE.remove(entry.getKey(), entry.getValue())) {
                    toRemove--;
                }
            }
        }
    }

    private static MinecraftServer resolveServer(ServerPlayer player) {
        if (player == null) {
            return null;
        }
        var level = player.level();
        return level != null ? level.getServer() : null;
    }

    private static boolean isAlexFallback(String playerName) {
        if (playerName == null || playerName.isBlank()) {
            return ThreadLocalRandom.current().nextBoolean();
        }
        return (normalizeKey(playerName).hashCode() & 1) != 0;
    }

    private static UUID fallbackUuidForName(String playerName) {
        return isAlexFallback(playerName) ? ALEX_FALLBACK_UUID : STEVE_FALLBACK_UUID;
    }

    private static String normalizeKey(String playerName) {
        return playerName == null ? "" : playerName.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean isQuerySafeName(String name) {
        if (name == null || name.isEmpty() || name.length() > 32 || name.contains("..")) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '_'
                    || c == '-'
                    || c == '.';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }

    private static String sanitizeProfileName(String raw, boolean alex) {
        if (raw == null || raw.isBlank()) {
            return alex ? "Alex" : "Steve";
        }
        StringBuilder sb = new StringBuilder(16);
        for (int i = 0; i < raw.length() && sb.length() < 16; i++) {
            char c = raw.charAt(i);
            if (c > 32 && c < 127) {
                sb.append(c);
            }
        }
        return sb.isEmpty() ? (alex ? "Alex" : "Steve") : sb.toString();
    }

    private static String urlEncodeSegment(String raw) {
        return URLEncoder.encode(raw, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static JsonObject parseObject(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            JsonElement elem = JsonParser.parseString(raw);
            return elem != null && elem.isJsonObject() ? elem.getAsJsonObject() : null;
        } catch (JsonParseException | IllegalStateException e) {
            return null;
        }
    }

    private static JsonArray parseArray(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            JsonElement elem = JsonParser.parseString(raw);
            return elem != null && elem.isJsonArray() ? elem.getAsJsonArray() : null;
        } catch (JsonParseException | IllegalStateException e) {
            return null;
        }
    }

    private static String getString(JsonObject obj, String key) {
        if (obj == null || !obj.has(key)) {
            return null;
        }
        JsonElement elem = obj.get(key);
        if (elem == null || !elem.isJsonPrimitive()) {
            return null;
        }
        String val = elem.getAsString();
        return val != null && !val.isBlank() ? val : null;
    }

    private static String firstValidHttpUrl(String... candidates) {
        for (String url : candidates) {
            if (url != null) {
                String trimmed = url.trim();
                if (trimmed.startsWith("//")) {
                    trimmed = "https:" + trimmed;
                }
                if (isTrustedTextureUrl(trimmed)) {
                    return trimmed;
                }
            }
        }
        return null;
    }

    static UUID parseUuidFlexible(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim();
        try {
            if (s.length() == 36) {
                return UUID.fromString(s);
            }
            if (s.length() == 32) {
                String dashed = s.substring(0, 8) + "-"
                        + s.substring(8, 12) + "-"
                        + s.substring(12, 16) + "-"
                        + s.substring(16, 20) + "-"
                        + s.substring(20, 32);
                return UUID.fromString(dashed);
            }
        } catch (IllegalArgumentException ignored) {
        }
        return null;
    }

    private static ThreadFactory daemonThreadFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger(1);
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
    }
}
