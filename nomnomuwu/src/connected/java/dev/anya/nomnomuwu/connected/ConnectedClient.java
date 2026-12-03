package dev.anya.nomnomuwu.connected;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.anya.nomnomuwu.client.NomClient;
import dev.anya.nomnomuwu.client.NomJournalScreen;
import dev.anya.nomnomuwu.client.BookUi;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.Connection;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.glfw.GLFW;

/**
 * Hosted-only driver for a real connected client. Files coordinate the fixture;
 * feeding and book actions still enter through Minecraft key bindings and UI.
 * No production handler, discovery setter or synthetic snapshot is invoked.
 */
@EventBusSubscriber(modid = "nomnomuwu_connected", value = Dist.CLIENT)
public final class ConnectedClient {
    private static final boolean CONTAINER_BETA6 = Boolean.getBoolean("nomnomuwu.containerSplitBeta6");
    private static final boolean SHARE_BETA6 = Boolean.getBoolean("nomnomuwu.shareBeta6");
    private static final boolean OPTOUT_BETA6 = Boolean.getBoolean("nomnomuwu.optOutBeta6");
    private static final boolean FULL_PARTNER_BETA6 = Boolean.getBoolean("nomnomuwu.fullPartnerBeta6");
    private static final boolean REJOIN_BETA6 = Boolean.getBoolean("nomnomuwu.rejoinBeta6");
    private static final boolean RESTART_BETA6 = RestartScope.ENABLED;
    private static final boolean MILESTONE_BETA6 = Boolean.getBoolean("nomnomuwu.milestoneBeta6") || RESTART_BETA6;
    private static final boolean PREFERENCE_BETA6 = OPTOUT_BETA6 || REJOIN_BETA6 || FULL_PARTNER_BETA6;
    private static final boolean EXACT_BETA6 = CONTAINER_BETA6 || SHARE_BETA6 || PREFERENCE_BETA6 || MILESTONE_BETA6;
    private static final String OPTOUT_MESSAGE = "This player has turned receiving meals off.";
    private static final String FULL_PARTNER_MESSAGE = "Both players need room for half a meal.";
    private static List<ItemStack> fullInventoryBaseline;
    private static boolean fullPartnerEverUsingItem;
    private static final String MILESTONE_MESSAGE = "NomNomUwU: 1 food milestone reached! +1 permanent heart.";
    private static boolean documentedMilestoneMessage;
    private static boolean observedUsingItem;
    private static int denialMessages;
    private static int rewardMessages;
    private static final String ROLE = System.getProperty("nomnomuwu.connectedRole", "");
    private static final boolean ENABLED = ROLE.equals("a") || ROLE.equals("b");
    private static final Path ROOT = RestartScope.sharedRoot();
    private static final String NAME = ROLE.equals("a") ? "NomFixtureA" : "NomFixtureB";
    private static final String OTHER = ROLE.equals("a") ? "NomFixtureB" : "NomFixtureA";
    private static final long STARTED = System.nanoTime();
    private static final AtomicBoolean CAPTURE_DONE = new AtomicBoolean(true);
    private static final JsonArray COMMANDS = new JsonArray();
    private static final JsonArray CAPTURES = new JsonArray();
    private static final Map<String, Boolean> CHECKS = new LinkedHashMap<>();
    private static boolean ready;
    private static boolean finished;
    private static boolean optionsSet;
    private static JsonObject command;
    private static JsonObject facts;
    private static int lastId = -1;
    private static int step;
    private static int clicks;
    private static long commandStarted;
    private static long stepStarted;
    private static long lastOpenAttempt;
    private static int targetNameTagFrames;
    private static String observedTarget = OTHER;
    private static long idleStarted = STARTED;
    private static boolean captureStarted;
    private static UUID initialIdentity;
    private static Connection initialConnection;
    private static Object snapshotBeforeDisconnect;
    private static boolean expectedDisconnected;
    private static boolean cacheClearedWhileDisconnected;
    private static boolean drivingRejoinInput;

    private ConnectedClient() {}

    /** Observe actual server feedback; retain only public fixture counters, never arbitrary chat. */
    @SubscribeEvent
    public static void receivedMessage(ClientChatReceivedEvent event) {
        if (!ENABLED || !(PREFERENCE_BETA6 || MILESTONE_BETA6) || finished) return;
        String message = event.getMessage().getString();
        if (message.equals(FULL_PARTNER_BETA6 ? FULL_PARTNER_MESSAGE : OPTOUT_MESSAGE)) denialMessages++;
        if (message.startsWith("NomNomUwU: ") && (message.contains("food milestone")
                || message.contains("Meals fed") || message.contains("Meals shared"))) rewardMessages++;
        if (message.equals(MILESTONE_MESSAGE)) documentedMilestoneMessage = true;
    }

    @SubscribeEvent
    public static void nameTag(RenderNameTagEvent event) {
        if (ENABLED && !finished && event.getEntity() instanceof Player player
                && player.getGameProfile().getName().equals(observedTarget)) targetNameTagFrames++;
    }

    @SubscribeEvent
    public static void render(RenderFrameEvent.Post event) {
        if (!ENABLED || finished) return;
        if ((REJOIN_BETA6 || MILESTONE_BETA6 || FULL_PARTNER_BETA6 || CONTAINER_BETA6) && drivingRejoinInput) return;
        drivingRejoinInput = REJOIN_BETA6 || MILESTONE_BETA6 || FULL_PARTNER_BETA6 || CONTAINER_BETA6;
        Minecraft minecraft = Minecraft.getInstance();
        try {
            if (!optionsSet && minecraft.options != null) {
                minecraft.options.pauseOnLostFocus = false;
                minecraft.options.guiScale().set(2);
                minecraft.options.framerateLimit().set(40);
                minecraft.resizeDisplay();
                optionsSet = true;
            }
            if (!ready) {
                require(System.nanoTime() - STARTED < 180_000_000_000L, "Connected client startup timed out");
                if (minecraft.level == null || minecraft.player == null || minecraft.getConnection() == null
                        || minecraft.getOverlay() != null || player(minecraft, OTHER) == null) return;
                require(!minecraft.hasSingleplayerServer(), "Connected fixture must use a separate dedicated server");
                require(minecraft.player.getGameProfile().getName().equals(NAME), "Wrong disposable client role");
                require(minecraft.level.players().size() == 2, "Expected exactly two connected disposable players");
                ConnectedRuntimeProof.checkpoint("client-ready");
                JsonObject state = new JsonObject();
                state.addProperty("role", ROLE);
                state.addProperty("ready", true);
                state.addProperty("worldOpened", true);
                state.addProperty("networkConnected", true);
                state.addProperty("integratedServer", false);
                state.addProperty("visiblePlayers", minecraft.level.players().size());
                atomic(ROOT.resolve("ready-" + ROLE + ".json"), state);
                ready = true;
                idleStarted = System.nanoTime();
                CHECKS.put("realDedicatedConnection", true);
                CHECKS.put("twoPlayersVisible", true);
                if (REJOIN_BETA6) {
                    initialIdentity = minecraft.player.getUUID();
                    initialConnection = actualClientConnection(minecraft);
                    require(initialConnection.isConnected() && !initialConnection.isMemoryConnection(),
                            "Rejoin fixture requires an original real client connection");
                }
            }
            require((REJOIN_BETA6 && ROLE.equals("b") && expectedDisconnected)
                            || (minecraft.level != null && minecraft.player != null && minecraft.getConnection() != null),
                    "Client disconnected before completion");
            if (FULL_PARTNER_BETA6 || CONTAINER_BETA6) fullPartnerEverUsingItem |= minecraft.player.isUsingItem();
            if (command == null) {
                require(System.nanoTime() - idleStarted < 240_000_000_000L, "Connected client command wait timed out");
                Path next = ROOT.resolve("command-" + ROLE + ".json");
                if (!Files.isRegularFile(next)) return;
                JsonObject received = JsonParser.parseString(Files.readString(next)).getAsJsonObject();
                int id = received.get("id").getAsInt();
                if (id <= lastId) return;
                require(id >= 0, "Invalid fixture command ID");
                command = received;
                facts = new JsonObject();
                facts.addProperty("worldOpened", minecraft.level != null);
                facts.addProperty("networkConnected", minecraft.getConnection() != null);
                facts.addProperty("syntheticSnapshot", false);
                facts.addProperty("inputPath", "Minecraft key binding / screen keyboard navigation");
                commandStarted = stepStarted = System.nanoTime();
                step = 0;
                clicks = 0;
                captureStarted = false;
                observedTarget = text(command, "target", OTHER);
                targetNameTagFrames = 0;
            }
            require(System.nanoTime() - commandStarted < 35_000_000_000L,
                    "Connected client command timed out: " + text(command, "action", "unknown") + " step " + step);
            switch (text(command, "action", "")) {
                case "interact" -> interact(minecraft);
                case "eat_food" -> eatFood(minecraft);
                case "restart_health" -> restartHealth(minecraft);
                case "capture_world" -> captureWorld(minecraft);
                case "meal_state" -> mealState(minecraft);
                case "open_journal" -> openJournal(minecraft);
                case "journal_tab" -> journalTab(minecraft);
                case "toggle_feeding" -> toggleFeeding(minecraft);
                case "toggle_hunger" -> toggleHunger(minecraft);
                case "together_page" -> togetherPage(minecraft);
                case "recipe" -> recipe(minecraft);
                case "close_screen" -> closeScreen(minecraft);
                case "native_disconnect" -> nativeDisconnect(minecraft);
                case "native_rejoin" -> nativeRejoin(minecraft);
                case "observe_presence" -> observePresence(minecraft);
                case "finish" -> finish(minecraft);
                default -> throw new IllegalStateException("Unknown connected client action");
            }
        } catch (Throwable failure) {
            fail(minecraft, failure);
        } finally {
            drivingRejoinInput = false;
        }
    }

