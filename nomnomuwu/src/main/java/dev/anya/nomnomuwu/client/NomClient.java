package dev.anya.nomnomuwu.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.anya.nomnomuwu.NomNetwork;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/** Client-only presentation. Every change to a player or server goes through NomNetwork. */
@EventBusSubscriber(modid = "nomnomuwu", value = Dist.CLIENT)
public final class NomClient {
    private static final KeyMapping JOURNAL = new KeyMapping("key.nomnomuwu.journal", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_J, "key.categories.nomnomuwu");
    private static final ResourceLocation PIXEL = ResourceLocation.fromNamespaceAndPath("nomnomuwu", "textures/gui/pixel.png");
    private static final Map<Integer, Hunger> HUNGER = new HashMap<>();
    private static JsonObject latest = new JsonObject();
    private static long hungerUpdated;
    private static double hungerRange = 8;
    private static String hungerVisibility = "targeted";
    private static boolean showHunger = true;
    private static boolean reducedMotion;
    private static boolean preferencesLoaded;

    private NomClient() {}

    public static void receive(String json) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread()) {
            minecraft.execute(() -> receive(json));
            return;
        }
        try {
            JsonObject snapshot = JsonParser.parseString(json).getAsJsonObject();
            String view = UiJson.text(snapshot, "view", "sync");
            if (view.equals("hunger")) {
                HUNGER.clear();
                hungerRange = Math.max(0, Math.min(32, UiJson.decimal(snapshot, "range", 8)));
                hungerVisibility = UiJson.text(snapshot, "visibility", "targeted");
                for (JsonElement value : UiJson.array(snapshot, "players")) {
                    if (!value.isJsonObject()) continue;
                    JsonObject data = value.getAsJsonObject();
                    int max = Math.max(1, Math.min(100, UiJson.number(data, "max", 20)));
                    HUNGER.put(UiJson.number(data, "id", -1), new Hunger(
                            Math.max(0, Math.min(max, UiJson.number(data, "hunger", 0))), max));
                }
                hungerUpdated = System.nanoTime();
                return;
            }
            latest = snapshot.deepCopy();
            if (view.equals("settings")) {
                minecraft.setScreen(new NomSettingsScreen(snapshot));
            } else if (minecraft.screen instanceof NomJournalScreen screen) {
                screen.update(snapshot);
            } else if (view.equals("journal") || view.equals("cookbook")) {
                minecraft.setScreen(new NomJournalScreen(snapshot, view.equals("cookbook") ? 2 : 0));
            } else if (minecraft.screen instanceof NomSettingsScreen settings) {
                settings.serverNotice(UiJson.text(snapshot, "message", ""));
            }
        } catch (RuntimeException ignored) {
            // Ignore a malformed optional display snapshot without changing gameplay state.
        }
    }

    public static void open(String view) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.getConnection() == null) return;
        JsonObject request = new JsonObject();
        request.addProperty("view", view);
        NomNetwork.sendAction("open", request);
    }

    static JsonObject latest() { return latest; }

    static boolean showHunger() {
        loadPreferences();
        return showHunger;
    }

    static void toggleHunger() {
        loadPreferences();
        showHunger = !showHunger;
        savePreferences();
    }

    public static boolean reducedMotion() {
        loadPreferences();
        return reducedMotion;
    }

    public static void toggleReducedMotion() {
        loadPreferences();
        reducedMotion = !reducedMotion;
        savePreferences();
    }

    /** Reloads only local display choices; it never changes a server or player record. */
    public static void reloadPreferences() {
        preferencesLoaded = false;
        showHunger = true;
        reducedMotion = false;
        loadPreferences();
    }

    private static void savePreferences() {
        Properties values = new Properties();
        values.setProperty("showHungerBars", Boolean.toString(showHunger));
        values.setProperty("reducedMotion", Boolean.toString(reducedMotion));
        Path file = preferenceFile();
        try {
            Files.createDirectories(file.getParent());
            try (Writer writer = Files.newBufferedWriter(file)) {
                values.store(writer, "NomNomUwU local display preferences");
            }
        } catch (IOException ignored) {
            // The session toggle still applies if the config directory is read-only.
        }
    }

    public static Path preferenceFile() {
        return FMLPaths.CONFIGDIR.get().resolve("nomnomuwu-client.properties");
    }

    private static void loadPreferences() {
        if (preferencesLoaded) return;
        preferencesLoaded = true;
        Path file = preferenceFile();
        if (!Files.isRegularFile(file)) return;
        Properties values = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            values.load(reader);
            showHunger = Boolean.parseBoolean(values.getProperty("showHungerBars", "true"));
            reducedMotion = Boolean.parseBoolean(values.getProperty("reducedMotion", "false"));
        } catch (IOException ignored) { }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            HUNGER.clear();
            latest = new JsonObject();
        }
        while (JOURNAL.consumeClick()) {
            if (minecraft.screen == null) open("journal");
        }
    }

    @SubscribeEvent
    public static void hungerBar(RenderNameTagEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!(event.getEntity() instanceof Player other) || minecraft.player == null || other == minecraft.player
                || minecraft.options.hideGui || !showHunger() || hungerVisibility.equals("off")
                || other.isSpectator() || other.isInvisibleTo(minecraft.player) || other.isCrouching()
                || minecraft.player.distanceToSqr(other) > hungerRange * hungerRange
                || !minecraft.player.hasLineOfSight(other)
                || System.nanoTime() - hungerUpdated > 4_000_000_000L) return;
        if (hungerVisibility.equals("targeted") && (!(minecraft.hitResult instanceof EntityHitResult hit)
                || hit.getEntity() != other)) return;
        Hunger hunger = HUNGER.get(other.getId());
        if (hunger == null) return;

        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(0, other.getBbHeight() + 0.82, 0);
        pose.mulPose(minecraft.getEntityRenderDispatcher().cameraOrientation());
        pose.scale(0.022F, -0.022F, 0.022F);
        Matrix4f matrix = pose.last().pose();
        VertexConsumer vertices = event.getMultiBufferSource().getBuffer(RenderType.text(PIXEL));
        // Text quads are sorted before drawing. Overlapping coplanar background,
        // empty and filled quads can cover each other as their sort order changes.
        // Tile the control with disjoint rectangles instead; every pixel has one owner.
        // A status indicator stays readable independently of the player's world light.
        int light = LightTexture.FULL_BRIGHT;
        int border = 0xFF17203C;
        rectangle(vertices, matrix, -22, -2, 22, 0, border, light);
        rectangle(vertices, matrix, -22, 3, 22, 5, border, light);
        rectangle(vertices, matrix, -22, 0, -20, 3, border, light);
        rectangle(vertices, matrix, 19, 0, 22, 3, border, light);
        double fraction = (double) hunger.value / hunger.max;
        for (int part = 0; part < 10; part++) {
            float x = -20 + part * 4;
            float filled = (float) Math.max(0, Math.min(1, fraction * 10 - part));
            float split = x + 3 * filled;
            if (filled > 0) rectangle(vertices, matrix, x, 0, split, 3, 0xFFF3B6D7, light);
            if (filled < 1) rectangle(vertices, matrix, split, 0, x + 3, 3, 0xFF514669, light);
            if (part < 9) rectangle(vertices, matrix, x + 3, 0, x + 4, 3, border, light);
        }
        pose.popPose();
    }

    private static void rectangle(VertexConsumer vertices, Matrix4f matrix, float x1, float y1, float x2,
                                  float y2, int color, int light) {
        vertices.addVertex(matrix, x1, y1, 0).setColor(color).setUv(0, 0).setLight(light);
        vertices.addVertex(matrix, x1, y2, 0).setColor(color).setUv(0, 1).setLight(light);
        vertices.addVertex(matrix, x2, y2, 0).setColor(color).setUv(1, 1).setLight(light);
        vertices.addVertex(matrix, x2, y1, 0).setColor(color).setUv(1, 0).setLight(light);
    }

    private record Hunger(int value, int max) {}

    @EventBusSubscriber(modid = "nomnomuwu", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent
        public static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> NomNetwork.setClientReceiver(NomClient::receive));
        }

        @SubscribeEvent
        public static void registerKeys(RegisterKeyMappingsEvent event) {
            event.register(JOURNAL);
        }
    }
}
