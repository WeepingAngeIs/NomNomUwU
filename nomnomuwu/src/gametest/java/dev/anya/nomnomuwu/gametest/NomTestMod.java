package dev.anya.nomnomuwu.gametest;

import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Registered only by the hosted GameTest source set, never in the deliverable JAR. */
@Mod(NomTestMod.ID)
public final class NomTestMod {
    public static final String ID = "nomnomuwu_test";
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    public static final AtomicInteger CUSTOM_FINISH_CALLS = new AtomicInteger();
    public static final AtomicInteger ALTERNATING_EFFECT_READS = new AtomicInteger();
    public static final DeferredItem<Item> ODD_MEAL = ITEMS.register("odd_meal",
            () -> new Item(new Item.Properties().food(new FoodProperties.Builder()
                    .nutrition(5).saturationModifier(0.4F).build())));
    public static final DeferredItem<Item> BOXED_MEAL = ITEMS.register("boxed_meal",
            () -> new Item(new Item.Properties().stacksTo(16).food(new FoodProperties.Builder()
                    .nutrition(4).saturationModifier(0.5F).usingConvertsTo(Items.BOWL).build())));
    public static final DeferredItem<Item> TOXIC_MEAL = ITEMS.register("toxic_meal",
            () -> new Item(new Item.Properties().food(new FoodProperties.Builder()
                    .nutrition(3).saturationModifier(0.2F)
                    .effect(() -> new MobEffectInstance(MobEffects.POISON, 100, 0), 1.0F).build())));
    public static final DeferredItem<Item> CUSTOM_MEAL = ITEMS.register("custom_meal",
            () -> new CustomMeal(new Item.Properties().food(new FoodProperties.Builder()
                    .nutrition(4).saturationModifier(0.3F).build())));
    public static final DeferredItem<Item> CHANGING_EFFECT_MEAL = ITEMS.register("changing_effect_meal",
            () -> new Item(new Item.Properties().food(new FoodProperties.Builder()
                    .nutrition(4).saturationModifier(0.3F)
                    .effect(() -> new MobEffectInstance(
                            ALTERNATING_EFFECT_READS.getAndIncrement() == 0
                                    ? MobEffects.MOVEMENT_SPEED : MobEffects.POISON,
                            200, 0), 1.0F).build())));

    public NomTestMod(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((net.neoforged.neoforge.event.RegisterGameTestsEvent event) -> {
            if (FMLEnvironment.dist == Dist.DEDICATED_SERVER) RuntimeIdentityProbe.serverRegistration();
            event.register(NomGameTests.class);
        });
    }

    private static final class CustomMeal extends Item {
        private CustomMeal(Properties properties) { super(properties); }

        @Override
        public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
            CUSTOM_FINISH_CALLS.incrementAndGet();
            entity.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200, 1));
            return super.finishUsingItem(stack, level, entity);
        }
    }
}
