package de.enchantcap;

import org.bukkit.block.ShulkerBox;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Begrenzt Verzauberungen auf Items (auch Buecher, Shulkerkisten und Buendel). */
final class Capper {
    private final Map<Enchantment, Integer> caps;
    private final boolean nested;

    Capper(Map<Enchantment, Integer> caps, boolean nested) {
        this.caps = caps;
        this.nested = nested;
    }

    Map<Enchantment, Integer> caps() {
        return caps;
    }

    Integer maxFor(Enchantment e) {
        return caps.get(e);
    }

    /** @return true, wenn das Item veraendert wurde (der Aufrufer muss es dann zurueckschreiben). */
    boolean cap(ItemStack item) {
        return cap(item, 0);
    }

    private boolean cap(ItemStack item, int depth) {
        if (caps.isEmpty() || item == null || item.getType().isAir() || !item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        boolean changed = false;

        for (Map.Entry<Enchantment, Integer> c : caps.entrySet()) {
            Enchantment e = c.getKey();
            int max = c.getValue();
            if (meta.hasEnchant(e) && meta.getEnchantLevel(e) > max) {
                meta.addEnchant(e, max, true);
                changed = true;
            }
            if (meta instanceof EnchantmentStorageMeta sm && sm.hasStoredEnchant(e) && sm.getStoredEnchantLevel(e) > max) {
                sm.addStoredEnchant(e, max, true);
                changed = true;
            }
        }

        if (nested && depth < 3) {
            if (meta instanceof BlockStateMeta bsm && bsm.hasBlockState() && bsm.getBlockState() instanceof ShulkerBox box) {
                boolean inner = capInventory(box.getInventory(), depth + 1);
                if (inner) {
                    bsm.setBlockState(box);
                    changed = true;
                }
            }
            if (meta instanceof BundleMeta bm && bm.hasItems()) {
                List<ItemStack> items = new ArrayList<>(bm.getItems());
                boolean inner = false;
                for (ItemStack it : items) inner |= cap(it, depth + 1);
                if (inner) {
                    bm.setItems(items);
                    changed = true;
                }
            }
        }

        if (changed) item.setItemMeta(meta);
        return changed;
    }

    /** Begrenzt alle Items eines Inventars und schreibt Aenderungen zurueck. */
    boolean capInventory(Inventory inv) {
        return capInventory(inv, 0);
    }

    private boolean capInventory(Inventory inv, int depth) {
        boolean any = false;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack it = inv.getItem(i);
            if (cap(it, depth)) {
                inv.setItem(i, it);
                any = true;
            }
        }
        return any;
    }
}
