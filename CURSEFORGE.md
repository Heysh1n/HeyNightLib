# HeyNightLib

Shared multi-loader core library (`heynightlib`) for Architectury-based Minecraft mods on Fabric and NeoForge (`1.21.1` – `26.3`, Java `21` / `25`, Client & Server).

---

<p><img src="https://i.imgur.com/a95OeMy.png" alt="About"></p>

**HeyNightLib** provides shared configuration handling, rich text parsing, asynchronous skin resolution, anvil enchantment conflict analysis, and permission bridges across Fabric and NeoForge.

---

<p><img src="https://i.imgur.com/hUmgCjE.png" alt="Features"></p>

| Module | Package | Description |
| :--- | :--- | :--- |
| `PathSecurity` | `com.hs1n.heynightlib.util` | Path containment and filename validation for safe config and profile I/O. |
| `SkinResolver` | `com.hs1n.heynightlib.util` | Non-blocking skin resolver with caching, SSRF protection, and a configurable domain whitelist. |
| `SimpleJsonConfig<T>` | `com.hs1n.heynightlib.config` | Gson-backed JSON configuration loader (`config/<name>.json`) with atomic writes. |
| `TextFormatter` | `com.hs1n.heynightlib.util` | Server-safe parser converting MiniMessage tags and legacy color codes into `MutableComponent`. |
| `AnvilGuard` | `com.hs1n.heynightlib.util` | Pre-merge anvil enchantment analyzer detecting incompatible groups, overwrites, and level downgrades. |
| `PermissionService` | `com.hs1n.heynightlib.permission` | Unified permission bridge for LuckPerms, Fabric Permissions API, NeoForge `PermissionAPI`, and vanilla OP fallback. |
| `HudDrawHelper` | `com.hs1n.heynightlib.client` | Cross-version client HUD rendering utilities. |

---

<p><img src="https://i.imgur.com/O3GSUy9.png" alt="Dependencies"></p>

- **Architectury API** (`>= 13.0.0`) — [CurseForge](https://www.curseforge.com/minecraft/mc-mods/architectury-api) (Required)
- **Fabric API** — [CurseForge](https://www.curseforge.com/minecraft/mc-mods/fabric-api) (Required on Fabric)
- **LuckPerms** — [CurseForge](https://www.curseforge.com/minecraft/mc-mods/luckperms) (Optional)

### Gradle Setup

```groovy
repositories {
    maven {
        name = "CurseMaven"
        url = "[https://cursemaven.com](https://cursemaven.com)"
        content {
            includeGroup "curse.maven"
        }
    }
    maven {
        name = "Architectury"
        url = "[https://maven.architectury.dev/](https://maven.architectury.dev/)"
    }
}
```

---

### Powered by HeyNightLib

<p>
  <a href="https://www.curseforge.com/minecraft/mc-mods/rhythmcraft"><img src="https://i.imgur.com/xmfhjCQ.png" alt="RhythmCraft" width="128" height="128"></a>
  <a href="https://www.curseforge.com/minecraft/mc-mods/staffcore"><img src="https://i.imgur.com/FoGYdpr.png" alt="StaffCore" width="128" height="128"></a>
  <a href="https://www.curseforge.com/minecraft/mc-mods/kernel-protect"><img src="https://i.imgur.com/ont5wwb.png" alt="Kernel Protect" width="128" height="128"></a>
</p>