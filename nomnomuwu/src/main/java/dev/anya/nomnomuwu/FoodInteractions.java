package dev.anya.nomnomuwu;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.ArrayList;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** One authoritative transaction per interaction. No C2S payload can grant nutrition. */
public final class FoodInteractions {
    private static final Map<UUID, Long> NEXT_MEAL = new HashMap<>();
    private static final Set<UUID> ACTIVE = new HashSet<>();
    private static final Map<Class<?>, Boolean> STANDARD_USE = new HashMap<>();

    private FoodInteractions() {}

    public enum Result { FED, SHARED, DISABLED, OPTED_OUT, TOO_FAR, NOT_ELIGIBLE, FULL, COOLDOWN, UNSUPPORTED }

    public static void clearCooldowns() { NEXT_MEAL.clear(); ACTIVE.clear(); }
    public static void forget(UUID id) { NEXT_MEAL.remove(id); ACTIVE.remove(id); }

    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof Player)) return;
        ItemStack held = event.getItemStack();
        if (!looksLikeFood(held, event.getEntity())) return;
        // Claim this interaction on both sides, including refusals: never fall through into self-eating.
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        if (event.getEntity() instanceof ServerPlayer giver && event.getTarget() instanceof ServerPlayer recipient) {
            attempt(giver, recipient, event.getHand(), giver.isShiftKeyDown());
        }
    }

    private static boolean looksLikeFood(ItemStack stack, Player player) {
        if (stack.isEmpty()) return false;
        try { return stack.getFoodProperties(player) != null; }
        catch (RuntimeException ex) { return stack.has(net.minecraft.core.component.DataComponents.FOOD); }
    }

    public static Result attempt(ServerPlayer giver, ServerPlayer recipient, InteractionHand hand, boolean share) {
        NomData data = NomData.get(giver.getServer());
        NomSettings cfg = data.settings();
        if ((!share && !cfg.feedingEnabled) || (share && !cfg.sharingEnabled)) return refuse(giver, Result.DISABLED, "This server has disabled that meal action.");
        if (giver == recipient || !giver.isAlive() || !recipient.isAlive() || giver.isSpectator() || recipient.isSpectator()
                || recipient.isCreative() || giver.isUsingItem() || recipient.isUsingItem()) {
            return refuse(giver, Result.NOT_ELIGIBLE, "Both players must be ready for a meal.");
        }
        if (giver.level() != recipient.level() || giver.distanceToSqr(recipient) > cfg.feedRange * cfg.feedRange
                || !giver.hasLineOfSight(recipient)) return refuse(giver, Result.TOO_FAR, "Move closer, with a clear view of your friend.");
        // Preference is read now, never cached. It protects sharing as well as feeding.
        if (!NomProgress.allowFeeding(recipient)) return refuse(giver, Result.OPTED_OUT, "This player has turned receiving meals off.");
        long now = giver.getServer().overworld().getGameTime();
        if (ACTIVE.contains(giver.getUUID()) || ACTIVE.contains(recipient.getUUID())
                || now < NEXT_MEAL.getOrDefault(giver.getUUID(), Long.MIN_VALUE)
                || now < NEXT_MEAL.getOrDefault(recipient.getUUID(), Long.MIN_VALUE)) {
            return refuse(giver, Result.COOLDOWN, "One moment between meals.");
        }
        ItemStack source = giver.getItemInHand(hand);
        if (source.isEmpty()) return Result.NOT_ELIGIBLE;
        ItemStack original = source.copyWithCount(1);
        FoodProperties food;
        try { food = original.getFoodProperties(recipient); }
        catch (RuntimeException ex) { return refuse(giver, Result.UNSUPPORTED, "This food needs its own eating interaction."); }
        if (!validFood(food)) return refuse(giver, Result.UNSUPPORTED, "This food has unsupported nutrition values; eat it normally.");
        ItemStack container;
        try {
            if (!standardUse(original.getItem())) return refuse(giver, Result.UNSUPPORTED, "This special food must be eaten normally.");
            container = remainder(original, food);
            food = freezeSafeFood(food);
        } catch (RuntimeException ex) {
            return refuse(giver, Result.UNSUPPORTED, "This food's effects could not be checked; eat it normally.");
        }
        if (food == null) return refuse(giver, Result.UNSUPPORTED, "This special food must be eaten normally.");
        if (share && (!food.effects().isEmpty() || !sameFoodValues(food, original, giver))) return refuse(giver, Result.UNSUPPORTED, "Only ordinary, effect-free meals can be split.");
        if (!recipient.canEat(food.canAlwaysEat()) || (share && (!giver.getFoodData().needsFood() || !recipient.getFoodData().needsFood()))) {
            return refuse(giver, Result.FULL, share ? "Both players need room for half a meal." : "This player is already full.");
        }
        if (!container.isEmpty() && (container.getCount() != 1 || looksLikeFood(container, giver))) {
            return refuse(giver, Result.UNSUPPORTED, "This food's container needs explicit support; eat it normally.");
        }
        ACTIVE.add(giver.getUUID()); ACTIVE.add(recipient.getUUID());
        NEXT_MEAL.put(giver.getUUID(), now + cfg.cooldownTicks);
        NEXT_MEAL.put(recipient.getUUID(), now + cfg.cooldownTicks);
        try {
            // Reserve exactly one real item before side effects, preventing reentrant duplicate meals.
            source.shrink(1);
            if (share) {
                giveHalf(giver, food, data);
                giveHalf(recipient, food, data);
                returnContainer(giver, container);
                NomProgress.onConsumed(giver, original);
                NomProgress.onConsumed(recipient, original);
                NomProgress.recordSharing(giver, recipient);
                giver.displayClientMessage(Component.literal("Shared a meal with " + recipient.getScoreboardName() + "."), true);
                recipient.displayClientMessage(Component.literal(giver.getScoreboardName() + " shared a meal with you."), true);
            } else {
                // Execute the exact properties approved above through native Player.eat.
                // Re-entering Item.finishUsingItem would re-read dynamic properties/suppliers.
                // Conversions were captured separately; no recipient inventory slot is touched.
                recipient.eat(recipient.level(), original.copy(), food);
                returnContainer(giver, container);
                NomProgress.onConsumed(recipient, original);
                NomProgress.recordFeeding(giver, recipient);
                giver.displayClientMessage(Component.literal("Fed " + recipient.getScoreboardName() + "."), true);
                recipient.displayClientMessage(Component.literal(giver.getScoreboardName() + " fed you. Meals: /nom allowfeeding off"), true);
            }
            giver.containerMenu.broadcastChanges();
            recipient.containerMenu.broadcastChanges();
            giver.level().playSound(null, recipient.blockPosition(), SoundEvents.PLAYER_BURP, SoundSource.PLAYERS, 0.35F, 1.15F);
            NomNetwork.sync(giver); NomNetwork.sync(recipient);
            return share ? Result.SHARED : Result.FED;
        } catch (RuntimeException ex) {
            com.mojang.logging.LogUtils.getLogger().error("NomNomUwU meal callback failed for {}. Reserved meal is not refunded to prevent duplicate effects.",
                    BuiltInRegistries.ITEM.getKey(original.getItem()), ex);
            return refuse(giver, Result.UNSUPPORTED, "A food handler failed. The reserved meal was used; check the server log.");
        } finally {
            ACTIVE.remove(giver.getUUID()); ACTIVE.remove(recipient.getUUID());
        }
    }

    private static boolean validFood(FoodProperties food) {
        return food != null && food.nutrition() > 0 && food.nutrition() <= 40
                && Float.isFinite(food.saturation()) && food.saturation() >= 0 && food.saturation() <= 20;
    }

    private static boolean sameFoodValues(FoodProperties other, ItemStack stack, ServerPlayer giver) {
        try {
            FoodProperties own = stack.getFoodProperties(giver);
            return validFood(own) && own.nutrition() == other.nutrition()
                    && Float.compare(own.saturation(), other.saturation()) == 0 && own.effects().isEmpty();
        } catch (RuntimeException ex) { return false; }
    }

    private static FoodProperties freezeSafeFood(FoodProperties food) {
        var effects = new ArrayList<FoodProperties.PossibleEffect>();
        for (FoodProperties.PossibleEffect possible : food.effects()) {
            MobEffectInstance captured = possible.effect();
            var effect = captured.getEffect().value();
            var id = BuiltInRegistries.MOB_EFFECT.getKey(effect);
            if (id == null || !id.getNamespace().equals("minecraft") || effect.getCategory() != MobEffectCategory.BENEFICIAL
                    || !Float.isFinite(possible.probability()) || possible.probability() < 0 || possible.probability() > 1) return null;
            effects.add(new FoodProperties.PossibleEffect(() -> new MobEffectInstance(captured), possible.probability()));
        }
        return new FoodProperties(food.nutrition(), food.saturation(), food.canAlwaysEat(), food.eatSeconds(), Optional.empty(), effects);
    }

    private static boolean standardUse(Item item) {
        return STANDARD_USE.computeIfAbsent(item.getClass(), type -> {
            try {
                Method method = type.getMethod("finishUsingItem", ItemStack.class, Level.class, LivingEntity.class);
                Class<?> owner = method.getDeclaringClass();
                return owner == Item.class;
            } catch (ReflectiveOperationException ex) { return false; }
        });
    }

    private static ItemStack remainder(ItemStack stack, FoodProperties food) {
        return food.usingConvertsTo().map(ItemStack::copy).orElse(ItemStack.EMPTY);
    }

    private static void giveHalf(ServerPlayer player, FoodProperties food, NomData data) {
        NomData.PlayerRecord record = data.player(player.getUUID());
        int halfUnits = food.nutrition() + record.halfNutritionRemainder;
        int hunger = Math.min(20, player.getFoodData().getFoodLevel() + halfUnits / 2);
        record.halfNutritionRemainder = halfUnits % 2;
        player.getFoodData().setFoodLevel(hunger);
        // FoodProperties stores the final saturation amount in 1.21.1, not the builder's modifier.
        player.getFoodData().setSaturation(Math.min(hunger, player.getFoodData().getSaturationLevel() + food.saturation() / 2F));
        data.dirty();
    }

    private static void returnContainer(ServerPlayer giver, ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack remaining = stack.copy();
        if (!giver.getInventory().add(remaining)) giver.drop(remaining, false);
    }

    private static Result refuse(ServerPlayer giver, Result result, String message) {
        giver.displayClientMessage(Component.literal(message), true);
        return result;
    }
}
