package dev.anya.nomnomuwu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Client messages are requests only. All data, preferences, and permissions are resolved on server. */
public final class NomNetwork {
    private static Consumer<String> clientReceiver = ignored -> {};
    private static final Map<UUID, Long> LAST_OPEN = new HashMap<>();
    private static final Map<UUID, ServerPlayer> PENDING_SYNC = new HashMap<>();
    private static final Map<MinecraftServer, List<CookbookEntry>> RECIPES = new java.util.WeakHashMap<>();
    private static int sequence = 0;
    private static int receivingSequence = -1;
    private static String[] receivingParts;
    private static final int CHUNK = 16_000;

    private NomNetwork() {}
    public static void setClientReceiver(Consumer<String> receiver) { clientReceiver = receiver; }
    public static void clear() { LAST_OPEN.clear(); PENDING_SYNC.clear(); RECIPES.clear(); }
    public static void forget(UUID id) { LAST_OPEN.remove(id); PENDING_SYNC.remove(id); }
    public static void invalidateRecipes(MinecraftServer server) { RECIPES.remove(server); }

    public static void flushSync(MinecraftServer server) {
        var pending = new ArrayList<>(PENDING_SYNC.values());
        PENDING_SYNC.clear();
        for (ServerPlayer player : pending) if (player.getServer() == server && !player.isRemoved()) sendSnapshot(player, "sync");
    }

