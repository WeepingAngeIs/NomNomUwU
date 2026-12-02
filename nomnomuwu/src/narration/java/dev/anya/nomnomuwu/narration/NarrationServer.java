package dev.anya.nomnomuwu.narration;

import com.google.gson.JsonObject;
import dev.anya.nomnomuwu.NomData;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static dev.anya.nomnomuwu.narration.NarrationFiles.*;

/** A fresh connected world supplies one ordinary meal; discovery is never seeded. */
public final class NarrationServer {
    private static final boolean WORLD_VIEW = Boolean.getBoolean("nomnomuwu.worldView");
    private static MinecraftServer server;
    private static ServerPlayer player;
    private static boolean prepared, discovered, finished;
    private static int sceneCommandId;
    private static final long START = System.nanoTime();
    public static void started(ServerStartedEvent event) {
        server = event.getServer();
        try {
            require(server.isDedicatedServer() && server.getPlayerList().getPlayers().isEmpty(), "FRESH_DEDICATED_SERVER_REQUIRED");
            NarrationRuntimeProof.checkpoint("dedicated-server-started");
            for (String command : new String[] {"gamerule doMobSpawning false", "gamerule doDaylightCycle false",
                    "gamerule doWeatherCycle false", "gamerule naturalRegeneration false", "gamerule doInsomnia false",
                    "gamerule sendCommandFeedback false", "time set day", "weather clear", "setworldspawn 0 81 0"})
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
            for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) {
                server.overworld().setBlockAndUpdate(new BlockPos(x, 80, z), Blocks.SMOOTH_STONE.defaultBlockState());
                for (int y = 81; y <= 85; y++) server.overworld().setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
            }
            if (WORLD_VIEW) {
                for (int x = -14; x <= 14; x++) for (int z = -6; z <= 14; z++)
                    server.overworld().setBlockAndUpdate(new BlockPos(x, 80, z),
                            ((x + z) % 3 == 0 ? Blocks.MOSS_BLOCK : Blocks.STONE_BRICKS).defaultBlockState());
                for (int side : new int[] {-1, 1}) {
                    for (int x : new int[] {4, 12}) for (int y = 81; y <= 86; y++)
                        server.overworld().setBlockAndUpdate(new BlockPos(side * x, y, 8), Blocks.OAK_LOG.defaultBlockState());
                    for (int x = 4; x <= 12; x++)
                        server.overworld().setBlockAndUpdate(new BlockPos(side * x, 86, 8), Blocks.OAK_LEAVES.defaultBlockState());
                }
                scene(0);
            }
            JsonObject ready = new JsonObject(); ready.addProperty("ready", true); write("server-ready.json", ready);
        } catch (Throwable failure) { finished = true; fail("server", failure); }
    }
    public static void tick(ServerTickEvent.Post event) {
        if (finished || server == null || event.getServer() != server) return;
        try {
            require(System.nanoTime() - START < 720_000_000_000L, "NARRATION_SERVER_TIMEOUT");
            if (!prepared) {
                player = server.getPlayerList().getPlayerByName("NomNarrator");
                if (player == null) return;
                require(!(player instanceof FakePlayer) && server.getPlayerList().getPlayerCount() == 1,
                        "ONE_REAL_NARRATION_CLIENT_REQUIRED");
                Connection connection = connection(player);
                require(connection.isConnected() && !connection.isMemoryConnection()
                        && connection.getRemoteAddress() instanceof InetSocketAddress address
                        && address.getAddress().isLoopbackAddress(), "REAL_LOOPBACK_CONNECTION_REQUIRED");
                var record = NomData.get(server).player(player.getUUID());
                require(record.discoveredFoods.isEmpty() && record.progressOffset == 0 && record.grantedHearts == 0,
                        "NARRATION_PLAYER_MUST_BE_FRESH");
                player.teleportTo(server.overworld(), 0.5, 81, 0.5, 0, 0);
                player.getInventory().selected = 0;
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD));
                player.getFoodData().setFoodLevel(8); player.getFoodData().setSaturation(0);
                player.containerMenu.broadcastChanges();
                if (WORLD_VIEW) server.getPlayerList().op(player.getGameProfile());
                NarrationRuntimeProof.checkpoint("real-client-connected");
                JsonObject ready = new JsonObject(); ready.addProperty("ready", true);
                ready.addProperty("initial_discoveries", 0); ready.addProperty("setup_food", "minecraft:bread");
                write("meal-ready.json", ready); prepared = true;
            }
            if (!discovered) {
                var record = NomData.get(server).player(player.getUUID());
                if (!record.discoveredFoods.contains("minecraft:bread")) return;
                require(player.getMainHandItem().isEmpty() && record.discoveredFoods.size() == 1
                        && record.progressOffset == 0 && record.grantedHearts == 0, "NARRATION_DISCOVERY_NOT_ORDINARY_MEAL");
                JsonObject food = new JsonObject(); food.addProperty("status", "passed");
                food.addProperty("distinct_foods", 1); food.addProperty("consumed", "minecraft:bread");
                food.addProperty("progress_seeded", false); write("food-ready.json", food);
                NarrationRuntimeProof.checkpoint("ordinary-bread-discovered"); discovered = true;
            }
            if (WORLD_VIEW) {
                JsonObject sceneCommand = read("scene-command.json");
                if (sceneCommand != null && sceneCommand.get("id").getAsInt() > sceneCommandId) {
                    int state = sceneCommand.get("state").getAsInt();
                    require(state == 0 || state == 1, "INVALID_DISPOSABLE_SCENE_STATE");
                    scene(state); sceneCommandId = sceneCommand.get("id").getAsInt();
                    // Probe setup only, requested while the client is in the world.
                    // Live marker changes behind an open book never reposition the camera.
                    if (sceneCommand.has("resetView") && sceneCommand.get("resetView").getAsBoolean())
                        player.teleportTo(server.overworld(), 0.5, 81, 0.5, 0, 0);
                    JsonObject ack = new JsonObject();
                    ack.addProperty("id", sceneCommandId); ack.addProperty("state", state);
                    ack.addProperty("serverGameTime", server.overworld().getGameTime());
                    ack.addProperty("vanillaFixtureBlocksOnly", true);
                    write("scene-ack.json", ack);
                }
            }
            JsonObject client = read("client-result.json");
            if (client != null && "passed".equals(client.get("status").getAsString())) {
                NarrationRuntimeProof.checkpoint("complete");
                JsonObject result = new JsonObject(); result.addProperty("status", "passed");
                result.addProperty("real_connected_clients", 1); result.addProperty("transport", "tcp-loopback");
                result.addProperty("world", "fresh-disposable-fixture"); result.addProperty("ordinary_food_discovery", true);
                result.addProperty("two_client_regression_rerun", false); write("server-result.json", result); finished = true;
            }
        } catch (Throwable failure) { finished = true; fail("server", failure); }
    }
    private static void scene(int state) {
        for (int side : new int[] {-1, 1}) for (int x = 5; x <= 11; x++) for (int y = 81; y <= 85; y++)
            server.overworld().setBlockAndUpdate(new BlockPos(side * x, y, 8),
                    (state == 0 ? Blocks.EMERALD_BLOCK : Blocks.REDSTONE_BLOCK).defaultBlockState());
    }
    private static Connection connection(ServerPlayer player) throws Exception {
        for (Class<?> type = player.connection.getClass(); type != null; type = type.getSuperclass())
            for (Field field : type.getDeclaredFields()) if (Connection.class.isAssignableFrom(field.getType())) {
                field.setAccessible(true); return (Connection) field.get(player.connection);
            }
        throw new IllegalStateException("CANNOT_VERIFY_CLIENT_TRANSPORT");
    }
}
