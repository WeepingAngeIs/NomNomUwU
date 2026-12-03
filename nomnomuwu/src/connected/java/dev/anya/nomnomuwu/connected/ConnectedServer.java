package dev.anya.nomnomuwu.connected;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.anya.nomnomuwu.FoodCatalog;
import dev.anya.nomnomuwu.NomData;
import dev.anya.nomnomuwu.NomNetwork;
import dev.anya.nomnomuwu.NomProgress;
import dev.anya.nomnomuwu.NomSettings;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Coordinates real socket-connected clients in one disposable world. Test setup may
 * place players/items and hunger; all meal/progression mutations come from ordinary
 * client input and the packaged production JAR. IPC never carries a gameplay packet.
 */
public final class ConnectedServer {
    private static final boolean CONTAINER_BETA6 = Boolean.getBoolean("nomnomuwu.containerSplitBeta6");
    private static final boolean SHARE_BETA6 = Boolean.getBoolean("nomnomuwu.shareBeta6");
    private static final boolean OPTOUT_BETA6 = Boolean.getBoolean("nomnomuwu.optOutBeta6");
    private static final boolean FULL_PARTNER_BETA6 = Boolean.getBoolean("nomnomuwu.fullPartnerBeta6");
    private static final boolean REJOIN_BETA6 = Boolean.getBoolean("nomnomuwu.rejoinBeta6");
    private static final boolean RESTART_BETA6 = RestartScope.ENABLED;
    private static final boolean RESTORED = RESTART_BETA6 && RestartScope.PHASE.equals("restored");
    private static final boolean MILESTONE_BETA6 = Boolean.getBoolean("nomnomuwu.milestoneBeta6") || RESTART_BETA6;
    private static final boolean PREFERENCE_BETA6 = OPTOUT_BETA6 || REJOIN_BETA6 || FULL_PARTNER_BETA6;
    private static final boolean EXACT_BETA6 = CONTAINER_BETA6 || SHARE_BETA6 || PREFERENCE_BETA6 || MILESTONE_BETA6;
    private static final String SUITE = CONTAINER_BETA6 ? "exact-beta6-container-split-v1"
            : FULL_PARTNER_BETA6 ? "exact-beta6-full-partner-refusal-v1"
            : RESTART_BETA6 ? "exact-beta6-clean-restart-v1"
            : MILESTONE_BETA6 ? "exact-beta6-ordinary-food-milestone-v1"
            : REJOIN_BETA6 ? "exact-beta6-recipient-rejoin-v1"
            : OPTOUT_BETA6 ? "exact-beta6-recipient-optout-v1"
            : SHARE_BETA6 ? "exact-beta6-one-shared-bread-v1" : "connected-clients-beta4-visual-fix-v1";
    private static final List<String> MEAL_AWARDS = List.of("feed_1", "feed_10", "feed_50", "share_1", "share_10", "share_25");
    private static JsonObject optOutBaselineA;
    private static JsonObject optOutBaselineB;
    private static boolean optOutConfirmed;
    private static final Path ROOT = RestartScope.sharedRoot();
    private static final JsonArray RESULTS = new JsonArray();
    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<Integer> INTERACTION_TICKS = new ArrayList<>();
    private static final JsonArray CONSUMPTIONS = new JsonArray();
    private static JsonObject milestoneSettings;
    private static JsonObject restartPrivate;
    private static boolean progressLoadedBeforeLogin;
    private static boolean restartIdentitiesMatched;
    private static boolean restartWorldMatched;
    private static boolean normalStopRequested;
    private static List<ItemStack> fullInventoryA;
    private static List<ItemStack> fullInventoryB;
    private static JsonObject fullPartnerSettings;
    private static JsonObject fullPartnerAttempt;
    private static ContainerMealObservation.Selection containerMeal;
    private static JsonObject containerSettings;
    private static boolean containerInteractionClaimed;

    private static final long STARTED = System.nanoTime();
    private static MinecraftServer server;
    private static ServerPlayer a;
    private static ServerPlayer b;
    private static int stepIndex;
    private static int phase;
    private static int phaseTick;
    private static int commandId;
    private static int pendingId;
    private static int networkInteractions;
    private static int interactionsBefore;
    private static int finishA;
    private static int finishB;
    private static boolean prepared;
    private static boolean playersPlaced;
    private static boolean finished;
    private static long stepStarted;
    private static JsonObject pendingAck;
    private static UUID recipientIdentity;
    private static ServerPlayer originalRecipient;
    private static Connection originalRecipientConnection;
    private static Connection observerConnection;
    private static boolean recipientPresent = true;
    private static int recipientDepartures;
    private static int recipientRejoins;
    private static boolean recipientNewConnection;

    private ConnectedServer() {}

    private record Step(String name, Runnable prepare, String role, JsonObject command,
                        Runnable verify, int settleTicks) {}

    public static void started(ServerStartedEvent event) {
        server = event.getServer();
        try {
            require(server.isDedicatedServer(), "A dedicated server is required");
            require(server.getPlayerList().getPlayers().isEmpty(), "Disposable world must start empty");
            Files.createDirectories(ROOT);
            ConnectedRuntimeProof.checkpoint("dedicated-server-started");
            if (RESTORED) restoreBeforeLogin();
            else {
            command("gamerule doMobSpawning false");
            command("gamerule doDaylightCycle false");
            command("gamerule doWeatherCycle false");
            command("gamerule naturalRegeneration false");
            command("gamerule doInsomnia false");
            command("gamerule sendCommandFeedback false");
            command("difficulty normal");
            command("time set day");
            command("weather clear");
            command("setworldspawn 0 81 0");
            // Original fixture geometry only; no saved world, player data, or imported assets.
            for (int x = -12; x <= 16; x++) for (int z = -12; z <= 12; z++) {
                server.overworld().setBlockAndUpdate(new BlockPos(x, 80, z), Blocks.SMOOTH_STONE.defaultBlockState());
                for (int y = 81; y <= 85; y++)
                    server.overworld().setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
            }
            }
            JsonObject ready = new JsonObject();
            ready.addProperty("status", "ready");
            ready.addProperty("world", "disposable-generated-fixture");
            write(ROOT.resolve("server-ready.json"), ready);
            System.out.println("NOMNOMUWU_CONNECTED_SERVER_READY");
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    public static void stopped(ServerStoppedEvent event) {
        if (!RESTART_BETA6 || event.getServer() != server) return;
        try {
            JsonObject stopped = new JsonObject();
            stopped.addProperty("restart_phase", RestartScope.PHASE);
            stopped.addProperty("normal_stop_requested", normalStopRequested);
            stopped.addProperty("entry_point", "vanilla stop command");
            stopped.addProperty("server_stopped_event", true);
            stopped.addProperty("scenario_complete", finishA != 0 && finishB != 0 && stepIndex == STEPS.size());
            write(ROOT.resolve("server-stopped.json"), stopped);
        } catch (IOException ignored) { System.err.println("NOMNOMUWU_CONNECTED_STOP_PROOF_FAIL"); }
    }

    private static void restoreBeforeLogin() throws IOException {
        Path world = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        require(Files.isRegularFile(world.resolve("data/nomnomuwu.dat")), "Saved production data must exist before restart login");
        restartPrivate = JsonParser.parseString(Files.readString(ROOT.getParent().resolve("restart-private.json"))).getAsJsonObject();
        require(restartPrivate.get("run").getAsString().equals(System.getenv("GITHUB_RUN_ID"))
                && restartPrivate.get("commit").getAsString().equals(System.getenv("GITHUB_SHA")),
                "Only this hosted run's newly created disposable save may be reopened");
        require(world.toString().equals(restartPrivate.get("private_world_path").getAsString())
                && server.overworld().getSeed() == restartPrivate.get("private_world_seed").getAsLong(),
                "Restart must reopen the exact same disposable world");
        restartWorldMatched = true;
        milestoneSettings = NomData.get(server).settings().toJson();
        require(milestoneSettings.equals(restartPrivate.getAsJsonObject("settings"))
                && milestoneSettings.equals(new NomSettings().toJson()), "Saved production settings must load unchanged");
        for (String role : List.of("a", "b")) {
            UUID id = UUID.fromString(restartPrivate.getAsJsonObject("private_identities").get(role).getAsString());
            NomData.PlayerRecord loaded = NomData.get(server).player(id);
            JsonObject expected = restartPrivate.getAsJsonObject("state_" + role);
            Set<String> foods = expected.getAsJsonArray("tried_food_ids").asList().stream().map(e -> e.getAsString())
                    .collect(java.util.stream.Collectors.toSet());
            Set<String> awards = expected.getAsJsonArray("earned_milestones").asList().stream().map(e -> e.getAsString())
                    .collect(java.util.stream.Collectors.toSet());
            require(loaded.introduced && loaded.discoveredFoods.equals(foods) && loaded.earnedMilestones.equals(awards)
                    && loaded.earnedHearts == expected.get("earned_hearts").getAsDouble()
                    && loaded.grantedHearts == 0 && loaded.progressOffset == 0,
                    "Production progress must already be restored from disk before any player logs in");
        }
        progressLoadedBeforeLogin = true;
        ConnectedRuntimeProof.checkpoint("saved-production-progress-loaded-before-login");
    }

    public static void interacted(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof ServerPlayer giver)
                || !(event.getTarget() instanceof ServerPlayer recipient)) return;
        if ((giver == a && recipient == b) || (giver == b && recipient == a)) {
            if (event.getHand() == InteractionHand.MAIN_HAND) {
                networkInteractions++;
                INTERACTION_TICKS.add(server.getTickCount());
                if (CONTAINER_BETA6) containerInteractionClaimed = event.isCanceled() && giver.isShiftKeyDown();
                if (FULL_PARTNER_BETA6) {
                    fullPartnerAttempt = new JsonObject();
                    fullPartnerAttempt.addProperty("sharingRequested", giver.isShiftKeyDown());
                    fullPartnerAttempt.addProperty("giverNeedsFood", giver.getFoodData().needsFood());
                    fullPartnerAttempt.addProperty("recipientNeedsFood", recipient.getFoodData().needsFood());
                    fullPartnerAttempt.addProperty("recipientCanEatBread", recipient.canEat(false));
                    fullPartnerAttempt.addProperty("bothAcceptFood", NomProgress.allowFeeding(giver) && NomProgress.allowFeeding(recipient));
                    fullPartnerAttempt.addProperty("interactionClaimedByProduction", event.isCanceled());
                }
            }
        }
    }