    private static void interact(Minecraft minecraft) throws Exception {
        Player target = requiredPlayer(minecraft);
        boolean sneak = flag(command, "sneak", false);
        int wantedClicks = number(command, "clicks", 1);
        require(wantedClicks >= 1 && wantedClicks <= 2, "Interaction count outside fixture bounds");
        if (step == 0) {
            if (!closeAllScreens(minecraft)) return;
            setKey(minecraft.options.keyShift, sneak);
            KeyMapping.click(minecraft.options.keyHotbarSlots[0].getKey());
            advance(1);
        }
        aim(minecraft, target, false);
        if (step == 1 && elapsed(500)) {
            if (!hit(minecraft, target) || minecraft.player.isShiftKeyDown() != sneak) return;
            require(minecraft.screen == null, "Interaction requires the in-world user entry point");
            require(!minecraft.player.getMainHandItem().isEmpty(), "Fixture food did not reach the client hand");
            facts.addProperty("actualNaturalRaycast", true);
            facts.addProperty("sneakState", minecraft.player.isShiftKeyDown());
            KeyMapping.click(minecraft.options.keyUse.getKey());
            clicks++;
            CHECKS.put("normalUseKeyEntryPoint", true);
            advance(2);
        } else if (step == 2 && elapsed(300)) {
            if (clicks < wantedClicks) {
                require(hit(minecraft, target), "Second interaction lost the naturally raycast target");
                KeyMapping.click(minecraft.options.keyUse.getKey());
                clicks++;
                advance(2);
                return;
            }
            setKey(minecraft.options.keyShift, false);
            facts.addProperty("useClicksIssued", clicks);
            advance(3);
        } else if (step == 3 && elapsed(400)) {
            if (OPTOUT_BETA6 || FULL_PARTNER_BETA6) {
                if (denialMessages == 0) return; // Wait for the actual server response within the existing command deadline.
                require(denialMessages == 1 && rewardMessages == 0,
                        "Native use must receive exactly one production opt-out refusal and no reward message");
                facts.addProperty("denialFeedback", FULL_PARTNER_BETA6 ? FULL_PARTNER_MESSAGE : OPTOUT_MESSAGE);
            }
            completeWithCapture(minecraft);
        }
    }

    private static void mealState(Minecraft minecraft) throws Exception {
        require(EXACT_BETA6, "Meal observation requires a narrow exact-beta6 mode");
        if (step == 0) {
            if (!closeAllScreens(minecraft)) return;
            setKey(minecraft.options.keyShift, false);
            advance(1);
        }
        aim(minecraft, requiredPlayer(minecraft), false);
        if (step == 1 && elapsed(700)) completeWithCapture(minecraft);
    }

    /** Hold/release the ordinary use key while naturally looking away from every player. */
    private static void eatFood(Minecraft minecraft) throws Exception {
        require(MILESTONE_BETA6 && ROLE.equals("a"), "Ordinary food input is limited to the milestone eater");
        int slot = number(command, "slot", -1);
        int before = number(command, "beforeCount", -1);
        require(slot >= 0 && slot < 3 && before >= 1 && before <= 2, "Invalid ordinary food fixture input");
        if (step == 0) {
            if (!closeAllScreens(minecraft)) return;
            setKey(minecraft.options.keyShift, false);
            KeyMapping.click(minecraft.options.keyHotbarSlots[slot].getKey());
            observedUsingItem = false;
            advance(1);
        }
        aim(minecraft, requiredPlayer(minecraft), true);
        if (step == 1 && elapsed(500)) {
            ItemStack held = minecraft.player.getMainHandItem();
            if (minecraft.player.getInventory().selected != slot || held.getCount() != before) return;
            require(BuiltInRegistries.ITEM.getKey(held.getItem()).toString().equals(text(command, "item", "")),
                    "Expected ordinary food must reach the client hand through its hotbar key");
            require(minecraft.screen == null && !(minecraft.hitResult instanceof EntityHitResult)
                    && minecraft.player.canEat(false) && !minecraft.player.isCreative() && !minecraft.player.isSpectator(),
                    "Eating requires a hungry Survival player, world input and no targeted entity");
            facts.addProperty("naturalRaycastNotEntity", true);
            facts.addProperty("ordinaryUseKey", true);
            facts.addProperty("useActivations", 1);
            facts.addProperty("item", text(command, "item", ""));
            facts.addProperty("beforeCount", before);
            advance(2);
            setKey(minecraft.options.keyUse, true);
            KeyMapping.click(minecraft.options.keyUse.getKey());
        } else if (step == 2) {
            observedUsingItem |= minecraft.player.isUsingItem();
            int current = minecraft.player.getInventory().getItem(slot).getCount();
            if (current == before) return;
            setKey(minecraft.options.keyUse, false);
            require(observedUsingItem && current == before - 1, "Ordinary eating must complete once before release");
            facts.addProperty("observedUsingItem", observedUsingItem);
            facts.addProperty("afterCount", current);
            CHECKS.put("ordinaryEatingThroughUseKey", true);
            advance(3);
        } else if (step == 3 && elapsed(700)) {
            if (minecraft.player.isUsingItem()) return;
            JsonObject snapshot = latest().getAsJsonObject("player");
            int hearts = number(command, "expectedHearts", -1);
            int expectedMessages = number(command, "expectedRewardMessages", hearts);
            if (snapshot == null || snapshot.get("triedCount").getAsInt() != number(command, "expectedUnique", -1)
                    || snapshot.get("earnedHearts").getAsDouble() != hearts
                    || minecraft.player.getMaxHealth() != 20 + hearts * 2
                    || minecraft.player.getFoodData().getFoodLevel() != number(command, "expectedHunger", -1)
                    || rewardMessages != expectedMessages) return;
            require(expectedMessages == 0 || documentedMilestoneMessage, "Actual milestone notification must match the documented reward");
            addSnapshotFacts();
            completeWithCapture(minecraft);
        }
    }

