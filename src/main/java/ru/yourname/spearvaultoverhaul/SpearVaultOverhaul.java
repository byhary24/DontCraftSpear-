package ru.yourname.spearvaultoverhaul;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class SpearVaultOverhaul extends JavaPlugin implements Listener {
    private static final String OMINOUS_TRIAL_VAULT_LOOT = "chests/trial_chambers/reward_ominous";
    private static final String NORMAL_TRIAL_VAULT_LOOT = "chests/trial_chambers/reward";

    private final List<ChestEntry> chestEntries = new ArrayList<>();
    private final Set<String> rewardedVaults = new HashSet<>();

    private Material vaultBlock;
    private Material ominousVaultBlock;
    private Material normalVaultSpear;
    private Material ominousVaultSpear;
    private double normalVaultChance;
    private double ominousVaultChance;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadConfigValues();
        removeVanillaSpearCraftingRecipes();

        vaultBlock = Material.getMaterial("VAULT");
        ominousVaultBlock = Material.getMaterial("OMINOUS_VAULT");

        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("SpearVaultOverhaul enabled.");
    }

    private void loadConfigValues() {
        chestEntries.clear();

        ominousVaultSpear = resolveMaterial(getConfig().getString("vaults.ominous.material", "DIAMOND_SPEAR"));
        ominousVaultChance = getConfig().getDouble("vaults.ominous.chance", 15.0);
        normalVaultSpear = resolveMaterial(getConfig().getString("vaults.normal.material", "IRON_SPEAR"));
        normalVaultChance = getConfig().getDouble("vaults.normal.chance", 10.0);

        List<?> entries = getConfig().getList("chests");
        if (entries == null) {
            return;
        }

        for (Object entry : entries) {
            if (!(entry instanceof ConfigurationSection section)) {
                continue;
            }

            String key = section.getString("key");
            Material material = resolveMaterial(section.getString("material"));
            double chance = section.getDouble("chance", 10.0);

            if (key != null && material != null) {
                chestEntries.add(new ChestEntry(key, material, chance));
            }
        }
    }

    private Material resolveMaterial(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }

        Material material = Material.getMaterial(name.toUpperCase(Locale.ROOT));
        if (material == null) {
            getLogger().warning("Unknown material in config: " + name);
        }
        return material;
    }

    private void removeVanillaSpearCraftingRecipes() {
        int removed = 0;
        Iterator<Recipe> iterator = Bukkit.recipeIterator();

        while (iterator.hasNext()) {
            Recipe recipe = iterator.next();

            if (isCraftingRecipe(recipe) && isSpear(recipe.getResult().getType())) {
                iterator.remove();
                removed++;
            }
        }

        getLogger().info("Removed " + removed + " spear crafting recipe(s). Smithing upgrades were preserved.");
    }

    private boolean isCraftingRecipe(Recipe recipe) {
        return recipe instanceof ShapedRecipe || recipe instanceof ShapelessRecipe;
    }

    private boolean isSpear(Material material) {
        return material.name().endsWith("_SPEAR");
    }

    @EventHandler
    public void onLootGenerate(LootGenerateEvent event) {
        String key = event.getLootTable().getKey().getKey();

        if (key.contains(OMINOUS_TRIAL_VAULT_LOOT)) {
            addLootByChance(event, ominousVaultSpear, ominousVaultChance);
            return;
        }

        if (key.contains(NORMAL_TRIAL_VAULT_LOOT)) {
            addLootByChance(event, normalVaultSpear, normalVaultChance);
            return;
        }

        for (ChestEntry entry : chestEntries) {
            if (key.contains(entry.key())) {
                addLootByChance(event, entry.material(), entry.chance());
                return;
            }
        }
    }

    @EventHandler
    public void onVaultInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) {
            return;
        }

        Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }

        boolean regularVault = vaultBlock != null && block.getType() == vaultBlock;
        boolean separateOminousVault = ominousVaultBlock != null && block.getType() == ominousVaultBlock;
        if (!regularVault && !separateOminousVault) {
            return;
        }

        boolean ominous = separateOminousVault || isOminousVault(block);
        Material requiredKey = Material.getMaterial(ominous ? "OMINOUS_TRIAL_KEY" : "TRIAL_KEY");
        ItemStack usedItem = event.getItem();

        if (requiredKey != null && (usedItem == null || usedItem.getType() != requiredKey)) {
            return;
        }

        UUID playerId = event.getPlayer().getUniqueId();
        String rewardKey = playerId + ":" + block.getWorld().getUID() + ":" + block.getX() + ":" + block.getY() + ":" + block.getZ();
        if (!rewardedVaults.add(rewardKey)) {
            return;
        }

        Material spear = ominous ? ominousVaultSpear : normalVaultSpear;
        double chance = ominous ? ominousVaultChance : normalVaultChance;
        dropNearVaultByChance(block, spear, chance);
    }

    private boolean isOminousVault(Block block) {
        if (ominousVaultBlock != null && block.getType() == ominousVaultBlock) {
            return true;
        }

        BlockData data = block.getBlockData();
        try {
            Method method = data.getClass().getMethod("isOminous");
            Object result = method.invoke(data);
            return result instanceof Boolean ominous && ominous;
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    private void addLootByChance(LootGenerateEvent event, Material material, double chancePercent) {
        if (material != null && roll(chancePercent)) {
            event.getLoot().add(new ItemStack(material));
        }
    }

    private void dropNearVaultByChance(Block block, Material material, double chancePercent) {
        if (material == null || !roll(chancePercent)) {
            return;
        }

        Bukkit.getScheduler().runTaskLater(this, () ->
                block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 1.0, 0.5), new ItemStack(material)), 20L);
    }

    private boolean roll(double chancePercent) {
        return ThreadLocalRandom.current().nextDouble() * 100.0 <= chancePercent;
    }

    private record ChestEntry(String key, Material material, double chance) {
    }
}
