package dev.anya.nomnomuwu.connected;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Read-only full-slot/count/component comparison. Copies never enter a player inventory. */
public final class InventoryObservation {
    private InventoryObservation() {}
    public static List<ItemStack> copy(Player player) {
        List<ItemStack> result = new ArrayList<>();
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++)
            result.add(player.getInventory().getItem(slot).copy());
        return result;
    }
    public static JsonObject observe(Player player, List<ItemStack> baseline) {
        int slots = player.getInventory().getContainerSize();
        if (baseline == null || baseline.size() != slots) throw new IllegalStateException("Full inventory baseline required");
        JsonArray occupied = new JsonArray();
        boolean unchanged = true;
        for (int slot = 0; slot < slots; slot++) {
            ItemStack current = player.getInventory().getItem(slot);
            unchanged &= ItemStack.matches(current, baseline.get(slot));
            if (current.isEmpty()) continue;
            JsonObject item = new JsonObject();
            item.addProperty("slot", slot);
            item.addProperty("item", BuiltInRegistries.ITEM.getKey(current.getItem()).toString());
            item.addProperty("count", current.getCount());
            occupied.add(item);
        }
        JsonObject out = new JsonObject();
        out.addProperty("totalSlots", slots);
        out.addProperty("allSlotsCountsAndComponentsUnchanged", unchanged);
        out.add("nonEmptySlots", occupied);
        return out;
    }
}
