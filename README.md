# Minecraft Troll Mode

Small Paper/Spigot plugin for playful server-side effects.

## Current features

- Each mob type can have configurable weighted variants.
- Variants can apply potion effects, equipment, enchantments, and drop chances.
- Only one variant can be selected for a spawned mob.
- Operators can reload config with `/trollmode reload`.
- Operators can inspect loaded rules with `/trollmode status`.

## Build

Requires JDK 21 or newer.

```bash
./gradlew build
```

The plugin jar is created at:

```text
build/libs/troll-mode-0.1.0.jar
```

Upload that jar to the server `plugins` folder and restart the server.

## Config

```yaml
mobs:
  CREEPER:
    enabled: true
    default:
      weight: 15
    variants:
      invisible:
        weight: 85
        effects:
          invisibility:
            type: INVISIBILITY
            duration-ticks: infinite
            amplifier: 0
            ambient: true
            particles: false
            icon: false
```

Weights are relative. In the example above, creepers have an 85 in 100 chance to become invisible and a 15 in 100 chance to stay unchanged.

Optional mob settings:

```yaml
spawn-reasons:
  - NATURAL
  - SPAWNER
```

Equipment slots:

```yaml
helmet:
chestplate:
leggings:
boots:
main-hand:
off-hand:
```

Enchantments can use modern namespaced-style names such as `sharpness`, `fire_aspect`, and `protection`, or legacy Bukkit names.