    /** Passive observation of vanilla completed eating, never a consumption invocation. */
    public static void consumed(LivingEntityUseItemEvent.Finish event) {
        if (!(MILESTONE_BETA6 || FULL_PARTNER_BETA6 || CONTAINER_BETA6) || finished || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (player != a && player != b) return;
        JsonObject observed = new JsonObject();
        observed.addProperty("role", role(player));
        observed.addProperty("item", BuiltInRegistries.ITEM.getKey(event.getItem().getItem()).toString());
        observed.addProperty("server_tick", server.getTickCount());
        observed.addProperty("event", "LivingEntityUseItemEvent.Finish");
        CONSUMPTIONS.add(observed);
    }

    public static void tick(ServerTickEvent.Post event) {
        if (finished || server == null || event.getServer() != server) return;
        try {
            require(System.nanoTime() - STARTED < 480_000_000_000L, "Connected fixture exceeded eight minutes");
            if (!prepared) {
                a = server.getPlayerList().getPlayerByName("NomFixtureA");
                b = server.getPlayerList().getPlayerByName("NomFixtureB");
                if (a != null && !(a instanceof FakePlayer) && !Files.exists(ROOT.resolve("joined-a.json"))) {
                    JsonObject joined = new JsonObject();
                    joined.addProperty("role", "a");
                    joined.addProperty("connected", true);
                    write(ROOT.resolve("joined-a.json"), joined);
                }
                if (a == null || b == null) return;
                assertConnections();
                if (!playersPlaced) {
                    preparePlayers();
                    playersPlaced = true;
                }
                if (!ready("a") || !ready("b")) return;
                buildSteps();
                prepared = true;
                ConnectedRuntimeProof.checkpoint("two-real-clients-connected");
            }
            if (REJOIN_BETA6) observeRejoinLifecycle();
            if (stepIndex >= STEPS.size()) {
                finishClients();
                return;
            }
            Step step = STEPS.get(stepIndex);
            String action = step.command.get("action").getAsString();
            boolean transition = REJOIN_BETA6 && (action.equals("native_disconnect")
                    || action.equals("native_rejoin") || (action.equals("observe_presence")
                    && !step.command.get("present").getAsBoolean()));
            if (!transition) assertConnections();
            if (phase == 0) {
                step.prepare.run();
                interactionsBefore = networkInteractions;
                phaseTick = server.getTickCount();
                stepStarted = System.nanoTime();
                pendingAck = null;
                phase = 1;
            }
            require(System.nanoTime() - stepStarted < 45_000_000_000L,
                    "Timed out at connected scenario: " + step.name);
            if (phase == 1 && elapsedTicks(step.settleTicks)) {
                pendingId = send(step.role, step.command);
                phase = 2;
            }
            if (phase == 2) {
                JsonObject ack = ack(step.role, pendingId);
                if (ack == null) return;
                require(ack.has("ok") && ack.get("ok").getAsBoolean(),
                        "Client reported failure at connected scenario: " + step.name);
                pendingAck = ack;
                phaseTick = server.getTickCount();
                phase = 3;
            }
            if (phase == 3 && elapsedTicks(5)) {
                step.verify.run();
                JsonObject result = new JsonObject();
                result.addProperty("scenario", step.name);
                result.addProperty("status", "passed");
                result.addProperty("client_role", step.role);
                result.addProperty("command_id", pendingId);
                result.addProperty("action", step.command.get("action").getAsString());
                result.addProperty("real_network_interactions", networkInteractions - interactionsBefore);
                result.addProperty("day_time", server.overworld().getDayTime());
                if (step.command.has("capture")) result.addProperty("screenshot", step.command.get("capture").getAsString());
                result.add("a", publicState(a));
                result.add("b", publicState(b));
                if (REJOIN_BETA6) result.add("rejoin", rejoinState());
                RESULTS.add(result);
                ConnectedRuntimeProof.checkpoint("scenario:" + step.name);
                writeProgress("running");
                System.out.println("NOMNOMUWU_CONNECTED_SCENARIO_PASS " + step.name);
                stepIndex++;
                phase = 0;
            }
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    private static void preparePlayers() throws ReflectiveOperationException, IOException {
        if (RESTORED) {
            require(progressLoadedBeforeLogin && restartWorldMatched, "Saved state must load before players rejoin");
            require(a.getUUID().toString().equals(restartPrivate.getAsJsonObject("private_identities").get("a").getAsString())
                    && b.getUUID().toString().equals(restartPrivate.getAsJsonObject("private_identities").get("b").getAsString()),
                    "Both reopened clients must retain the original disposable player identities");
            restartIdentitiesMatched = true;
            require(publicState(a).equals(restartPrivate.getAsJsonObject("state_a"))
                    && publicState(b).equals(restartPrivate.getAsJsonObject("state_b")),
                    "Login must restore the saved actual health, inventory and progress without fixture setup");
            return; // No teleport, inventory/hunger reset, settings update or progression call after restart.
        }
        require(record(a).discoveredFoods.isEmpty() && record(b).discoveredFoods.isEmpty(),
                "Fixture players must have no prior food discoveries");
        require(record(a).bonusHearts() == 0 && record(b).bonusHearts() == 0,
                "Fixture players must start without bonus hearts");
        require(NomData.get(server).settings().firstMilestone == 3
                        && NomData.get(server).settings().cooldownTicks == 20
                        && NomData.get(server).settings().hungerVisibility.equals("targeted"),
                "Production defaults must remain in effect");
        require(NomProgress.allowFeeding(a) && NomProgress.allowFeeding(b), "Receiving must default to on");
        require(!a.hasPermissions(2) && !b.hasPermissions(2), "Clients must be ordinary non-operator players");
        a.setGameMode(GameType.SURVIVAL);
        b.setGameMode(GameType.SURVIVAL);
        a.getInventory().clearContent();
        b.getInventory().clearContent();
        command("tp NomFixtureA 0.5 81 0.5 -90 0");
        command("tp NomFixtureB 2.5 81 0.5 90 0");
        hunger(5, 5);
        hold(EXACT_BETA6 ? Items.BREAD : Items.APPLE, EXACT_BETA6 ? 2 : 4);
        if (CONTAINER_BETA6) {
            containerMeal = ContainerMealObservation.select(a, b);
            write(ROOT.resolve("container-support.json"), containerMeal.audit());
            ConnectedRuntimeProof.checkpoint("ordinary-container-support-audited");
            require(containerMeal.item() != null, "NO_SUPPORTED_ORDINARY_VANILLA_BOWL_MEAL_IN_APPROVED_FIXTURE");
            containerSettings = NomData.get(server).settings().toJson();
            require(containerSettings.equals(new NomSettings().toJson()), "Container split requires unchanged production defaults");
            // Two legitimate single-item stacks: vanilla bowl meals are not stackable.
            a.getInventory().setItem(0, new ItemStack(containerMeal.item()));
            a.getInventory().setItem(1, new ItemStack(containerMeal.item()));
            a.containerMenu.broadcastChanges(); b.containerMenu.broadcastChanges();
            fullInventoryA = InventoryObservation.copy(a); fullInventoryB = InventoryObservation.copy(b);
        }
        if (MILESTONE_BETA6) {
            milestoneSettings = NomData.get(server).settings().toJson();
            require(milestoneSettings.equals(new NomSettings().toJson()), "Milestone settings must be unchanged production defaults");
            hunger(1, 5);
            a.getInventory().setItem(1, new ItemStack(Items.APPLE, 1));
            a.getInventory().setItem(2, new ItemStack(Items.CARROT, RESTART_BETA6 ? 1 : 2));
            a.containerMenu.broadcastChanges();
            require(record(a).earnedMilestones.isEmpty() && record(b).earnedMilestones.isEmpty(),
                    "Fresh milestone fixture must not contain a previous reward");
        }
        if (FULL_PARTNER_BETA6) {
            hunger(5, 20);
            fullInventoryA = InventoryObservation.copy(a);
            fullInventoryB = InventoryObservation.copy(b);
            fullPartnerSettings = NomData.get(server).settings().toJson();
            require(fullPartnerSettings.equals(new NomSettings().toJson()), "Full-partner refusal uses unchanged production defaults");
        }
        if (PREFERENCE_BETA6) {
            require(NomData.get(server).settings().feedingEnabled, "Ordinary feeding must be enabled by the unchanged defaults");
            require(record(a).earnedAwards.isEmpty() && record(b).earnedAwards.isEmpty()
                    && record(a).earnedMilestones.isEmpty() && record(b).earnedMilestones.isEmpty(),
                    "Opt-out fixture must begin without meal rewards");
            optOutBaselineA = publicState(a);
            optOutBaselineB = publicState(b);
        }
        if (REJOIN_BETA6) {
            recipientIdentity = b.getUUID();
            originalRecipient = b;
            originalRecipientConnection = actualConnection(b);
            observerConnection = actualConnection(a);
        }
    }

    private static void buildSteps() {
        if (CONTAINER_BETA6) { buildContainerSteps(); return; }
        if (FULL_PARTNER_BETA6) { buildFullPartnerSteps(); return; }
        if (RESTART_BETA6) { buildRestartSteps(); return; }
        if (MILESTONE_BETA6) { buildMilestoneSteps(); return; }
        if (REJOIN_BETA6) { buildRejoinSteps(); return; }
        if (OPTOUT_BETA6) { buildOptOutSteps(); return; }
        if (SHARE_BETA6) { buildShareSteps(); return; }
        step("nearby-hunger-visible", () -> {}, "a", capture("01-nearby-hunger.png", false), () -> {
            require(a.distanceToSqr(b) < 9, "Players must be nearby");
            state(a, 5, 0, 0); state(b, 5, 0, 0);
        });
        step("stranger-feeding-duplicate-input", () -> {}, "a",
                interact(false, 2, "02-stranger-feeding.png"), () -> {
            requireInteractions(2);
            count(3);
            state(a, 5, 0, 0); state(b, 9, 1, 0);
            require(record(a).foodsFed == 1 && record(b).feedingsReceived == 1,
                    "Duplicate right-click must not duplicate feeding credit");
            near(b.getFoodData().getSaturationLevel(), 2.4, "Full-meal saturation");
        });
        step("split-one-bread-two-first-tastes", () -> { hunger(5, 5); hold(Items.BREAD, 4); }, "a",
                interact(true, 1, "03-split-bread.png"), () -> {
            requireInteractions(1); count(3);
            state(a, 7, 1, 0); state(b, 7, 2, 0);
            carry(1); shares(1);
            near(a.getFoodData().getSaturationLevel(), 3, "Half-bread saturation A");
            near(b.getFoodData().getSaturationLevel(), 3, "Half-bread saturation B");
        });
        step("repeated-split-no-duplicate-discovery", () -> {}, "a", interact(true, 2, null), () -> {
            requireInteractions(2); count(2);
            state(a, 10, 1, 0); state(b, 10, 2, 0);
            carry(0); shares(2);
            near(a.getFoodData().getSaturationLevel(), 6, "Two half-meal saturations A");
            near(b.getFoodData().getSaturationLevel(), 6, "Two half-meal saturations B");
        });
        step("modded-odd-meal-first-heart", () -> { hunger(5, 5); hold(ConnectedTestMod.ODD_MEAL.get(), 4); }, "a",
                interact(true, 1, "04-modded-split.png"), () -> {
            requireInteractions(1); count(3);
            state(a, 7, 2, 0); state(b, 7, 3, 1);
            carry(1); shares(3);
            require(record(a).discoveredFoods.contains("nomnomuwu_connected:odd_meal")
                            && record(b).discoveredFoods.contains("nomnomuwu_connected:odd_meal"),
                    "Both clients must earn their own modded-food discovery");
            near(a.getFoodData().getSaturationLevel(), 2, "Half-modded-meal saturation A");
            near(b.getFoodData().getSaturationLevel(), 2, "Half-modded-meal saturation B");
        });
        step("connected-journal-first-heart", () -> {}, "b", action("open_journal", "05-recipient-first-heart-book.png"), () -> {
            state(b, 7, 3, 1);
            clientSnapshot(b);
        });
        step("close-recipient-book", () -> {}, "b", action("close_screen", null), () -> {});
        step("both-players-earn-own-milestone", () -> { hunger(5, 5); hold(Items.APPLE, 4); }, "a",
                interact(true, 1, null), () -> {
            requireInteractions(1); count(3);
            state(a, 7, 3, 1); state(b, 7, 3, 1); carry(1); shares(4);
        });
        step("repeat-meal-keeps-one-heart-each", () -> { hunger(5, 5); }, "a",
                interact(true, 2, "06-repeat-meal-one-heart.png"), () -> {
            requireInteractions(2); count(2);
            state(a, 7, 3, 1); state(b, 7, 3, 1); shares(5);
            require(record(a).earnedMilestones.size() == 1 && record(b).earnedMilestones.size() == 1,
                    "Repeated meals must not award the milestone twice");
        });
        JsonObject off = action("toggle_feeding", "07-recipient-opt-out-book.png");
        off.addProperty("allow", false);
        step("recipient-book-opt-out", () -> { hunger(5, 5); hold(Items.CARROT, 4); }, "b", off, () -> {
            require(!NomProgress.allowFeeding(b), "Book opt-out must reach authoritative state before acknowledgement");
            require(NomProgress.allowFeeding(a), "Opt-out must only change the recipient");
            clientSnapshot(b);
        });
        step("immediate-opt-out-rejects-feeding", () -> {}, "a",
                interact(false, 1, "08-opt-out-rejected-feed.png"), () -> {
            requireInteractions(1); count(4);
            state(a, 5, 3, 1); state(b, 5, 3, 1);
            require(record(a).foodsFed == 1 && record(b).feedingsReceived == 1,
                    "Rejected feeding must not earn co-op credit");
        }, 2);
        step("opt-out-also-rejects-sharing", () -> {}, "a", interact(true, 1, null), () -> {
            requireInteractions(1); count(4);
            state(a, 5, 3, 1); state(b, 5, 3, 1); shares(5);
        }, 2);
        JsonObject on = action("toggle_feeding", null);
        on.addProperty("allow", true);
        step("recipient-book-re-enables-meals", () -> {}, "b", on, () -> {
            require(NomProgress.allowFeeding(b), "Recipient must be able to re-enable meals in the book");
            clientSnapshot(b);
        });
        step("close-recipient-settings-book", () -> {}, "b", action("close_screen", null), () -> {});
        step("connected-journal-both-tastes", () -> {}, "a", action("open_journal", "09-connected-journal.png"), () -> {
            state(a, 5, 3, 1); state(b, 5, 3, 1);
            clientSnapshot(a);
        });
        JsonObject cookbook = action("journal_tab", "10-connected-cookbook.png");
        cookbook.addProperty("label", "Cookbook");
        step("connected-cookbook-reveals-tasted-bread", () -> {}, "a", cookbook, () -> {
            clientSnapshot(a);
            JsonObject snapshot = NomNetwork.snapshot(a, "cookbook");
            require(snapshot.getAsJsonArray("recipes").asList().stream()
                            .anyMatch(e -> e.getAsJsonObject().toString().contains("minecraft:bread")),
                    "Tasted bread recipe must be revealed by the server");
            require(snapshot.get("lockedRecipes").getAsInt() > 0, "Untasted recipes should remain hidden in the book");
        });
        JsonObject recipe = action("recipe", "11-connected-bread-recipe.png");
        recipe.addProperty("name", "Bread");
        step("connected-recipe-keyboard-entry", () -> {}, "a", recipe, () -> {
            require(!net.neoforged.fml.ModList.get().isLoaded("emi"), "No unapproved EMI dependency may be added");
        });
        step("close-connected-recipe", () -> {}, "a", action("close_screen", null), () -> {});
        step("nearby-hunger-after-interactions", () -> {}, "a", capture("12-nearby-hunger-after.png", false), () -> {
            state(a, 5, 3, 1); state(b, 5, 3, 1);
        });
        step("targeted-hunger-hidden-when-looking-away", () -> {}, "a", capture("13-hunger-look-away.png", true), () -> {});
        step("together-wrapped-spread-first", () -> {}, "a",
                together("14-together-spread-first.png", 960, 640, 0, false), () -> clientSnapshot(a));
        step("together-wrapped-spread-last", () -> {}, "a",
                together("15-together-spread-last.png", 960, 640, -1, false), () -> clientSnapshot(a));
        step("together-wrapped-compact-first", () -> {}, "b",
                together("16-together-compact-first.png", 640, 480, 0, false), () -> clientSnapshot(b));
        step("together-wrapped-compact-last", () -> {}, "b",
                together("17-together-compact-last.png", 640, 480, -1, false), () -> clientSnapshot(b));
        JsonObject compactOff = action("toggle_feeding", "18-compact-opt-out.png");
        compactOff.addProperty("allow", false);
        step("compact-book-opt-out", () -> {}, "b", compactOff, () -> {
            require(!NomProgress.allowFeeding(b), "Compact book opt-out did not reach the server");
            clientSnapshot(b);
        });
        step("compact-opt-out-rejects-feeding", () -> {}, "a",
                interact(false, 1, "19-compact-opt-out-rejected-feed.png"), () -> {
            requireInteractions(1); count(4);
            state(a, 5, 3, 1); state(b, 5, 3, 1); shares(5);
        }, 2);
        JsonObject compactOn = action("toggle_feeding", null);
        compactOn.addProperty("allow", true);
        step("compact-book-re-enables-meals", () -> {}, "b", compactOn, () -> {
            require(NomProgress.allowFeeding(b), "Compact book could not re-enable meals");
            clientSnapshot(b);
        });
        step("together-reduced-motion-pagination", () -> {}, "b",
                together("20-together-compact-reduced.png", 640, 480, -1, true), () -> clientSnapshot(b));
        step("close-compact-book", () -> {}, "b", action("close_screen", null), () -> {});
        step("hunger-half-cell-day-a", () -> { command("time set day"); hunger(5, 1); }, "a",
                hungerCapture("21-hunger-half-cell-day.png", "NomFixtureB", 1, true), () -> state(b, 1, 3, 1));
        step("hunger-seven-day-a", () -> hunger(5, 7), "a",
                hungerCapture("22-hunger-seven-day.png", "NomFixtureB", 7, true), () -> state(b, 7, 3, 1));
        step("hunger-full-day-a", () -> hunger(5, 20), "a",
                hungerCapture("23-hunger-full-day.png", "NomFixtureB", 20, true), () -> state(b, 20, 3, 1));
        step("hunger-five-night-a", () -> { command("time set midnight"); hunger(5, 5); }, "a",
                hungerCapture("24-hunger-five-night-a.png", "NomFixtureB", 5, true), () -> state(b, 5, 3, 1));
        step("hunger-five-night-b", () -> {}, "b",
                hungerCapture("25-hunger-five-night-b.png", "NomFixtureA", 5, true), () -> state(a, 5, 3, 1));
        JsonObject hide = action("toggle_hunger", null);
        hide.addProperty("shown", false);
        step("hunger-hide-through-book", () -> {}, "b", hide, () -> {});
        step("hunger-local-hidden-b", () -> {}, "b",
                hungerCapture("26-hunger-local-hidden.png", "NomFixtureA", 5, false), () -> {
            state(a, 5, 3, 1); state(b, 5, 3, 1);
        });
        JsonObject show = action("toggle_hunger", null);
        show.addProperty("shown", true);
        step("hunger-show-through-book", () -> {}, "b", show, () -> {});
        step("hunger-visible-after-restore-b", () -> {}, "b",
                hungerCapture("27-hunger-restored.png", "NomFixtureA", 5, true), () -> {
            state(a, 5, 3, 1); state(b, 5, 3, 1); shares(5);
        });
    }

    private static JsonObject together(String screenshot, int width, int height, int page, boolean reduced) {
        JsonObject result = action("together_page", screenshot);
        result.addProperty("windowWidth", width);
        result.addProperty("windowHeight", height);
        result.addProperty("page", page);
        result.addProperty("reducedMotion", reduced);
        return result;
    }

    private static JsonObject hungerCapture(String screenshot, String target, int value, boolean visible) {
        JsonObject result = capture(screenshot, false);
        result.addProperty("target", target);
        result.addProperty("expectedValue", value);
        result.addProperty("expectHunger", visible);
        return result;
    }

    /** One departure/rejoin; no new meal attempt and no preference write outside the native control. */
    private static void buildRejoinSteps() {
        JsonObject off = action("toggle_feeding", "01-recipient-opt-out-before-disconnect.png");
        off.addProperty("allow", false);
        step("recipient-native-opt-out", () -> {}, "b", off, () -> {
            require(!NomProgress.allowFeeding(b) && NomProgress.allowFeeding(a), "Only the recipient must opt out");
            JsonObject facts = pendingAck.getAsJsonObject("facts");
            require(facts.get("nativeToggleActivations").getAsInt() == 1
                            && !facts.get("serverAcknowledgedAllowFeeding").getAsBoolean(),
                    "One native opt-out activation must be acknowledged by the server");
            optOutConfirmed = true;
            assertOptOutState(); clientOptOutSnapshot(b, 3); clientOptOutState(b);
        });
        step("recipient-native-disconnect", () -> {}, "b",
                action("native_disconnect", "02-recipient-disconnected-menu.png"), () -> {
            JsonObject facts = pendingAck.getAsJsonObject("facts");
            require(recipientDepartures == 1 && recipientRejoins == 0 && !recipientPresent
                            && server.getPlayerList().getPlayerCount() == 1 && !NomProgress.allowFeeding(b),
                    "Native departure must remove the recipient while retaining its OFF record");
            require(facts.get("disconnectControl").getAsString().equals("Disconnect")
                            && !facts.get("networkConnected").getAsBoolean() && !facts.get("worldOpened").getAsBoolean()
                            && facts.get("oldConnectionClosed").getAsBoolean()
                            && facts.get("productionSnapshotCleared").getAsBoolean(),
                    "Client must observe a normal closed connection and cleared production cache");
            assertOptOutState();
        });
        JsonObject absent = action("observe_presence", "03-observer-recipient-disconnected.png");
        absent.addProperty("present", false);
        step("observer-confirms-disconnect", () -> {}, "a", absent, () -> {
            require(!recipientPresent && server.getPlayerList().getPlayerCount() == 1,
                    "Recipient must stay disconnected until the ordinary rejoin action");
            verifyPresence(false); assertOptOutState(); clientOptOutState(a);
        });
        step("recipient-native-rejoin", () -> {}, "b",
                action("native_rejoin", "04-recipient-rejoined-opt-out.png"), () -> {
            JsonObject facts = pendingAck.getAsJsonObject("facts");
            require(recipientPresent && recipientDepartures == 1 && recipientRejoins == 1 && recipientNewConnection
                            && b != originalRecipient && b.getUUID().equals(recipientIdentity)
                            && !NomProgress.allowFeeding(b), "Same-identity recipient must preserve OFF on one new connection");
            require(facts.get("joinControl").getAsString().equals("Join Server")
                            && facts.get("addressEnteredThroughNativeField").getAsBoolean()
                            && facts.get("sameIdentity").getAsBoolean() && facts.get("newConnection").getAsBoolean()
                            && facts.get("freshServerSnapshot").getAsBoolean() && facts.get("visiblePlayers").getAsInt() == 2,
                    "Native rejoin must receive a fresh agreeing snapshot for the same client identity");
            assertOptOutState(); clientOptOutSnapshot(b, 0); clientOptOutState(b);
        });
        JsonObject returned = action("observe_presence", "05-observer-recipient-returned.png");
        returned.addProperty("present", true);
        step("observer-confirms-rejoin", () -> {}, "a", returned, () -> {
            require(recipientPresent && recipientDepartures == 1 && recipientRejoins == 1,
                    "Exactly one normal recipient reconnect is permitted");
            verifyPresence(true); assertOptOutState(); clientOptOutState(a);
        });
    }

    private static void verifyPresence(boolean present) {
        JsonObject facts = pendingAck.getAsJsonObject("facts");
        require(facts.get("recipientPresent").getAsBoolean() == present
                        && facts.get("visiblePlayers").getAsInt() == (present ? 2 : 1)
                        && facts.get("observerConnectionUnchanged").getAsBoolean(),
                "Continuously connected observer must agree with the server's recipient presence");
    }

    private static void observeRejoinLifecycle() throws ReflectiveOperationException {
        require(a == server.getPlayerList().getPlayerByName("NomFixtureA")
                        && actualConnection(a) == observerConnection && observerConnection.isConnected(),
                "Observer must stay on its original real connection");
        String action = stepIndex < STEPS.size() ? STEPS.get(stepIndex).command.get("action").getAsString() : "finish";
        ServerPlayer current = server.getPlayerList().getPlayerByName("NomFixtureB");
        if (current == null && recipientPresent) {
            require(action.equals("native_disconnect") && optOutConfirmed && recipientDepartures == 0
                            && !originalRecipientConnection.isConnected() && !NomProgress.allowFeeding(b),
                    "Only the requested opted-out recipient may depart through its normal disconnect");
            recipientDepartures++;
            recipientPresent = false;
            ConnectedRuntimeProof.checkpoint("recipient-departed-native");
        } else if (current != null && !recipientPresent) {
            require(action.equals("native_rejoin") && recipientDepartures == 1 && recipientRejoins == 0
                            && current != originalRecipient && current.getUUID().equals(recipientIdentity),
                    "Only one new server player with the same recipient identity may rejoin");
            Connection replacement = actualConnection(current);
            require(replacement != originalRecipientConnection && replacement.isConnected()
                            && !replacement.isMemoryConnection()
                            && replacement.getRemoteAddress() instanceof InetSocketAddress address
                            && address.getAddress().isLoopbackAddress(),
                    "Rejoin must complete a new genuine loopback TCP login");
            b = current;
            recipientNewConnection = true;
            recipientRejoins++;
            recipientPresent = true;
            ConnectedRuntimeProof.checkpoint("recipient-rejoined-same-identity");
        }
        require(server.getPlayerList().getPlayerCount() == (recipientPresent ? 2 : 1)
                        && (current == null || current == b), "No unexpected fixture player transition is permitted");
        require(!optOutConfirmed || !NomProgress.allowFeeding(b), "Recipient opt-out must survive the complete connection transition");
        require(networkInteractions == 0, "Rejoin scope must not repeat any feeding/refusal interaction");
    }

    private static JsonObject rejoinState() {
        JsonObject result = new JsonObject();
        result.addProperty("connected_clients", server.getPlayerList().getPlayerCount());
        result.addProperty("recipient_connected", recipientPresent);
        result.addProperty("recipient_departures", recipientDepartures);
        result.addProperty("recipient_rejoins", recipientRejoins);
        result.addProperty("recipient_same_identity", b.getUUID().equals(recipientIdentity));
        result.addProperty("recipient_new_player", b != originalRecipient);
        result.addProperty("recipient_new_connection", recipientNewConnection);
        result.addProperty("observer_connection_unchanged", true);
        result.addProperty("receiving_meals", NomProgress.allowFeeding(b));
        return result;
    }

    private static void buildRestartSteps() {
        if (!RESTORED) {
            step("seed-ordinary-bread", () -> {}, "a", eat(0, "minecraft:bread", 2, 1, 6, 0, null),
                    () -> verifyRestart(1, false, true));
            step("seed-ordinary-apple", () -> {}, "a", eat(1, "minecraft:apple", 1, 2, 10, 0, null),
                    () -> verifyRestart(2, false, true));
            step("seed-ordinary-carrot", () -> {}, "a", eat(2, "minecraft:carrot", 1, 3, 13, 1, null),
                    () -> verifyRestart(3, false, true));
            step("earned-heart-before-normal-stop", () -> {}, "a",
                    action("open_journal", "01-earned-heart-before-stop.png"), () -> verifyRestart(3, true, false));
            return;
        }
        step("restored-journal-before-intake", () -> {}, "a",
                action("open_journal", "02-restored-journal.png"), () -> verifyRestart(0, true, false));
        JsonObject health = action("restart_health", "03-restored-health.png");
        health.addProperty("quietTicks", 240);
        step("restored-health-before-intake", () -> {}, "a", health, () -> verifyRestart(0, false, false));
        JsonObject repeat = eat(0, "minecraft:bread", 1, 3, 18, 1, "04-restored-repeated-bread.png");
        repeat.addProperty("expectedRewardMessages", 0);
        step("restored-previous-food-no-second-award", () -> {}, "a", repeat, () -> verifyRestart(1, false, true));
        step("restored-journal-after-repeat", () -> {}, "a",
                action("open_journal", "05-restored-journal-after-repeat.png"), () -> verifyRestart(1, true, false));
        step("restored-observer-unchanged", () -> {}, "b",
                action("open_journal", "06-restored-observer-unchanged.png"), () -> {
                    assertRestartState(1); clientMilestoneState(b, true);
                });
    }

    private static void verifyRestart(int eaten, boolean journal, boolean intake) {
        assertRestartState(eaten);
        clientMilestoneState(a, journal);
        if (intake) {
            JsonObject f = pendingAck.getAsJsonObject("facts");
            require(f.get("ordinaryUseKey").getAsBoolean() && f.get("observedUsingItem").getAsBoolean()
                    && f.get("naturalRaycastNotEntity").getAsBoolean() && f.get("useActivations").getAsInt() == 1
                    && f.get("afterCount").getAsInt() == f.get("beforeCount").getAsInt() - 1,
                    "Restart setup/repeat must use one completed normal food intake");
        }
    }

    private static void assertRestartState(int eaten) {
        List<String> order = RESTORED ? List.of("minecraft:bread")
                : List.of("minecraft:bread", "minecraft:apple", "minecraft:carrot");
        int unique = RESTORED ? 3 : eaten;
        int hearts = unique == 3 ? 1 : 0;
        int hunger = RESTORED ? (eaten == 0 ? 13 : 18) : new int[] {1, 6, 10, 13}[eaten];
        state(a, hunger, unique, hearts); state(b, 5, 0, 0);
        require(CONSUMPTIONS.size() == eaten && networkInteractions == 0, "Only the required restart seed/repeat intakes are allowed");
        Set<String> foods = RESTORED ? Set.of("minecraft:bread", "minecraft:apple", "minecraft:carrot")
                : Set.copyOf(order.subList(0, eaten));
        require(record(a).discoveredFoods.equals(foods), "Saved unique-food set changed unexpectedly");
        for (int i = 0; i < eaten; i++) {
            JsonObject event = CONSUMPTIONS.get(i).getAsJsonObject();
            require(event.get("role").getAsString().equals("a") && event.get("item").getAsString().equals(order.get(i)),
                    "Unexpected ordinary intake during restart scope");
        }
        require(record(a).earnedMilestones.equals(hearts == 0 ? Set.of() : Set.of("milestone:0"))
                && record(a).earnedHearts == hearts, "Exactly the original first milestone must remain earned");
        require(itemCount(a, Items.BREAD) == (RESTORED ? 1 - eaten : eaten == 0 ? 2 : 1)
                && itemCount(a, Items.APPLE) == (RESTORED || eaten >= 2 ? 0 : 1)
                && itemCount(a, Items.CARROT) == (RESTORED || eaten >= 3 ? 0 : 1), "Saved food inventory conservation failed");
        near(a.getHealth(), 20, "Restored current health");
        near(a.getAttribute(Attributes.MAX_HEALTH).getBaseValue(), 20, "Restored health base");
        AttributeModifier modifier = a.getAttribute(Attributes.MAX_HEALTH).getModifier(NomProgress.HEARTS_MODIFIER);
        require(hearts == 0 ? modifier == null : modifier != null && modifier.amount() == 2
                && modifier.operation() == AttributeModifier.Operation.ADD_VALUE, "Exactly one original +2 max-health modifier required");
        require(NomData.get(server).settings().toJson().equals(milestoneSettings), "Restart must preserve unchanged default settings");
        for (ServerPlayer player : List.of(a, b)) {
            require(!player.isCreative() && !player.isSpectator() && !player.hasPermissions(2)
                    && record(player).earnedAwards.isEmpty() && record(player).foodsFed == 0
                    && record(player).foodsShared == 0 && record(player).feedingsReceived == 0
                    && record(player).sharesReceived == 0 && record(player).halfNutritionRemainder == 0,
                    "Restart scope must leave ordinary Survival state and cooperative counters unchanged");
        }
        if (RESTORED) require(progressLoadedBeforeLogin && restartIdentitiesMatched && restartWorldMatched,
                "Actual saved progress and same identities/world must be established");
    }

    private static void savePrivateRestartHandoff() throws IOException {
        require(!RESTORED && RESTART_BETA6, "Only the seed phase may create its private restart handoff");
        JsonObject handoff = new JsonObject(), ids = new JsonObject();
        ids.addProperty("a", a.getUUID().toString()); ids.addProperty("b", b.getUUID().toString());
        handoff.add("private_identities", ids);
        handoff.addProperty("private_world_path", server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().toString());
        handoff.addProperty("private_world_seed", server.overworld().getSeed());
        handoff.addProperty("run", System.getenv("GITHUB_RUN_ID")); handoff.addProperty("commit", System.getenv("GITHUB_SHA"));
        handoff.add("state_a", publicState(a)); handoff.add("state_b", publicState(b));
        handoff.add("settings", milestoneSettings.deepCopy());
        write(ROOT.getParent().resolve("restart-private.json"), handoff); // Runner-only, never exported.
    }

    private static JsonObject restartState() {
        JsonObject out = new JsonObject();
        out.addProperty("phase", RestartScope.PHASE);
        out.addProperty("saved_progress_loaded_before_login", progressLoadedBeforeLogin);
        out.addProperty("same_player_identities", restartIdentitiesMatched);
        out.addProperty("same_world_seed", restartWorldMatched);
        out.addProperty("fresh_setup_skipped", RESTORED);
        out.addProperty("production_progress_injected", false);
        return out;
    }

    /** One unchanged default milestone, reached exclusively through ordinary self-eating. */
    private static void buildMilestoneSteps() {
        step("fresh-milestone-journal", () -> {}, "a", action("open_journal", "01-fresh-milestone-journal.png"),
                () -> verifyMilestone(0, 1, 0, 0, true));
        step("ordinary-first-bread", () -> {}, "a", eat(0, "minecraft:bread", 2, 1, 6, 0, null),
                () -> verifyMilestone(1, 6, 1, 0, false));
        step("ordinary-second-apple", () -> {}, "a", eat(1, "minecraft:apple", 1, 2, 10, 0, null),
                () -> verifyMilestone(2, 10, 2, 0, false));
        step("two-distinct-before-repeat", () -> {}, "a", action("open_journal", "02-two-distinct-before-repeat.png"),
                () -> verifyMilestone(2, 10, 2, 0, true));
        step("ordinary-repeated-bread", () -> {}, "a", eat(0, "minecraft:bread", 1, 2, 15, 0, "03-repeated-bread-health.png"),
                () -> verifyMilestone(3, 15, 2, 0, false));
        step("repeated-food-journal-unchanged", () -> {}, "a", action("open_journal", "04-repeated-food-journal.png"),
                () -> verifyMilestone(3, 15, 2, 0, true));
        step("ordinary-carrot-crosses-milestone", () -> {}, "a", eat(2, "minecraft:carrot", 2, 3, 18, 1, "05-milestone-health.png"),
                () -> verifyMilestone(4, 18, 3, 1, false));
        step("earned-heart-journal", () -> {}, "a", action("open_journal", "06-earned-heart-journal.png"),
                () -> verifyMilestone(4, 18, 3, 1, true));
        step("ordinary-repeated-carrot-no-second-reward", () -> {}, "a",
                eat(2, "minecraft:carrot", 1, 3, 20, 1, "07-repeated-carrot-one-heart.png"),
                () -> verifyMilestone(5, 20, 3, 1, false));
        step("stable-one-heart-journal", () -> {}, "a", action("open_journal", "08-stable-one-heart-journal.png"),
                () -> verifyMilestone(5, 20, 3, 1, true));
        step("observer-progress-unchanged", () -> {}, "b", action("open_journal", "09-observer-progress-unchanged.png"), () -> {
            assertMilestoneState(5, 20, 3, 1); clientMilestoneState(b, true);
        });
    }

    private static JsonObject eat(int slot, String item, int before, int unique, int hunger, int hearts, String capture) {
        JsonObject command = action("eat_food", capture);
        command.addProperty("slot", slot);
        command.addProperty("item", item);
        command.addProperty("beforeCount", before);
        command.addProperty("expectedUnique", unique);
        command.addProperty("expectedHunger", hunger);
        command.addProperty("expectedHearts", hearts);
        return command;
    }

    private static void verifyMilestone(int eaten, int hunger, int unique, double hearts, boolean journal) {
        assertMilestoneState(eaten, hunger, unique, hearts);
        clientMilestoneState(a, journal);
        if (!journal) {
            JsonObject facts = pendingAck.getAsJsonObject("facts");
            require(facts.get("ordinaryUseKey").getAsBoolean() && facts.get("observedUsingItem").getAsBoolean()
                    && facts.get("naturalRaycastNotEntity").getAsBoolean() && facts.get("useActivations").getAsInt() == 1
                    && facts.get("afterCount").getAsInt() == facts.get("beforeCount").getAsInt() - 1,
                    "One completed ordinary use-key intake must consume one item");
        }
    }

    private static void assertMilestoneState(int eaten, int hunger, int unique, double hearts) {
        state(a, hunger, unique, hearts); state(b, 5, 0, 0);
        require(milestoneSettings.equals(NomData.get(server).settings().toJson()),
                "Production reward/configuration values changed during the milestone test");
        require(networkInteractions == 0 && CONSUMPTIONS.size() == eaten,
                "Only the expected ordinary intake events are permitted; no feeding or sharing");
        List<String> order = List.of("minecraft:bread", "minecraft:apple", "minecraft:bread", "minecraft:carrot", "minecraft:carrot");
        Set<String> expectedFoods = Set.copyOf(order.subList(0, eaten));
        require(record(a).discoveredFoods.equals(expectedFoods), "Authoritative distinct-food set differs from actual intake");
        for (int i = 0; i < eaten; i++) {
            JsonObject event = CONSUMPTIONS.get(i).getAsJsonObject();
            require(event.get("role").getAsString().equals("a") && event.get("item").getAsString().equals(order.get(i)),
                    "Unexpected completed eating event or player");
        }
        int bread = 2 - (eaten >= 1 ? 1 : 0) - (eaten >= 3 ? 1 : 0);
        int apple = eaten >= 2 ? 0 : 1;
        int carrot = 2 - (eaten >= 4 ? 1 : 0) - (eaten >= 5 ? 1 : 0);
        require(itemCount(a, Items.BREAD) == bread && itemCount(a, Items.APPLE) == apple
                && itemCount(a, Items.CARROT) == carrot, "Ordinary intake inventory conservation failed");
        near(a.getHealth(), 20, "Eating changes max health, not current health");
        near(a.getAttribute(Attributes.MAX_HEALTH).getBaseValue(), 20, "Original max-health base value");
        AttributeModifier modifier = a.getAttribute(Attributes.MAX_HEALTH).getModifier(NomProgress.HEARTS_MODIFIER);
        if (hearts == 0) require(modifier == null, "A repeated food must not create an early heart modifier");
        else require(modifier != null && modifier.amount() == 2
                        && modifier.operation() == AttributeModifier.Operation.ADD_VALUE,
                "The milestone must apply exactly one +2 max-health modifier");
        require(record(a).earnedMilestones.equals(hearts == 0 ? Set.of() : Set.of("milestone:0")),
                "The existing milestone must be earned exactly once");
        near(record(a).earnedHearts, hearts, "Stored earned hearts");
        for (ServerPlayer player : List.of(a, b)) {
            require(!player.isCreative() && !player.isSpectator() && !player.hasPermissions(2),
                    "Milestone intake requires ordinary non-operator Survival players");
            require(record(player).earnedAwards.isEmpty() && record(player).foodsFed == 0
                    && record(player).foodsShared == 0 && record(player).sharesReceived == 0
                    && record(player).feedingsReceived == 0 && record(player).halfNutritionRemainder == 0,
                    "Self-eating must not mutate cooperative rewards or counters");
        }
    }

    private static void clientMilestoneState(ServerPlayer player, boolean journal) {
        JsonObject facts = pendingAck.getAsJsonObject("facts");
        JsonObject local = facts.getAsJsonObject("localMealState");
        require(local != null && local.get("hunger").getAsInt() == player.getFoodData().getFoodLevel(),
                "Client ordinary-intake hunger must agree with server");
        near(local.get("saturation").getAsDouble(), player.getFoodData().getSaturationLevel(), "Client intake saturation");
        near(local.get("maxHealth").getAsDouble(), player.getMaxHealth(), "Client max health");
        near(local.get("health").getAsDouble(), player.getHealth(), "Client current health");
        for (Item item : List.of(Items.BREAD, Items.APPLE, Items.CARROT)) {
            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            require(local.getAsJsonObject("foodInventory").get(id).getAsInt() == itemCount(player, item),
                    "Client ordinary food inventory must agree with server");
        }
        require(facts.get("milestoneRewardMessages").getAsInt() == (RESTORED || record(player).earnedHearts == 0 ? 0 : 1),
                "The client must receive exactly one documented reward message at the milestone");
        JsonObject snapshot = facts.getAsJsonObject("serverSnapshot");
        var expected = NomProgress.snapshot(player);
        require(snapshot != null && snapshot.get("triedCount").getAsInt() == expected.discoveredFoods()
                && snapshot.get("progressCount").getAsInt() == expected.effectiveFoods()
                && snapshot.get("nextMilestone").getAsInt() == expected.nextMilestoneFoods()
                && snapshot.get("foodsToNext").getAsInt() == expected.foodsToNextMilestone(),
                "Received production progress must agree with authoritative milestone state");
        near(snapshot.get("earnedHearts").getAsDouble(), expected.bonusHearts(), "Received milestone heart count");
        if (journal) {
            JsonObject book = facts.getAsJsonObject("actualBook");
            require(book != null && book.get("tab").getAsInt() == 0 && book.get("rowCount").getAsInt() == expected.discoveredFoods()
                    && book.get("snapshotMatchesReceived").getAsBoolean(), "Actual Tried page must show server progress");
            Set<String> tried = book.getAsJsonArray("triedFoodIds").asList().stream().map(e -> e.getAsString())
                    .collect(java.util.stream.Collectors.toSet());
            require(tried.equals(record(player).discoveredFoods), "Actual Tried rows differ from server discoveries");
        }
    }

    private static int itemCount(ServerPlayer player, Item item) {
        int total = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(item)) total += stack.getCount();
        }
        return total;
    }

    /** One refused split meal with an otherwise eligible, consenting full recipient. */
    private static void buildFullPartnerSteps() {
        step("hungry-giver-baseline", () -> {}, "a", action("meal_state", "01-hungry-giver-baseline.png"),
                () -> { assertFullPartnerState(); clientFullPartnerState(a); });
        step("full-recipient-baseline", () -> {}, "b", action("meal_state", "02-full-recipient-baseline.png"),
                () -> { assertFullPartnerState(); clientFullPartnerState(b); });
        step("full-partner-rejects-one-split-meal", () -> {
            require(networkInteractions == 0 && NomData.get(server).settings().sharingEnabled
                    && NomProgress.allowFeeding(a) && NomProgress.allowFeeding(b)
                    && a.isAlive() && b.isAlive() && !a.isSpectator() && !b.isSpectator() && !b.isCreative()
                    && !a.isUsingItem() && !b.isUsingItem() && a.getFoodData().needsFood()
                    && !b.getFoodData().needsFood() && !b.canEat(false)
                    && a.hasLineOfSight(b) && a.distanceToSqr(b) <= Math.pow(NomData.get(server).settings().feedRange, 2)
                    && a.getMainHandItem().is(Items.BREAD), "Full recipient must be the only failing ordinary split-meal condition");
        }, "a", interact(true, 1, "03-full-partner-split-refusal.png"), () -> {
            JsonObject f = pendingAck.getAsJsonObject("facts");
            require(networkInteractions == 1 && f.get("actualNaturalRaycast").getAsBoolean()
                    && f.get("sneakState").getAsBoolean() && f.get("useClicksIssued").getAsInt() == 1
                    && f.get("denialFeedback").getAsString().equals("Both players need room for half a meal.")
                    && fullPartnerAttempt.get("sharingRequested").getAsBoolean()
                    && fullPartnerAttempt.get("interactionClaimedByProduction").getAsBoolean(),
                    "One native split attempt must receive the documented production fullness refusal");
            assertFullPartnerState(); clientFullPartnerState(a);
        }, 2);
        step("full-recipient-state-unchanged", () -> {}, "b", action("meal_state", "04-full-recipient-unchanged.png"),
                () -> { assertFullPartnerState(); clientFullPartnerState(b); });
        step("hungry-giver-journal-unchanged", () -> {}, "a", action("open_journal", "05-giver-journal-unchanged.png"),
                () -> { assertFullPartnerState(); clientFullPartnerState(a); clientOptOutSnapshot(a, 0); });
        step("full-recipient-journal-unchanged", () -> {}, "b", action("open_journal", "06-recipient-journal-unchanged.png"),
                () -> { assertFullPartnerState(); clientFullPartnerState(b); clientOptOutSnapshot(b, 0); });
    }

    private static void assertFullPartnerState() {
        state(a, 5, 0, 0); state(b, 20, 0, 0); carry(0); shares(0); count(2);
        require(publicState(a).equals(optOutBaselineA) && publicState(b).equals(optOutBaselineB),
                "Both full inventories, nutrition, preferences and rewards must remain identical to baseline");
        require(networkInteractions <= 1 && CONSUMPTIONS.isEmpty() && !a.isUsingItem() && !b.isUsingItem()
                && NomData.get(server).settings().toJson().equals(fullPartnerSettings),
                "No fallback self-eating, extra attempt or settings change allowed");
        for (ServerPlayer player : List.of(a, b))
            require(!player.isCreative() && !player.isSpectator() && !player.hasPermissions(2)
                    && NomProgress.allowFeeding(player), "Both players must remain non-op Survival with consent ON");
    }

    private static void clientFullPartnerState(ServerPlayer player) {
        clientMealState(player, player == a ? 5 : 20, 0, player == a ? 2 : 0);
        JsonObject f = pendingAck.getAsJsonObject("facts"), reward = f.getAsJsonObject("rewardState");
        require(f.getAsJsonObject("fullInventory").equals(InventoryObservation.observe(player, player == a ? fullInventoryA : fullInventoryB))
                && f.getAsJsonObject("fullInventory").get("allSlotsCountsAndComponentsUnchanged").getAsBoolean()
                && !f.get("everUsingItem").getAsBoolean(), "Both clients must preserve every slot/count/component and never self-eat");
        require(reward.getAsJsonArray("completedNomAdvancements").isEmpty()
                && reward.get("rewardMessages").getAsInt() == 0 && !reward.get("usingItem").getAsBoolean()
                && reward.get("denialMessages").getAsInt() == (player == a ? networkInteractions : 0)
                && reward.get("experienceLevel").getAsInt() == player.experienceLevel
                && reward.get("experienceTotal").getAsInt() == player.totalExperience,
                "Rejected split meal must give only one refusal and no reward");
        near(reward.get("experienceProgress").getAsDouble(), player.experienceProgress, "Client unchanged XP");
    }

    /** One rejected ordinary feed; the exact-build positive meal is retained, never repeated. */
    private static void buildOptOutSteps() {
        step("giver-baseline-journal", () -> {}, "a", action("open_journal", "01-giver-baseline-journal.png"), () -> {
            assertOptOutState(); clientOptOutSnapshot(a, 0); clientOptOutState(a);
        });
        step("recipient-baseline-journal", () -> {}, "b", action("open_journal", "02-recipient-baseline-journal.png"), () -> {
            assertOptOutState(); clientOptOutSnapshot(b, 0); clientOptOutState(b);
        });
        JsonObject off = action("toggle_feeding", "03-recipient-native-opt-out.png");
        off.addProperty("allow", false);
        step("recipient-native-opt-out", () -> {}, "b", off, () -> {
            require(!NomProgress.allowFeeding(b) && NomProgress.allowFeeding(a), "Only recipient must opt out through the native book");
            optOutConfirmed = true;
            require(!pendingAck.getAsJsonObject("facts").get("serverAcknowledgedAllowFeeding").getAsBoolean(),
                    "Native opt-out needs the received server acknowledgement");
            assertOptOutState(); clientOptOutSnapshot(b, 3); clientOptOutState(b);
        });
        step("opt-out-rejects-one-meal", () -> {
            require(optOutConfirmed && !a.isUsingItem() && !b.isUsingItem() && a.isAlive() && b.isAlive()
                    && !a.isSpectator() && !b.isSpectator() && !b.isCreative()
                    && a.hasLineOfSight(b) && a.distanceToSqr(b) <= Math.pow(NomData.get(server).settings().feedRange, 2)
                    && b.getFoodData().needsFood() && a.getMainHandItem().is(Items.BREAD),
                    "Opt-out must be the only failing ordinary-meal eligibility condition");
        }, "a", interact(false, 1, "04-giver-opt-out-refusal.png"), () -> {
            JsonObject facts = pendingAck.getAsJsonObject("facts");
            require(networkInteractions == 1 && networkInteractions - interactionsBefore == 1
                    && facts.get("actualNaturalRaycast").getAsBoolean() && !facts.get("sneakState").getAsBoolean()
                    && facts.get("useClicksIssued").getAsInt() == 1
                    && facts.get("denialFeedback").getAsString().equals("This player has turned receiving meals off."),
                    "One natural right-click must receive the specific production opt-out refusal");
            assertOptOutState(); clientOptOutState(a);
        }, 2);
        step("recipient-fullness-unchanged", () -> {}, "b", action("meal_state", "05-recipient-fullness-unchanged.png"), () -> {
            assertOptOutState(); clientOptOutState(b);
        });
        step("giver-journal-unchanged", () -> {}, "a", action("open_journal", "06-giver-journal-unchanged.png"), () -> {
            assertOptOutState(); clientOptOutSnapshot(a, 0); clientOptOutState(a);
        });
        step("recipient-journal-unchanged", () -> {}, "b", action("open_journal", "07-recipient-journal-unchanged.png"), () -> {
            assertOptOutState(); clientOptOutSnapshot(b, 0); clientOptOutState(b);
        });
    }

    private static void assertOptOutState() {
        state(a, 5, 0, 0); state(b, 5, 0, 0); carry(0); shares(0); count(2);
        JsonObject expectedB = optOutBaselineB.deepCopy();
        expectedB.addProperty("receiving_meals", !optOutConfirmed);
        require(publicState(a).equals(optOutBaselineA) && publicState(b).equals(expectedB),
                "Refused meal must preserve all recorded fullness, inventory, discovery and reward state");
        require(networkInteractions <= 1 && !a.isUsingItem() && !b.isUsingItem(),
                "No extra interaction or fallback self-eating is allowed");
    }

    private static void clientOptOutState(ServerPlayer player) {
        clientMealState(player, 5, 0, player == a ? 2 : 0);
        JsonObject reward = pendingAck.getAsJsonObject("facts").getAsJsonObject("rewardState");
        require(reward != null && reward.getAsJsonArray("completedNomAdvancements").isEmpty()
                && reward.get("rewardMessages").getAsInt() == 0 && !reward.get("usingItem").getAsBoolean()
                && reward.get("denialMessages").getAsInt() == (player == a ? networkInteractions : 0)
                && reward.get("experienceLevel").getAsInt() == player.experienceLevel
                && reward.get("experienceTotal").getAsInt() == player.totalExperience,
                "Client must retain its nutrition and reward state and observe only the expected refusal");
        near(reward.get("experienceProgress").getAsDouble(), player.experienceProgress, "Client XP progress");
    }

    private static void clientOptOutSnapshot(ServerPlayer player, int tab) {
        clientSnapshot(player);
        JsonObject facts = pendingAck.getAsJsonObject("facts");
        JsonObject snapshot = facts.getAsJsonObject("serverSnapshot");
        require(snapshot.get("triedCount").getAsInt() == 0 && snapshot.get("progressCount").getAsInt() == 0
                && snapshot.get("nextMilestone").getAsInt() == 3 && snapshot.get("foodsToNext").getAsInt() == 3
                && snapshot.get("feeds").getAsInt() == 0 && snapshot.get("sharedMeals").getAsInt() == 0
                && snapshot.get("halfNutritionRemainder").getAsInt() == 0,
                "Refused meal cannot change the actual book progress snapshot");
        JsonObject book = facts.getAsJsonObject("actualBook");
        require(book.get("tab").getAsInt() == tab && book.get("rowCount").getAsInt() == (tab == 3 ? 10 : 0)
                && book.getAsJsonArray("triedFoodIds").isEmpty() && book.get("snapshotMatchesReceived").getAsBoolean()
                && book.get("acceptFoodLabel").getAsString().equals("Accept food: " + (NomProgress.allowFeeding(player) ? "ON" : "OFF")),
                "Actual book must show unchanged progress and the authoritative receiving preference");
    }

    private static JsonArray mealAdvancements(ServerPlayer player) {
        JsonArray result = new JsonArray();
        for (String id : MEAL_AWARDS) {
            var holder = server.getAdvancements().get(ResourceLocation.fromNamespaceAndPath("nomnomuwu", id));
            require(holder != null, "Expected production meal advancement missing");
            var progress = player.getAdvancements().getOrStartProgress(holder);
            JsonArray criteria = new JsonArray();
            progress.getCompletedCriteria().forEach(criteria::add);
            require(criteria.isEmpty() && !progress.isDone(), "Rejected meal must never award a meal advancement");
            JsonObject entry = new JsonObject();
            entry.addProperty("id", "nomnomuwu:" + id);
            entry.add("completedCriteria", criteria);
            entry.addProperty("done", progress.isDone());
            result.add(entry);
        }
        return result;
    }

    private static JsonObject containerCommand(JsonObject command, boolean shared) {
        command.addProperty("containerFood", BuiltInRegistries.ITEM.getKey(containerMeal.item()).toString());
        command.addProperty("containerMealShared", shared);
        return command;
    }

    private static void buildContainerSteps() {
        step("container-giver-baseline", () -> {}, "a", containerCommand(action("meal_state", "01-giver-two-meals.png"), false), () -> {
            assertContainerState(false); clientContainerState(a, false);
        });
        step("container-recipient-baseline", () -> {}, "b", containerCommand(action("meal_state", "02-recipient-before-meal.png"), false), () -> {
            assertContainerState(false); clientContainerState(b, false);
        });
        step("one-native-container-split", () -> {}, "a", containerCommand(interact(true, 1, "03-giver-one-bowl-one-meal.png"), true), () -> {
            JsonObject f = pendingAck.getAsJsonObject("facts");
            require(networkInteractions - interactionsBefore == 1 && containerInteractionClaimed
                    && f.get("actualNaturalRaycast").getAsBoolean() && f.get("sneakState").getAsBoolean()
                    && f.get("useClicksIssued").getAsInt() == 1, "Exactly one naturally targeted native split input required");
            assertContainerState(true); clientContainerState(a, true);
        });
        step("container-recipient-half-meal", () -> {}, "b", containerCommand(action("meal_state", "04-recipient-half-meal-no-bowl.png"), true), () -> {
            assertContainerState(true); clientContainerState(b, true);
        });
        step("container-giver-tried-journal", () -> {}, "a", containerCommand(action("open_journal", "05-giver-tried-container-meal.png"), true), () -> {
            assertContainerState(true); clientContainerState(a, true); clientContainerJournal(a);
        });
        step("container-recipient-tried-journal", () -> {}, "b", containerCommand(action("open_journal", "06-recipient-tried-container-meal.png"), true), () -> {
            assertContainerState(true); clientContainerState(b, true); clientContainerJournal(b);
        });
    }

    private static JsonObject containerInventory(ServerPlayer player, boolean shared) {
        return ContainerMealObservation.inventory(player, player == a ? fullInventoryA : fullInventoryB,
                player == a, shared, containerMeal.item(), containerMeal.remainder());
    }

    private static void assertContainerState(boolean shared) {
        int expectedHunger = shared ? Math.min(20, 5 + containerMeal.food().nutrition() / 2) : 5;
        double expectedSaturation = shared ? Math.min(expectedHunger, containerMeal.food().saturation() / 2F) : 0;
        state(a, expectedHunger, shared ? 1 : 0, 0); state(b, expectedHunger, shared ? 1 : 0, 0);
        carry(shared ? containerMeal.food().nutrition() % 2 : 0); shares(shared ? 1 : 0);
        require(networkInteractions == (shared ? 1 : 0) && CONSUMPTIONS.isEmpty(), "Only the single native split, without fallback self-eating, is allowed");
        require(NomData.get(server).settings().toJson().equals(containerSettings), "Production settings changed unexpectedly");
        require(server.overworld().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, a.getBoundingBox().inflate(16)).isEmpty(),
                "The sole bowl must return to giver inventory, with no dropped remainder or meal");
        for (ServerPlayer player : List.of(a, b)) {
            JsonObject inventory = containerInventory(player, shared);
            require(inventory.get("allSlotsMatchExpectedTransaction").getAsBoolean()
                    && inventory.get("allOtherSlotsCountsAndComponentsUnchanged").getAsBoolean()
                    && inventory.get("foodItems").getAsInt() == (player == a ? (shared ? 1 : 2) : 0)
                    && inventory.get("remainderItems").getAsInt() == (player == a && shared ? 1 : 0),
                    "Exactly one meal consumed and one bowl returned to giver; every other slot/count/component conserved");
            near(player.getFoodData().getSaturationLevel(), expectedSaturation, "Container meal half saturation");
            require(!player.isUsingItem() && !player.isCreative() && !player.isSpectator() && !player.hasPermissions(2)
                    && NomProgress.allowFeeding(player), "Both ordinary Survival players must stay ready and consenting");
            require(record(player).foodsFed == 0 && record(player).feedingsReceived == 0
                    && record(player).progressOffset == 0 && record(player).grantedHearts == 0
                    && record(player).earnedMilestones.isEmpty(), "One split must not change feeding or heart progression rules");
            if (shared) require(record(player).discoveredFoods.equals(Set.of(BuiltInRegistries.ITEM.getKey(containerMeal.item()).toString())),
                    "Both participants must receive exactly one first taste of the actual shared food");
        }
    }

