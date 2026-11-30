package dev.anya.nomnomuwu.client;

import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/** Optional, reflection-only EMI integration; never hides or edits EMI's own registry. */
final class EmiBridge {
    private EmiBridge() {}

    static boolean available() {
        return ModList.get().isLoaded("emi");
    }

    static boolean open(String recipeId, String resultId) {
        if (!available()) return false;
        try {
            Screen before = Minecraft.getInstance().screen;
            Class<?> api = Class.forName("dev.emi.emi.api.EmiApi");
            Object manager = api.getMethod("getRecipeManager").invoke(null);
            Class<?> managerType = Class.forName("dev.emi.emi.api.recipe.EmiRecipeManager");
            ResourceLocation id = ResourceLocation.tryParse(recipeId);
            Object recipe = id == null ? null : managerType.getMethod("getRecipe", ResourceLocation.class).invoke(manager, id);
            if (recipe != null) {
                api.getMethod("displayRecipe", Class.forName("dev.emi.emi.api.recipe.EmiRecipe")).invoke(null, recipe);
                return Minecraft.getInstance().screen != before;
            }
            ResourceLocation result = ResourceLocation.tryParse(resultId);
            if (result == null || !BuiltInRegistries.ITEM.containsKey(result)) return false;
            ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(result));
            Class<?> emiStack = Class.forName("dev.emi.emi.api.stack.EmiStack");
            Object ingredient = emiStack.getMethod("of", ItemStack.class).invoke(null, stack);
            Method display = api.getMethod("displayRecipes", Class.forName("dev.emi.emi.api.stack.EmiIngredient"));
            display.invoke(null, ingredient);
            return Minecraft.getInstance().screen != before;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            return false;
        }
    }
}
