package de.enchantcap;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseLootEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;

public final class EnchantCap extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private static final MiniMessage MM = MiniMessage.miniMessage();

    private Capper capper = new Capper(Map.of(), false);
    private BukkitTask scanTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        if (getCommand("enchantcap") != null) {
            getCommand("enchantcap").setExecutor(this);
            getCommand("enchantcap").setTabCompleter(this);
        }
        load();
    }

    private void load() {
        Registry<Enchantment> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT);
        Map<Enchantment, Integer> caps = new HashMap<>();
        ConfigurationSection s = getConfig().getConfigurationSection("caps");
        if (s != null) {
            for (String key : s.getKeys(false)) {
                NamespacedKey nk = NamespacedKey.fromString(key.toLowerCase(Locale.ROOT));
                Enchantment e = nk == null ? null : registry.get(nk);
                if (e == null) {
                    getLogger().warning("Unbekannte Verzauberung in caps: " + key);
                    continue;
                }
                caps.put(e, Math.max(1, s.getInt(key)));
            }
        }
        capper = new Capper(caps, getConfig().getBoolean("scan.nested-containers", true));

        if (scanTask != null) scanTask.cancel();
        long interval = getConfig().getLong("scan.player-inventories-interval-ticks", 100);
        if (interval > 0) {
            scanTask = Bukkit.getScheduler().runTaskTimer(this, this::scanPlayers, interval, interval);
        }
        getLogger().info("Aktive Limits: " + caps.size());
    }

    // ------------------------------------------------------------------ Spieler-Scan

    private void scanPlayers() {
        for (Player p : Bukkit.getOnlinePlayers()) scan(p);
    }

    private void scan(Player p) {
        boolean changed = capper.capInventory(p.getInventory());
        if (getConfig().getBoolean("scan.include-ender-chest", true)) changed |= capper.capInventory(p.getEnderChest());
        if (changed && getConfig().getBoolean("notify-player", true)) {
            p.sendMessage(MM.deserialize(getConfig().getString("messages.capped", "")));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        scan(e.getPlayer());
    }

    // ------------------------------------------------------------------ Entstehung von Items

    /** Amboss: Ergebnis begrenzen (z.B. Density 3 + Density 3 bleibt bei 3). */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAnvil(PrepareAnvilEvent e) {
        ItemStack result = e.getResult();
        if (result != null && capper.cap(result)) e.setResult(result);
    }

    /** Zaubertisch. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEnchant(EnchantItemEvent e) {
        for (Map.Entry<Enchantment, Integer> en : e.getEnchantsToAdd().entrySet()) {
            Integer max = capper.maxFor(en.getKey());
            if (max != null && en.getValue() > max) en.setValue(max);
        }
    }

    /** Kisten-Loot (Dungeons, Trial Chambers, Strukturen ...). */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onLoot(LootGenerateEvent e) {
        for (ItemStack it : e.getLoot()) capper.cap(it);
    }

    /** Belohnungen aus Vaults und Trial Spawnern. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onVaultLoot(BlockDispenseLootEvent e) {
        List<ItemStack> loot = new ArrayList<>(e.getDispensedLoot());
        boolean changed = false;
        for (ItemStack it : loot) changed |= capper.cap(it);
        if (changed) e.setDispensedLoot(loot);
    }

    // ------------------------------------------------------------------ Items in der Welt / Kisten

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onItemSpawn(ItemSpawnEvent e) {
        ItemStack stack = e.getEntity().getItemStack();
        if (capper.cap(stack)) e.getEntity().setItemStack(stack);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        ItemStack stack = e.getItem().getItemStack();
        if (capper.cap(stack)) e.getItem().setItemStack(stack);
    }

    @EventHandler
    public void onOpen(InventoryOpenEvent e) {
        if (!getConfig().getBoolean("scan.opened-containers", true)) return;
        capper.capInventory(e.getInventory());
    }

    // ------------------------------------------------------------------ Befehl

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!sender.hasPermission("enchantcap.admin")) {
            sender.sendMessage(MM.deserialize(getConfig().getString("messages.no-permission", "")));
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            load();
            sender.sendMessage(MM.deserialize(getConfig().getString("messages.reloaded", "")));
        } else if (args.length == 1 && args[0].equalsIgnoreCase("scan")) {
            scanPlayers();
            sender.sendMessage(MM.deserialize(getConfig().getString("messages.scanned", "")));
        } else {
            sender.sendMessage(MM.deserialize(getConfig().getString("messages.usage", "")));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String label, String[] args) {
        return args.length == 1 ? List.of("reload", "scan") : List.of();
    }
}
