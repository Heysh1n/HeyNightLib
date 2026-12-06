# HeyNightLib

Shared multi-loader library (`heynightlib`) for Architectury-based Minecraft mods on Fabric and NeoForge.

- **Minecraft**: `1.21.1` – `26.3`
- **Loaders**: Fabric, NeoForge (Architectury)
- **Java**: `21` (`1.21.x`) / `25` (`26.x`)
- **Environment**: Client & Server
- **License**: MIT

---

<p><img src="https://raw.githubusercontent.com/Heysh1n/heynight-mods/main/docs/banners/about.png" alt="About" width="260"></p>

HeyNightLib provides version-independent utility, security, configuration, text formatting, skin resolution, and permission primitives shared across `heynight-mods` modules. Version-specific Minecraft and Authlib differences are isolated in per-version source sets (`mc_1_21_1`, `mc_1_21_11`, `mc_26`).

---

<p><img src="https://raw.githubusercontent.com/Heysh1n/heynight-mods/main/docs/banners/features.png" alt="Features" width="260"></p>

### Public API Modules

| Module | Package | Side | Description |
| :--- | :--- | :--- | :--- |
| `PathSecurity` | `com.hs1n.heynightlib.util` | Server | Canonical path containment (`assertWithinDirectory`, `resolveSafeChild`, `resolveSafeSiblingTemp`) and strict filename validation (`^[a-zA-Z0-9_-]{1,64}$`) preventing Path Traversal and symlink escapes. |
| `SkinResolver` | `com.hs1n.heynightlib.util` | Server | Asynchronous player skin and skull resolver with 24h positive / 30m negative cache, 6-source lookup cascade (online player, Mojang, Ely.by, TLauncher, LittleSkin, Minotar), `resolveFromCustomSourceAsync`, SSRF/DNS private-IP & metadata blocking, trusted texture domain whitelist, and Steve/Alex fallbacks. |
| `SimpleJsonConfig<T>` | `com.hs1n.heynightlib.config` | Common | Gson-backed JSON configuration container (`config/<name>.json`) with atomic writes, `PathSecurity` validation, `get()`, `load()`, `reload()`, and `save()`. |
| `TextFormatter` | `com.hs1n.heynightlib.util` | Common | Server-safe rich text parser converting MiniMessage-style tags (`<red>`, `<#RRGGBB>`, `<gradient:#HEX1:#HEX2>`, `<bold>`, `<!italic>`) and legacy `&` / `&#RRGGBB` codes into `MutableComponent` trees with nesting depth limits. |
| `EnchantmentMergeAnalyzer` / `AnvilGuard` | `com.hs1n.heynightlib.util` | Common | Pre-merge anvil enchantment analyzer detecting mutually exclusive groups, incompatible item transfers, overwrites, and level downgrades, with localized (`en_us`, `ru_ru`, `tr_tr`) banner and tooltip warnings. |
| `PermissionService` | `com.hs1n.heynightlib.permission` | Server | Multi-backend permission and role bridge (`registerRoleScheme`, `resolveRank`, `syncExclusiveRole`, `hasPermission`, `getPrefix`) supporting LuckPerms reflection hooks, Fabric Permissions API v0, NeoForge `PermissionAPI`, JSON fallback (`config/heynightlib_permissions.json`), and vanilla OP levels. |
| `HudDrawHelper` | `com.hs1n.heynightlib.client` | Client | Cross-version HUD drawing utilities (`drawTexture`, `drawTextureTinted`, `drawProgressBar`, `drawPanel`, `fillCircle`, `drawCircleOutline`). |
| `EnvHelper` / `ModCompat` | `com.hs1n.heynightlib.util` | Common | Environment side checks and `@ExpectPlatform` mod presence detection. |

---

<p><img src="https://raw.githubusercontent.com/Heysh1n/heynight-mods/main/docs/banners/dependencies.png" alt="Dependencies" width="260"></p>

### Required Dependencies

- **Architectury API** (`>= 13.0.0`): [GitHub](https://github.com/architectury/architectury-api)
- **Fabric API** (Fabric only): [GitHub](https://github.com/FabricMC/fabric)

### Gradle Installation

Add repositories in `build.gradle`:

```groovy
repositories {
    maven {
        name = "Modrinth"
        url = "https://api.modrinth.com/maven"
        content {
            includeGroup "maven.modrinth"
        }
    }
    maven {
        name = "Architectury"
        url = "https://maven.architectury.dev/"
    }
}
```

#### Fabric (`build.gradle`)

```groovy
dependencies {
    modImplementation "maven.modrinth:heynightlib:${project.heynightlib_version}-fabric"
    modImplementation "dev.architectury:architectury-fabric:${project.architectury_version}"
}
```

#### NeoForge (`build.gradle`)

```groovy
dependencies {
    implementation "maven.modrinth:heynightlib:${project.heynightlib_version}-neoforge"
    implementation "dev.architectury:architectury-neoforge:${project.architectury_version}"
}
```

*(For unmapped MC `26.x` Loom builds using `dev.architectury.loom-no-remap`, use `implementation` on both loaders.)*

---

<p><img src="https://raw.githubusercontent.com/Heysh1n/heynight-mods/main/docs/banners/architecture.png" alt="Architecture" width="260"></p>

```text
shared/heynight-lib/
├── common/src/
│   ├── main/java/com/hs1n/heynightlib/
│   │   ├── config/SimpleJsonConfig.java
│   │   ├── permission/{LuckPermsBridge, PermissionService, PermissionsConfig, PlatformPermissionBridge, RoleChangeListener}.java
│   │   └── util/{AnvilGuard, EnchantmentMergeAnalyzer, EnvHelper, ModCompat, PathSecurity, SkinResolver, TextFormatter}.java
│   ├── mc_1_21_1/java/com/hs1n/heynightlib/{client/HudDrawHelper, permission/VanillaPermissionCompat, util/SkinProfileCompat}.java
│   ├── mc_1_21_11/java/com/hs1n/heynightlib/{client/HudDrawHelper, permission/VanillaPermissionCompat, util/SkinProfileCompat}.java
│   └── mc_26/java/com/hs1n/heynightlib/{client/HudDrawHelper, permission/VanillaPermissionCompat, util/SkinProfileCompat}.java
├── fabric/
└── neoforge/
```

---

### Powered by HeyNightLib

<p>
  <a href="https://github.com/Heysh1n/RhythmCraft"><img src="https://raw.githubusercontent.com/Heysh1n/heynight-mods/main/docs/icons/RhythmCraft.png" alt="RhythmCraft" width="64" height="64"></a>
  <a href="https://github.com/Heysh1n/StaffCore"><img src="https://raw.githubusercontent.com/Heysh1n/heynight-mods/main/docs/icons/StaffCore.png" alt="StaffCore" width="64" height="64"></a>
</p>

- [RhythmCraft](https://github.com/Heysh1n/RhythmCraft) — Server-authoritative rhythm minigames integrated into vanilla mechanics.
- [StaffCore](https://github.com/Heysh1n/StaffCore) — Server-side moderation suite, PIN gate, Demorgan dimension, MobDisguise, and chest GUIs.
