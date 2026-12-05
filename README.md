<div align="center">

# HeyNightLib

[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1%20%E2%80%93%2026.3-62B47A?style=flat-square&logo=minecraft&logoColor=white)](https://www.minecraft.net/)
[![Loaders](https://img.shields.io/badge/Loaders-Fabric%20%7C%20NeoForge-5B7FFF?style=flat-square)](https://architectury.dev/)
[![Version](https://img.shields.io/badge/Version-1.0.0-F59E0B?style=flat-square)]()
[![Side](https://img.shields.io/badge/Side-Client%20%26%20Server-8B5CF6?style=flat-square)]()
[![License](https://img.shields.io/badge/License-MIT-10B981?style=flat-square)](https://opensource.org/licenses/MIT)

*Shared cross-loader foundation library for the heynight-mods ecosystem.*

</div>

---

## Overview

- **Multi-loader Architectury core** (`heynightlib`) shared across Fabric and NeoForge builds for Minecraft `1.21.1 – 26.3`.
- **Zero-dependency JSON configuration** via `SimpleJsonConfig<T>` backed by Gson with automatic file creation, reload, and pretty-printing.
- **Three-tier permission service** (`PermissionService`) with optional reflection-based **LuckPerms** integration, local JSON group/node wildcards, and version-safe vanilla OP fallbacks.
- **Server-safe rich text formatting** (`TextFormatter`) parsing MiniMessage-style tags, RGB hex colors, multi-stop gradients, and legacy `&` codes into vanilla `MutableComponent` trees.
- **Cross-version compatibility layers** (`mc_1_21_1`, `mc_1_21_11`, `mc_26`) abstracting vanilla permission checks and client HUD rendering helpers.
- **Environment & mod presence utilities** (`EnvHelper`, `ModCompat`) cleanly separating client and dedicated-server execution paths.

---

## Modules & APIs

| Class | Package | Side | Description |
| :--- | :--- | :--- | :--- |
| `HeyNightLib` | `com.hs1n.heynightlib` | Common | Main mod entry point (`MOD_ID = "heynightlib"`). Initializes `PermissionService` automatically on dedicated servers. |
| `SimpleJsonConfig<T>` | `com.hs1n.heynightlib.config` | Common | Generic Gson config holder reading/writing `config/<fileName>.json` with `get()`, `load()`, `reload()`, and `save()`. |
| `PermissionService` | `com.hs1n.heynightlib.permission` | Server | Resolves permissions via LuckPerms (reflection) -> JSON group nodes (`*`, `prefix.*`, `-negation`) -> `VanillaPermissionCompat` OP level fallback. Provides `hasPermission(...)` and `isStaff(...)`. |
| `PermissionsConfig` | `com.hs1n.heynightlib.permission` | Server | Schema for `config/heynightlib_permissions.json` (`useLuckPerms`, `groups`, `players` mapped by UUID or username). Ships default `admin`, `moderator`, and `helper` groups. |
| `LuckPermsBridge` | `com.hs1n.heynightlib.permission` | Server | Reflection-based optional bridge to `net.luckperms.api.LuckPermsProvider` with no hard compile/runtime dependency. |
| `VanillaPermissionCompat` | `com.hs1n.heynightlib.permission` | Server | Versioned (`mc_1_21_1`, `mc_1_21_11`, `mc_26`) OP-level check compatibility wrapper. |
| `TextFormatter` | `com.hs1n.heynightlib.util` | Common | Parses `<red>`, `<#RRGGBB>`, `<color:#RRGGBB>`, `<bold>`, `<italic>`, `<!italic>`, `<underlined>`, `<strikethrough>`, `<obfuscated>`, `<gradient:#HEX1:#HEX2>...</gradient>`, `<reset>`, and `&a` / `&#RRGGBB` into `MutableComponent`. |
| `EnvHelper` | `com.hs1n.heynightlib.util` | Common | Platform environment helpers: `isDedicatedServer()`, `isClient()`, `runOnClient(Runnable)`, and `runOnDedicatedServer(Runnable)`. |
| `ModCompat` | `com.hs1n.heynightlib.util` | Common | `@ExpectPlatform` mod presence checker (`isModLoaded(modId)`, `ifLoaded(modId, Runnable)`) implemented via `FabricLoader` and NeoForge `ModList`. |
| `HudDrawHelper` | `com.hs1n.heynightlib.client` | Client | Versioned HUD rendering helpers (`drawTexture`, `drawTextureTinted`, `drawProgressBar`, `drawTexturedProgressBar`, `drawPanel`, `fillCircle`, `drawCircleOutline`, `withAlpha`). |

### Supported TextFormatter Syntax

| Syntax | Example | Effect |
| :--- | :--- | :--- |
| Named color tags | `<red>Alert</red>`, `<gold>Notice` | Applies vanilla RGB color with nested color-stack restoration |
| Hex color tags | `<#FF8A80>Text`, `<color:#00E5FF>Text`, `&#C62828Text` | Applies exact 24-bit RGB `TextColor` |
| Multi-stop gradients | `<gradient:#C62828:#FF8A80><bold>Title</bold></gradient>` | Per-character RGB interpolation preserving inner decorations |
| Decorations & negation | `<bold>`, `<italic>`, `<!italic>`, `<underlined>`, `<strikethrough>`, `<obfuscated>` | Toggles formatting attributes; `parseNoItalic(...)` disables italic by default |
| Legacy `&` codes | `&a`, `&l`, `&o`, `&r` | Standard Minecraft legacy color and style codes |

---

## Installation & Build

### Requirements

- **Java**: `21+` (Minecraft `1.21.x`) / `25` (Minecraft `26.x`)
- **Dependencies**: Architectury API (`>= 13.0.0`), Fabric API (on Fabric)
- **Optional**: LuckPerms (auto-detected via reflection for permission lookups)

### Building from Source

```bash
# Build all modules for Minecraft 26.2 (default profile)
./gradlew build -Pmc=26.2

# Build for another version profile (1.21.1, 1.21.11, 26.2, 26.3)
./gradlew :shared:heynight-lib:build -Pmc=1.21.1
```

Compiled release JARs are copied automatically to `releases/heynightlib/`.

### Configuration Paths

```text
config/
└── heynightlib_permissions.json   # Auto-created on dedicated servers (LuckPerms toggle, groups, player assignments)
```

---

## Architecture

```text
shared/heynight-lib/
├── gradle.properties
├── common/
│   ├── build.gradle
│   └── src/
│       ├── main/java/com/hs1n/heynightlib/
│       │   ├── HeyNightLib.java
│       │   ├── config/
│       │   │   └── SimpleJsonConfig.java
│       │   ├── permission/
│       │   │   ├── LuckPermsBridge.java
│       │   │   ├── PermissionService.java
│       │   │   └── PermissionsConfig.java
│       │   └── util/
│       │       ├── EnvHelper.java
│       │       ├── ModCompat.java
│       │       └── TextFormatter.java
│       ├── mc_1_21_1/java/com/hs1n/heynightlib/
│       │   ├── client/HudDrawHelper.java
│       │   └── permission/VanillaPermissionCompat.java
│       ├── mc_1_21_11/java/com/hs1n/heynightlib/
│       │   ├── client/HudDrawHelper.java
│       │   └── permission/VanillaPermissionCompat.java
│       └── mc_26/java/com/hs1n/heynightlib/
│           ├── client/HudDrawHelper.java
│           └── permission/VanillaPermissionCompat.java
├── fabric/
│   ├── build.gradle
│   └── src/main/
│       ├── java/com/hs1n/heynightlib/
│       │   ├── fabric/HeyNightLibFabric.java
│       │   └── util/fabric/ModCompatImpl.java
│       └── resources/fabric.mod.json
└── neoforge/
    ├── build.gradle
    └── src/main/
        ├── java/com/hs1n/heynightlib/
        │   ├── neoforge/HeyNightLibNeoForge.java
        │   └── util/neoforge/ModCompatImpl.java
        └── resources/META-INF/neoforge.mods.toml
```

---

## License

Licensed under the **MIT License**.
