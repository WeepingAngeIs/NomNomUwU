package dev.anya.nomnomuwu.connected;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** Read-only eligibility and inventory observations; never invokes a meal or changes a player. */
public final class ContainerMealObservation {
    private ContainerMealObservation() {}
    public record Selection(Item item, FoodProperties food, ItemStack remainder, JsonObject audit) {}

    public static Selection select(Player giver, Player recipient) {
        JsonObject report = new JsonObject();
        JsonArray candidates = new JsonArray();
        Item selected = null;
        FoodProperties selectedFood = null;
        ItemStack selectedRemainder = ItemStack.EMPTY;
        // Existing unmodified vanilla ordinary foods only. No fixture item is registered or altered.
        for (Item item : List.of(Items.MUSHROOM_STEW, Items.BEETROOT_SOUP, Items.RABBIT_STEW)) {
            JsonObject entry = new JsonObject();
            entry.addProperty("food", BuiltInRegistries.ITEM.getKey(item).toString());
            entry.addProperty("item_class", item.getClass().getName());
            try {
                ItemStack meal = new ItemStack(item);
                FoodProperties own = meal.getFoodProperties(giver), food = meal.getFoodProperties(recipient);
                Class<?> owner = item.getClass().getMethod("finishUsingItem", ItemStack.class, Level.class, LivingEntity.class).getDeclaringClass();
                ItemStack remainder = food == null ? ItemStack.EMPTY : food.usingConvertsTo().map(ItemStack::copy).orElse(ItemStack.EMPTY);
                boolean values = valid(own) && valid(food) && own.nutrition() == food.nutrition()
                        && Float.compare(own.saturation(), food.saturation()) == 0;
                boolean ordinary = values && own.effects().isEmpty() && food.effects().isEmpty();
                boolean supported = ordinary && owner == Item.class && remainder.is(Items.BOWL)
                        && remainder.getCount() == 1 && remainder.getFoodProperties(giver) == null;
                entry.addProperty("finish_using_item_owner", owner.getName());
                entry.addProperty("same_valid_food_values", values);
                entry.addProperty("effect_free", ordinary);
                entry.addProperty("nutrition", food == null ? 0 : food.nutrition());
                entry.addProperty("saturation", food == null ? 0 : food.saturation());
                entry.addProperty("remainder", remainder.isEmpty() ? "none" : BuiltInRegistries.ITEM.getKey(remainder.getItem()).toString());
                entry.addProperty("remainder_count", remainder.getCount());
                entry.addProperty("supported_by_existing_split_rules", supported);
                if (selected == null && supported) { selected = item; selectedFood = food; selectedRemainder = remainder.copy(); }
            } catch (ReflectiveOperationException | RuntimeException failure) {
                entry.addProperty("supported_by_existing_split_rules", false);
                entry.addProperty("inspection_failure_type", failure.getClass().getSimpleName());
            }
            candidates.add(entry);
        }
        report.add("candidates", candidates);
        report.addProperty("status", selected == null ? "blocked" : "supported");
        report.addProperty("selected_food", selected == null ? "none" : BuiltInRegistries.ITEM.getKey(selected).toString());
        report.addProperty("reason", selected == null ? "NO_SUPPORTED_ORDINARY_VANILLA_BOWL_MEAL_IN_APPROVED_FIXTURE" : "Existing standard Item use, equal effect-free nutrition and exactly one non-edible bowl conversion");
        report.addProperty("run_id", System.getenv("GITHUB_RUN_ID"));
        report.addProperty("harness_commit", System.getenv("GITHUB_SHA"));
        report.addProperty("tested_jar_sha256", "de609a8b24938c486ce93e09aed165650acc8e58dc4d77b7df8de685f0379879");
        report.addProperty("gameplay_attempted_by_audit", false);
        return new Selection(selected, selectedFood, selectedRemainder, report);
    }

    private static boolean valid(FoodProperties food) {
        return food != null && food.nutrition() > 0 && food.nutrition() <= 40
                && Float.isFinite(food.saturation()) && food.saturation() >= 0 && food.saturation() <= 20;
    }

    public static JsonObject inventory(Player player, List<ItemStack> baseline, boolean giver,
                                       boolean shared, Item food, ItemStack remainder) {
        int slots = player.getInventory().getContainerSize();
        if (baseline == null || baseline.size() != slots) throw new IllegalStateException("Container meal inventory baseline required");
        boolean matches = true, othersUnchanged = true;
        int foods = 0, containers = 0;
        JsonArray occupied = new JsonArray();
        for (int slot = 0; slot < slots; slot++) {
            ItemStack actual = player.getInventory().getItem(slot);
            boolean transactionSlot = giver && shared && slot == 0;
            ItemStack expected = transactionSlot ? remainder : baseline.get(slot);
            boolean same = ItemStack.matches(actual, expected);
            matches &= same;
            if (!transactionSlot) othersUnchanged &= ItemStack.matches(actual, baseline.get(slot));
            if (actual.is(food)) foods += actual.getCount();
            if (actual.is(remainder.getItem())) containers += actual.getCount();
            if (actual.isEmpty()) continue;
            JsonObject entry = new JsonObject();
            entry.addProperty("slot", slot);
            entry.addProperty("item", BuiltInRegistries.ITEM.getKey(actual.getItem()).toString());
            entry.addProperty("count", actual.getCount());
            occupied.add(entry);
        }
        JsonObject out = new JsonObject();
        out.addProperty("totalSlots", slots);
        out.addProperty("allSlotsMatchExpectedTransaction", matches);
        out.addProperty("allOtherSlotsCountsAndComponentsUnchanged", othersUnchanged);
        out.addProperty("foodItems", foods);
        out.addProperty("remainderItems", containers);
        out.add("nonEmptySlots", occupied);
        return out;
    }
}