    private static void clientContainerState(ServerPlayer player, boolean shared) {
        JsonObject facts = pendingAck.getAsJsonObject("facts");
        JsonObject local = facts.getAsJsonObject("localMealState");
        require(local.get("hunger").getAsInt() == player.getFoodData().getFoodLevel()
                && facts.getAsJsonObject("containerInventory").equals(containerInventory(player, shared))
                && !facts.get("everUsingItem").getAsBoolean(), "Client inventory and nutrition must agree with server without fallback eating");
        near(local.get("saturation").getAsDouble(), player.getFoodData().getSaturationLevel(), "Client container saturation");
        near(local.get("maxHealth").getAsDouble(), 20, "Client container maximum health");
    }

    private static void clientContainerJournal(ServerPlayer player) {
        clientSnapshot(player);
        JsonObject facts = pendingAck.getAsJsonObject("facts"), received = facts.getAsJsonObject("serverSnapshot"), book = facts.getAsJsonObject("actualBook");
        String id = BuiltInRegistries.ITEM.getKey(containerMeal.item()).toString();
        require(received.get("triedCount").getAsInt() == 1 && received.get("progressCount").getAsInt() == 1
                && received.get("nextMilestone").getAsInt() == 3 && received.get("foodsToNext").getAsInt() == 2
                && received.get("halfNutritionRemainder").getAsInt() == record(player).halfNutritionRemainder
                && book.get("tab").getAsInt() == 0 && book.get("rowCount").getAsInt() == 1
                && book.get("onlyTriedFood").getAsString().equals(id) && book.get("visibleItem").getAsString().equals(id)
                && book.get("visibleSubtitle").getAsString().contains("Tasted") && book.get("snapshotMatchesReceived").getAsBoolean(),
                "Both visible Tried pages must match the one actual shared container meal");
    }