    private static void restartHealth(Minecraft minecraft) throws Exception {
        require(RESTART_BETA6 && RestartScope.PHASE.equals("restored"), "Health capture is scoped to the restored fixture");
        if (step == 0) {
            if (!closeAllScreens(minecraft)) return;
            facts.addProperty("quietHudStartTick", minecraft.level.getGameTime());
            advance(1);
        }
        aim(minecraft, requiredPlayer(minecraft), true);
        long ticks = minecraft.level.getGameTime() - facts.get("quietHudStartTick").getAsLong();
        int wanted = number(command, "quietTicks", 240);
        require(wanted >= 20 && wanted <= 240, "HUD settling interval outside fixture bounds");
        if (step == 1 && ticks >= wanted) {
            require(!minecraft.player.isUsingItem() && rewardMessages == 0,
                    "Restored health view must not have replayed or created any reward");
            facts.addProperty("quietHudTicks", ticks);
            addSnapshotFacts();
            completeWithCapture(minecraft);
        }
    }

    private static void captureWorld(Minecraft minecraft) throws Exception {
        Player target = requiredPlayer(minecraft);
        boolean away = flag(command, "aimAway", false);
        if (step == 0) {
            if (!closeAllScreens(minecraft)) return;
            setKey(minecraft.options.keyShift, false);
            advance(1);
        }
        aim(minecraft, target, away);
        if (step == 1 && elapsed(1500)) {
            JsonObject hunger = hungerEvidence(minecraft, target);
            boolean expected = flag(command, "expectHunger", true);
            require(hunger.get("cacheFresh").getAsBoolean(), "Nearby hunger snapshot is stale or absent");
            require(hunger.get("cacheContainsTarget").getAsBoolean(), "Nearby hunger snapshot lacks the other player");
            require(hunger.get("eligibleForBar").getAsBoolean() == expected, "Nearby hunger visibility differs from expected state");
            if (command.has("expectedValue")) require(hunger.get("value").getAsInt() == number(command, "expectedValue", -1),
                    "Displayed hunger snapshot differs from the authoritative fixture value");
            if (expected) require(targetNameTagFrames > 0, "No name-tag render event observed for nearby player");
            hunger.addProperty("nameTagRenderFrames", targetNameTagFrames);
            hunger.addProperty("pixelProof", "original screenshot requires visual inspection");
            facts.add("hunger", hunger);
            facts.addProperty("dayTime", minecraft.level.getDayTime());
            CHECKS.put(expected ? "targetedHungerInputsObserved" : "hiddenHungerInputsObserved", true);
            advance(2);
        }
        if (step == 2) completeWithCapture(minecraft);
    }

    private static void openJournal(Minecraft minecraft) throws Exception {
        if (step == 0) {
            if (!closeAllScreens(minecraft)) return;
            pressJournal();
            advance(1);
        } else if (step == 1 && minecraft.screen instanceof NomJournalScreen && settled(minecraft.screen)) {
            CHECKS.put("journalOpenedWithJ", true);
            addSnapshotFacts();
            completeWithCapture(minecraft);
        }
    }

    private static void journalTab(Minecraft minecraft) throws Exception {
        if (step == 0) {
            if (!ensureJournal(minecraft)) return;
            activate(minecraft.screen, text(command, "label", "Tried"));
            advance(1);
        } else if (step == 1 && settled(minecraft.screen)) {
            require(minecraft.screen instanceof NomJournalScreen, "Tab navigation left the journal");
            addSnapshotFacts();
            completeWithCapture(minecraft);
        }
    }

    private static void toggleFeeding(Minecraft minecraft) throws Exception {
        boolean allow = flag(command, "allow", true);
        String desired = "Accept food: " + (allow ? "ON" : "OFF");
        if (step == 0) {
            if (!ensureJournal(minecraft)) return;
            activate(minecraft.screen, "Together");
            advance(1);
        } else if (step == 1 && settled(minecraft.screen)) {
            if (REJOIN_BETA6) {
                require(!allow && findButton(minecraft.screen, "Accept food: ON") != null,
                        "Fresh recipient must change its native control from ON to OFF exactly once");
                facts.addProperty("nativeToggleActivations", 1);
            }
            if (findButton(minecraft.screen, desired) == null)
                activate(minecraft.screen, "Accept food: " + (allow ? "OFF" : "ON"));
            advance(2);
        } else if (step == 2 && elapsed(350)) {
            if (findButton(minecraft.screen, desired) == null) return;
            JsonObject snapshot = latest();
            if (!snapshot.has("player") || snapshot.getAsJsonObject("player").get("allowFeeding").getAsBoolean() != allow) return;
            facts.addProperty("serverAcknowledgedAllowFeeding", allow);
            CHECKS.put("feedingOptOutThroughBook", true);
            addSnapshotFacts();
            completeWithCapture(minecraft);
        }
    }

    private static void toggleHunger(Minecraft minecraft) throws Exception {
        boolean shown = flag(command, "shown", true);
        String desired = "Hunger bars: " + (shown ? "shown" : "hidden");
        if (step == 0) {
            if (!ensureJournal(minecraft)) return;
            if (findButton(minecraft.screen, desired) == null)
                activate(minecraft.screen, "Hunger bars: " + (shown ? "hidden" : "shown"));
            advance(1);
        } else if (step == 1 && elapsed(350)) {
            require(findButton(minecraft.screen, desired) != null, "Hunger visibility button did not update");
            facts.addProperty("localHungerShown", shown);
            CHECKS.put("localHungerControlThroughBook", true);
            completeWithCapture(minecraft);
        }
    }

    private static void togetherPage(Minecraft minecraft) throws Exception {
        int windowWidth = number(command, "windowWidth", 960);
        int windowHeight = number(command, "windowHeight", 640);
        boolean reduced = flag(command, "reducedMotion", false);
        if (step == 0) {
            require((windowWidth == 960 && windowHeight == 640) || (windowWidth == 640 && windowHeight == 480),
                    "Unsupported fixture viewport");
            minecraft.options.guiScale().set(2);
            GLFW.glfwSetWindowSize(minecraft.getWindow().getWindow(), windowWidth, windowHeight);
            advance(1);
        } else if (step == 1 && elapsed(350)) {
            if (minecraft.getWindow().getGuiScaledWidth() != windowWidth / 2
                    || minecraft.getWindow().getGuiScaledHeight() != windowHeight / 2) return;
            if (!ensureJournal(minecraft)) return;
            activate(minecraft.screen, "Together");
            if (NomClient.reducedMotion() != reduced)
                activate(minecraft.screen, reduced ? "Motion: on" : "Motion: reduced");
            focus(minecraft.screen, findButton(minecraft.screen, "Together"));
            require(minecraft.screen.keyPressed(GLFW.GLFW_KEY_HOME, 0, 0), "Together Home navigation failed");
            advance(2);
        } else if (step == 2 && settled(minecraft.screen)) {
            require(minecraft.screen instanceof NomJournalScreen, "Together page lost journal");
            int current = (int) instanceField(minecraft.screen, "page");
            int pages = ((List<?>) instanceField(minecraft.screen, "togetherPageStarts")).size();
            int wanted = number(command, "page", 0) < 0 ? pages - 1 : number(command, "page", 0);
            require(wanted >= 0 && wanted < pages, "Together requested page outside bounds");
            if (current < wanted) {
                require(minecraft.screen.keyPressed(GLFW.GLFW_KEY_PAGE_DOWN, 0, 0), "Together PageDown failed");
                if (reduced) require(!((NomJournalScreen) minecraft.screen).pageTurnActive(), "Reduced motion started a page animation");
                CHECKS.put("togetherKeyboardPagination", true);
                advance(2);
                return;
            }
            require(current == wanted, "Together keyboard navigation skipped requested page");
            require(NomClient.reducedMotion() == reduced, "Motion preference differs from the book control");
            if (reduced) CHECKS.put("togetherReducedMotion", true);
            facts.add("togetherLayout", inspectTogetherLayout(minecraft));
            BookUi.Rect area = (BookUi.Rect) instanceField(minecraft.screen, "listArea");
            int rowsY = (int) instanceField(minecraft.screen, "rowsY");
            double pointerX = (area.x() + area.width() / 2.0) * windowWidth / minecraft.screen.width;
            double pointerY = (rowsY + 6.0) * windowHeight / minecraft.screen.height;
            GLFW.glfwSetCursorPos(minecraft.getWindow().getWindow(), pointerX, pointerY);
            JsonObject hover = new JsonObject();
            hover.addProperty("windowX", pointerX);
            hover.addProperty("windowY", pointerY);
            hover.addProperty("target", "first visible Together row");
            facts.add("hoverInput", hover);
            addSnapshotFacts();
            advance(3);
        }
        if (step == 3 && elapsed(350)) {
            double[] cursorX = new double[1], cursorY = new double[1];
            GLFW.glfwGetCursorPos(minecraft.getWindow().getWindow(), cursorX, cursorY);
            JsonObject hover = facts.getAsJsonObject("hoverInput");
            require(Math.abs(cursorX[0] - hover.get("windowX").getAsDouble()) < 1.0
                    && Math.abs(cursorY[0] - hover.get("windowY").getAsDouble()) < 1.0,
                    "Together capture pointer left the hovered row");
            hover.addProperty("cursorPositionVerified", true);
            CHECKS.put("togetherRowHover", true);
            completeWithCapture(minecraft);
        }
    }

