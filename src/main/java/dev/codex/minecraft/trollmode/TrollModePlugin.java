package dev.codex.minecraft.trollmode;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

public final class TrollModePlugin extends JavaPlugin implements Listener {
    private final Map<EntityType, MobRule> mobRules = new EnumMap<>(EntityType.class);

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        getServer().getPluginManager().registerEvents(this, this);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (!(event.getEntity() instanceof LivingEntity entity)) {
            return;
        }

        MobRule rule = mobRules.get(event.getEntityType());
        if (rule == null || !rule.allows(event.getSpawnReason())) {
            return;
        }

        rule.rollVariant().ifPresent(variant -> applyVariant(entity, variant));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("trollmode")) {
            return false;
        }

        if (args.length == 1 && args[0].toLowerCase(Locale.ROOT).equals("reload")) {
            reloadConfig();
            loadSettings();
            sender.sendMessage(Component.text("TrollMode config reloaded.", NamedTextColor.GREEN));
            return true;
        }

        if (args.length == 1 && args[0].toLowerCase(Locale.ROOT).equals("status")) {
            sendStatus(sender);
            return true;
        }

        sender.sendMessage(Component.text("Usage: /" + label + " <reload|status>", NamedTextColor.YELLOW));
        return true;
    }

    private void loadSettings() {
        mobRules.clear();

        ConfigurationSection mobs = getMobsSection();
        if (mobs == null) {
            getLogger().warning("No mobs section found in config.yml.");
            return;
        }

        for (String entityKey : mobs.getKeys(false)) {
            ConfigurationSection mobSection = mobs.getConfigurationSection(entityKey);
            if (mobSection == null || !mobSection.getBoolean("enabled", true)) {
                continue;
            }

            EntityType entityType = parseEnum(EntityType.class, entityKey, "entity type " + entityKey);
            if (entityType == null) {
                continue;
            }

            int defaultWeight = Math.max(0, mobSection.getInt("default.weight", 0));
            Set<CreatureSpawnEvent.SpawnReason> spawnReasons = parseSpawnReasons(mobSection);
            List<WeightedVariant> variants = parseVariants(entityKey, mobSection.getConfigurationSection("variants"));
            int totalWeight = defaultWeight + variants.stream().mapToInt(WeightedVariant::weight).sum();

            if (totalWeight <= 0) {
                getLogger().warning("Skipping " + entityKey + ": default.weight + variants weights must be greater than 0.");
                continue;
            }

            mobRules.put(entityType, new MobRule(spawnReasons, defaultWeight, variants, totalWeight));
        }

        getLogger().info("Loaded " + mobRules.size() + " mob rule(s).");
    }

    private ConfigurationSection getMobsSection() {
        ConfigurationSection configuredMobs = getConfig().getConfigurationSection("mobs");
        if (configuredMobs != null) {
            return configuredMobs;
        }

        ConfigurationSection oldConfig = getConfig().getConfigurationSection("invisible-creepers");
        if (oldConfig != null) {
            getLogger().warning("Found old invisible-creepers config. Update plugins/TrollMode/config.yml to the new mobs format.");
        } else {
            getLogger().warning("Current config.yml has no mobs section.");
        }

        try (InputStream input = getResource("config.yml")) {
            if (input == null) {
                return null;
            }

            YamlConfiguration bundledConfig = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(input, StandardCharsets.UTF_8));
            getLogger().warning("Using bundled default mob rules from the plugin jar for this run.");
            return bundledConfig.getConfigurationSection("mobs");
        } catch (Exception exception) {
            getLogger().warning("Could not load bundled default config.yml: " + exception.getMessage());
            return null;
        }
    }

    private void sendStatus(CommandSender sender) {
        sender.sendMessage(Component.text("TrollMode loaded mob rules: " + mobRules.size(), NamedTextColor.GREEN));
        for (Map.Entry<EntityType, MobRule> entry : mobRules.entrySet()) {
            MobRule rule = entry.getValue();
            sender.sendMessage(Component.text(
                    "- " + entry.getKey().name()
                            + ": default=" + rule.defaultWeight()
                            + ", variants=" + rule.variants().size()
                            + ", total=" + rule.totalWeight(),
                    NamedTextColor.GRAY));
        }
    }

    private Set<CreatureSpawnEvent.SpawnReason> parseSpawnReasons(ConfigurationSection mobSection) {
        List<String> reasonNames = mobSection.getStringList("spawn-reasons");
        if (reasonNames.isEmpty()) {
            return EnumSet.noneOf(CreatureSpawnEvent.SpawnReason.class);
        }

        Set<CreatureSpawnEvent.SpawnReason> reasons = EnumSet.noneOf(CreatureSpawnEvent.SpawnReason.class);
        for (String reasonName : reasonNames) {
            CreatureSpawnEvent.SpawnReason reason = parseEnum(
                    CreatureSpawnEvent.SpawnReason.class,
                    reasonName,
                    "spawn reason " + reasonName);
            if (reason != null) {
                reasons.add(reason);
            }
        }
        return reasons;
    }

    private List<WeightedVariant> parseVariants(String entityKey, ConfigurationSection variantsSection) {
        List<WeightedVariant> variants = new ArrayList<>();
        if (variantsSection == null) {
            return variants;
        }

        for (String variantKey : variantsSection.getKeys(false)) {
            ConfigurationSection variantSection = variantsSection.getConfigurationSection(variantKey);
            if (variantSection == null || !variantSection.getBoolean("enabled", true)) {
                continue;
            }

            int weight = Math.max(0, variantSection.getInt("weight", 0));
            if (weight <= 0) {
                getLogger().warning("Skipping " + entityKey + "." + variantKey + ": weight must be greater than 0.");
                continue;
            }

            variants.add(new WeightedVariant(weight, parseVariant(variantSection)));
        }

        return variants;
    }

    private MobVariant parseVariant(ConfigurationSection variantSection) {
        List<PotionEffect> effects = parseEffects(variantSection.getConfigurationSection("effects"));
        Map<EquipmentSlotKey, EquipmentItem> equipment = parseEquipment(variantSection.getConfigurationSection("equipment"));
        return new MobVariant(effects, equipment);
    }

    private List<PotionEffect> parseEffects(ConfigurationSection effectsSection) {
        List<PotionEffect> effects = new ArrayList<>();
        if (effectsSection == null) {
            return effects;
        }

        for (String effectKey : effectsSection.getKeys(false)) {
            ConfigurationSection effectSection = effectsSection.getConfigurationSection(effectKey);
            if (effectSection == null) {
                continue;
            }

            String typeName = effectSection.getString("type", effectKey);
            PotionEffectType type = parsePotionEffectType(typeName);
            if (type == null) {
                getLogger().warning("Skipping unknown potion effect: " + typeName);
                continue;
            }

            effects.add(new PotionEffect(
                    type,
                    parseDuration(effectSection.get("duration-ticks"), Integer.MAX_VALUE),
                    Math.max(0, effectSection.getInt("amplifier", 0)),
                    effectSection.getBoolean("ambient", true),
                    effectSection.getBoolean("particles", false),
                    effectSection.getBoolean("icon", false)));
        }

        return effects;
    }

    private Map<EquipmentSlotKey, EquipmentItem> parseEquipment(ConfigurationSection equipmentSection) {
        Map<EquipmentSlotKey, EquipmentItem> equipment = new EnumMap<>(EquipmentSlotKey.class);
        if (equipmentSection == null) {
            return equipment;
        }

        for (String slotKey : equipmentSection.getKeys(false)) {
            ConfigurationSection itemSection = equipmentSection.getConfigurationSection(slotKey);
            if (itemSection == null) {
                continue;
            }

            EquipmentSlotKey slot = parseEnum(
                    EquipmentSlotKey.class,
                    normalizeKey(slotKey),
                    "equipment slot " + slotKey);
            if (slot == null) {
                continue;
            }

            Material material = parseEnum(Material.class, itemSection.getString("material", ""), "material for " + slotKey);
            if (material == null || material.isAir()) {
                continue;
            }

            ItemStack item = new ItemStack(material);
            applyEnchantments(item, itemSection.getConfigurationSection("enchantments"));
            equipment.put(slot, new EquipmentItem(item, clampDropChance(itemSection.getDouble("drop-chance", 0.0))));
        }

        return equipment;
    }

    private void applyVariant(LivingEntity entity, MobVariant variant) {
        for (PotionEffect effect : variant.effects()) {
            entity.addPotionEffect(effect);
        }

        EntityEquipment equipment = entity.getEquipment();
        if (equipment == null) {
            return;
        }

        for (Map.Entry<EquipmentSlotKey, EquipmentItem> entry : variant.equipment().entrySet()) {
            entry.getKey().apply(equipment, entry.getValue());
        }
    }

    private void applyEnchantments(ItemStack item, ConfigurationSection enchantmentsSection) {
        if (enchantmentsSection == null) {
            return;
        }

        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }

        for (String enchantmentKey : enchantmentsSection.getKeys(false)) {
            Enchantment enchantment = parseEnchantment(enchantmentKey);
            if (enchantment == null) {
                getLogger().warning("Skipping unknown enchantment: " + enchantmentKey);
                continue;
            }

            meta.addEnchant(enchantment, Math.max(1, enchantmentsSection.getInt(enchantmentKey, 1)), true);
        }

        item.setItemMeta(meta);
    }

    @SuppressWarnings("deprecation")
    private PotionEffectType parsePotionEffectType(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        return PotionEffectType.getByName(name.toUpperCase(Locale.ROOT));
    }

    @SuppressWarnings("deprecation")
    private Enchantment parseEnchantment(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }

        String normalized = name.toLowerCase(Locale.ROOT).replace('-', '_');
        Enchantment namespaced = Enchantment.getByKey(NamespacedKey.minecraft(normalized));
        if (namespaced != null) {
            return namespaced;
        }

        return Enchantment.getByName(name.toUpperCase(Locale.ROOT));
    }

    private int parseDuration(Object value, int defaultValue) {
        if (value instanceof Number number) {
            return Math.max(1, number.intValue());
        }

        if (value instanceof String text && text.equalsIgnoreCase("infinite")) {
            return Integer.MAX_VALUE;
        }

        return defaultValue;
    }

    private double clampDropChance(double chance) {
        if (Double.isNaN(chance)) {
            return 0.0;
        }

        return Math.max(0.0, Math.min(1.0, chance));
    }

    private String normalizeKey(String key) {
        return key.toUpperCase(Locale.ROOT).replace('-', '_');
    }

    private <T extends Enum<T>> T parseEnum(Class<T> enumType, String value, String description) {
        if (value == null || value.isBlank()) {
            getLogger().warning("Missing " + description + ".");
            return null;
        }

        try {
            return Enum.valueOf(enumType, normalizeKey(value));
        } catch (IllegalArgumentException exception) {
            getLogger().warning("Unknown " + description + ".");
            return null;
        }
    }

    private enum EquipmentSlotKey {
        HELMET {
            @Override
            void apply(EntityEquipment equipment, EquipmentItem item) {
                equipment.setHelmet(item.item());
                equipment.setHelmetDropChance((float) item.dropChance());
            }
        },
        CHESTPLATE {
            @Override
            void apply(EntityEquipment equipment, EquipmentItem item) {
                equipment.setChestplate(item.item());
                equipment.setChestplateDropChance((float) item.dropChance());
            }
        },
        LEGGINGS {
            @Override
            void apply(EntityEquipment equipment, EquipmentItem item) {
                equipment.setLeggings(item.item());
                equipment.setLeggingsDropChance((float) item.dropChance());
            }
        },
        BOOTS {
            @Override
            void apply(EntityEquipment equipment, EquipmentItem item) {
                equipment.setBoots(item.item());
                equipment.setBootsDropChance((float) item.dropChance());
            }
        },
        MAIN_HAND {
            @Override
            void apply(EntityEquipment equipment, EquipmentItem item) {
                equipment.setItemInMainHand(item.item());
                equipment.setItemInMainHandDropChance((float) item.dropChance());
            }
        },
        OFF_HAND {
            @Override
            void apply(EntityEquipment equipment, EquipmentItem item) {
                equipment.setItemInOffHand(item.item());
                equipment.setItemInOffHandDropChance((float) item.dropChance());
            }
        };

        abstract void apply(EntityEquipment equipment, EquipmentItem item);
    }

    private record MobRule(
            Set<CreatureSpawnEvent.SpawnReason> spawnReasons,
            int defaultWeight,
            List<WeightedVariant> variants,
            int totalWeight) {
        boolean allows(CreatureSpawnEvent.SpawnReason spawnReason) {
            return spawnReasons.isEmpty() || spawnReasons.contains(spawnReason);
        }

        Optional<MobVariant> rollVariant() {
            int roll = ThreadLocalRandom.current().nextInt(totalWeight);
            if (roll < defaultWeight) {
                return Optional.empty();
            }

            int cursor = defaultWeight;
            for (WeightedVariant variant : variants) {
                cursor += variant.weight();
                if (roll < cursor) {
                    return Optional.of(variant.variant());
                }
            }

            return Optional.empty();
        }
    }

    private record WeightedVariant(int weight, MobVariant variant) {
    }

    private record MobVariant(List<PotionEffect> effects, Map<EquipmentSlotKey, EquipmentItem> equipment) {
    }

    private record EquipmentItem(ItemStack item, double dropChance) {
    }
}