    /** One ordinary meal only; no admin progress, synthetic snapshot, or repeated action. */
    private static void buildShareSteps() {
        step("baseline-giver", () -> {}, "a", action("meal_state", "01-giver-before-bread.png"), () -> {
            assertBreadBaseline(); clientMealState(a, 5, 0, 2);
        });
        step("baseline-recipient", () -> {}, "b", action("meal_state", "02-recipient-before-bread.png"), () -> {
            assertBreadBaseline(); clientMealState(b, 5, 0, 0);
        });
        step("one-native-shared-bread", () -> {}, "a", interact(true, 1, "03-giver-after-share.png"), () -> {
            require(networkInteractions - interactionsBefore == 1, "Exactly one native main-hand interaction required");
            JsonObject f = pendingAck.getAsJsonObject("facts");
            require(f.get("actualNaturalRaycast").getAsBoolean() && f.get("sneakState").getAsBoolean()
                    && f.get("useClicksIssued").getAsInt() == 1, "One natural sneak-use input required");
            assertSharedBread(); clientMealState(a, 7, 3, 1);
        });
        step("recipient-half-meal", () -> {}, "b", action("meal_state", "04-recipient-after-share.png"), () -> {
            assertSharedBread(); clientMealState(b, 7, 3, 0);
        });
        step("giver-tried-journal", () -> {}, "a", action("open_journal", "05-giver-tried-bread.png"), () -> {
            assertSharedBread(); clientSnapshot(a); clientMealState(a, 7, 3, 1);
        });
        step("recipient-tried-journal", () -> {}, "b", action("open_journal", "06-recipient-tried-bread.png"), () -> {
            assertSharedBread(); clientSnapshot(b); clientMealState(b, 7, 3, 0);
        });
    }

