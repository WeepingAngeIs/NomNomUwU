package dev.anya.nomnomuwu;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** One catalog entry per registered item ID whose default stack is food. */
public final class FoodCatalog {
    private static final Map<MinecraftServer, Cached> CACHE = new WeakHashMap<>();

    private FoodCatalog() {}

    public record Entry(ResourceLocation id, String name, String namespace, int nutrition, float saturation) {}
    public record Catalog(List<Entry> entries, Set<ResourceLocation> ids) {
        public Catalog {
            entries = List.copyOf(entries);
            ids = Set.copyOf(ids);
        }
        public int size() { return entries.size(); }
    }
    private record Cached(String fingerprint, int registrySize, Catalog catalog) {}

    public static Catalog snapshot(ServerLevel level) {
        return snapshot(level.getServer());
    }

    public static Catalog snapshot(MinecraftServer server) {
        NomSettings settings = NomData.get(server).settings();
        Cached cached = CACHE.get(server);
        if (cached == null || !cached.fingerprint().equals(settings.catalogFingerprint())
            || cached.registrySize() != BuiltInRegistries.ITEM.size()) {
            return rebuild(server);
        }
        return cached.catalog();
    }

    public static void invalidate(MinecraftServer server) {
        CACHE.remove(server);
    }

    public static Catalog rebuild(MinecraftServer server) {
        NomSettings settings = NomData.get(server).settings();
        Set<String> excludedIds = Set.copyOf(settings.excludedIds);
        Set<String> excludedNamespaces = Set.copyOf(settings.excludedNamespaces);
        List<Entry> entries = new ArrayList<>();
        Set<ResourceLocation> ids = new HashSet<>();
        for (Item item : BuiltInRegistries.ITEM) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            if (excludedIds.contains(id.toString()) || excludedNamespaces.contains(id.getNamespace())) continue;
            try {
                ItemStack stack = item.getDefaultInstance();
                if (stack.isEmpty()) continue;
                // Default-stack detection avoids client-only recipe/creative-tab enumeration.
                // Entity-dependent or component-created foods that are not edible by default are
                // deliberately not separate denominator entries. All variants share one item ID.
                FoodProperties food = stack.getFoodProperties(null);
                if (food == null || food.nutrition() < settings.minNutrition) continue;
                entries.add(new Entry(id, stack.getHoverName().getString(), id.getNamespace(),
                    food.nutrition(), food.saturation()));
                ids.add(id);
            } catch (RuntimeException ex) {
                LogUtils.getLogger().warn("NomNomUwU could not inspect default food {}: {}", id, ex.toString());
            }
        }
        entries.sort(Comparator.comparing(entry -> entry.id().toString()));
        Catalog catalog = new Catalog(entries, ids);
        CACHE.put(server, new Cached(settings.catalogFingerprint(), BuiltInRegistries.ITEM.size(), catalog));
        return catalog;
    }

    /** Eligibility for discovery; feeding has additional validation in the interaction engine. */
    public static boolean eligible(ItemStack stack, ServerLevel level) {
        return !stack.isEmpty() && snapshot(level).ids().contains(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }
}
