<div align="center">
  <img style="border-radius: 20px;" src="https://i.imgur.com/PE97aWD.png" alt="HeyNightLib" width="128" />
  <h1>HeyNightLib</h1>
  <p>Shared multi-loader core library (<code>heynightlib</code>) for Architectury-based Minecraft mods on Fabric and NeoForge.</p>
  <p>
    <img src="https://img.shields.io/badge/Minecraft-1.21.1--26.3-blueviolet" alt="Minecraft" />
    <img src="https://img.shields.io/badge/Loaders-Fabric%20%7C%20NeoForge-ff4081" alt="Loaders" />
    <img src="https://img.shields.io/badge/Java-21%20%7C%2025-orange" alt="Java" />
    <img src="https://img.shields.io/badge/License-MIT-green" alt="License" />
  </p>
</div>

> **Note on Source & Builds:** This repository is a public release mirror and issue tracker for the module. The full multi-module Gradle workspace (`versions/*.properties`, root build scripts, and shared tooling) is maintained in a private monorepo, so standalone builds from this mirror are not supported. Pre-built release JARs are available under **Releases**.
---

<p><img src="https://i.imgur.com/a95OeMy.png" alt="About"></p>

**HeyNightLib** provides shared configuration handling, rich text parsing, asynchronous skin resolution, anvil enchantment conflict analysis, and permission bridges across Fabric and NeoForge. Cross-version Minecraft and Authlib differences are abstracted behind compatibility adapters (`mc_1_21_1`, `mc_1_21_11`, `mc_26`).

---

<p><img src="https://i.imgur.com/hUmgCjE.png" alt="Features"></p>

| Module | Package | Description |
| :--- | :--- | :--- |
| `PathSecurity` | `com.hs1n.heynightlib.util` | Canonical path containment and strict filename validation (`^[a-zA-Z0-9_-]{1,64}$`). |
| `SkinResolver` | `com.hs1n.heynightlib.util` | Non-blocking skin resolver with caching, SSRF/private-IP blocking, and domain whitelisting. |
| `SimpleJsonConfig<T>` | `com.hs1n.heynightlib.config` | Gson-backed JSON configuration loader (`config/<name>.json`) with atomic writes. |
| `TextFormatter` | `com.hs1n.heynightlib.util` | Server-safe parser converting MiniMessage tags and legacy `&` / `&#RRGGBB` codes into `MutableComponent`. |
| `EnchantmentMergeAnalyzer` / `AnvilGuard` | `com.hs1n.heynightlib.util` | Pre-merge anvil enchantment analyzer detecting incompatible groups, overwrites, and level downgrades. |
| `PermissionService` | `com.hs1n.heynightlib.permission` | Role scheme and permission bridge for LuckPerms, Fabric Permissions API, NeoForge `PermissionAPI`, and vanilla OP fallback. |
| `HudDrawHelper` | `com.hs1n.heynightlib.client` | Cross-version client HUD rendering primitives. |

---

<p><img src="https://i.imgur.com/O3GSUy9.png" alt="Dependencies"></p>

- **Architectury API** (`>= 13.0.0`) — Required
- **Fabric API** — Required on Fabric
- **LuckPerms** — Optional (soft reflection)

### Gradle Installation

```groovy
repositories {
    maven {
        name = "Modrinth"
        url = "[https://api.modrinth.com/maven](https://api.modrinth.com/maven)"
        content {
            includeGroup "maven.modrinth"
        }
    }
    maven {
        name = "Architectury"
        url = "[https://maven.architectury.dev/](https://maven.architectury.dev/)"
    }
}

dependencies {
    // Fabric
    modImplementation "maven.modrinth:heynightlib:${project.heynightlib_version}-fabric"
    modImplementation "dev.architectury:architectury-fabric:${project.architectury_version}"

    // NeoForge
    implementation "maven.modrinth:heynightlib:${project.heynightlib_version}-neoforge"
    implementation "dev.architectury:architectury-neoforge:${project.architectury_version}"
}
```
### Powered by "Hey Night Lib"

<div style="display: flex; gap: 3%">
<p>
  <a href="https://modrinth.com/mod/rhythmcraft"><img src="https://i.imgur.com/xmfhjCQ.png" alt="RhythmCraft" width="128" height="auto"></a>

<a href="https://modrinth.com/mod/staffcore"><img src="https://i.imgur.com/FoGYdpr.png" alt="StaffCore" width="128" height="128"></a>
</p>
</div>

- [RhythmCraft](https://github.com/Heysh1n/RhythmCraft) — Server-authoritative rhythm minigames integrated into vanilla mechanics.
- [NightStaff](https://github.com/Heysh1n/NightStaff) — Server-side moderation suite, PIN gate, Demorgan dimension, MobDisguise, and chest GUIs.