    private static void assertBreadBaseline() {
        state(a, 5, 0, 0); state(b, 5, 0, 0); carry(0); shares(0);
        require(networkInteractions == 0 && breadCount(a) == 2 && breadCount(b) == 0,
                "Fresh bread baseline changed before native input");
        near(a.getFoodData().getSaturationLevel(), 0, "Baseline saturation A");
        near(b.getFoodData().getSaturationLevel(), 0, "Baseline saturation B");
    }

    private static void assertSharedBread() {
        state(a, 7, 1, 0); state(b, 7, 1, 0); carry(1); shares(1); count(1);
        require(networkInteractions == 1 && breadCount(a) == 1 && breadCount(b) == 0,
                "One shared meal must consume exactly one item across both inventories");
        for (ServerPlayer player : List.of(a, b)) {
            require(record(player).discoveredFoods.contains("minecraft:bread"), "Each participant must discover bread once");
            require(record(player).foodsFed == 0 && record(player).feedingsReceived == 0,
                    "Shared meal must not award feeding credit");
            require(NomProgress.allowFeeding(player), "Receiving default changed unexpectedly");
            near(player.getFoodData().getSaturationLevel(), 3, "Half-bread saturation");
        }
    }

    private static int breadCount(ServerPlayer player) {
        int count = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(Items.BREAD)) count += stack.getCount();
        }
        return count;
    }

    private static void clientMealState(ServerPlayer player, int hunger, double saturation, int bread) {
        JsonObject local = pendingAck.getAsJsonObject("facts").getAsJsonObject("localMealState");
        require(local != null && local.get("hunger").getAsInt() == hunger
                && local.get("hunger").getAsInt() == player.getFoodData().getFoodLevel()
                && local.get("breadItems").getAsInt() == bread && bread == breadCount(player),
                "Connected client hunger and inventory must agree with server");
        near(local.get("saturation").getAsDouble(), saturation, "Client half-meal saturation");
        near(local.get("maxHealth").getAsDouble(), player.getAttributeValue(Attributes.MAX_HEALTH), "Client permanent health");
    }

    private static JsonObject interact(boolean share, int clicks, String screenshot) {
        JsonObject result = action("interact", screenshot);
        result.addProperty("target", "NomFixtureB");
        result.addProperty("sneak", share);
        result.addProperty("clicks", clicks);
        return result;
    }

    private static JsonObject capture(String screenshot, boolean away) {
        JsonObject result = action("capture_world", screenshot);
        result.addProperty("target", "NomFixtureB");
        result.addProperty("aimAway", away);
        result.addProperty("expectHunger", !away);
        return result;
    }

    private static JsonObject action(String name, String screenshot) {
        JsonObject result = new JsonObject();
        result.addProperty("action", name);
        if (screenshot != null) result.addProperty("capture", screenshot);
        return result;
    }

    private static void step(String name, Runnable prepare, String role, JsonObject command, Runnable verify) {
        step(name, prepare, role, command, verify, 25);
    }

    private static void step(String name, Runnable prepare, String role, JsonObject command, Runnable verify, int ticks) {
        STEPS.add(new Step(name, prepare, role, command, verify, ticks));
    }

    private static void hunger(int own, int other) {
        a.getFoodData().setFoodLevel(own); a.getFoodData().setSaturation(0);
        b.getFoodData().setFoodLevel(other); b.getFoodData().setSaturation(0);
        a.getFoodData().setExhaustion(0); b.getFoodData().setExhaustion(0);
    }

    private static void hold(Item item, int count) {
        a.getInventory().selected = 0;
        a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item, count));
        a.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        b.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        b.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        a.containerMenu.broadcastChanges(); b.containerMenu.broadcastChanges();
    }

    private static NomData.PlayerRecord record(ServerPlayer player) {
        return NomData.get(server).player(player.getUUID());
    }

    private static void state(ServerPlayer player, int hunger, int discoveries, double hearts) {
        require(player.getFoodData().getFoodLevel() == hunger, "Unexpected hunger for fixture role " + role(player));
        require(record(player).discoveredFoods.size() == discoveries, "Unexpected distinct-food count for fixture role " + role(player));
        near(record(player).bonusHearts(), hearts, "Permanent heart count for fixture role " + role(player));
        near(player.getAttributeValue(Attributes.MAX_HEALTH), 20 + hearts * 2, "Max-health attribute for fixture role " + role(player));
        require(record(player).progressOffset == 0 && record(player).grantedHearts == 0,
                "No admin progress or heart grant may manufacture the scenario");
    }

    private static void count(int count) {
        require(a.getMainHandItem().getCount() == count, "Exactly one meal must be consumed per successful action");
    }

    private static void carry(int value) {
        require(record(a).halfNutritionRemainder == value && record(b).halfNutritionRemainder == value,
                "Odd nutrition carry must be accounted independently for both clients");
    }

    private static void shares(int value) {
        require(record(a).foodsShared == value && record(b).foodsShared == value && record(b).sharesReceived == value,
                "Co-op share credit must match successful meals exactly");
    }

    private static void requireInteractions(int minimum) {
        require(networkInteractions - interactionsBefore >= minimum,
                "Expected real main-hand player interaction events were not observed");
        if (minimum == 2) require(INTERACTION_TICKS.get(interactionsBefore + 1)
                        - INTERACTION_TICKS.get(interactionsBefore) < NomData.get(server).settings().cooldownTicks,
                "Fixture duplicate inputs did not arrive inside the real server cooldown");
    }

    private static void clientSnapshot(ServerPlayer player) {
        require(pendingAck != null && pendingAck.has("facts")
                        && pendingAck.getAsJsonObject("facts").has("serverSnapshot"),
                "The actual book must expose its received production snapshot");
        JsonObject received = pendingAck.getAsJsonObject("facts").getAsJsonObject("serverSnapshot");
        require(received.get("triedCount").getAsInt() == record(player).discoveredFoods.size(),
                "Connected book distinct-food count must match the authoritative record");
        near(received.get("earnedHearts").getAsDouble(), record(player).bonusHearts(),
                "Connected book permanent hearts");
        require(received.get("allowFeeding").getAsBoolean() == NomProgress.allowFeeding(player),
                "Connected book receiving preference must match authoritative state");
        require(received.get("sharedMeals").getAsInt() == record(player).foodsShared,
                "Connected book sharing count must match authoritative state");
        if (SHARE_BETA6) {
            require(received.get("triedCount").getAsInt() == 1 && received.get("progressCount").getAsInt() == 1
                    && received.get("nextMilestone").getAsInt() == 3 && received.get("foodsToNext").getAsInt() == 2
                    && received.get("halfNutritionRemainder").getAsInt() == 1,
                    "Actual book progress and odd-nutrition remainder must match the single meal");
            JsonObject book = pendingAck.getAsJsonObject("facts").getAsJsonObject("actualBook");
            require(book != null && book.get("tab").getAsInt() == 0 && book.get("rowCount").getAsInt() == 1
                    && book.get("onlyTriedFood").getAsString().equals("minecraft:bread")
                    && book.get("visibleItem").getAsString().equals("minecraft:bread")
                    && book.get("visibleTitle").getAsString().equals("Bread")
                    && book.get("visibleSubtitle").getAsString().contains("Tasted")
                    && book.get("snapshotMatchesReceived").getAsBoolean(),
                    "Rendered Tried page must show exactly the server-acknowledged bread discovery");
        }
    }

    private static void assertConnections() throws ReflectiveOperationException {
        require(server.getPlayerList().getPlayers().size() == 2, "Exactly two clients must be connected");
        require(a != b && !a.getUUID().equals(b.getUUID()), "Clients must have distinct fixture identities");
        for (ServerPlayer player : List.of(a, b)) {
            require(!(player instanceof FakePlayer), "FakePlayer is not a connected client");
            Connection connection = actualConnection(player);
            require(connection.isConnected() && !connection.isMemoryConnection(), "A real connected TCP transport is required");
            require(connection.getRemoteAddress() instanceof InetSocketAddress address
                            && address.getAddress().isLoopbackAddress(), "Only disposable loopback clients are accepted");
        }
    }

    private static Connection actualConnection(ServerPlayer player) throws ReflectiveOperationException {
        // Read-only inspection; do not create/replace a Connection or bypass the login handshake.
        for (Class<?> type = player.connection.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!Connection.class.isAssignableFrom(field.getType())) continue;
                field.setAccessible(true);
                return (Connection) field.get(player.connection);
            }
        }
        throw new IllegalStateException("Cannot verify real client transport");
    }

    private static boolean ready(String role) throws IOException {
        Path file = ROOT.resolve("ready-" + role + ".json");
        if (!Files.isRegularFile(file)) return false;
        JsonObject value = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        require(value.get("role").getAsString().equals(role), "Ready file has the wrong disposable role");
        require(value.get("ready").getAsBoolean() && value.get("worldOpened").getAsBoolean()
                        && value.get("networkConnected").getAsBoolean()
                        && !value.get("integratedServer").getAsBoolean()
                        && value.get("visiblePlayers").getAsInt() == 2,
                "Ready clients must see both players through a dedicated connection");
        return true;
    }

    private static int send(String role, JsonObject template) throws IOException {
        JsonObject command = template.deepCopy();
        command.addProperty("id", ++commandId);
        write(ROOT.resolve("command-" + role + ".json"), command);
        return commandId;
    }

    private static JsonObject ack(String role, int id) throws IOException {
        Path file = ROOT.resolve("ack-" + role + ".json");
        if (!Files.isRegularFile(file)) return null;
        JsonObject value = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        return value.has("id") && value.get("id").getAsInt() == id ? value : null;
    }

    private static boolean elapsedTicks(int count) { return server.getTickCount() - phaseTick >= count; }

    private static void finishClients() throws IOException {
        if (finishA == 0) {
            assertFinalState();
            if (RESTART_BETA6 && !RESTORED) savePrivateRestartHandoff();
            ConnectedRuntimeProof.checkpoint("complete");
            writeProgress("passed");
            finishA = send("a", action("finish", null));
            finishB = send("b", action("finish", null));
            phaseTick = server.getTickCount();
            return;
        }
        JsonObject aa = ack("a", finishA), bb = ack("b", finishB);
        if (aa != null && bb != null) {
            require(aa.get("ok").getAsBoolean() && bb.get("ok").getAsBoolean(), "Both clients must complete cleanly");
            finished = true;
            System.out.println("NOMNOMUWU_CONNECTED_SUITE_PASS scenarios=" + RESULTS.size() + " clients=2 transport=tcp-loopback");
            if (RESTART_BETA6) { normalStopRequested = true; command("stop"); }
            else server.halt(false);
        } else require(!elapsedTicks(400), "Clients failed to finish within twenty seconds");
    }

    private static void assertFinalState() {
        if (CONTAINER_BETA6) { assertContainerState(true); return; }
        if (FULL_PARTNER_BETA6) { require(networkInteractions == 1, "Exactly one refused split attempt required"); assertFullPartnerState(); return; }
        if (RESTART_BETA6) { assertRestartState(RESTORED ? 1 : 3); return; }
        if (MILESTONE_BETA6) { assertMilestoneState(5, 20, 3, 1); return; }
        if (REJOIN_BETA6) {
            require(optOutConfirmed && recipientDepartures == 1 && recipientRejoins == 1 && recipientPresent
                            && recipientNewConnection && networkInteractions == 0,
                    "One completed recipient reconnect with no meal attempts is required");
            assertOptOutState(); return;
        }
        if (OPTOUT_BETA6) {
            require(optOutConfirmed && networkInteractions == 1, "Opt-out and one refused meal must complete");
            assertOptOutState(); return;
        }
        if (SHARE_BETA6) { assertSharedBread(); return; }
        state(a, 5, 3, 1); state(b, 5, 3, 1);
        shares(5);
        require(record(a).foodsFed == 1 && record(b).feedingsReceived == 1, "Final feeding counter changed unexpectedly");
        require(NomProgress.allowFeeding(a) && NomProgress.allowFeeding(b), "Fixture receiving preference must be restored by its UI");
    }

    private static JsonObject publicState(ServerPlayer player) {
        JsonObject result = new JsonObject();
        result.addProperty("hunger", player.getFoodData().getFoodLevel());
        result.addProperty("saturation", player.getFoodData().getSaturationLevel());
        result.addProperty("distinct_foods", record(player).discoveredFoods.size());
        result.addProperty("bonus_hearts", record(player).bonusHearts());
        result.addProperty("max_health", player.getAttributeValue(Attributes.MAX_HEALTH));
        result.addProperty("receiving_meals", NomProgress.allowFeeding(player));
        result.addProperty("meals_shared", record(player).foodsShared);
        result.addProperty("meals_fed", record(player).foodsFed);
        result.addProperty("half_nutrition_remainder", record(player).halfNutritionRemainder);
        if (CONTAINER_BETA6 && containerMeal != null && containerMeal.item() != null) {
            result.add("container_inventory", containerInventory(player, networkInteractions > 0));
            result.addProperty("nearby_dropped_item_entities", server.overworld().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, a.getBoundingBox().inflate(16)).size());
        }
        if (FULL_PARTNER_BETA6) result.add("full_inventory", InventoryObservation.observe(player, player == a ? fullInventoryA : fullInventoryB));
        if (EXACT_BETA6) {
            JsonArray tried = new JsonArray();
            record(player).discoveredFoods.stream().sorted().forEach(tried::add);
            result.add("tried_food_ids", tried);
            result.addProperty("bread_items", breadCount(player));
            result.addProperty("progress_offset", record(player).progressOffset);
            result.addProperty("granted_hearts", record(player).grantedHearts);
            result.addProperty("shares_received", record(player).sharesReceived);
            result.addProperty("feedings_received", record(player).feedingsReceived);
        }
        if (PREFERENCE_BETA6 || MILESTONE_BETA6) {
            JsonArray awards = new JsonArray(), milestones = new JsonArray();
            record(player).earnedAwards.stream().sorted().forEach(awards::add);
            record(player).earnedMilestones.stream().sorted().forEach(milestones::add);
            result.add("earned_awards", awards);
            result.add("earned_milestones", milestones);
            result.add("meal_advancements", mealAdvancements(player));
            result.addProperty("experience_level", player.experienceLevel);
            result.addProperty("experience_total", player.totalExperience);
            result.addProperty("experience_progress", player.experienceProgress);
        }
        if (MILESTONE_BETA6) {
            result.addProperty("health", player.getHealth());
            result.addProperty("max_health_base", player.getAttribute(Attributes.MAX_HEALTH).getBaseValue());
            result.addProperty("earned_hearts", record(player).earnedHearts);
            result.addProperty("survival", !player.isCreative() && !player.isSpectator());
            result.addProperty("operator", player.hasPermissions(2));
            JsonObject inventory = new JsonObject();
            for (Item item : List.of(Items.BREAD, Items.APPLE, Items.CARROT))
                inventory.addProperty(BuiltInRegistries.ITEM.getKey(item).toString(), itemCount(player, item));
            result.add("food_inventory", inventory);
            AttributeModifier modifier = player.getAttribute(Attributes.MAX_HEALTH).getModifier(NomProgress.HEARTS_MODIFIER);
            result.addProperty("food_hearts_modifier_present", modifier != null);
            result.addProperty("food_hearts_modifier_amount", modifier == null ? 0 : modifier.amount());
            result.addProperty("food_hearts_modifier_operation", modifier == null ? "none" : modifier.operation().toString());
        }
        return result;
    }

    private static void writeProgress(String status) throws IOException {
        JsonObject result = new JsonObject();
        result.addProperty("schema", 1);
        result.addProperty("suite", SUITE);
        result.addProperty("status", status);
        result.addProperty("clients", 2);
        result.addProperty("transport", "real-tcp-loopback");
        result.addProperty("world_scope", RESTART_BETA6 ? "same-new-disposable-save-two-normal-launches" : "new-disposable-fixture-only");
        if (RESTART_BETA6) result.addProperty("restart_phase", RestartScope.PHASE);
        result.addProperty("entry_point", REJOIN_BETA6 ? "native book, Disconnect and Join Server keyboard controls"
                : "client use-key and journal keyboard/button inputs");
        result.addProperty("emi", "not-installed-exact-approved-dependency-unavailable");
        result.addProperty("food_catalog_size", FoodCatalog.snapshot(server).size());
        result.addProperty("real_network_interactions", networkInteractions);
        result.add("scenarios", RESULTS.deepCopy());
        if (REJOIN_BETA6) result.add("rejoin", rejoinState());
        if (RESTART_BETA6) result.add("restart", restartState());
        if (CONTAINER_BETA6) {
            result.add("container_support", containerMeal.audit().deepCopy());
            result.add("unchanged_production_settings", containerSettings.deepCopy());
            result.addProperty("ordinary_consumption_count", CONSUMPTIONS.size());
            result.addProperty("native_split_claimed_by_production", containerInteractionClaimed);
        }
        if (FULL_PARTNER_BETA6) {
            result.add("full_partner_attempt", fullPartnerAttempt == null ? new JsonObject() : fullPartnerAttempt.deepCopy());
            result.add("unchanged_production_settings", fullPartnerSettings.deepCopy());
            result.addProperty("ordinary_consumption_count", CONSUMPTIONS.size());
        }
        if (MILESTONE_BETA6) {
            result.add("ordinary_consumptions", CONSUMPTIONS.deepCopy());
            result.add("unchanged_production_settings", milestoneSettings.deepCopy());
            result.addProperty("ordinary_consumption_count", CONSUMPTIONS.size());
        }
        write(ROOT.resolve("server-result.json"), result);
    }

    private static void fail(Throwable failure) {
        if (finished) return;
        finished = true;
        try {
            JsonObject result = new JsonObject();
            result.addProperty("schema", 1);
            result.addProperty("suite", SUITE);
            result.addProperty("status", "failed");
            result.addProperty("scenario", stepIndex < STEPS.size() ? STEPS.get(stepIndex).name : "startup-or-finish");
            result.addProperty("failure_type", failure.getClass().getSimpleName());
            // Only our assertion text is allowed. Never copy raw exception paths/launch logs.
            if (failure instanceof IllegalStateException && failure.getMessage() != null)
                result.addProperty("assertion", failure.getMessage());
            result.add("scenarios", RESULTS.deepCopy());
            write(ROOT.resolve("server-result.json"), result);
            System.err.println("NOMNOMUWU_CONNECTED_SUITE_FAIL scenario=" + result.get("scenario").getAsString()
                    + " failure=" + failure.getClass().getSimpleName());
        } catch (IOException ignored) { }
        if (server != null) server.halt(false);
    }

    private static void command(String text) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), text);
    }

    private static String role(ServerPlayer player) { return player == a ? "a" : "b"; }

    private static void near(double actual, double expected, String label) {
        require(Math.abs(actual - expected) < 0.0001, label + " was unexpected");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void write(Path path, JsonObject value) throws IOException {
        Files.createDirectories(path.getParent());
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(temporary, value.toString() + "\n");
        try { Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING); }
    }
}
