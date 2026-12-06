# HeyNightLib

Shared multi-loader library (`heynightlib`) for Architectury-based Minecraft mods on Fabric and NeoForge (`1.21.1` – `26.3`, Java `21` / `25`, Client & Server).

---

<p><img src="https://raw.githubusercontent.com/Heysh1n/heynight-mods/main/docs/banners/about.png" alt="About" width="260"></p>

HeyNightLib provides shared security, configuration, rich text, asynchronous skin resolution, anvil conflict analysis, and permission APIs across Fabric and NeoForge. Cross-version Minecraft and Authlib differences are abstracted behind dedicated compatibility layers (`mc_1_21_1`, `mc_1_21_11`, `mc_26`).

---

<p><img src="https://raw.githubusercontent.com/Heysh1n/heynight-mods/main/docs/banners/features.png" alt="Features" width="260"></p>

### Public API Modules

| Module | Package | Description |
| :--- | :--- | :--- |
| `PathSecurity` | `com.hs1n.heynightlib.util` | Canonical path containment (`assertWithinDirectory`, `resolveSafeChild`, `resolveSafeSiblingTemp`) and strict filename sanitization (`^[a-zA-Z0-9_-]{1,64}$`). |
| `SkinResolver` | `com.hs1n.heynightlib.util` | Non-blocking 6-source skin resolver with 24h/30m cache, custom trusted source support (`resolveFromCustomSourceAsync`), SSRF/DNS private-IP & metadata blocking, domain whitelist (`textures.minecraft.net`, `ely.by`, `tlauncher.org`, `littleskin.cn`, `minotar.net`), and Steve/Alex fallbacks. |
| `SimpleJsonConfig<T>` | `com.hs1n.heynightlib.config` | Gson-backed JSON configuration holder (`config/<name>.json`) with atomic writes and `PathSecurity` checks. |
| `TextFormatter` | `com.hs1n.heynightlib.util` | Server-safe parser converting MiniMessage tags (`<red>`, `<#RRGGBB>`, `<gradient:#HEX1:#HEX2>`) and legacy `&` / `&#RRGGBB` codes into `MutableComponent`. |
| `EnchantmentMergeAnalyzer` / `AnvilGuard` | `com.hs1n.heynightlib.util` | Pre-merge anvil enchantment analyzer detecting mutually exclusive groups, incompatible transfers, overwrites, and level downgrades with localized (`en_us`, `ru_ru`, `tr_tr`) UI and tooltip warnings. |
| `PermissionService` | `com.hs1n.heynightlib.permission` | Role scheme and permission bridge for LuckPerms, Fabric Permissions API v0, NeoForge `PermissionAPI`, JSON config, and vanilla OP fallback. |
| `HudDrawHelper` | `com.hs1n.heynightlib.client` | Cross-version client HUD rendering primitives. |

---

<p><img src="https://raw.githubusercontent.com/Heysh1n/heynight-mods/main/docs/banners/dependencies.png" alt="Dependencies" width="260"></p>

- **Architectury API** (`>= 13.0.0`): [CurseForge](https://www.curseforge.com/minecraft/mc-mods/architectury-api)
- **Fabric API** (Fabric only): [CurseForge](https://www.curseforge.com/minecraft/mc-mods/fabric-api)
- **LuckPerms** (Optional, soft reflection): [CurseForge](https://www.curseforge.com/minecraft/mc-mods/luckperms)

### Gradle Installation

```groovy
repositories {
    maven {
        name = "CurseMaven"
        url = "https://cursemaven.com"
        content {
            includeGroup "curse.maven"
        }
    }
    maven {
        name = "Architectury"
        url = "https://maven.architectury.dev/"
    }
}
```

#### Fabric

```groovy
dependencies {
    modImplementation "curse.maven:heynightlib-${project.heynightlib_cf_project_id}:${project.heynightlib_fabric_file_id}"
    modImplementation "dev.architectury:architectury-fabric:${project.architectury_version}"
}
```

#### NeoForge

```groovy
dependencies {
    implementation "curse.maven:heynightlib-${project.heynightlib_cf_project_id}:${project.heynightlib_neoforge_file_id}"
    implementation "dev.architectury:architectury-neoforge:${project.architectury_version}"
}
```

---

### Powered by HeyNightLib

<p>
  <a href="https://www.curseforge.com/minecraft/mc-mods/rhythmcraft"><img src="https://raw.githubusercontent.com/Heysh1n/heynight-mods/main/docs/icons/RhythmCraft.png" alt="RhythmCraft" width="64" height="64"></a>
  <a href="https://www.curseforge.com/minecraft/mc-mods/staffcore"><img src="https://raw.githubusercontent.com/Heysh1n/heynight-mods/main/docs/icons/StaffCore.png" alt="StaffCore" width="64" height="64"></a>
</p>

- [RhythmCraft](https://www.curseforge.com/minecraft/mc-mods/rhythmcraft) — Server-authoritative rhythm minigames integrated into vanilla mechanics.
- [StaffCore](https://www.curseforge.com/minecraft/mc-mods/staffcore) — Server-side moderation suite, PIN gate, Demorgan dimension, MobDisguise, and chest GUIs.
