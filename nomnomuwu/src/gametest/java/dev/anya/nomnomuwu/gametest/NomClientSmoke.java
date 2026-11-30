package dev.anya.nomnomuwu.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.anya.nomnomuwu.NomSettings;
import dev.anya.nomnomuwu.client.NomClient;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/**
 * Hosted-only render check. Uses a fresh title-screen client, never opens a world,
 * and is excluded from the production JAR with the rest of this source set.
 */
@EventBusSubscriber(modid = NomTestMod.ID, value = Dist.CLIENT)
public final class NomClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("nomnomuwu.clientSmoke");
    private static final AtomicBoolean SCREENSHOT_FINISHED = new AtomicBoolean();
    private static final long STARTED = System.nanoTime();
    private static final List<String> CAPTURES = new ArrayList<>();
    private static int stage;
    private static int frames;
    private static int settingsPages;

    private NomClientSmoke() {}

    @SubscribeEvent
    public static void render(RenderFrameEvent.Post event) {
        if (!ENABLED || stage == 99) return;
        Minecraft minecraft = Minecraft.getInstance();
        try {
            if (System.nanoTime() - STARTED > 180_000_000_000L) throw new IllegalStateException("Client smoke timed out");
            if (minecraft.level != null || minecraft.player != null) throw new IllegalStateException("Client smoke must not open a world");
            switch (stage) {
                case 0 -> {
                    if (minecraft.getOverlay() != null || minecraft.screen == null) return;
                    minecraft.options.guiScale().set(2);
                    minecraft.resizeDisplay();
                    requireViewport(minecraft);
                    NomClient.receive(sample("journal").toString());
                    advance(1);
                }
                case 1 -> {
                    if (++frames < 10) return;
                    checkWidgets(minecraft.screen);
                    capture(minecraft, "nomnomuwu-journal-320x240.png");
                    advance(2);
                }
                case 2 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    button(minecraft.screen, "Cookbook").onPress();
                    advance(3);
                }
                case 3 -> {
                    if (++frames < 10) return;
                    checkWidgets(minecraft.screen);
                    capture(minecraft, "nomnomuwu-cookbook-320x240.png");
                    advance(4);
                }
                case 4 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    // The first revealed entry, inside the actual compact journal's list.
                    if (!minecraft.screen.mouseClicked(80, 110, 0)) throw new IllegalStateException("Revealed recipe did not open");
                    advance(5);
                }
                case 5 -> {
                    if (++frames < 10) return;
                    checkWidgets(minecraft.screen);
                    capture(minecraft, "nomnomuwu-recipe-320x240.png");
                    advance(6);
                }
                case 6 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    NomClient.receive(sample("settings").toString());
                    advance(7);
                }
                case 7 -> {
                    if (++frames < 10) return;
                    checkWidgets(minecraft.screen);
                    capture(minecraft, "nomnomuwu-settings-320x240.png");
                    advance(8);
                }
                case 8 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    checkWidgets(minecraft.screen);
                    settingsPages++;
                    Button next = button(minecraft.screen, ">");
                    if (next.active) {
                        next.onPress();
                        if (settingsPages > 32) throw new IllegalStateException("Settings pager did not terminate");
                    } else advance(9);
                }
                case 9 -> {
                    if (++frames < 10) return;
                    checkWidgets(minecraft.screen);
                    capture(minecraft, "nomnomuwu-settings-last-320x240.png");
                    advance(10);
                }
                case 10 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    requireViewport(minecraft);
                    JsonObject result = new JsonObject();
                    result.addProperty("passed", true);
                    result.addProperty("guiWidth", 320);
                    result.addProperty("guiHeight", 240);
                    result.addProperty("worldOpened", false);
                    result.addProperty("settingsPagesChecked", settingsPages);
                    JsonArray captures = new JsonArray();
                    CAPTURES.forEach(captures::add);
                    result.add("screenshots", captures);
                    Files.writeString(minecraft.gameDirectory.toPath().resolve("smoke-result.json"), result.toString());
                    System.out.println("NOMNOMUWU_CLIENT_SMOKE_PASS " + result);
                    advance(99);
                    minecraft.stop();
                }
                default -> throw new IllegalStateException("Unknown smoke stage " + stage);
            }
        } catch (Throwable failure) {
            System.err.println("NOMNOMUWU_CLIENT_SMOKE_FAIL stage=" + stage + " " + failure);
            failure.printStackTrace();
            stage = 99;
            // This class only runs in the explicitly enabled, disposable hosted smoke process.
            System.exit(1);
        }
    }

    private static void advance(int next) { stage = next; frames = 0; }

    private static void requireViewport(Minecraft minecraft) {
        if (minecraft.getWindow().getGuiScaledWidth() != 320 || minecraft.getWindow().getGuiScaledHeight() != 240) {
            throw new IllegalStateException("Expected 320x240 scaled viewport; got "
                    + minecraft.getWindow().getGuiScaledWidth() + "x" + minecraft.getWindow().getGuiScaledHeight());
        }
    }

    private static Button button(Screen screen, String label) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.getMessage().getString().equals(label)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing button: " + label));
    }

    private static void checkWidgets(Screen screen) {
        if (screen == null) throw new IllegalStateException("Missing smoke screen");
        List<AbstractWidget> widgets = new ArrayList<>();
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget widget && widget.visible) {
                if (widget.getX() < 0 || widget.getY() < 0 || widget.getX() + widget.getWidth() > screen.width
                        || widget.getY() + widget.getHeight() > screen.height) {
                    throw new IllegalStateException("Widget outside viewport: " + widget.getMessage().getString());
                }
                for (AbstractWidget prior : widgets) {
                    if (widget.getX() < prior.getX() + prior.getWidth() && widget.getX() + widget.getWidth() > prior.getX()
                            && widget.getY() < prior.getY() + prior.getHeight() && widget.getY() + widget.getHeight() > prior.getY()) {
                        throw new IllegalStateException("Overlapping widgets: " + prior.getMessage().getString()
                                + " / " + widget.getMessage().getString());
                    }
                }
                widgets.add(widget);
            }
        }
    }

    private static void capture(Minecraft minecraft, String name) throws IOException {
        Path screenshot = minecraft.gameDirectory.toPath().resolve("screenshots").resolve(name);
        Files.createDirectories(screenshot.getParent());
        Files.deleteIfExists(screenshot);
        SCREENSHOT_FINISHED.set(false);
        Screenshot.grab(minecraft.gameDirectory, name, minecraft.getMainRenderTarget(), message -> {
            try {
                if (!Files.isRegularFile(screenshot) || Files.size(screenshot) == 0) {
                    throw new IllegalStateException("Screenshot missing: " + name + " (" + message.getString() + ")");
                }
                CAPTURES.add(name);
                SCREENSHOT_FINISHED.set(true);
            } catch (IOException | RuntimeException failure) {
                failure.printStackTrace();
                System.exit(1);
            }
        });
    }

    private static JsonObject sample(String view) {
        JsonObject json = JsonParser.parseString("""
                {
                  "canConfigure": true,
                  "player": {"allowFeeding": false, "triedCount": 5, "eligibleCount": 76,
                    "progressCount": 5, "earnedHearts": 1, "nextMilestone": 8, "feeds": 11, "sharedMeals": 3},
                  "foods": [
                    {"id":"minecraft:apple", "name":"Apple", "category":"Fruit", "tried":true},
                    {"id":"minecraft:bread", "name":"Bread", "category":"Baked foods", "tried":true},
                    {"id":"minecraft:carrot", "name":"Carrot", "category":"Vegetables", "tried":true},
                    {"id":"minecraft:cooked_beef", "name":"Steak", "category":"Meals", "tried":true},
                    {"id":"nomnomuwu_test:odd_meal", "name":"Test modded meal", "category":"Modded foods", "tried":true},
                    {"id":"minecraft:melon_slice", "name":"Unknown", "category":"Fruit", "tried":false,
                      "hint":"Look for new fruit to gather and grow."}
                  ],
                  "recipes": [{"id":"minecraft:bread", "resultId":"minecraft:bread", "title":"Bread",
                    "kind":"Crafting", "ingredients":["3 × Wheat"], "details":["Place wheat across one row of a crafting table."]}],
                  "lockedRecipes": 23
                }
                """).getAsJsonObject();
        json.addProperty("view", view);
        json.add("settings", new NomSettings().toJson());
        return json;
    }
}
