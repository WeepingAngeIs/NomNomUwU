package dev.anya.nomnomuwu.connected;

import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Hosted-only fixtures. This mod is never part of the distributed beta.3 JAR. */
@Mod(ConnectedTestMod.ID)
public final class ConnectedTestMod {
    public static final String ID = "nomnomuwu_connected";
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    public static final DeferredItem<Item> ODD_MEAL = ITEMS.register("odd_meal",
            () -> new Item(new Item.Properties().food(new FoodProperties.Builder()
                    .nutrition(5).saturationModifier(0.4F).build())));

    public ConnectedTestMod(IEventBus bus) {
        ITEMS.register(bus);
        if (FMLEnvironment.dist == Dist.DEDICATED_SERVER
                && Boolean.getBoolean("nomnomuwu.connected")) {
            NeoForge.EVENT_BUS.addListener(ConnectedServer::started);
            NeoForge.EVENT_BUS.addListener(ConnectedServer::stopped);
            NeoForge.EVENT_BUS.addListener(ConnectedServer::tick);
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, ConnectedServer::interacted);
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ConnectedServer::consumed);
        }
    }
}
