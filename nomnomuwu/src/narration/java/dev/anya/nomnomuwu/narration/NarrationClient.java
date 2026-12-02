package dev.anya.nomnomuwu.narration;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.anya.nomnomuwu.client.NomClient;
import dev.anya.nomnomuwu.client.NomJournalScreen;
import dev.anya.nomnomuwu.client.BookUi;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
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
    private static final boolean WORLD_VIEW = Boolean.getBoolean("nomnomuwu.worldView");
    private static final boolean WORLD_PROBE = Boolean.getBoolean("nomnomuwu.worldViewProbe");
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
    private static Method mousePress, mouseMove, mouseScroll;
    private static int observedKeys;
    private static int observedClicks, observedScrolls;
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
                if (WORLD_VIEW) {
                    mc.options.cloudStatus().set(CloudStatus.OFF);
                    mc.options.bobView().set(false);
                    mc.options.fov().set(70);
                    mousePress = mc.mouseHandler.getClass().getDeclaredMethod("onPress", long.class, int.class, int.class, int.class);
                    mouseMove = mc.mouseHandler.getClass().getDeclaredMethod("onMove", long.class, double.class, double.class);
                    mouseScroll = mc.mouseHandler.getClass().getDeclaredMethod("onScroll", long.class, double.class, double.class);
                    mousePress.setAccessible(true); mouseMove.setAccessible(true); mouseScroll.setAccessible(true);
                }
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
                require(segment.matches(WORLD_VIEW ? "eat|ui-size|ui-open|ui-click|ui-activate|ui-key|ui-scroll|ui-live|ui-close|finish"
                        : INTERRUPTION ? "eat|open-cookbook|close-escape|reopen|close-done|finish"
                        : "eat|journal|cookbook|recipe|controls|finish"), "UNKNOWN_NARRATION_ACTION");
            }
            require(System.nanoTime() - commandStarted < 60_000_000_000L, "NARRATION_UI_ACTION_TIMEOUT");
            if (segment.equals("eat")) { eat(mc); return; }
            if (segment.equals("finish")) { finish(mc); return; }
            if (WORLD_VIEW) { worldView(mc); return; }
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

    /** The new layout exercise uses the real keyboard/mouse handlers, never widget callbacks. */
    private static void worldView(Minecraft mc) throws Exception {
        if (step == 0) {
            facts.addProperty("inputStartedEpochMs", System.currentTimeMillis());
            if (segment.equals("ui-size")) {
                require(mc.screen == null, "RESIZE_MUST_BEGIN_IN_WORLD");
                int w = command.get("width").getAsInt(), h = command.get("height").getAsInt();
                int scale = command.get("scale").getAsInt();
                require((w == 1280 && h == 720 && scale == 2) || (w == 960 && h == 720 && scale == 3),
                        "UNAPPROVED_WORLD_VIEWPORT");
                mc.options.guiScale().set(scale);
                GLFW.glfwSetWindowSize(mc.getWindow().getWindow(), w, h);
                advance(1); return;
            } else if (segment.equals("ui-open")) {
                require(mc.screen == null, "BOOK_MUST_OPEN_FROM_WORLD");
                key(mc, GLFW.GLFW_KEY_J);
            } else if (segment.equals("ui-click")) {
                String label = command.get("label").getAsString();
                click(mc, button(mc.screen, label));
                facts.addProperty("clickedLabel", label);
            } else if (segment.equals("ui-activate")) {
                String label = command.get("label").getAsString();
                activate(mc, label);
                facts.addProperty("keyboardActivatedLabel", label);
            } else if (segment.equals("ui-key")) {
                int key = switch (command.get("key").getAsString()) {
                    case "Escape" -> GLFW.GLFW_KEY_ESCAPE;
                    case "Home" -> GLFW.GLFW_KEY_HOME;
                    case "End" -> GLFW.GLFW_KEY_END;
                    case "PageDown" -> GLFW.GLFW_KEY_PAGE_DOWN;
                    default -> throw new IllegalStateException("UNAPPROVED_UI_KEY");
                };
                key(mc, key);
            } else if (segment.equals("ui-scroll")) {
                require(mc.screen instanceof NomJournalScreen, "BOOK_EXPECTED_FOR_WHEEL");
                facts.addProperty("pageBefore", (int) field(mc.screen, "page"));
                BookUi.Frame frame = frame(mc.screen);
                pointer(mc, frame.paper().x() + 12, frame.paper().y() + 12);
                mouseScroll.invoke(mc.mouseHandler, mc.getWindow().getWindow(), 0.0, -1.0);
                observedScrolls++;
                facts.addProperty("pageTurnActiveAtInput", ((NomJournalScreen) mc.screen).pageTurnActive());
            } else if (segment.equals("ui-close")) {
                require(mc.screen instanceof NomJournalScreen, "JOURNAL_EXPECTED_FOR_CLOSE");
                facts.addProperty("closeInputEpochMs", System.currentTimeMillis());
                if (command.get("via").getAsString().equals("Done")) click(mc, button(mc.screen, "Done"));
                else key(mc, GLFW.GLFW_KEY_ESCAPE);
                facts.addProperty("closeReturnedEpochMs", System.currentTimeMillis());
            } else require(segment.equals("ui-live"), "UNKNOWN_WORLD_VIEW_ACTION");
            advance(2);
            return;
        }
        if (step == 1 && elapsed(500)) {
            mc.resizeDisplay();
            if (mc.getWindow().getGuiScaledWidth() != command.get("width").getAsInt() / command.get("scale").getAsInt()
                    || mc.getWindow().getGuiScaledHeight() != command.get("height").getAsInt() / command.get("scale").getAsInt()) return;
            advance(2); return;
        }
        if (step == 2) {
            String expected = command.get("screen").getAsString();
            String actual = mc.screen == null ? "world" : mc.screen.getClass().getSimpleName();
            if (!actual.equals(expected)) return;
            if (segment.equals("ui-live")) {
                int state = command.get("state").getAsInt();
                if (!mc.level.getBlockState(new BlockPos(8, 83, 8)).is(state == 0 ? Blocks.EMERALD_BLOCK : Blocks.REDSTONE_BLOCK)
                        || !mc.level.getBlockState(new BlockPos(-8, 83, 8)).is(state == 0 ? Blocks.EMERALD_BLOCK : Blocks.REDSTONE_BLOCK)) return;
                if (command.has("levelView") && command.get("levelView").getAsBoolean()
                        && (Math.abs(mc.player.getXRot()) > .01
                            || Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot())) > .01)) return;
            }
            boolean animatedCapture = segment.equals("ui-scroll") && !NomClient.reducedMotion();
            if (!animatedCapture && !elapsed(segment.equals("ui-size") || segment.equals("ui-live") ? 1800 : 450)) return;
            if (command.has("chapter")) require(mc.screen.getNarrationMessage().getString().contains(command.get("chapter").getAsString()),
                    "EXPECTED_BOOK_CHAPTER_MISSING");
            if (command.has("reduced")) require(NomClient.reducedMotion() == command.get("reduced").getAsBoolean(),
                    "REDUCED_MOTION_INPUT_NOT_APPLIED");
            if (segment.equals("ui-scroll")) {
                int after = (int) field(mc.screen, "page");
                require(after == facts.get("pageBefore").getAsInt() + 1, "NATIVE_WHEEL_DID_NOT_TURN_ONE_PAGE");
                boolean active = ((NomJournalScreen) mc.screen).pageTurnActive();
                require(active == !NomClient.reducedMotion(), "PAGE_TURN_MOTION_STATE_MISMATCH");
                facts.addProperty("pageTurnActiveAtCapture", active);
                facts.addProperty("pageTurnProgressAtCapture", ((NomJournalScreen) mc.screen).pageTurnProgress());
            }
            if (segment.equals("ui-close")) {
                require(mc.level != null && mc.getConnection() != null, "CLOSE_LOST_CONNECTED_WORLD");
                long start = facts.get("closeInputEpochMs").getAsLong(), end = facts.get("closeReturnedEpochMs").getAsLong();
                boolean clear = false;
                synchronized (NATIVE_EVENTS) {
                    for (var e : NATIVE_EVENTS) {
                        JsonObject value = e.getAsJsonObject();
                        if (value.has("commandId") && value.get("commandId").getAsInt() == command.get("id").getAsInt()
                                && value.get("method").getAsString().equals("clear")
                                && value.get("forwardedToNative").getAsBoolean()
                                && value.get("calledAtEpochMs").getAsLong() >= start
                                && value.get("calledAtEpochMs").getAsLong() <= end + 100) clear = true;
                    }
                }
                require(clear, "NORMAL_CLOSE_LOST_NATIVE_NARRATION_CLEANUP");
                facts.addProperty("normalLifecycleClearedNarration", true);
            }
            facts.addProperty("screen", actual);
            facts.addProperty("worldOpened", mc.level != null);
            facts.addProperty("networkConnected", mc.getConnection() != null);
            facts.addProperty("syntheticSnapshot", false);
            facts.addProperty("gameTime", mc.level.getGameTime());
            if (WORLD_PROBE) {
                facts.addProperty("cameraYaw", net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot()));
                facts.addProperty("cameraPitch", mc.player.getXRot());
            }
            facts.addProperty("sceneState", mc.level.getBlockState(new BlockPos(8, 83, 8)).is(Blocks.EMERALD_BLOCK) ? 0 : 1);
            facts.addProperty("guiWidth", mc.getWindow().getGuiScaledWidth());
            facts.addProperty("guiHeight", mc.getWindow().getGuiScaledHeight());
            facts.addProperty("nativeKeyboardEvents", observedKeys);
            facts.addProperty("nativeMouseClicks", observedClicks);
            facts.addProperty("nativeScrollEvents", observedScrolls);
            if (mc.screen != null) inspectLayout(mc);
            if (!command.has("capture")) { acknowledge(); return; }
            advance(3);
            capture(mc);
        } else if (step == 3) capture(mc);
    }

    private static void click(Minecraft mc, Button target) throws Exception {
        require(mc.screen != null && target != null && target.visible && target.active, "NATIVE_CLICK_TARGET_UNAVAILABLE");
        double x = target.getX() + target.getWidth() / 2.0, y = target.getY() + target.getHeight() / 2.0;
        pointer(mc, x, y);
        mousePress.invoke(mc.mouseHandler, mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_PRESS, 0);
        mousePress.invoke(mc.mouseHandler, mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_RELEASE, 0);
        observedClicks++;
        if (mc.screen != null && mc.screen.getClass().getName().startsWith("dev.anya.nomnomuwu.client.")) {
            BookUi.Frame frame = frame(mc.screen);
            pointer(mc, frame.x() + frame.width() / 2.0, frame.y() + 12);
        }
    }

    private static void pointer(Minecraft mc, double x, double y) throws Exception {
        double px = x * mc.getWindow().getWidth() / mc.getWindow().getGuiScaledWidth();
        double py = y * mc.getWindow().getHeight() / mc.getWindow().getGuiScaledHeight();
        GLFW.glfwSetCursorPos(mc.getWindow().getWindow(), px, py);
        GLFW.glfwPollEvents();
        mouseMove.invoke(mc.mouseHandler, mc.getWindow().getWindow(), px, py);
    }

    private static Object field(Object instance, String name) throws Exception {
        Field field = instance.getClass().getDeclaredField(name);
        field.setAccessible(true); return field.get(instance);
    }

    private static int methodInt(Object instance, String name) throws Exception {
        Method method = instance.getClass().getDeclaredMethod(name);
        method.setAccessible(true); return (int) method.invoke(instance);
    }

    private static BookUi.Frame frame(Screen screen) throws Exception {
        return (BookUi.Frame) field(screen, screen instanceof NomJournalScreen ? "book" : "frame");
    }

    private static void inspectLayout(Minecraft mc) throws Exception {
        Screen screen = mc.screen; BookUi.Frame frame = frame(screen);
        require(!screen.isPauseScreen(), "BOOK_PAUSED_CONNECTED_WORLD");
        require(frame.x() >= 24 && screen.width - frame.right() >= 24
                && Math.abs(frame.x() - (screen.width - frame.right())) <= 1,
                "BOOK_MUST_LEAVE_CENTERED_WORLD_MARGINS");
        require(frame.width() <= screen.width * 0.85 + 1 && frame.y() >= 8 && frame.bottom() <= screen.height - 8,
                "BOOK_FRAME_OBSCURES_TOO_MUCH_WORLD");
        JsonObject bounds = new JsonObject();
        bounds.addProperty("x", frame.x()); bounds.addProperty("y", frame.y());
        bounds.addProperty("width", frame.width()); bounds.addProperty("height", frame.height());
        bounds.addProperty("spread", frame.spread());
        bounds.addProperty("leftWorldMargin", frame.x()); bounds.addProperty("rightWorldMargin", screen.width - frame.right());
        facts.add("frame", bounds);
        List<AbstractWidget> widgets = screen.children().stream().filter(AbstractWidget.class::isInstance)
                .map(AbstractWidget.class::cast).filter(widget -> widget.visible).toList();
        JsonArray controls = new JsonArray();
        for (AbstractWidget widget : widgets) {
            require(widget.getWidth() > 0 && widget.getHeight() > 0 && widget.getX() >= frame.x()
                    && widget.getY() >= frame.y() && widget.getX() + widget.getWidth() <= frame.right()
                    && widget.getY() + widget.getHeight() <= frame.bottom(), "BOOK_CONTROL_OUTSIDE_READABLE_FRAME");
            JsonObject control = new JsonObject();
            control.addProperty("label", widget.getMessage().getString());
            control.addProperty("x", widget.getX()); control.addProperty("y", widget.getY());
            control.addProperty("width", widget.getWidth()); control.addProperty("height", widget.getHeight());
            control.addProperty("active", widget.active);
            if (widget instanceof Button) {
                int textWidth = mc.font.width(widget.getMessage());
                require(textWidth <= widget.getWidth() - 8, "BOOK_BUTTON_LABEL_CLIPPED");
                control.addProperty("labelWidth", textWidth);
            }
            controls.add(control);
        }
        for (int i = 0; i < widgets.size(); i++) for (int j = i + 1; j < widgets.size(); j++) {
            AbstractWidget a = widgets.get(i), b = widgets.get(j);
            require(!(a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth()
                    && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight()), "BOOK_CONTROLS_OVERLAP");
        }
        facts.add("controls", controls);
        facts.addProperty("controlsWithinFrameAndNonOverlapping", true);
        facts.addProperty("fullButtonLabelsFit", true);
        facts.addProperty("reducedMotion", NomClient.reducedMotion());
        if (screen instanceof NomJournalScreen) {
            facts.addProperty("chapterIndex", (int) field(screen, "tab"));
            facts.addProperty("page", (int) field(screen, "page"));
            facts.addProperty("pages", methodInt(screen, "pages"));
            if ((int) field(screen, "tab") == 3) {
                int first = methodInt(screen, "firstRow"), end = methodInt(screen, "endRow");
                int bottom = (int) field(screen, "rowsY");
                List<?> rows = (List<?>) field(screen, "togetherRows");
                for (int i = first; i < end; i++) bottom += methodInt(rows.get(i), "height");
                require(bottom <= (int) field(screen, "pagerY") - 3, "TOGETHER_TEXT_CLIPPED_AFTER_LAYOUT_CHANGE");
                facts.addProperty("togetherWrappedRowsFit", true);
            }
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
            if ((INTERRUPTION || WORLD_VIEW) && !segment.isBlank() && !segment.equals("eat")
                    && (method.getName().equals("say") || method.getName().equals("clear"))) {
                nativeEvent = new JsonObject();
                nativeEvent.addProperty("phase", segment); nativeEvent.addProperty("method", method.getName());
                if (WORLD_VIEW && command != null) nativeEvent.addProperty("commandId", command.get("id").getAsInt());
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
        String filename = WORLD_VIEW ? command.get("capture").getAsString() : switch (segment) {
            case "open-cookbook" -> "01-cookbook-before-close.png";
            case "close-escape" -> "02-world-after-escape.png";
            case "reopen" -> "03-book-reopened.png";
            case "close-done" -> "04-world-after-done.png";
            case "journal" -> "01-journal-narration.png";
            case "cookbook" -> "02-cookbook-narration.png";
            case "recipe" -> "03-recipe-narration.png";
            default -> "04-together-controls-narration.png";
        };
        require(filename.matches("[a-z0-9][a-z0-9-]{1,100}\\.png"), "UNSAFE_ORIGINAL_CAPTURE_NAME");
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
                    if (WORLD_VIEW) capture.add("uiFacts", facts.deepCopy());
                    capture.addProperty("originalUnmodified", true); CAPTURES.add(capture); CAPTURE_DONE.set(true);
                } catch (Throwable failure) { finished = true; fail("client", failure); }
            }));
        } else if (CAPTURE_DONE.get()) {
            facts.addProperty("capture", filename); acknowledge();
        }
    }

    private static void finish(Minecraft mc) throws Exception {
        require(WORLD_PROBE ? CAPTURES.size() == 8 : WORLD_VIEW ? CAPTURES.size() >= 18 : CAPTURES.size() == 4,
                "REQUIRED_ORIGINAL_CAPTURES_MISSING");
        JsonObject result = new JsonObject(); result.addProperty("status", "passed");
        result.addProperty("nativeNarratorActive", mc.getNarrator().isActive());
        result.addProperty("realConnectedClients", 1); result.addProperty("normalKeyboardEvents", observedKeys);
        result.addProperty("productionSpeechCallsMadeByFixture", 0);
        result.addProperty("nativeClearCallsMadeByFixture", 0);
        result.addProperty("interruptionMode", INTERRUPTION);
        result.addProperty("worldViewMode", WORLD_VIEW);
        result.addProperty("worldProbeMode", WORLD_PROBE);
        if (WORLD_VIEW) {
            result.addProperty("nativeMouseClicks", observedClicks);
            result.addProperty("nativeScrollEvents", observedScrolls);
            require(WORLD_PROBE ? observedKeys >= 8 && observedClicks == 0
                    : observedClicks >= 15 && observedScrolls >= 4, "REQUIRED_NATIVE_WORLD_VIEW_INPUTS_MISSING");
        }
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
