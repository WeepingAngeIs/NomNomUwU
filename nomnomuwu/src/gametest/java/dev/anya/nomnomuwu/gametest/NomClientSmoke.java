package dev.anya.nomnomuwu.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.anya.nomnomuwu.NomSettings;
import dev.anya.nomnomuwu.client.NomClient;
import dev.anya.nomnomuwu.client.NomJournalScreen;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.glfw.GLFW;

/** Real hosted client rendering/input over synthetic snapshots. No world is opened. */
@EventBusSubscriber(modid = NomTestMod.ID, value = Dist.CLIENT)
public final class NomClientSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("nomnomuwu.clientSmoke");
    private static final AtomicBoolean SCREENSHOT_FINISHED = new AtomicBoolean(true);
    private static final long STARTED = System.nanoTime();
    private static final List<String> CAPTURES = new ArrayList<>();
    private static final JsonArray CAPTURE_DETAILS = new JsonArray();
    private static final Map<String, Boolean> CHECKS = new LinkedHashMap<>();
    private static long stageStarted = STARTED;
    private static int stage;
    private static int settingsPages;
    private static String midTurnCapture = "not_attempted";

    private NomClientSmoke() {}

    @SubscribeEvent
    public static void render(RenderFrameEvent.Post event) {
        if (!ENABLED || stage == 99) return;
        Minecraft minecraft = Minecraft.getInstance();
        try {
            require(System.nanoTime() - STARTED <= 180_000_000_000L, "Client smoke timed out");
            require(minecraft.level == null && minecraft.player == null, "Client smoke must not open a world");
            switch (stage) {
                case 0 -> {
                    if (minecraft.getOverlay() != null || minecraft.screen == null) return;
                    RuntimeIdentityProbe.clientReady();
                    minecraft.options.guiScale().set(2);
                    minecraft.resizeDisplay();
                    advance(1);
                }
                case 1 -> {
                    if (!viewport(minecraft, 320, 240) || !elapsed(150)) return;
                    NomClient.receive(sample("journal").toString());
                    advance(2);
                }
                case 2 -> {
                    if (!settled(minecraft.screen)) return;
                    if (NomClient.reducedMotion()) {
                        activate(minecraft.screen, "Motion: reduced");
                        advance(2);
                        return;
                    }
                    capture(minecraft, "journal", "nomnomuwu-journal-320x240.png");
                    advance(3);
                }
                case 3 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    activate(minecraft.screen, "Discover");
                    advance(4);
                }
                case 4 -> {
                    if (!settled(minecraft.screen)) return;
                    capture(minecraft, "discover", "nomnomuwu-discover-320x240.png");
                    advance(5);
                }
                case 5 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    activate(minecraft.screen, "Cookbook");
                    advance(6);
                }
                case 6 -> {
                    if (!settled(minecraft.screen)) return;
                    focus(minecraft.screen, button(minecraft.screen, "Bread"));
                    advance(7); // Render the visible keyboard-focus treatment before capture.
                }
                case 7 -> {
                    if (!elapsed(150)) return;
                    require(button(minecraft.screen, "Bread").isFocused(), "Recipe row lost keyboard focus");
                    capture(minecraft, "cookbook-focus", "nomnomuwu-cookbook-320x240.png");
                    advance(8);
                }
                case 8 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    key(minecraft.screen, GLFW.GLFW_KEY_ENTER);
                    require(minecraft.screen.getClass().getSimpleName().equals("NomRecipeScreen"), "Enter did not open the focused recipe");
                    CHECKS.put("recipeOpenedByKeyboard", true);
                    advance(9);
                }
                case 9 -> {
                    if (!settled(minecraft.screen)) return;
                    capture(minecraft, "recipe", "nomnomuwu-recipe-320x240.png");
                    advance(10);
                }
                case 10 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    key(minecraft.screen, GLFW.GLFW_KEY_ESCAPE);
                    journal(minecraft.screen);
                    activate(minecraft.screen, "Together");
                    advance(11);
                }
                case 11 -> {
                    if (!settled(minecraft.screen)) return;
                    capture(minecraft, "together", "nomnomuwu-together-320x240.png");
                    advance(12);
                }
                case 12 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    NomClient.receive(sample("settings").toString());
                    advance(13);
                }
                case 13 -> {
                    if (!settled(minecraft.screen)) return;
                    settingsPages = 1;
                    Button next = button(minecraft.screen, "Next page");
                    if (minecraft.screen.getFocused() != next) {
                        focus(minecraft.screen, next);
                        advance(13);
                        return;
                    }
                    capture(minecraft, "settings-first", "nomnomuwu-settings-320x240.png");
                    advance(14);
                }
                case 14 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    require(key(minecraft.screen, GLFW.GLFW_KEY_PAGE_DOWN), "PageDown did not change settings page");
                    CHECKS.put("pageKeysNavigation", true);
                    settingsPages++;
                    advance(15);
                }
                case 15 -> {
                    if (!settled(minecraft.screen)) return;
                    checkWidgets(minecraft.screen);
                    require(settingsPages <= 32, "Settings pager did not terminate");
                    Button next = button(minecraft.screen, "Next page");
                    if (next.active) {
                        focus(minecraft.screen, next);
                        key(minecraft.screen, GLFW.GLFW_KEY_ENTER);
                        settingsPages++;
                        advance(15);
                    } else {
                        capture(minecraft, "settings-last", "nomnomuwu-settings-last-320x240.png");
                        advance(16);
                    }
                }
                case 16 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    NomClient.receive(sample("journal").toString());
                    advance(17);
                }
                case 17 -> {
                    if (!settled(minecraft.screen)) return;
                    activate(minecraft.screen, "Motion: on");
                    require(NomClient.reducedMotion(), "Reduced-motion control did not enable preference");
                    Properties saved = new Properties();
                    try (Reader reader = Files.newBufferedReader(NomClient.preferenceFile())) { saved.load(reader); }
                    require("true".equals(saved.getProperty("reducedMotion")), "Reduced-motion setting was not saved");
                    NomClient.reloadPreferences();
                    require(NomClient.reducedMotion(), "Reduced-motion preference did not survive its real disk loader");
                    CHECKS.put("reducedMotionPersists", true);
                    activate(minecraft.screen, "Discover");
                    require(!journal(minecraft.screen).pageTurnActive(), "Reduced motion still starts tab animation");
                    focus(minecraft.screen, button(minecraft.screen, "Tried"));
                    require(key(minecraft.screen, GLFW.GLFW_KEY_PAGE_DOWN), "Reduced-motion page key was not handled");
                    require(!journal(minecraft.screen).pageTurnActive(), "Reduced motion still starts page animation");
                    CHECKS.put("reducedMotionSkipsAnimation", true);
                    advance(18);
                }
                case 18 -> {
                    if (!settled(minecraft.screen)) return;
                    capture(minecraft, "reduced-motion", "nomnomuwu-reduced-motion-320x240.png");
                    advance(19);
                }
                case 19 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    activate(minecraft.screen, "Motion: reduced");
                    require(!NomClient.reducedMotion(), "Normal page motion was not restored for animation check");
                    activate(minecraft.screen, "Tried");
                    GLFW.glfwSetWindowSize(minecraft.getWindow().getWindow(), 960, 640);
                    advance(20);
                }
                case 20 -> {
                    if (!viewport(minecraft, 480, 320) || !settled(minecraft.screen)) return;
                    CHECKS.put("windowResize", true);
                    capture(minecraft, "wide-spread", "nomnomuwu-book-spread-480x320.png");
                    advance(21);
                }
                case 21 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    activate(minecraft.screen, "Discover");
                    advance(22);
                }
                case 22 -> {
                    if (!settled(minecraft.screen)) return;
                    focus(minecraft.screen, button(minecraft.screen, "Tried"));
                    require(key(minecraft.screen, GLFW.GLFW_KEY_PAGE_DOWN), "PageDown did not navigate discovery pages");
                    require(journal(minecraft.screen).pageTurnActive(), "Normal motion did not begin a real page turn");
                    CHECKS.put("normalPageAnimationStarts", true);
                    advance(23);
                }
                case 23 -> {
                    NomJournalScreen book = journal(minecraft.screen);
                    float progress = book.pageTurnProgress();
                    if (book.pageTurnActive() && progress >= 0.20F && progress < 0.85F) {
                        capture(minecraft, "page-turn", "nomnomuwu-page-turn-480x320.png");
                        midTurnCapture = "captured_actual_animation_frame";
                        advance(24);
                    } else if (!book.pageTurnActive() || elapsed(1000)) {
                        midTurnCapture = "not_observed_between_rendered_frames";
                        advance(24); // Honest optional gap; never set a fake animation timestamp.
                    }
                }
                case 24 -> {
                    if (!SCREENSHOT_FINISHED.get() || !settled(minecraft.screen)) return;
                    minecraft.options.guiScale().set(1);
                    minecraft.resizeDisplay();
                    advance(25);
                }
                case 25 -> {
                    if (!viewport(minecraft, 960, 640) || !settled(minecraft.screen)) return;
                    CHECKS.put("guiScaleChange", true);
                    activate(minecraft.screen, "Cookbook");
                    advance(26);
                }
                case 26 -> {
                    if (!settled(minecraft.screen)) return;
                    EditBox search = search(minecraft.screen);
                    focus(minecraft.screen, search);
                    String emptyQuery = "zz_no_recipe";
                    type(minecraft, emptyQuery);
                    require(search(minecraft.screen).getValue().equals(emptyQuery), "Keyboard text did not reach search");
                    require(findButton(minecraft.screen, "Bread") == null, "Nonmatching search did not hide recipe");
                    for (int i = 0; i < emptyQuery.length(); i++) key(minecraft.screen, GLFW.GLFW_KEY_BACKSPACE);
                    type(minecraft, "bread");
                    require(search(minecraft.screen).getValue().equals("bread"), "Search could not be edited with the keyboard");
                    require(findButton(minecraft.screen, "Bread") != null, "Matching search did not reveal recipe row");
                    CHECKS.put("searchTypingAndFiltering", true);
                    advance(27);
                }
                case 27 -> {
                    if (!settled(minecraft.screen)) return;
                    capture(minecraft, "wide-search", "nomnomuwu-cookbook-search-960x640.png");
                    advance(28);
                }
                case 28 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    require(CAPTURES.size() >= 10, "A required visual scenario was not captured");
                    RuntimeIdentityProbe.clientComplete();
                    writeResult(minecraft, true);
                    System.out.println("NOMNOMUWU_CLIENT_SMOKE_PASS suite=illustrated-book-v1 captures=" + CAPTURES.size());
                    advance(99);
                    minecraft.stop();
                }
                default -> throw new IllegalStateException("Unknown smoke stage " + stage);
            }
        } catch (Throwable failure) {
            fail(minecraft, failure);
        }
    }

    private static void advance(int next) { stage = next; stageStarted = System.nanoTime(); }
    private static boolean elapsed(long milliseconds) { return System.nanoTime() - stageStarted >= milliseconds * 1_000_000L; }
    private static boolean settled(Screen screen) {
        return elapsed(450) && (!(screen instanceof NomJournalScreen journal) || !journal.pageTurnActive());
    }
    private static boolean viewport(Minecraft minecraft, int width, int height) {
        return minecraft.getWindow().getGuiScaledWidth() == width && minecraft.getWindow().getGuiScaledHeight() == height;
    }
    private static NomJournalScreen journal(Screen screen) {
        if (screen instanceof NomJournalScreen journal) return journal;
        throw new IllegalStateException("Expected illustrated journal screen");
    }
    private static Button findButton(Screen screen, String label) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.visible && button.getMessage().getString().equals(label)).findFirst().orElse(null);
    }
    private static Button button(Screen screen, String label) {
        Button result = findButton(screen, label);
        require(result != null, "Missing button: " + label);
        return result;
    }
    private static EditBox search(Screen screen) {
        return screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(box -> box.visible && box.active).findFirst().orElseThrow(() -> new IllegalStateException("Missing search box"));
    }
    private static void focus(Screen screen, AbstractWidget target) {
        require(target.visible && target.active, "Cannot keyboard-focus a hidden/disabled widget");
        for (int i = 0; i < 80 && screen.getFocused() != target; i++) key(screen, GLFW.GLFW_KEY_TAB);
        require(screen.getFocused() == target && target.isFocused(), "Tab navigation did not reach: " + target.getMessage().getString());
        CHECKS.put("keyboardTabFocus", true);
    }
    private static void activate(Screen screen, String label) {
        focus(screen, button(screen, label));
        key(screen, GLFW.GLFW_KEY_ENTER);
        CHECKS.put("keyboardButtonActivation", true);
    }
    private static boolean key(Screen screen, int code) { return screen.keyPressed(code, 0, 0); }
    private static void type(Minecraft minecraft, String text) {
        for (char character : text.toCharArray()) require(minecraft.screen.charTyped(character, 0), "Search did not accept a typed character");
    }
    private static void require(boolean condition, String message) { if (!condition) throw new IllegalStateException(message); }

    private static void checkWidgets(Screen screen) {
        require(screen != null, "Missing smoke screen");
        List<AbstractWidget> widgets = new ArrayList<>();
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget widget && widget.visible) {
                require(widget.getX() >= 0 && widget.getY() >= 0 && widget.getX() + widget.getWidth() <= screen.width
                        && widget.getY() + widget.getHeight() <= screen.height, "Widget outside viewport: " + widget.getMessage().getString());
                for (AbstractWidget prior : widgets) {
                    require(!(widget.getX() < prior.getX() + prior.getWidth() && widget.getX() + widget.getWidth() > prior.getX()
                            && widget.getY() < prior.getY() + prior.getHeight() && widget.getY() + widget.getHeight() > prior.getY()),
                            "Overlapping widgets: " + prior.getMessage().getString() + " / " + widget.getMessage().getString());
                }
                widgets.add(widget);
            }
        }
        CHECKS.put("widgetBoundsAndOverlap", true);
    }

    private static void capture(Minecraft minecraft, String id, String name) throws IOException {
        checkWidgets(minecraft.screen);
        Path screenshot = minecraft.gameDirectory.toPath().resolve("screenshots").resolve(name);
        Files.createDirectories(screenshot.getParent());
        Files.deleteIfExists(screenshot);
        JsonObject detail = new JsonObject();
        detail.addProperty("id", id);
        detail.addProperty("filename", name);
        detail.addProperty("framebufferWidth", minecraft.getMainRenderTarget().width);
        detail.addProperty("framebufferHeight", minecraft.getMainRenderTarget().height);
        detail.addProperty("guiWidth", minecraft.getWindow().getGuiScaledWidth());
        detail.addProperty("guiHeight", minecraft.getWindow().getGuiScaledHeight());
        detail.addProperty("guiScale", minecraft.getWindow().getGuiScale());
        detail.addProperty("worldOpened", false);
        detail.addProperty("syntheticSnapshot", true);
        detail.addProperty("reducedMotion", NomClient.reducedMotion());
        if (id.startsWith("settings-")) detail.addProperty("settingsPage", settingsPages);
        if (minecraft.screen.getFocused() instanceof AbstractWidget focused)
            detail.addProperty("focusedLabel", focused.getMessage().getString());
        if (minecraft.screen instanceof NomJournalScreen book) {
            detail.addProperty("pageTurnActive", book.pageTurnActive());
            detail.addProperty("pageTurnProgress", book.pageTurnProgress());
        }
        SCREENSHOT_FINISHED.set(false);
        Screenshot.grab(minecraft.gameDirectory, name, minecraft.getMainRenderTarget(), message -> {
            try {
                require(Files.isRegularFile(screenshot) && Files.size(screenshot) > 0, "Screenshot missing: " + name);
                CAPTURES.add(name);
                CAPTURE_DETAILS.add(detail);
                RuntimeIdentityProbe.captured(id);
                SCREENSHOT_FINISHED.set(true);
            } catch (IOException | RuntimeException failure) { fail(minecraft, failure); }
        });
    }

    private static void writeResult(Minecraft minecraft, boolean passed) throws IOException {
        JsonObject result = new JsonObject();
        result.addProperty("suite", "illustrated-book-v1");
        result.addProperty("passed", passed);
        result.addProperty("worldOpened", minecraft.level != null || minecraft.player != null);
        result.addProperty("settingsPagesChecked", settingsPages);
        result.addProperty("midTurnCapture", midTurnCapture);
        if (!passed) result.addProperty("failedStage", stage);
        JsonObject checks = new JsonObject();
        CHECKS.forEach(checks::addProperty);
        result.add("checks", checks);
        JsonArray captures = new JsonArray();
        CAPTURES.forEach(captures::add);
        result.add("screenshots", captures);
        result.add("captureDetails", CAPTURE_DETAILS);
        Files.writeString(minecraft.gameDirectory.toPath().resolve("smoke-result.json"), result.toString());
    }

    private static void fail(Minecraft minecraft, Throwable failure) {
        System.err.println("NOMNOMUWU_CLIENT_SMOKE_FAIL stage=" + stage + " " + failure);
        failure.printStackTrace();
        try { writeResult(minecraft, false); } catch (IOException ignored) { /* Failure remains explicit in process exit. */ }
        stage = 99;
        System.exit(1); // This class only runs in the explicitly enabled disposable hosted process.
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
                    {"id":"nomnomuwu_test:odd_meal", "name":"Test modded meal", "category":"Modded foods", "tried":true}
                  ],
                  "recipes": [{"id":"minecraft:bread", "resultId":"minecraft:bread", "title":"Bread",
                    "kind":"Crafting", "ingredients":["3 × Wheat"], "details":["Place wheat across one row of a crafting table."]}],
                  "lockedRecipes": 23
                }
                """).getAsJsonObject();
        String[] categories = {"Orchard fruit", "Wild berries", "Baked breads", "Soups", "Stews", "Vegetables",
                "Roasted roots", "Seafood", "Grilled meals", "Mushrooms", "Forest foods", "Garden meals",
                "Sweet treats", "Spiced dishes", "Festival foods", "Farm meals", "Cave crops", "Mountain foods",
                "River meals", "Tropical foods", "Modded treats"};
        for (int i = 0; i < categories.length; i++) {
            JsonObject hidden = new JsonObject();
            hidden.addProperty("id", "");
            hidden.addProperty("name", "Undiscovered food");
            hidden.addProperty("category", categories[i]);
            hidden.addProperty("tried", false);
            hidden.addProperty("hint", i < 7 ? "Look for a new fruit to gather and grow." : i < 14
                    ? "Try something fresh from the oven." : "Explore another food in the pack.");
            json.getAsJsonArray("foods").add(hidden);
        }
        json.addProperty("view", view);
        json.add("settings", new NomSettings().toJson());
        return json;
    }
}