    private static JsonObject inspectTogetherLayout(Minecraft minecraft) throws Exception {
        Screen screen = minecraft.screen;
        require((int) instanceField(screen, "tab") == 3, "Together tab is not selected");
        List<?> rows = (List<?>) instanceField(screen, "rows");
        List<?> wrapped = (List<?>) instanceField(screen, "togetherRows");
        List<?> starts = (List<?>) instanceField(screen, "togetherPageStarts");
        BookUi.Rect area = (BookUi.Rect) instanceField(screen, "listArea");
        int rowsY = (int) instanceField(screen, "rowsY");
        int pagerY = (int) instanceField(screen, "pagerY");
        int available = pagerY - rowsY - 3;
        require(rows.size() == 10 && rows.size() == wrapped.size() && starts.size() > 1,
                "Expected all ten Together entries and multiple pages");
        JsonArray rowFacts = new JsonArray();
        for (int index = 0; index < rows.size(); index++) {
            Object row = rows.get(index), layout = wrapped.get(index);
            int height = (int) recordValue(layout, "height");
            require(height > 0 && height <= available, "A Together row exceeds the usable page height");
            JsonObject details = new JsonObject();
            details.addProperty("index", index);
            details.addProperty("height", height);
            for (String part : new String[] {"title", "subtitle"}) {
                List<?> lines = (List<?>) recordValue(layout, part);
                StringBuilder restored = new StringBuilder();
                JsonArray rendered = new JsonArray();
                for (Object value : lines) {
                    FormattedCharSequence line = (FormattedCharSequence) value;
                    require(minecraft.font.width(line) <= area.width() - 10, "Wrapped Together text exceeds the page width");
                    StringBuilder text = new StringBuilder();
                    line.accept((offset, style, codepoint) -> { text.appendCodePoint(codepoint); return true; });
                    if (!restored.isEmpty()) restored.append(' ');
                    restored.append(text);
                    rendered.add(text.toString());
                }
                String original = (String) recordValue(row, part);
                require(restored.toString().trim().replaceAll("\\s+", " ").equals(original.trim().replaceAll("\\s+", " ")),
                        "Together wrapping lost text");
                details.add(part, rendered);
            }
            rowFacts.add(details);
        }
        for (int page = 0; page < starts.size(); page++) {
            int first = ((Number) starts.get(page)).intValue();
            int end = page + 1 < starts.size() ? ((Number) starts.get(page + 1)).intValue() : rows.size();
            require(first >= 0 && end > first && end <= rows.size(), "Invalid Together page boundary");
            int bottom = rowsY;
            for (int index = first; index < end; index++) bottom += (int) recordValue(wrapped.get(index), "height");
            require(bottom <= pagerY - 3, "Together page overlaps navigation controls");
        }
        for (var child : screen.children()) if (child instanceof AbstractWidget widget && widget.visible)
            require(widget.getX() >= 0 && widget.getY() >= 0 && widget.getX() + widget.getWidth() <= screen.width
                    && widget.getY() + widget.getHeight() <= screen.height, "Book control is outside the viewport");
        JsonObject result = new JsonObject();
        result.addProperty("guiWidth", screen.width);
        result.addProperty("guiHeight", screen.height);
        result.addProperty("page", (int) instanceField(screen, "page") + 1);
        result.addProperty("pages", starts.size());
        result.addProperty("allRowsFit", true);
        result.addProperty("allTextPreserved", true);
        result.addProperty("controlsInViewport", true);
        result.add("rows", rowFacts);
        CHECKS.put(screen.width >= 440 ? "togetherSpreadWrapped" : "togetherCompactWrapped", true);
        return result;
    }

    private static Object instanceField(Object instance, String name) throws Exception {
        Field field = instance.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(instance);
    }

    private static Object recordValue(Object instance, String name) throws Exception {
        Method method = instance.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(instance);
    }

    private static void recipe(Minecraft minecraft) throws Exception {
        String name = text(command, "name", "Bread");
        if (step == 0) {
            if (!ensureJournal(minecraft)) return;
            activate(minecraft.screen, "Cookbook");
            advance(1);
        } else if (step == 1 && settled(minecraft.screen)) {
            EditBox search = minecraft.screen.children().stream().filter(EditBox.class::isInstance)
                    .map(EditBox.class::cast).filter(box -> box.active && box.visible).findFirst()
                    .orElseThrow(() -> new IllegalStateException("Missing cookbook search field"));
            focus(minecraft.screen, search);
            for (int index = search.getValue().length(); index > 0; index--)
                minecraft.screen.keyPressed(GLFW.GLFW_KEY_BACKSPACE, 0, 0);
            for (char character : name.toCharArray())
                require(minecraft.screen.charTyped(character, 0), "Cookbook search rejected keyboard text");
            advance(2);
        } else if (step == 2 && elapsed(350)) {
            activate(minecraft.screen, name);
            advance(3);
        } else if (step == 3 && elapsed(500)) {
            require(minecraft.screen != null && minecraft.screen.getClass().getSimpleName().equals("NomRecipeScreen"),
                    "Revealed cookbook recipe did not open through keyboard activation");
            require(minecraft.screen.getTitle().getString().equals(name), "Wrong revealed recipe opened");
            Button absentEmi = findButton(minecraft.screen, "EMI not installed");
            require(absentEmi != null && !absentEmi.active, "Expected truthful unavailable EMI control");
            facts.addProperty("recipeTitle", name);
            facts.addProperty("installedEmiTested", false);
            facts.addProperty("emiReason", "Exact approved dependency identity unavailable");
            CHECKS.put("revealedRecipeOpenedThroughCookbook", true);
            CHECKS.put("absentEmiControlDisabled", true);
            completeWithCapture(minecraft);
        }
    }

    private static void closeScreen(Minecraft minecraft) throws Exception {
        if (!closeAllScreens(minecraft)) return;
        setKey(minecraft.options.keyShift, false);
        acknowledge(minecraft);
    }