    public record Action(String action, String json) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(NomNomUwU.MODID, "action"));
        public static final StreamCodec<ByteBuf, Action> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), Action::action,
                ByteBufCodecs.stringUtf8(7500), Action::json, Action::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record State(int sequence, int part, int count, String json) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(NomNomUwU.MODID, "state"));
        public static final StreamCodec<ByteBuf, State> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, State::sequence,
                ByteBufCodecs.VAR_INT, State::part,
                ByteBufCodecs.VAR_INT, State::count,
                ByteBufCodecs.stringUtf8(CHUNK), State::json, State::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Action.TYPE, Action.CODEC, (payload, context) -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            try {
                var parsed = JsonParser.parseString(payload.json());
                if (!parsed.isJsonObject()) throw new IllegalArgumentException("Expected an object");
                handleAction(player, payload.action(), parsed.getAsJsonObject());
            } catch (RuntimeException ex) {
                player.displayClientMessage(Component.literal("NomNomUwU: invalid request."), true);
            }
        });
        registrar.playToClient(State.TYPE, State.CODEC, (payload, context) -> acceptChunk(payload));
    }

    private static void acceptChunk(State state) {
        if (state.count() < 1 || state.count() > 128 || state.part() < 0 || state.part() >= state.count()) return;
        if (receivingSequence != state.sequence()) {
            receivingSequence = state.sequence();
            receivingParts = new String[state.count()];
        }
        if (receivingParts == null || receivingParts.length != state.count()) return;
        receivingParts[state.part()] = state.json();
        if (Arrays.stream(receivingParts).anyMatch(part -> part == null)) return;
        String json = String.join("", receivingParts);
        receivingParts = null;
        clientReceiver.accept(json);
    }

    public static void sendAction(String action, JsonObject data) {
        PacketDistributor.sendToServer(new Action(action, data.toString()));
    }

    /** Also exercised directly by hosted tests; the packet handler invokes this exact permission gate. */
    public static boolean handleAction(ServerPlayer player, String action, JsonObject data) {
        if (action.equals("feeding")) {
            if (!data.has("enabled") || !data.get("enabled").isJsonPrimitive()
                    || !data.getAsJsonPrimitive("enabled").isBoolean()) return false;
            // Never rate-limit opting out: take effect before the next server interaction.
            NomProgress.setAllowFeeding(player, data.get("enabled").getAsBoolean());
            sync(player);
            return true;
        }
        if (action.equals("settings")) {
            if (!player.hasPermissions(2)) {
                player.sendSystemMessage(Component.literal("Operator level 2 is required to change server settings."));
                return false;
            }
            if (!data.has("values") || !data.get("values").isJsonObject()) return false;
            try {
                var saved = NomData.get(player.getServer());
                saved.settings().applyJson(data.getAsJsonObject("values"));
                saved.dirty();
                FoodCatalog.rebuild(player.getServer());
                for (ServerPlayer online : player.getServer().getPlayerList().getPlayers()) NomProgress.refresh(online);
                sendSnapshot(player, "settings");
                player.sendSystemMessage(Component.literal("NomNomUwU server settings saved."));
                return true;
            } catch (IllegalArgumentException ex) {
                player.sendSystemMessage(Component.literal("Settings unchanged: " + ex.getMessage()));
                return false;
            }
        }
        if (action.equals("open")) {
            String view = data.has("view") ? data.get("view").getAsString() : "journal";
            if (!List.of("journal", "cookbook", "settings").contains(view)) return false;
            if (view.equals("settings") && !player.hasPermissions(2)) return false;
            long now = player.getServer().overworld().getGameTime();
            if (now - LAST_OPEN.getOrDefault(player.getUUID(), now - 20) < 10) return false;
            LAST_OPEN.put(player.getUUID(), now);
            sendSnapshot(player, view);
            return true;
        }
        return false;
    }

    public static void sync(ServerPlayer player) { PENDING_SYNC.put(player.getUUID(), player); }

    public static void sendSnapshot(ServerPlayer player, String view) {
        if (view.equals("settings") && !player.hasPermissions(2)) return;
        send(player, snapshot(player, view));
    }

    public static JsonObject snapshot(ServerPlayer player, String view) {
        var progress = NomProgress.snapshot(player);
        var saved = NomData.get(player.getServer());
        JsonObject root = new JsonObject();
        root.addProperty("view", view);
        root.addProperty("canConfigure", player.hasPermissions(2));
        JsonObject who = new JsonObject();
        who.addProperty("allowFeeding", progress.allowFeeding());
        who.addProperty("triedCount", progress.discoveredFoods());
        who.addProperty("eligibleCount", progress.eligibleFoods());
        who.addProperty("progressCount", progress.effectiveFoods());
        who.addProperty("progressPercent", progress.progressPercent());
        who.addProperty("earnedHearts", progress.bonusHearts());
        who.addProperty("nextMilestone", progress.nextMilestoneFoods());
        who.addProperty("foodsToNext", progress.foodsToNextMilestone());
        who.addProperty("feeds", progress.foodsFed());
        who.addProperty("sharedMeals", progress.foodsShared());
        who.addProperty("halfNutritionRemainder", saved.player(player.getUUID()).halfNutritionRemainder);
        root.add("player", who);
        JsonArray foods = new JsonArray();
        for (var food : progress.foods()) {
            JsonObject entry = new JsonObject();
            boolean reveal = food.discovered() || saved.settings().showUndiscoveredNames;
            entry.addProperty("id", reveal ? food.id() : "");
            entry.addProperty("name", reveal ? food.name() : "Undiscovered food");
            entry.addProperty("category", food.namespace());
            entry.addProperty("tried", food.discovered());
            entry.addProperty("hint", "Try a food from " + food.namespace());
            if (reveal) entry.addProperty("nutrition", food.nutrition());
            foods.add(entry);
        }
        root.add("foods", foods);
        JsonArray milestones = new JsonArray();
        for (var milestone : progress.milestones()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("required", milestone.requiredFoods());
            entry.addProperty("hearts", milestone.rewardHearts());
            entry.addProperty("earned", milestone.earned());
            milestones.add(entry);
        }
        root.add("milestones", milestones);
        root.add("settings", saved.settings().toJson());
        addCookbook(player, root);
        return root;
    }

    private static void addCookbook(ServerPlayer player, JsonObject root) {
        JsonArray revealed = new JsonArray();
        int hidden = 0;
        var seen = NomData.get(player.getServer()).player(player.getUUID()).discoveredFoods;
        var catalog = FoodCatalog.snapshot(player.getServer());
        for (CookbookEntry entry : RECIPES.computeIfAbsent(player.getServer(), ignored -> buildRecipes(player))) {
            if (!catalog.ids().contains(entry.output())) continue;
            if (!seen.contains(entry.output().toString())) { hidden++; continue; }
            revealed.add(entry.json().deepCopy());
        }
        root.add("recipes", revealed);
        root.addProperty("lockedRecipes", hidden);
    }

    private record CookbookEntry(ResourceLocation output, JsonObject json) {}

    private static List<CookbookEntry> buildRecipes(ServerPlayer player) {
        List<CookbookEntry> built = new ArrayList<>();
        var recipes = new ArrayList<>(player.getServer().getRecipeManager().getRecipes());
        recipes.sort(Comparator.comparing(holder -> holder.id().toString()));
        for (var holder : recipes) {
            try {
                var recipe = holder.value();
                ItemStack result = recipe.getResultItem(player.registryAccess());
                if (result.isEmpty()) continue;
                var resultId = BuiltInRegistries.ITEM.getKey(result.getItem());
                JsonObject entry = new JsonObject();
                entry.addProperty("id", holder.id().toString());
                entry.addProperty("resultId", resultId.toString());
                entry.addProperty("title", result.getHoverName().getString());
                entry.addProperty("kind", String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType())));
                JsonArray ingredients = new JsonArray();
                for (var ingredient : recipe.getIngredients()) {
                    ItemStack[] choices = ingredient.getItems();
                    if (choices.length == 0) continue;
                    List<String> names = Arrays.stream(choices).map(choice -> choice.getHoverName().getString()).distinct().sorted().toList();
                    ingredients.add(String.join(" / ", names.subList(0, Math.min(4, names.size()))) + (names.size() > 4 ? " / ..." : ""));
                }
                entry.add("ingredients", ingredients);
                JsonArray details = new JsonArray();
                details.add("Makes " + result.getCount() + ". Ingredients are listed; machine layout and custom conditions may vary.");
                details.add("External recipe viewers may show recipes before this cookbook unlocks them.");
                entry.add("details", details);
                built.add(new CookbookEntry(resultId, entry));
            } catch (RuntimeException ex) {
                // Dynamic/custom recipes without a static output need the recipe mod's own UI.
                LogUtils.getLogger().debug("NomNomUwU cannot show dynamic recipe {}: {}", holder.id(), ex.toString());
            }
        }
        return List.copyOf(built);
    }

    public static void sendNearbyHunger(MinecraftServer server) {
        var cfg = NomData.get(server).settings();
        for (ServerPlayer observer : server.getPlayerList().getPlayers()) {
            JsonObject root = new JsonObject();
            root.addProperty("view", "hunger");
            root.addProperty("range", cfg.hungerRange);
            root.addProperty("visibility", cfg.hungerBars ? cfg.hungerVisibility : "off");
            JsonArray players = new JsonArray();
            if (cfg.hungerBars && !cfg.hungerVisibility.equals("off") && !observer.isSpectator()) {
                for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                    if (other == observer || other.level() != observer.level() || !other.isAlive()
                            || other.isSpectator() || other.isInvisibleTo(observer)
                            || observer.distanceToSqr(other) > cfg.hungerRange * cfg.hungerRange
                            || !observer.hasLineOfSight(other)) continue;
                    JsonObject target = new JsonObject();
                    target.addProperty("id", other.getId());
                    target.addProperty("hunger", other.getFoodData().getFoodLevel());
                    target.addProperty("max", 20);
                    players.add(target);
                }
            }
            root.add("players", players);
            send(observer, root);
        }
    }

    private static void send(ServerPlayer player, JsonObject data) {
        String json = data.toString();
        int count = Math.max(1, (json.length() + CHUNK - 1) / CHUNK);
        if (count > 128) {
            player.sendSystemMessage(Component.literal("NomNomUwU: this catalog is too large to display; narrow counted-food rules."));
            return;
        }
        int id = ++sequence;
        for (int part = 0; part < count; part++) {
            PacketDistributor.sendToPlayer(player, new State(id, part, count, json.substring(part * CHUNK, Math.min(json.length(), (part + 1) * CHUNK))));
        }
    }
}
