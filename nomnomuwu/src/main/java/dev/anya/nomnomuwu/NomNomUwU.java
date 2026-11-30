package dev.anya.nomnomuwu;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod(NomNomUwU.MODID)
public final class NomNomUwU {
    public static final String MODID = "nomnomuwu";

    public NomNomUwU(IEventBus modBus) {
        modBus.addListener(NomNetwork::register);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, FoodInteractions::onInteract);
        NeoForge.EVENT_BUS.addListener(this::consumed);
        NeoForge.EVENT_BUS.addListener(this::commands);
        NeoForge.EVENT_BUS.addListener(this::started);
        NeoForge.EVENT_BUS.addListener(this::stopped);
        NeoForge.EVENT_BUS.addListener(this::login);
        NeoForge.EVENT_BUS.addListener(this::logout);
        NeoForge.EVENT_BUS.addListener(this::respawn);
        NeoForge.EVENT_BUS.addListener(this::datapacks);
        NeoForge.EVENT_BUS.addListener(this::tick);
    }

    private void commands(RegisterCommandsEvent event) { NomCommands.register(event.getDispatcher()); }
    private void consumed(LivingEntityUseItemEvent.Finish event) {
        if (event.getEntity() instanceof ServerPlayer player) NomProgress.onConsumed(player, event.getItem());
    }
    private void started(ServerStartedEvent event) { FoodCatalog.rebuild(event.getServer()); }
    private void stopped(ServerStoppedEvent event) { FoodInteractions.clearCooldowns(); NomNetwork.clear(); }
    private void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        NomProgress.refresh(player);
        var data = NomData.get(player.getServer());
        var record = data.player(player.getUUID());
        if (!record.introduced) {
            record.introduced = true; data.dirty();
            player.sendSystemMessage(Component.literal("NomNomUwU: try new foods for lasting hearts. Open your journal with J or /nom journal."));
            player.sendSystemMessage(Component.literal("Receiving meals is " + (NomProgress.allowFeeding(player) ? "ON (including strangers). " : "OFF. "))
                    .append(Component.literal("[Turn meals OFF]").withStyle(style -> style.withColor(ChatFormatting.LIGHT_PURPLE)
                            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/nom allowfeeding off")))));
        }
        NomNetwork.sync(player);
    }
    private void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        FoodInteractions.forget(event.getEntity().getUUID()); NomNetwork.forget(event.getEntity().getUUID());
    }
    private void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) { NomProgress.applyHearts(player); NomNetwork.sync(player); }
    }
    private void datapacks(OnDatapackSyncEvent event) {
        if (event.getPlayer() == null) {
            FoodCatalog.rebuild(event.getPlayerList().getServer());
            NomNetwork.invalidateRecipes(event.getPlayerList().getServer());
            for (ServerPlayer player : event.getPlayerList().getPlayers()) NomProgress.refresh(player);
        }
    }
    private void tick(ServerTickEvent.Post event) {
        NomNetwork.flushSync(event.getServer());
        if (event.getServer().getTickCount() % 10 == 0) NomNetwork.sendNearbyHunger(event.getServer());
    }
}