    /** Native pause-menu departure only; never kick or replace a connection. */
    private static void nativeDisconnect(Minecraft minecraft) throws Exception {
        require(REJOIN_BETA6 && ROLE.equals("b"), "Only the recipient may perform the scoped disconnect");
        if (step == 0) {
            if (!closeAllScreens(minecraft)) return;
            require(!expectedDisconnected && initialConnection == actualClientConnection(minecraft),
                    "Disconnect must use the original recipient connection");
            snapshotBeforeDisconnect = field("latest");
            require(!latest().getAsJsonObject("player").get("allowFeeding").getAsBoolean(),
                    "Recipient must already have the server-acknowledged opt-out");
            // The hosted Escape callback did not open the pause menu in the first
            // attempt. Enter the real vanilla menu, then use its actual Disconnect
            // control; never invoke a disconnect/login handler or create a screen.
            facts.addProperty("pauseMenuEntryPoint", "Minecraft.pauseGame(false)");
            advance(1);
            minecraft.pauseGame(false);
            facts.addProperty("pauseScreenAfterEntry", screenName(minecraft));
        } else if (step == 1 && elapsed(300)) {
            facts.addProperty("pauseScreenBeforeDisconnect", screenName(minecraft));
            require(minecraft.screen != null && !(minecraft.screen instanceof NomJournalScreen)
                            && findButton(minecraft.screen, "Disconnect") != null,
                    "Vanilla pause entry point must expose its real Disconnect control");
            expectedDisconnected = true;
            advance(2);
            activate(minecraft.screen, "Disconnect");
            facts.addProperty("disconnectControl", "Disconnect");
            CHECKS.put("nativeDisconnectControl", true);
        } else if (step == 2 && elapsed(500)) {
            if (minecraft.level != null || minecraft.player != null || minecraft.getConnection() != null) return;
            if (minecraft.getOverlay() != null || latest().has("player")) return;
            require(!initialConnection.isConnected(), "Native Disconnect must close the old TCP connection");
            String returnedMenu = findButton(minecraft.screen, "Direct Connection") != null ? "multiplayer"
                    : findButton(minecraft.screen, "Multiplayer") != null ? "title" : "unknown";
            require(!returnedMenu.equals("unknown"), "Disconnect must return to normal multiplayer or title controls");
            cacheClearedWhileDisconnected = true;
            facts.addProperty("worldOpened", false);
            facts.addProperty("networkConnected", false);
            facts.addProperty("oldConnectionClosed", true);
            facts.addProperty("productionSnapshotCleared", true);
            facts.addProperty("returnedScreen", screenName(minecraft));
            facts.addProperty("returnedMenu", returnedMenu);
            ConnectedRuntimeProof.checkpoint("recipient-disconnected-native");
            completeWithCapture(minecraft);
        }
    }

    /** Re-enter through the ordinary multiplayer address field and Join Server button. */
    private static void nativeRejoin(Minecraft minecraft) throws Exception {
        require(REJOIN_BETA6 && ROLE.equals("b"), "Only the recipient may perform the scoped rejoin");
        if (step == 0) {
            require(expectedDisconnected && cacheClearedWhileDisconnected && minecraft.level == null,
                    "Rejoin needs a completed native departure and cleared production snapshot");
            if (findButton(minecraft.screen, "Multiplayer") != null) {
                advance(1);
                activate(minecraft.screen, "Multiplayer");
            } else {
                require(findButton(minecraft.screen, "Direct Connection") != null, "Native multiplayer controls required");
                advance(2);
                activate(minecraft.screen, "Direct Connection");
            }
        } else if (step == 1 && elapsed(500)) {
            require(findButton(minecraft.screen, "Direct Connection") != null, "Multiplayer control must open server selection");
            advance(2);
            activate(minecraft.screen, "Direct Connection");
        } else if (step == 2 && elapsed(500)) {
            require(findButton(minecraft.screen, "Join Server") != null, "Actual Direct Connection controls required");
            EditBox address = minecraft.screen.children().stream().filter(EditBox.class::isInstance)
                    .map(EditBox.class::cast).findFirst().orElseThrow();
            focus(minecraft.screen, address);
            minecraft.screen.keyPressed(GLFW.GLFW_KEY_END, 0, 0);
            for (int n = address.getValue().length(); n > 0; n--)
                minecraft.screen.keyPressed(GLFW.GLFW_KEY_BACKSPACE, 0, 0);
            for (char c : "127.0.0.1:25565".toCharArray())
                require(minecraft.screen.charTyped(c, 0), "Native address field rejected fixture endpoint input");
            require(address.getValue().equals("127.0.0.1:25565"), "Only the existing runner-loopback server may be joined");
            facts.addProperty("directJoinScreen", screenName(minecraft));
            advance(3);
            activate(minecraft.screen, "Join Server");
            facts.addProperty("joinControl", "Join Server");
            facts.addProperty("addressEnteredThroughNativeField", true);
            CHECKS.put("nativeJoinServerControl", true);
        } else if (step == 3) {
            if (minecraft.level == null || minecraft.player == null || minecraft.getConnection() == null
                    || minecraft.getOverlay() != null || minecraft.screen != null || player(minecraft, OTHER) == null) return;
            Connection connected = actualClientConnection(minecraft);
            require(minecraft.player.getUUID().equals(initialIdentity) && connected != initialConnection
                            && connected.isConnected() && !connected.isMemoryConnection(),
                    "Rejoined recipient must keep its identity on a new real connection");
            JsonObject snapshot = latest();
            if (!snapshot.has("player")) return;
            require(field("latest") != snapshotBeforeDisconnect
                            && !snapshot.getAsJsonObject("player").get("allowFeeding").getAsBoolean(),
                    "Fresh post-login production snapshot must preserve receiving OFF");
            require(minecraft.level.players().size() == 2 && !minecraft.hasSingleplayerServer(),
                    "Both real players must be visible after recipient rejoin");
            expectedDisconnected = false;
            facts.addProperty("worldOpened", true);
            facts.addProperty("networkConnected", true);
            facts.addProperty("sameIdentity", true);
            facts.addProperty("newConnection", true);
            facts.addProperty("freshServerSnapshot", true);
            facts.addProperty("visiblePlayers", 2);
            ConnectedRuntimeProof.checkpoint("recipient-rejoined-same-identity");
            advance(4);
            pressJournal();
        } else if (step == 4 && minecraft.screen instanceof NomJournalScreen && settled(minecraft.screen)) {
            addSnapshotFacts();
            require(findButton(minecraft.screen, "Accept food: OFF") != null,
                    "Newly opened book must render the persisted recipient opt-out");
            CHECKS.put("freshRejoinedBookMatchesServer", true);
            completeWithCapture(minecraft);
        }
    }

    private static void observePresence(Minecraft minecraft) throws Exception {
        require(REJOIN_BETA6 && ROLE.equals("a"), "Only the continuously connected observer checks presence");
        boolean present = flag(command, "present", false);
        if (step == 0) {
            if (!closeAllScreens(minecraft)) return;
            if (present && player(minecraft, OTHER) == null) return;
            if (present) aim(minecraft, requiredPlayer(minecraft), false);
            advance(1);
        } else if (step == 1 && elapsed(700)) {
            if ((player(minecraft, OTHER) != null) != present) return;
            require(minecraft.level.players().size() == (present ? 2 : 1)
                            && actualClientConnection(minecraft) == initialConnection && initialConnection.isConnected(),
                    "Observer must remain on the same connection and receive the correct player presence");
            facts.addProperty("recipientPresent", present);
            facts.addProperty("visiblePlayers", minecraft.level.players().size());
            facts.addProperty("observerConnectionUnchanged", true);
            CHECKS.put(present ? "recipientReturnObserved" : "recipientDepartureObserved", true);
            completeWithCapture(minecraft);
        }
    }

    private static String screenName(Minecraft minecraft) {
        return minecraft.screen == null ? "world" : minecraft.screen.getClass().getName();
    }

