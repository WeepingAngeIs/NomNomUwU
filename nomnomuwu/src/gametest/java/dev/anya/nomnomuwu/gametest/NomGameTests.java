package dev.anya.nomnomuwu.gametest;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import dev.anya.nomnomuwu.FoodCatalog;
import dev.anya.nomnomuwu.NomData;
import dev.anya.nomnomuwu.NomNetwork;
import dev.anya.nomnomuwu.NomProgress;
import dev.anya.nomnomuwu.NomSettings;

/**
 * Hosted integration tests. Two server-side player actors traverse the same
 * Player.interactOn -> NeoForge EntityInteract path as a normal use-entity packet.
 * They do not claim to be two connected clients or a rendering/latency test.
 */
@PrefixGameTestTemplate(false)
public final class NomGameTests {
    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void strangersFeedVanillaThroughInteraction(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("strangersFeedVanillaThroughInteraction");
        Pair p = pair(h, "feed");
        p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 2));
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 1, "exactly one bread consumed");
        eq(h, food(p.recipient), 10, "recipient receives bread nutrition");
        eq(h, food(p.giver), 5, "feeder does not receive recipient nutrition");
        check(h, record(p.recipient).discoveredFoods.contains("minecraft:bread"), "recipient earns own first taste");
        check(h, !record(p.giver).discoveredFoods.contains("minecraft:bread"), "feeding alone does not taste food for giver");
        eq(h, record(p.giver).foodsFed, 1, "giver co-op feeding counter");
        eq(h, record(p.recipient).feedingsReceived, 1, "recipient co-op feeding counter");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void recipientOptOutIsImmediateAndPersistent(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("recipientOptOutIsImmediateAndPersistent");
        Pair p = pair(h, "optout");
        command(h, p.recipient, "nom allowfeeding off", 0);
        check(h, !record(p.recipient).allowFeeding, "permission-free persistent opt-out command");
        p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 2));
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 2, "opt-out prevents consumption");
        eq(h, food(p.recipient), 5, "opt-out prevents hunger change");
        check(h, record(p.recipient).discoveredFoods.isEmpty(), "opt-out prevents taste credit");
        p.giver.setShiftKeyDown(true);
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 2, "opt-out also prevents sharing");
        NomData restored = roundTrip(h);
        check(h, !restored.player(p.recipient.getUUID()).allowFeeding, "opt-out survives save/load representation");
        command(h, p.recipient, "nom allowfeeding on", 0);
        p.giver.setShiftKeyDown(false);
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 1, "opt-in applies immediately; rejection did not spend cooldown");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void deliberateShareConsumesOneAndCreditsBoth(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("deliberateShareConsumesOneAndCreditsBoth");
        Pair p = pair(h, "share");
        p.giver.setShiftKeyDown(true);
        p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE, 2));
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 1, "one apple feeds the pair");
        eq(h, food(p.giver), 7, "giver receives half apple nutrition");
        eq(h, food(p.recipient), 7, "recipient receives half apple nutrition");
        near(h, p.giver.getFoodData().getSaturationLevel(), 1.2F, "giver half saturation");
        near(h, p.recipient.getFoodData().getSaturationLevel(), 1.2F, "recipient half saturation");
        FakePlayer nativeControl = actor(h, "NativeApple", 5.0);
        new ItemStack(Items.APPLE).finishUsingItem(h.getLevel(), nativeControl);
        near(h, p.giver.getFoodData().getSaturationLevel() * 2.0,
                nativeControl.getFoodData().getSaturationLevel(), "split saturation is half native consumption");
        check(h, record(p.giver).discoveredFoods.contains("minecraft:apple"), "giver's first taste counted");
        check(h, record(p.recipient).discoveredFoods.contains("minecraft:apple"), "recipient's first taste counted");
        eq(h, record(p.giver).foodsShared, 1, "giver shared-meal counter");
        eq(h, record(p.recipient).sharesReceived, 1, "recipient shared-meal counter");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void oddModdedMealKeepsExactHalvesAcrossPersistence(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("oddModdedMealKeepsExactHalvesAcrossPersistence");
        Pair p = pair(h, "odd");
        p.giver.setShiftKeyDown(true);
        p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NomTestMod.ODD_MEAL.get(), 2));
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, food(p.giver), 7, "first odd half gives two whole hunger points");
        eq(h, food(p.recipient), 7, "recipient first odd half gives two whole points");
        eq(h, record(p.giver).halfNutritionRemainder, 1, "giver banks exact half-point");
        eq(h, record(p.recipient).halfNutritionRemainder, 1, "recipient banks exact half-point");
        near(h, p.giver.getFoodData().getSaturationLevel(), 2.0F, "odd modded meal half saturation");
        check(h, record(p.giver).discoveredFoods.contains("nomnomuwu_test:odd_meal"), "modded first taste counted");
        NomData loaded = roundTrip(h);
        eq(h, loaded.player(p.giver.getUUID()).halfNutritionRemainder, 1, "fraction survives serialization");
        h.runAtTickTime(25, () -> {
            p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
            eq(h, food(p.giver), 10, "two odd halves total exactly five points");
            eq(h, food(p.recipient), 10, "recipient also totals exactly five points");
            eq(h, record(p.giver).halfNutritionRemainder, 0, "fraction spent exactly once");
            eq(h, record(p.recipient).halfNutritionRemainder, 0, "recipient fraction spent exactly once");
            eq(h, record(p.giver).discoveredFoods.size(), 1, "repeat taste never duplicates progress");
            h.succeed();
        });
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void duplicateAndOffhandCallsCannotDoubleConsume(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("duplicateAndOffhandCallsCannotDoubleConsume");
        Pair p = pair(h, "repeat");
        p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 3));
        p.giver.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.APPLE, 2));
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        p.giver.interactOn(p.recipient, InteractionHand.OFF_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 2, "same-tick duplicate consumes once");
        eq(h, p.giver.getOffhandItem().getCount(), 2, "offhand follow-up cannot double-feed");
        eq(h, food(p.recipient), 10, "duplicate cannot double nutrition");
        eq(h, record(p.recipient).discoveredFoods.size(), 1, "duplicate cannot double discovery");
        eq(h, record(p.giver).foodsFed, 1, "duplicate cannot farm co-op counter");
        h.runAtTickTime(25, () -> {
            p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
            eq(h, p.giver.getMainHandItem().getCount(), 1, "cooldown expires for a later real action");
            eq(h, food(p.recipient), 15, "later eligible action feeds normally");
            eq(h, record(p.recipient).discoveredFoods.size(), 1, "later repeat still has one unique taste");
            h.succeed();
        });
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void moddedContainerReturnsExactlyOnceToGiver(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("moddedContainerReturnsExactlyOnceToGiver");
        Pair p = pair(h, "bowl");
        p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NomTestMod.BOXED_MEAL.get(), 2));
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 1, "one modded container meal consumed");
        eq(h, inventoryCount(p.giver, Items.BOWL), 1, "one bowl returned to giver");
        eq(h, inventoryCount(p.recipient, Items.BOWL), 0, "recipient does not duplicate container");
        eq(h, food(p.recipient), 9, "modded container food nutrition");
        check(h, record(p.recipient).discoveredFoods.contains("nomnomuwu_test:boxed_meal"), "modded container discovery");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void sharedContainerMealReturnsOneContainer(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("sharedContainerMealReturnsOneContainer");
        Pair p = pair(h, "sharebowl");
        p.giver.setShiftKeyDown(true);
        p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NomTestMod.BOXED_MEAL.get(), 2));
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 1, "shared container meal consumed once");
        eq(h, inventoryCount(p.giver, Items.BOWL), 1, "shared meal returns one bowl total");
        eq(h, inventoryCount(p.recipient, Items.BOWL), 0, "sharing never duplicates bowl");
        eq(h, food(p.giver), 7, "giver receives half modded meal");
        eq(h, food(p.recipient), 7, "recipient receives half modded meal");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void harmfulAndCustomFoodsFailBeforeConsumption(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("harmfulAndCustomFoodsFailBeforeConsumption");
        Pair p = pair(h, "unsafe");
        NomTestMod.CUSTOM_FINISH_CALLS.set(0);
        for (Item item : new Item[] {NomTestMod.TOXIC_MEAL.get(), NomTestMod.CUSTOM_MEAL.get(),
                Items.CHORUS_FRUIT, Items.SUSPICIOUS_STEW, Items.HONEY_BOTTLE}) {
            p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item, 2));
            p.giver.setShiftKeyDown(false);
            p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
            eq(h, p.giver.getMainHandItem().getCount(), 2, "unsafe direct food not consumed: " + item);
            p.giver.setShiftKeyDown(true);
            p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
            eq(h, p.giver.getMainHandItem().getCount(), 2, "unsafe shared food not consumed: " + item);
        }
        eq(h, food(p.giver), 5, "unsafe foods do not change giver nutrition");
        eq(h, food(p.recipient), 5, "unsafe foods do not change recipient nutrition");
        check(h, !p.recipient.hasEffect(MobEffects.POISON), "no poison copied to recipient");
        check(h, !p.recipient.hasEffect(MobEffects.MOVEMENT_SPEED), "custom finish effects are not invoked blindly");
        eq(h, NomTestMod.CUSTOM_FINISH_CALLS.get(), 0, "custom finishUsingItem not called");
        check(h, record(p.recipient).discoveredFoods.isEmpty(), "rejected foods never award discovery");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void beneficialEffectUsesNativeConsumptionOnlyOnce(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("beneficialEffectUsesNativeConsumptionOnlyOnce");
        Pair p = pair(h, "golden");
        p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GOLDEN_APPLE, 2));
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 1, "one golden apple consumed");
        eq(h, food(p.recipient), 9, "golden apple nutrition belongs to recipient");
        check(h, p.recipient.hasEffect(MobEffects.REGENERATION), "native beneficial effect applied to recipient");
        check(h, p.recipient.hasEffect(MobEffects.ABSORPTION), "native absorption applied to recipient");
        check(h, !p.giver.hasEffect(MobEffects.REGENERATION), "beneficial effect not copied to giver");
        Pair shared = pair(h, "goldshare");
        shared.giver.setShiftKeyDown(true);
        shared.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GOLDEN_APPLE, 2));
        shared.giver.interactOn(shared.recipient, InteractionHand.MAIN_HAND);
        eq(h, shared.giver.getMainHandItem().getCount(), 2, "effectful meal cannot be shared into duplicated effects");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void changingEffectSupplierCannotReplaceValidatedEffect(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("changingEffectSupplierCannotReplaceValidatedEffect");
        Pair p = pair(h, "freezeeffect");
        p.giver.setItemInHand(InteractionHand.MAIN_HAND,
                new ItemStack(NomTestMod.CHANGING_EFFECT_MEAL.get(), 2));
        // Registry synchronization can inspect food components before tests start.
        // Reset immediately before the interaction under test.
        NomTestMod.ALTERNATING_EFFECT_READS.set(0);
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 1, "one checked meal consumed");
        eq(h, food(p.recipient), 9, "checked food nutrition applied");
        check(h, p.recipient.hasEffect(MobEffects.MOVEMENT_SPEED), "validated beneficial effect applied");
        check(h, !p.recipient.hasEffect(MobEffects.POISON), "later poison value cannot replace validated effect");
        check(h, !p.giver.hasEffect(MobEffects.MOVEMENT_SPEED), "checked effect applies only to recipient");
        eq(h, NomTestMod.ALTERNATING_EFFECT_READS.get(), 1,
                "mod-supplied effect factory evaluated once and its result frozen");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void eligibilityRejectsRangeFullnessAndNonfoodBeforeConsume(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("eligibilityRejectsRangeFullnessAndNonfoodBeforeConsume");
        Pair p = pair(h, "eligible");
        p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 2));
        p.recipient.getFoodData().setFoodLevel(20);
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 2, "full recipient cannot consume offered food");
        p.recipient.getFoodData().setFoodLevel(5);
        p.recipient.setPos(p.giver.getX() + 20, p.giver.getY(), p.giver.getZ());
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 2, "out-of-range recipient cannot consume food");
        p.recipient.setPos(p.giver.getX() + 1, p.giver.getY(), p.giver.getZ());
        p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE, 2));
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 2, "nonfood untouched");
        p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 2));
        p.giver.getFoodData().setFoodLevel(20);
        p.giver.setShiftKeyDown(true);
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 2, "shared meal requires both participants eligible");
        check(h, record(p.recipient).discoveredFoods.isEmpty(), "failed eligibility gives no discovery");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void invalidFoodComponentsFailWithoutConsumption(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("invalidFoodComponentsFailWithoutConsumption");
        Pair p = pair(h, "invalid");
        FoodProperties[] invalid = new FoodProperties[] {
            new FoodProperties(0, 0.0F, false, 1.6F, Optional.empty(), List.of()),
            new FoodProperties(-1, 0.0F, false, 1.6F, Optional.empty(), List.of()),
            new FoodProperties(Integer.MAX_VALUE, 0.0F, false, 1.6F, Optional.empty(), List.of()),
            new FoodProperties(4, Float.NaN, false, 1.6F, Optional.empty(), List.of()),
            new FoodProperties(4, Float.POSITIVE_INFINITY, false, 1.6F, Optional.empty(), List.of())
        };
        for (FoodProperties properties : invalid) {
            ItemStack malformed = new ItemStack(Items.APPLE, 2);
            malformed.set(DataComponents.FOOD, properties);
            p.giver.setItemInHand(InteractionHand.MAIN_HAND, malformed);
            p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
            eq(h, p.giver.getMainHandItem().getCount(), 2, "invalid values never consume input");
        }
        eq(h, food(p.recipient), 5, "invalid values cannot change nutrition");
        check(h, Float.isFinite(p.recipient.getFoodData().getSaturationLevel()), "invalid values cannot poison hunger state");
        check(h, record(p.recipient).discoveredFoods.isEmpty(), "invalid values cannot award discovery");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void progressHeartsAndOptOutSurvivePlayerReplacement(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("progressHeartsAndOptOutSurvivePlayerReplacement");
        Pair p = pair(h, "persist");
        NomProgress.onConsumed(p.recipient, new ItemStack(Items.APPLE));
        NomProgress.onConsumed(p.recipient, new ItemStack(Items.BREAD));
        NomProgress.onConsumed(p.recipient, new ItemStack(Items.CARROT));
        NomProgress.onConsumed(p.recipient, new ItemStack(Items.APPLE));
        NomProgress.addPermanentHearts(p.recipient, 2.0);
        NomProgress.setAllowFeeding(p.recipient, false);
        var before = record(p.recipient);
        eq(h, before.discoveredFoods.size(), 3, "three unique foods despite repeat");
        check(h, before.earnedHearts >= 1.0, "easy three-food milestone grants a heart");
        near(h, before.grantedHearts, 2.0, "operator grant independent of milestone hearts");
        NomData loaded = roundTrip(h);
        var restored = loaded.player(p.recipient.getUUID());
        check(h, restored.discoveredFoods.equals(before.discoveredFoods), "tastes serialize exactly");
        check(h, restored.earnedMilestones.equals(before.earnedMilestones), "milestone award IDs serialize exactly");
        near(h, restored.earnedHearts, before.earnedHearts, "earned hearts retained in saved data");
        near(h, restored.grantedHearts, before.grantedHearts, "granted hearts retained in saved data");
        check(h, !restored.allowFeeding, "recipient choice retained in saved data");
        FakePlayer replacement = new FakePlayer(h.getLevel(), p.recipient.getGameProfile());
        replacement.setGameMode(GameType.SURVIVAL);
        NomProgress.applyHearts(replacement);
        near(h, replacement.getAttributeValue(Attributes.MAX_HEALTH),
                20.0 + 2.0 * (before.earnedHearts + before.grantedHearts), "replacement with same UUID regains persistent hearts");
        NomProgress.applyHearts(replacement);
        near(h, replacement.getAttributeValue(Attributes.MAX_HEALTH),
                20.0 + 2.0 * (before.earnedHearts + before.grantedHearts), "reapplying heart modifier never stacks duplicates");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void percentageCommandsAreExplicitAndPermissionChecked(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("percentageCommandsAreExplicitAndPermissionChecked");
        Pair p = pair(h, "commands");
        CommandSourceStack nonop = p.giver.createCommandSourceStack().withPermission(0);
        boolean denied = false;
        try {
            h.getLevel().getServer().getCommands().getDispatcher().execute("nom hearts add @s 1", nonop);
        } catch (CommandSyntaxException expected) { denied = true; }
        check(h, denied, "nonoperator heart grant denied by command tree");
        near(h, record(p.giver).grantedHearts, 0.0, "denied command leaves grants unchanged");
        command(h, p.giver, "nom hearts add @s 1", 2);
        near(h, record(p.giver).grantedHearts, 1.0, "operator heart grant applies");
        command(h, p.giver, "nom progress set @s 50", 2);
        int eligible = FoodCatalog.snapshot(h.getLevel().getServer()).ids().size();
        eq(h, record(p.giver).progressOffset, Math.round(eligible * 0.5F), "set uses rounded percentage of actual food catalogue");
        check(h, record(p.giver).discoveredFoods.isEmpty(), "percentage adjustment does not invent tasted foods");
        double earned = record(p.giver).earnedHearts;
        command(h, p.giver, "nom progress add @s -100", 2);
        eq(h, record(p.giver).progressOffset, 0, "negative percentage points clamp effective progress to zero");
        near(h, record(p.giver).earnedHearts, earned, "permanent awarded hearts are not revoked by progress reduction");
        var dispatcher = h.getLevel().getServer().getCommands().getDispatcher();
        var suggestions = dispatcher.getCompletionSuggestions(dispatcher.parse("nom allowfeeding ", nonop)).join();
        check(h, suggestions.getList().stream().anyMatch(s -> s.getText().equals("off")), "feeding opt-out has tab completion");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void serverSettingsRejectInvalidPatchAtomically(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("serverSettingsRejectInvalidPatchAtomically");
        NomSettings settings = new NomSettings();
        String before = settings.toJson().toString();
        JsonObject invalid = new JsonObject();
        invalid.addProperty("defaultAllowFeeding", false);
        invalid.addProperty("cooldownTicks", -5);
        boolean rejected = false;
        try { settings.applyJson(invalid); } catch (IllegalArgumentException expected) { rejected = true; }
        check(h, rejected, "invalid cooldown rejected");
        check(h, settings.toJson().toString().equals(before), "mixed invalid settings patch is atomic");
        JsonObject bypass = new JsonObject();
        bypass.addProperty("safeSpecialFoodsOnly", false);
        rejected = false;
        try { settings.applyJson(bypass); } catch (IllegalArgumentException expected) { rejected = true; }
        check(h, rejected, "unsafe special-effect copying cannot be enabled through settings");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void cookbookRevealsRecipesOnlyAfterRecipientsTaste(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("cookbookRevealsRecipesOnlyAfterRecipientsTaste");
        Pair p = pair(h, "cookbook");
        JsonObject locked = NomNetwork.snapshot(p.recipient, "cookbook");
        eq(h, locked.getAsJsonArray("recipes").size(), 0, "fresh cookbook sends no recipe contents");
        check(h, locked.get("lockedRecipes").getAsInt() > 0, "food recipe discovery hints exist");
        for (var element : locked.getAsJsonArray("foods")) {
            check(h, element.getAsJsonObject().get("id").getAsString().isEmpty(), "undiscovered food IDs are withheld by default");
        }
        p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 2));
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        JsonObject unlocked = NomNetwork.snapshot(p.recipient, "cookbook");
        boolean breadRecipe = false;
        for (var element : unlocked.getAsJsonArray("recipes")) {
            JsonObject recipe = element.getAsJsonObject();
            check(h, recipe.get("resultId").getAsString().equals("minecraft:bread"), "only tasted result recipes revealed");
            if (recipe.get("id").getAsString().equals("minecraft:bread")) {
                breadRecipe = true;
                check(h, !recipe.getAsJsonArray("ingredients").isEmpty(), "revealed bread recipe includes ingredients");
            }
        }
        check(h, breadRecipe, "real feed unlocks vanilla bread recipe for recipient");
        check(h, unlocked.get("lockedRecipes").getAsInt() < locked.get("lockedRecipes").getAsInt(), "locked recipe count advances");
        eq(h, NomNetwork.snapshot(p.giver, "cookbook").getAsJsonArray("recipes").size(), 0,
                "feeding another player does not unlock giver's cookbook");
        h.succeed();
    }

    @GameTest(templateNamespace = NomTestMod.ID, template = "empty", timeoutTicks = 100)
    public static void clientActionsCannotGrantAuthorityAndOptOutIsImmediate(GameTestHelper h) {
        RuntimeIdentityProbe.gameTest("clientActionsCannotGrantAuthorityAndOptOutIsImmediate");
        Pair p = pair(h, "payload");
        check(h, !p.recipient.hasPermissions(2), "actor is an ordinary nonoperator");
        NomSettings settings = NomData.get(h.getLevel().getServer()).settings();
        String before = settings.toJson().toString();
        JsonObject values = new JsonObject();
        values.addProperty("cooldownTicks", 1);
        values.addProperty("heartsPerMilestone", 99);
        JsonObject maliciousSettings = new JsonObject();
        maliciousSettings.add("values", values);
        check(h, !NomNetwork.handleAction(p.recipient, "settings", maliciousSettings), "forged settings action denied");
        check(h, settings.toJson().toString().equals(before), "forged action leaves server settings intact");
        JsonObject open = new JsonObject();
        open.addProperty("view", "settings");
        check(h, !NomNetwork.handleAction(p.recipient, "open", open), "nonoperator cannot request settings screen");
        JsonObject grant = new JsonObject();
        grant.addProperty("amount", 99);
        check(h, !NomNetwork.handleAction(p.recipient, "hearts", grant), "no client action can grant hearts");
        near(h, record(p.recipient).bonusHearts(), 0.0, "forged request leaves heart balance intact");
        JsonObject optOut = new JsonObject();
        optOut.addProperty("enabled", false);
        optOut.addProperty("target", p.giver.getUUID().toString());
        check(h, NomNetwork.handleAction(p.recipient, "feeding", optOut), "own opt-out action accepted");
        check(h, !record(p.recipient).allowFeeding, "opt-out applied to sending player immediately");
        check(h, record(p.giver).allowFeeding, "forged target cannot change another player's choice");
        p.giver.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 2));
        p.giver.interactOn(p.recipient, InteractionHand.MAIN_HAND);
        eq(h, p.giver.getMainHandItem().getCount(), 2, "UI opt-out blocks very next actual interaction");
        h.succeed();
    }

    private static Pair pair(GameTestHelper h, String prefix) {
        FakePlayer giver = actor(h, prefix + "G", 2.0);
        FakePlayer recipient = actor(h, prefix + "R", 3.0);
        return new Pair(giver, recipient);
    }

    private static FakePlayer actor(GameTestHelper h, String name, double x) {
        String safeName = name.substring(0, Math.min(16, name.length()));
        FakePlayer player = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), safeName));
        player.setGameMode(GameType.SURVIVAL);
        BlockPos origin = h.absolutePos(new BlockPos(0, 1, 2));
        player.setPos(origin.getX() + x, origin.getY(), origin.getZ() + 0.5);
        player.getFoodData().setFoodLevel(5);
        player.getFoodData().setSaturation(0.0F);
        return player;
    }

    private static NomData.PlayerRecord record(ServerPlayer player) {
        return NomData.get(player.server).player(player.getUUID());
    }

    private static NomData roundTrip(GameTestHelper h) {
        var server = h.getLevel().getServer();
        CompoundTag tag = NomData.get(server).save(new CompoundTag(), server.registryAccess());
        return NomData.load(tag, server.registryAccess());
    }

    private static int food(ServerPlayer player) { return player.getFoodData().getFoodLevel(); }

    private static int inventoryCount(ServerPlayer player, Item item) {
        int count = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    private static void command(GameTestHelper h, ServerPlayer player, String text, int permission) {
        try {
            h.getLevel().getServer().getCommands().getDispatcher().execute(text,
                    player.createCommandSourceStack().withPermission(permission));
        } catch (CommandSyntaxException e) { h.fail("Command failed: " + text + ": " + e.getMessage()); }
    }

    private static void check(GameTestHelper h, boolean condition, String message) { h.assertTrue(condition, message); }
    private static void eq(GameTestHelper h, int actual, int expected, String message) {
        check(h, actual == expected, message + ": expected " + expected + ", got " + actual);
    }
    private static void near(GameTestHelper h, double actual, double expected, String message) {
        check(h, Math.abs(actual - expected) < 0.0001, message + ": expected " + expected + ", got " + actual);
    }
    private record Pair(FakePlayer giver, FakePlayer recipient) {}
}
