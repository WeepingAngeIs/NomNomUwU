package dev.anya.nomnomuwu.narration;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.anya.nomnomuwu.client.NomClient;
import dev.anya.nomnomuwu.client.NomJournalScreen;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.glfw.GLFW;
import static dev.anya.nomnomuwu.narration.NarrationFiles.*;

/** Normal game/UI inputs. The observer forwards every native narrator call unchanged. */
@EventBusSubscriber(modid = "nomnomuwu_narration", value = Dist.CLIENT)
public final class NarrationClient {
    private static final boolean INTERRUPTION = Boolean.getBoolean("nomnomuwu.narrationInterruption");
    private static final long START = System.nanoTime();
    private static final JsonArray UTTERANCES = new JsonArray(), CAPTURES = new JsonArray(), COMMANDS = new JsonArray();
    private static final JsonArray NATIVE_EVENTS = new JsonArray();
    private static final AtomicBoolean CAPTURE_DONE = new AtomicBoolean(true);
    private static boolean ready, finished, captureStarted;
    private static int lastId, step;
    private static long commandStarted, stepStarted;
    private static JsonObject command, facts;
    private static String segment = "";
    private static Method keyPress;
    private static int observedKeys;
    private NarrationClient() {}

    @SubscribeEvent
    public static void render(RenderFrameEvent.Post event) {
        if (!Boolean.getBoolean("nomnomuwu.narration") || finished) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            require(System.nanoTime() - START < 660_000_000_000L, "NARRATION_CLIENT_TIMEOUT");
            if (!ready) {
                if (mc.level == null || mc.player == null || mc.getConnection() == null || mc.getOverlay() != null
                        || read("meal-ready.json") == null) return;
                require(!mc.hasSingleplayerServer() && mc.level.players().size() == 1, "DEDICATED_NARRATION_CONNECTION_REQUIRED");
                mc.options.pauseOnLostFocus = false;
                mc.options.framerateLimit().set(30);
                installNativeObserver(mc);
                keyPress = mc.keyboardHandler.getClass().getDeclaredMethod("keyPress", long.class,
                        int.class, int.class, int.class, int.class);
                keyPress.setAccessible(true);
                NarrationRuntimeProof.checkpoint("real-client-ready");
                JsonObject state = new JsonObject(); state.addProperty("ready", true);
                state.addProperty("networkConnected", true); state.addProperty("worldOpened", true);
                state.addProperty("integratedServer", false); state.addProperty("syntheticSnapshot", false);
                write("client-ready.json", state); ready = true;
            }
            if (command == null) {
                JsonObject next = read("command.json");
                if (next == null || next.get("id").getAsInt() <= lastId) return;
                command = next; facts = new JsonObject(); step = 0;
                commandStarted = stepStarted = System.nanoTime(); captureStarted = false;
                segment = command.get("action").getAsString();
                require(segment.matches(INTERRUPTION ? "eat|open-cookbook|close-escape|reopen|close-done|finish"
                        : "eat|journal|cookbook|recipe|controls|finish"), "UNKNOWN_NARRATION_ACTION");
            }
            require(System.nanoTime() - commandStarted < 60_000_000_000L, "NARRATION_UI_ACTION_TIMEOUT");
            if (segment.equals("eat")) { eat(mc); return; }
            if (segment.equals("finish")) { finish(mc); return; }
            if (INTERRUPTION) { interruption(mc); return; }
            if (step == 0) {
                if (segment.equals("journal")) {
                    require(mc.screen == null, "JOURNAL_MUST_OPEN_FROM_WORLD");
                    key(mc, GLFW.GLFW_KEY_J);
                } else if (segment.equals("cookbook")) {
                    require(mc.screen instanceof NomJournalScreen, "JOURNAL_EXPECTED_BEFORE_COOKBOOK");
                    activate(mc, "Cookbook");
                } else if (segment.equals("recipe")) {
                    require(mc.screen instanceof NomJournalScreen, "COOKBOOK_EXPECTED_BEFORE_RECIPE");
                    activate(mc, "Bread");
                } else {
                    require(mc.screen != null && mc.screen.getClass().getSimpleName().equals("NomRecipeScreen"),
                            "RECIPE_EXPECTED_BEFORE_CONTROLS");
                    key(mc, GLFW.GLFW_KEY_ESCAPE);
                    // Returning reinitializes the book; footer labels arrive during render.
                    advance(10);
                    return;
                }
                // Leave the pointer on the title, so keyboard focus determines narration.
                GLFW.glfwSetCursorPos(mc.getWindow().getWindow(), 40, 40);
                advance(1);
            } else if (step == 10 && elapsed(250)) {
                require(mc.screen instanceof NomJournalScreen, "JOURNAL_EXPECTED_AFTER_RECIPE");
                activate(mc, "Together");
                advance(11);
            } else if (step == 11 && elapsed(250)) {
                focus(mc, button(mc.screen, "Accept food: ON"));
                GLFW.glfwSetCursorPos(mc.getWindow().getWindow(), 40, 40);
                advance(1);
            } else if (step == 1 && elapsed(800)) {
                String expected = segment.equals("recipe") ? "NomRecipeScreen" : "NomJournalScreen";
                if (mc.screen == null || !mc.screen.getClass().getSimpleName().equals(expected)) return;
                require(mc.getNarrator().isActive(), "NATIVE_NARRATOR_BECAME_INACTIVE");
                String expectedText = mc.screen.getNarrationMessage().getString();
                if (segment.equals("journal")) require(expectedText.contains("Tried"), "TRIED_NARRATION_MISSING");
                if (segment.equals("cookbook")) require(expectedText.contains("Cookbook") && expectedText.contains("Bread"),
                        "REVEALED_COOKBOOK_NARRATION_MISSING");
                if (segment.equals("recipe")) require(expectedText.contains("Bread") && expectedText.contains("Ingredients")
                        && expectedText.contains("EMI is not installed"), "RECIPE_NARRATION_DETAILS_MISSING");
                if (segment.equals("controls")) require(expectedText.contains("Together")
                        && mc.screen.getFocused() == button(mc.screen, "Accept food: ON"), "TOGETHER_CONTROL_FOCUS_MISSING");
                facts.addProperty("screen", expected);
                facts.addProperty("expectedScreenNarration", expectedText);
                facts.addProperty("narratorActive", true);
                facts.addProperty("narratorSetting", mc.options.narrator().get().toString());
                facts.addProperty("normalKeyboardEvents", observedKeys);
                facts.addProperty("worldOpened", true); facts.addProperty("networkConnected", true);
                facts.addProperty("syntheticSnapshot", false);
                if (mc.screen.getFocused() instanceof AbstractWidget widget)
                    facts.addProperty("focusedLabel", widget.getMessage().getString());
                advance(2);
            }
            if (step == 2) capture(mc);
        } catch (Throwable failure) {
            finished = true;
            if (mc.options != null) KeyMapping.set(mc.options.keyUse.getKey(), false);
            fail("client", failure);
        }
    }

    /** Only normal key events may close the screen. This fixture never stops speech itself. */
    private static void interruption(Minecraft mc) throws Exception {
        if (step == 0) {
            facts.addProperty("inputStartedEpochMs", System.currentTimeMillis());
            if (segment.equals("open-cookbook") || segment.equals("reopen")) {
                require(mc.screen == null, "BOOK_MUST_REOPEN_FROM_WORLD");
                key(mc, GLFW.GLFW_KEY_J);
                advance(1);
            } else {
                require(mc.screen instanceof NomJournalScreen, "BOOK_EXPECTED_BEFORE_CLOSE");
                String before = mc.screen.getNarrationMessage().getString();
                require(before.contains(segment.equals("close-escape") ? "Cookbook" : "Tried"),
                        "UNEXPECTED_CHAPTER_BEFORE_CLOSE");
                if (segment.equals("close-done")) focus(mc, button(mc.screen, "Done"));
                facts.addProperty("closeKeyEpochMs", System.currentTimeMillis());
                key(mc, segment.equals("close-escape") ? GLFW.GLFW_KEY_ESCAPE : GLFW.GLFW_KEY_ENTER);
                facts.addProperty("closeReturnedEpochMs", System.currentTimeMillis());
                facts.addProperty("entryPoint", segment.equals("close-escape") ? "Escape" : "Tab then Enter on Done");
                require(mc.screen == null && mc.level != null && mc.getConnection() != null, "CLOSE_DID_NOT_RETURN_TO_CONNECTED_WORLD");
                advance(3);
            }
        } else if (step == 1 && elapsed(300)) {
            if (!(mc.screen instanceof NomJournalScreen)) return;
            if (segment.equals("open-cookbook")) {
                activate(mc, "Cookbook");
                advance(2);
            } else advance(2);
            GLFW.glfwSetCursorPos(mc.getWindow().getWindow(), 40, 40);
        } else if ((step == 2 || step == 3) && elapsed(400)) {
            boolean closed = segment.startsWith("close-");
            require(closed ? mc.screen == null : mc.screen instanceof NomJournalScreen, "INTERRUPTION_SCREEN_STATE_MISMATCH");
            require(mc.getNarrator().isActive(), "NATIVE_NARRATOR_BECAME_INACTIVE");
            if (!closed) {
                String text = mc.screen.getNarrationMessage().getString();
                require(text.contains(segment.equals("open-cookbook") ? "Cookbook" : "Tried") && text.contains("Bread"),
                        "EXPECTED_REOPENED_BOOK_CONTENT_MISSING");
                facts.addProperty("expectedScreenNarration", text);
            }
            facts.addProperty("screen", closed ? "world" : "NomJournalScreen");
            facts.addProperty("networkConnected", true); facts.addProperty("worldOpened", true);
            facts.addProperty("syntheticSnapshot", false); facts.addProperty("narratorActive", true);
            facts.addProperty("normalKeyboardEvents", observedKeys);
            advance(4);
        }
        if (step == 4) capture(mc);
    }

    private static void eat(Minecraft mc) throws Exception {
        if (step == 0) {
            if (mc.screen != null) { key(mc, GLFW.GLFW_KEY_ESCAPE); return; }
            if (!mc.player.getMainHandItem().is(Items.BREAD)) return;
            KeyMapping.set(mc.options.keyUse.getKey(), true);
            KeyMapping.click(mc.options.keyUse.getKey()); advance(1);
        } else if (step == 1 && read("food-ready.json") != null) {
            // The server's file acknowledgement can precede its inventory packet.
            if (!mc.player.getMainHandItem().isEmpty()) return;
            KeyMapping.set(mc.options.keyUse.getKey(), false);
            NarrationRuntimeProof.checkpoint("ordinary-bread-discovered");
            facts.addProperty("ordinaryUseKey", true); acknowledge();
        }
    }

    private static void installNativeObserver(Minecraft mc) throws Exception {
        Object gameNarrator = mc.getNarrator();
        Field field = null;
        for (Field value : gameNarrator.getClass().getDeclaredFields())
            if (value.getType().getName().equals("com.mojang.text2speech.Narrator")) { field = value; break; }
        require(field != null, "NATIVE_NARRATOR_FIELD_MISSING"); field.setAccessible(true);
        Object nativeNarrator = field.get(gameNarrator);
        Class<?> api = field.getType();
        JsonObject nativeInfo = new JsonObject();
        nativeInfo.addProperty("implementation", nativeNarrator.getClass().getName());
        nativeInfo.addProperty("active", mc.getNarrator().isActive());
        nativeInfo.addProperty("setting", mc.options.narrator().get().toString());
        nativeInfo.addProperty("observer", "Pass-through interface observer; original arguments and native implementation retained");
        write("native-narrator.json", nativeInfo);
        require(api.isInterface() && nativeNarrator.getClass().getName().equals("com.mojang.text2speech.NarratorLinux")
                && mc.getNarrator().isActive(), "LINUX_FLITE_NARRATOR_NOT_ACTIVE");
        Object observer = Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[] {api}, (proxy, method, args) -> {
            JsonObject utterance = null;
            Screen screen = Minecraft.getInstance().screen;
            JsonObject nativeEvent = null;
            if (INTERRUPTION && !segment.isBlank() && !segment.equals("eat")
                    && (method.getName().equals("say") || method.getName().equals("clear"))) {
                nativeEvent = new JsonObject();
                nativeEvent.addProperty("phase", segment); nativeEvent.addProperty("method", method.getName());
                nativeEvent.addProperty("screen", screen == null ? "world" : screen.getClass().getSimpleName());
                nativeEvent.addProperty("calledAtEpochMs", System.currentTimeMillis());
                if (method.getName().equals("say")) {
                    boolean ownBook = screen != null && screen.getClass().getName().startsWith("dev.anya.nomnomuwu.client.");
                    nativeEvent.addProperty("outsideBook", !ownBook);
                    if (ownBook && args != null && args.length > 0 && args[0] instanceof String spoken) {
                        require(spoken.length() <= 8000, "NARRATION_TEXT_EXCEEDS_FIXTURE_LIMIT");
                        nativeEvent.addProperty("text", spoken);
                    }
                    if (args != null && args.length > 1 && args[1] instanceof Boolean interrupt)
                        nativeEvent.addProperty("interrupt", interrupt);
                }
            }
            if (method.getName().equals("say") && args != null && args.length > 0 && args[0] instanceof String spoken
                    && !segment.isBlank() && screen != null && screen.getClass().getName().startsWith("dev.anya.nomnomuwu.client.")) {
                require(spoken.length() <= 8000, "NARRATION_TEXT_EXCEEDS_FIXTURE_LIMIT");
                utterance = new JsonObject(); utterance.addProperty("segment", segment);
                utterance.addProperty("text", spoken); utterance.addProperty("screen", screen.getClass().getSimpleName());
                utterance.addProperty("calledAtEpochMs", System.currentTimeMillis());
                if (args.length > 1 && args[1] instanceof Boolean interrupt) utterance.addProperty("interrupt", interrupt);
            }
            try {
                Object returned = method.invoke(nativeNarrator, args);
                if (nativeEvent != null) {
                    nativeEvent.addProperty("forwardedToNative", true);
                    nativeEvent.addProperty("returnedAtEpochMs", System.currentTimeMillis());
                    synchronized (NATIVE_EVENTS) {
                        NATIVE_EVENTS.add(nativeEvent);
                        JsonObject log = new JsonObject(); log.add("events", NATIVE_EVENTS.deepCopy());
                        write("native-events.json", log);
                    }
                }
                if (utterance != null) {
                    utterance.addProperty("forwardedToNative", true);
                    utterance.addProperty("returnedAtEpochMs", System.currentTimeMillis());
                    synchronized (UTTERANCES) {
                        UTTERANCES.add(utterance);
                        JsonObject log = new JsonObject(); log.add("utterances", UTTERANCES.deepCopy());
                        write("utterances.json", log);
                    }
                }
                return returned;
            } catch (InvocationTargetException failure) { throw failure.getCause(); }
        });
        field.set(gameNarrator, observer);
    }

    private static void capture(Minecraft mc) throws Exception {
        String filename = switch (segment) {
            case "open-cookbook" -> "01-cookbook-before-close.png";
            case "close-escape" -> "02-world-after-escape.png";
            case "reopen" -> "03-book-reopened.png";
            case "close-done" -> "04-world-after-done.png";
            case "journal" -> "01-journal-narration.png";
            case "cookbook" -> "02-cookbook-narration.png";
            case "recipe" -> "03-recipe-narration.png";
            default -> "04-together-controls-narration.png";
        };
        if (!captureStarted) {
            captureStarted = true; CAPTURE_DONE.set(false);
            Screenshot.grab(mc.gameDirectory, filename, mc.getMainRenderTarget(), message -> mc.execute(() -> {
                try {
                    require(Files.isRegularFile(mc.gameDirectory.toPath().resolve("screenshots").resolve(filename)), "NARRATION_CAPTURE_MISSING");
                    NarrationRuntimeProof.checkpoint("capture:" + filename.replace(".png", ""));
                    JsonObject capture = new JsonObject(); capture.addProperty("file", filename);
                    capture.addProperty("segment", segment); capture.addProperty("width", mc.getMainRenderTarget().width);
                    capture.addProperty("height", mc.getMainRenderTarget().height);
                    capture.addProperty("guiWidth", mc.getWindow().getGuiScaledWidth());
                    capture.addProperty("guiHeight", mc.getWindow().getGuiScaledHeight());
                    capture.addProperty("capturedAtEpochMs", System.currentTimeMillis());
                    capture.addProperty("originalUnmodified", true); CAPTURES.add(capture); CAPTURE_DONE.set(true);
                } catch (Throwable failure) { finished = true; fail("client", failure); }
            }));
        } else if (CAPTURE_DONE.get()) {
            facts.addProperty("capture", filename); acknowledge();
        }
    }

    private static void finish(Minecraft mc) throws Exception {
        require(CAPTURES.size() == 4, "FOUR_NARRATION_CAPTURES_REQUIRED");
        JsonObject result = new JsonObject(); result.addProperty("status", "passed");
        result.addProperty("nativeNarratorActive", mc.getNarrator().isActive());
        result.addProperty("realConnectedClients", 1); result.addProperty("normalKeyboardEvents", observedKeys);
        result.addProperty("productionSpeechCallsMadeByFixture", 0);
        result.addProperty("nativeClearCallsMadeByFixture", 0);
        result.addProperty("interruptionMode", INTERRUPTION);
        result.addProperty("twoClientRegressionRerun", false);
        result.add("commands", COMMANDS.deepCopy()); result.add("captures", CAPTURES.deepCopy());
        synchronized (UTTERANCES) { result.add("utterances", UTTERANCES.deepCopy()); }
        synchronized (NATIVE_EVENTS) { result.add("nativeEvents", NATIVE_EVENTS.deepCopy()); }
        segment = ""; NarrationRuntimeProof.checkpoint("complete"); write("client-result.json", result); finished = true;
    }
    private static void key(Minecraft mc, int key) throws Exception {
        keyPress.invoke(mc.keyboardHandler, mc.getWindow().getWindow(), key, 0, GLFW.GLFW_PRESS, 0);
        keyPress.invoke(mc.keyboardHandler, mc.getWindow().getWindow(), key, 0, GLFW.GLFW_RELEASE, 0);
        observedKeys++;
    }
    private static Button button(Screen screen, String label) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.visible && button.getMessage().getString().equals(label)).findFirst().orElse(null);
    }
    private static void focus(Minecraft mc, AbstractWidget widget) throws Exception {
        require(widget != null && widget.active, "NARRATION_CONTROL_MISSING_OR_DISABLED");
        for (int n = 0; n < 100 && mc.screen.getFocused() != widget; n++) key(mc, GLFW.GLFW_KEY_TAB);
        require(mc.screen.getFocused() == widget && widget.isFocused(), "NARRATION_TAB_FOCUS_FAILED");
    }
    private static void activate(Minecraft mc, String label) throws Exception {
        focus(mc, button(mc.screen, label)); key(mc, GLFW.GLFW_KEY_ENTER);
    }
    private static void advance(int next) { step = next; stepStarted = System.nanoTime(); }
    private static boolean elapsed(long milliseconds) { return System.nanoTime() - stepStarted >= milliseconds * 1_000_000L; }
    private static void acknowledge() throws Exception {
        JsonObject ack = new JsonObject(); ack.addProperty("id", command.get("id").getAsInt());
        ack.addProperty("action", segment); ack.addProperty("ok", true); ack.add("facts", facts.deepCopy());
        COMMANDS.add(ack.deepCopy()); write("ack.json", ack); lastId = command.get("id").getAsInt(); command = null;
    }
}