    private static Connection actualClientConnection(Minecraft minecraft) throws Exception {
        Object listener = minecraft.getConnection();
        require(listener != null, "Connected client listener required for read-only transport observation");
        for (Class<?> type = listener.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!Connection.class.isAssignableFrom(field.getType())) continue;
                field.setAccessible(true);
                return (Connection) field.get(listener);
            }
        }
        throw new IllegalStateException("Actual client connection could not be observed");
    }

    private static void finish(Minecraft minecraft) throws Exception {
        if (EXACT_BETA6 && !closeAllScreens(minecraft)) return;
        ConnectedRuntimeProof.checkpoint("complete");
        facts.addProperty("completed", true);
        acknowledge(minecraft);
        writeResult(true);
        finished = true;
        System.out.println("NOMNOMUWU_CONNECTED_CLIENT_PASS role=" + ROLE + " captures=" + CAPTURES.size());
        if (RESTART_BETA6) minecraft.stop(); // Normal client shutdown, after all proof/ack files are complete.
        // Historical non-restart modes keep connections alive until their supervisor finishes.
    }

    private static boolean ensureJournal(Minecraft minecraft) {
        if (minecraft.screen instanceof NomJournalScreen) return true;
        if (!closeAllScreens(minecraft)) return false;
        if (System.nanoTime() - lastOpenAttempt > 500_000_000L) pressJournal();
        return false;
    }

    private static void pressJournal() {
        KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_J));
        lastOpenAttempt = System.nanoTime();
    }

    private static boolean closeAllScreens(Minecraft minecraft) {
        if (minecraft.screen == null) return true;
        minecraft.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
        return false;
    }

    private static void aim(Minecraft minecraft, Player target, boolean away) {
        Vec3 from = minecraft.player.getEyePosition();
        // Aim within the upper torso. At two blocks this also leaves the actual
        // overhead hunger bar inside the framebuffer instead of above its edge.
        Vec3 destination = target.position().add(0, target.getBbHeight() * 0.85, 0);
        Vec3 direction = destination.subtract(from);
        double horizontal = Math.sqrt(direction.x * direction.x + direction.z * direction.z);
        float yaw = (float) (Math.toDegrees(Math.atan2(direction.z, direction.x)) - 90.0 + (away ? 100 : 0));
        float pitch = (float) -Math.toDegrees(Math.atan2(direction.y, horizontal));
        minecraft.player.setYRot(yaw);
        minecraft.player.setXRot(pitch);
        minecraft.player.yRotO = yaw;
        minecraft.player.xRotO = pitch;
    }

    private static boolean hit(Minecraft minecraft, Player target) {
        return minecraft.hitResult instanceof EntityHitResult hit && hit.getEntity() == target;
    }

    private static Player player(Minecraft minecraft, String name) {
        if (minecraft.level == null) return null;
        return minecraft.level.players().stream().filter(player -> player.getGameProfile().getName().equals(name))
                .findFirst().orElse(null);
    }

    private static Player requiredPlayer(Minecraft minecraft) {
        Player target = player(minecraft, observedTarget);
        require(target != null && target != minecraft.player, "Other real connected player not present");
        return target;
    }

    private static JsonObject hungerEvidence(Minecraft minecraft, Player target) throws Exception {
        Map<?, ?> cache = (Map<?, ?>) field("HUNGER");
        Object hunger = cache.get(target.getId());
        double range = (double) field("hungerRange");
        String visibility = (String) field("hungerVisibility");
        boolean localShown = (boolean) field("showHunger");
        boolean fresh = System.nanoTime() - (long) field("hungerUpdated") <= 4_000_000_000L;
        boolean targeted = hit(minecraft, target);
        boolean inRange = minecraft.player.distanceToSqr(target) <= range * range;
        boolean lineOfSight = minecraft.player.hasLineOfSight(target);
        boolean eligible = !minecraft.options.hideGui && localShown && !visibility.equals("off")
                && !target.isSpectator() && !target.isInvisibleTo(minecraft.player) && !target.isCrouching()
                && inRange && lineOfSight && fresh && hunger != null
                && (!visibility.equals("targeted") || targeted);
        JsonObject result = new JsonObject();
        result.addProperty("cacheFresh", fresh);
        result.addProperty("cacheContainsTarget", hunger != null);
        result.addProperty("targeted", targeted);
        result.addProperty("inRange", inRange);
        result.addProperty("lineOfSight", lineOfSight);
        result.addProperty("localShown", localShown);
        result.addProperty("visibility", visibility);
        result.addProperty("range", range);
        result.addProperty("eligibleForBar", eligible);
        if (hunger != null) {
            Method value = hunger.getClass().getDeclaredMethod("value");
            Method max = hunger.getClass().getDeclaredMethod("max");
            value.setAccessible(true);
            max.setAccessible(true);
            result.addProperty("value", ((Number) value.invoke(hunger)).intValue());
            result.addProperty("max", ((Number) max.invoke(hunger)).intValue());
        }
        return result;
    }

    private static Object field(String name) throws Exception {
        Field field = NomClient.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private static JsonObject latest() throws Exception { return ((JsonObject) field("latest")).deepCopy(); }

    private static void addSnapshotFacts() throws Exception {
        JsonObject snapshot = latest();
        if (MILESTONE_BETA6 && Minecraft.getInstance().screen instanceof NomJournalScreen screen) {
            JsonObject rendered = ((JsonObject) instanceField(screen, "snapshot")).deepCopy();
            require(rendered.getAsJsonObject("player").equals(snapshot.getAsJsonObject("player")),
                    "Milestone book must use the current received production snapshot");
            snapshot = rendered;
            List<?> rows = (List<?>) instanceField(screen, "rows");
            int unique = snapshot.getAsJsonObject("player").get("triedCount").getAsInt();
            require((int) instanceField(screen, "tab") == 0 && rows.size() == unique,
                    "Actual Tried page must contain one row per server-discovered food");
            JsonArray tried = new JsonArray(), visibleRows = new JsonArray();
            for (Object row : rows) {
                String id = (String) recordValue(row, "itemId");
                String subtitle = (String) recordValue(row, "subtitle");
                require(subtitle.contains("Tasted"), "Visible Tried food row must be marked Tasted");
                tried.add(id);
                JsonObject visible = new JsonObject();
                visible.addProperty("item", id);
                visible.addProperty("title", (String) recordValue(row, "title"));
                visible.addProperty("subtitle", subtitle);
                visibleRows.add(visible);
            }
            JsonObject book = new JsonObject();
            book.addProperty("tab", 0);
            book.addProperty("rowCount", rows.size());
            book.add("triedFoodIds", tried);
            book.add("visibleRows", visibleRows);
            book.addProperty("snapshotMatchesReceived", true);
            facts.add("actualBook", book);
        }
        if (SHARE_BETA6 || CONTAINER_BETA6) {
            Screen screen = Minecraft.getInstance().screen;
            require(screen instanceof NomJournalScreen, "Actual journal required for received meal snapshot");
            JsonObject rendered = ((JsonObject) instanceField(screen, "snapshot")).deepCopy();
            require(rendered.getAsJsonObject("player").equals(snapshot.getAsJsonObject("player")),
                    "Rendered book snapshot differs from the latest received server state");
            snapshot = rendered;
            List<?> rows = (List<?>) instanceField(screen, "rows");
            require((int) instanceField(screen, "tab") == 0 && rows.size() == 1,
                    "Tried page must contain exactly the newly shared meal");
            JsonArray tried = new JsonArray();
            for (var value : snapshot.getAsJsonArray("foods")) {
                JsonObject food = value.getAsJsonObject();
                if (food.get("tried").getAsBoolean()) tried.add(food.get("id").getAsString());
            }
            require(tried.size() == 1, "Actual book snapshot must contain one first-taste credit");
            JsonObject book = new JsonObject();
            book.addProperty("tab", 0);
            book.addProperty("rowCount", rows.size());
            book.addProperty("onlyTriedFood", tried.get(0).getAsString());
            book.addProperty("visibleItem", (String) recordValue(rows.getFirst(), "itemId"));
            book.addProperty("visibleTitle", (String) recordValue(rows.getFirst(), "title"));
            book.addProperty("visibleSubtitle", (String) recordValue(rows.getFirst(), "subtitle"));
            book.addProperty("snapshotMatchesReceived", true);
            facts.add("actualBook", book);
        }
        if (PREFERENCE_BETA6) {
            Screen screen = Minecraft.getInstance().screen;
            require(screen instanceof NomJournalScreen, "Actual journal required for opt-out snapshot");
            JsonObject rendered = ((JsonObject) instanceField(screen, "snapshot")).deepCopy();
            require(rendered.getAsJsonObject("player").equals(snapshot.getAsJsonObject("player")),
                    "Opt-out book must use the latest received production snapshot");
            snapshot = rendered;
            JsonArray tried = new JsonArray();
            for (var value : snapshot.getAsJsonArray("foods")) {
                JsonObject food = value.getAsJsonObject();
                if (food.get("tried").getAsBoolean()) tried.add(food.get("id").getAsString());
            }
            int tab = (int) instanceField(screen, "tab");
            List<?> rows = (List<?>) instanceField(screen, "rows");
            require((tab == 0 || tab == 3) && (tab == 0 ? rows.isEmpty() : rows.size() == 10) && tried.isEmpty(),
                    "Tried must stay empty; Together retains its ten existing help and achievement rows");
            String label = "Accept food: " + (snapshot.getAsJsonObject("player").get("allowFeeding").getAsBoolean() ? "ON" : "OFF");
            require(findButton(screen, label) != null, "Rendered receiving control must match the acknowledged preference");
            JsonObject book = new JsonObject();
            book.addProperty("tab", tab);
            book.addProperty("rowCount", rows.size());
            book.add("triedFoodIds", tried);
            book.addProperty("acceptFoodLabel", label);
            book.addProperty("snapshotMatchesReceived", true);
            facts.add("actualBook", book);
        }
        if (!snapshot.has("player")) return;
        JsonObject source = snapshot.getAsJsonObject("player");
        JsonObject safe = new JsonObject();
        for (String key : new String[] {"allowFeeding", "triedCount", "eligibleCount", "progressCount",
                "earnedHearts", "nextMilestone", "feeds", "sharedMeals", "foodsToNext", "halfNutritionRemainder"})
            if (source.has(key)) safe.add(key, source.get(key).deepCopy());
        facts.add("serverSnapshot", safe);
        if (snapshot.has("lockedRecipes")) facts.add("lockedRecipes", snapshot.get("lockedRecipes").deepCopy());
        if (snapshot.has("recipes")) facts.addProperty("revealedRecipes", snapshot.getAsJsonArray("recipes").size());
    }

    private static Button findButton(Screen screen, String label) {
        if (screen == null) return null;
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.visible && button.getMessage().getString().equals(label)).findFirst().orElse(null);
    }

    private static void focus(Screen screen, AbstractWidget target) {
        require(target != null && target.visible && target.active, "Cannot focus missing or disabled control");
        for (int index = 0; index < 100 && screen.getFocused() != target; index++)
            screen.keyPressed(GLFW.GLFW_KEY_TAB, 0, 0);
        require(screen.getFocused() == target && target.isFocused(), "Tab navigation failed to reach control");
        CHECKS.put("keyboardTabFocus", true);
    }

    private static void activate(Screen screen, String label) {
        Button target = findButton(screen, label);
        require(target != null, "Missing actual book control: " + label);
        focus(screen, target);
        require(screen.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0), "Book control rejected keyboard activation");
        CHECKS.put("keyboardButtonActivation", true);
    }

    private static void setKey(KeyMapping key, boolean down) { KeyMapping.set(key.getKey(), down); }
    private static void advance(int next) { step = next; stepStarted = System.nanoTime(); }
    private static boolean elapsed(long milliseconds) { return System.nanoTime() - stepStarted >= milliseconds * 1_000_000L; }
    private static boolean settled(Screen screen) {
        return elapsed(500) && (!(screen instanceof NomJournalScreen journal) || !journal.pageTurnActive());
    }

    private static void completeWithCapture(Minecraft minecraft) throws Exception {
        if (EXACT_BETA6 && !captureStarted && minecraft.player != null) {
            JsonObject local = new JsonObject();
            local.addProperty("hunger", minecraft.player.getFoodData().getFoodLevel());
            local.addProperty("saturation", minecraft.player.getFoodData().getSaturationLevel());
            local.addProperty("maxHealth", minecraft.player.getMaxHealth());
            int bread = 0;
            for (int i = 0; i < minecraft.player.getInventory().getContainerSize(); i++) {
                ItemStack stack = minecraft.player.getInventory().getItem(i);
                if (stack.is(Items.BREAD)) bread += stack.getCount();
            }
            local.addProperty("breadItems", bread);
            facts.add("localMealState", local);
            if (PREFERENCE_BETA6) facts.add("rewardState", optOutRewardState(minecraft));
            if (FULL_PARTNER_BETA6) {
                if (fullInventoryBaseline == null) fullInventoryBaseline = InventoryObservation.copy(minecraft.player);
                facts.add("fullInventory", InventoryObservation.observe(minecraft.player, fullInventoryBaseline));
                facts.addProperty("everUsingItem", fullPartnerEverUsingItem);
            }
            if (CONTAINER_BETA6) {
                if (fullInventoryBaseline == null) {
                    require(!command.get("containerMealShared").getAsBoolean(), "Client baseline must precede native container input");
                    fullInventoryBaseline = InventoryObservation.copy(minecraft.player);
                }
                var food = BuiltInRegistries.ITEM.get(ResourceLocation.parse(command.get("containerFood").getAsString()));
                facts.add("containerInventory", ContainerMealObservation.inventory(minecraft.player, fullInventoryBaseline,
                        ROLE.equals("a"), command.get("containerMealShared").getAsBoolean(), food, new ItemStack(Items.BOWL)));
                facts.addProperty("everUsingItem", fullPartnerEverUsingItem);
            }
            if (MILESTONE_BETA6) {
                local.addProperty("health", minecraft.player.getHealth());
                JsonObject inventory = new JsonObject();
                for (var item : List.of(Items.BREAD, Items.APPLE, Items.CARROT)) {
                    int total = 0;
                    for (int slot = 0; slot < minecraft.player.getInventory().getContainerSize(); slot++) {
                        ItemStack stack = minecraft.player.getInventory().getItem(slot);
                        if (stack.is(item)) total += stack.getCount();
                    }
                    inventory.addProperty(BuiltInRegistries.ITEM.getKey(item).toString(), total);
                }
                local.add("foodInventory", inventory);
                facts.addProperty("milestoneRewardMessages", rewardMessages);
                facts.addProperty("documentedMilestoneMessage", documentedMilestoneMessage);
                if (documentedMilestoneMessage) facts.addProperty("milestoneRewardText", MILESTONE_MESSAGE);
            }
        }
        String filename = text(command, "capture", "");
        if (filename.isEmpty()) { acknowledge(minecraft); return; }
        if (!captureStarted) {
            require(filename.matches("[a-z0-9][a-z0-9-]{1,100}\\.png"), "Unsafe fixture capture filename");
            Path screenshot = minecraft.gameDirectory.toPath().resolve("screenshots").resolve(filename);
            Files.createDirectories(screenshot.getParent());
            Files.deleteIfExists(screenshot);
            JsonObject detail = new JsonObject();
            detail.addProperty("role", ROLE);
            detail.addProperty("commandId", command.get("id").getAsInt());
            detail.addProperty("action", text(command, "action", ""));
            detail.addProperty("filename", filename);
            detail.addProperty("framebufferWidth", minecraft.getMainRenderTarget().width);
            detail.addProperty("framebufferHeight", minecraft.getMainRenderTarget().height);
            detail.addProperty("guiWidth", minecraft.getWindow().getGuiScaledWidth());
            detail.addProperty("guiHeight", minecraft.getWindow().getGuiScaledHeight());
            detail.addProperty("worldOpened", minecraft.level != null);
            detail.addProperty("networkConnected", minecraft.getConnection() != null);
            detail.addProperty("syntheticSnapshot", false);
            detail.addProperty("screen", minecraft.screen == null ? "world" : minecraft.screen.getClass().getSimpleName());
            detail.addProperty("reducedMotion", NomClient.reducedMotion());
            if (minecraft.screen != null && minecraft.screen.getFocused() instanceof AbstractWidget focused)
                detail.addProperty("focusedLabel", focused.getMessage().getString());
            CAPTURE_DONE.set(false);
            captureStarted = true;
            Screenshot.grab(minecraft.gameDirectory, filename, minecraft.getMainRenderTarget(), message ->
                    minecraft.execute(() -> {
                        try {
                            require(Files.isRegularFile(screenshot) && Files.size(screenshot) > 0, "Original connected screenshot missing");
                            ConnectedRuntimeProof.checkpoint("capture:" + filename.replace(".png", ""));
                            CAPTURES.add(detail);
                            CAPTURE_DONE.set(true);
                        } catch (Throwable failure) { fail(minecraft, failure); }
                    }));
            return;
        }
        if (CAPTURE_DONE.get()) {
            facts.addProperty("capture", filename);
            acknowledge(minecraft);
        }
    }

    private static void acknowledge(Minecraft minecraft) throws IOException {
        JsonObject ack = new JsonObject();
        ack.addProperty("role", ROLE);
        ack.addProperty("id", command.get("id").getAsInt());
        ack.addProperty("action", text(command, "action", ""));
        ack.addProperty("ok", true);
        ack.add("facts", facts.deepCopy());
        COMMANDS.add(ack.deepCopy());
        atomic(ROOT.resolve("ack-" + ROLE + ".json"), ack);
        lastId = command.get("id").getAsInt();
        command = null;
        idleStarted = System.nanoTime();
        writeResult(false);
    }

    private static void writeResult(boolean passed) throws IOException {
        JsonObject result = new JsonObject();
        result.addProperty("suite", CONTAINER_BETA6 ? "exact-beta6-container-split-v1"
                : FULL_PARTNER_BETA6 ? "exact-beta6-full-partner-refusal-v1"
                : RESTART_BETA6 ? "exact-beta6-clean-restart-v1"
                : MILESTONE_BETA6 ? "exact-beta6-ordinary-food-milestone-v1"
                : REJOIN_BETA6 ? "exact-beta6-recipient-rejoin-v1"
                : OPTOUT_BETA6 ? "exact-beta6-recipient-optout-v1"
                : SHARE_BETA6 ? "exact-beta6-one-shared-bread-v1" : "connected-clients-visual-fix-v2");
        result.addProperty("role", ROLE);
        if (RESTART_BETA6) result.addProperty("restart_phase", RestartScope.PHASE);
        result.addProperty("passed", passed);
        result.addProperty("status", passed ? "passed" : finished ? "failed" : "running");
        result.addProperty("ready", ready);
        result.addProperty("worldOpened", ready);
        result.addProperty("syntheticSnapshot", false);
        result.addProperty("installedEmiTested", false);
        JsonObject checks = new JsonObject();
        CHECKS.forEach(checks::addProperty);
        result.add("checks", checks);
        result.add("commands", COMMANDS.deepCopy());
        result.add("captureDetails", CAPTURES.deepCopy());
        atomic(ROOT.resolve("client-" + ROLE + "-result.json"), result);
    }

    /** Read-only view of normal client advancement packets and local player state. */
    private static JsonObject optOutRewardState(Minecraft minecraft) throws Exception {
        Map<?, ?> progress = (Map<?, ?>) instanceField(minecraft.getConnection().getAdvancements(), "progress");
        JsonArray completed = new JsonArray();
        for (var entry : progress.entrySet()) {
            require(entry.getKey() instanceof AdvancementHolder && entry.getValue() instanceof AdvancementProgress,
                    "Unexpected client advancement progress shape");
            AdvancementHolder holder = (AdvancementHolder) entry.getKey();
            AdvancementProgress value = (AdvancementProgress) entry.getValue();
            if (!holder.id().getNamespace().equals("nomnomuwu")) continue;
            for (String criterion : value.getCompletedCriteria()) completed.add(holder.id() + ":" + criterion);
        }
        require(completed.isEmpty() && rewardMessages == 0 && !minecraft.player.isUsingItem(),
                "Refused meal must produce no client advancement, reward notification or fallback eating");
        JsonObject result = new JsonObject();
        result.add("completedNomAdvancements", completed);
        result.addProperty("rewardMessages", rewardMessages);
        result.addProperty("denialMessages", denialMessages);
        result.addProperty("usingItem", minecraft.player.isUsingItem());
        result.addProperty("experienceLevel", minecraft.player.experienceLevel);
        result.addProperty("experienceTotal", minecraft.player.totalExperience);
        result.addProperty("experienceProgress", minecraft.player.experienceProgress);
        return result;
    }

    private static void atomic(Path destination, JsonObject value) throws IOException {
        Files.createDirectories(destination.getParent());
        Path temporary = destination.resolveSibling(destination.getFileName() + ".tmp");
        Files.writeString(temporary, value.toString() + "\n");
        Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static String text(JsonObject object, String key, String fallback) {
        return object.has(key) ? object.get(key).getAsString() : fallback;
    }
    private static int number(JsonObject object, String key, int fallback) {
        return object.has(key) ? object.get(key).getAsInt() : fallback;
    }
    private static boolean flag(JsonObject object, String key, boolean fallback) {
        return object.has(key) ? object.get(key).getAsBoolean() : fallback;
    }
    private static void require(boolean value, String message) { if (!value) throw new IllegalStateException(message); }

    private static void fail(Minecraft minecraft, Throwable failure) {
        if (finished) return;
        finished = true;
        if (minecraft.options != null) {
            setKey(minecraft.options.keyShift, false);
            setKey(minecraft.options.keyUse, false);
        }
        System.err.println("NOMNOMUWU_CONNECTED_CLIENT_FAIL role=" + ROLE + " step=" + step + " " + failure);
        failure.printStackTrace();
        try {
            JsonObject result = new JsonObject();
            result.addProperty("role", ROLE);
            result.addProperty("ok", false);
            result.addProperty("commandId", command == null ? -1 : command.get("id").getAsInt());
            result.addProperty("action", command == null ? "startup" : text(command, "action", "unknown"));
            result.addProperty("step", step);
            result.addProperty("reason", failure.getClass().getSimpleName() + ": " + failure.getMessage());
            if (REJOIN_BETA6) {
                result.addProperty("observedScreen", screenName(minecraft));
                result.addProperty("worldOpened", minecraft.level != null);
                result.addProperty("networkConnected", minecraft.getConnection() != null);
                JsonArray controls = new JsonArray();
                for (String label : List.of("Disconnect", "Back to Game", "Multiplayer", "Direct Connection",
                        "Join Server", "Cancel", "Accept food: ON", "Accept food: OFF"))
                    if (findButton(minecraft.screen, label) != null) controls.add(label);
                result.add("observedNativeControls", controls);
                if (facts != null) result.add("partialFacts", facts.deepCopy());
            }
            atomic(ROOT.resolve("failure-" + ROLE + ".json"), result);
            writeResult(false);
        } catch (IOException ignored) { /* Process failure still makes the hosted check fail. */ }
        System.exit(1);
    }
}
