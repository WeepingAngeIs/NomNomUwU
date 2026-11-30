package dev.anya.nomnomuwu;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;

/** Server-thread-only progression. The journal never invents tasted foods for admin adjustments. */
public final class NomProgress {
    public static final ResourceLocation HEARTS_MODIFIER =
        ResourceLocation.fromNamespaceAndPath("nomnomuwu", "food_hearts");

    private NomProgress() {}

    public record Milestone(String key, int requiredFoods, double rewardHearts, boolean earned) {}
    public record FoodEntry(String id, String name, String namespace, int nutrition, boolean discovered) {}
    public record Snapshot(int eligibleFoods, int discoveredFoods, int effectiveFoods,
        double progressPercent, double bonusHearts, int nextMilestoneFoods, int foodsToNextMilestone,
        boolean allowFeeding, int foodsFed, int foodsShared, List<Milestone> milestones, List<FoodEntry> foods) {
        public Snapshot {
            milestones = List.copyOf(milestones);
            foods = List.copyOf(foods);
        }
    }
    private record Rule(String key, int count) {}

    /** Called only after an authoritative successful consumption, never on interaction/start-use. */
    public static boolean onConsumed(ServerPlayer player, ItemStack consumed) {
        if (!FoodCatalog.eligible(consumed, player.serverLevel())) return false;
        NomData data = NomData.get(player.server);
        NomData.PlayerRecord record = data.player(player.getUUID());
        String id = BuiltInRegistries.ITEM.getKey(consumed.getItem()).toString();
        if (!record.discoveredFoods.add(id)) return false;
        data.dirty();
        evaluateMilestones(player);
        applyHearts(player);
        NomNetwork.sync(player);
        return true;
    }

    public static boolean allowFeeding(ServerPlayer player) {
        return NomData.get(player.server).player(player.getUUID()).allowFeeding;
    }

    public static void setAllowFeeding(ServerPlayer player, boolean allow) {
        NomData data = NomData.get(player.server);
        data.player(player.getUUID()).allowFeeding = allow;
        data.dirty();
        NomNetwork.sync(player);
    }

    /** Called once after a completed, non-self feed; consuming/discovery is recorded separately. */
    public static void recordFeeding(ServerPlayer giver, ServerPlayer recipient) {
        if (giver.getUUID().equals(recipient.getUUID())) return;
        NomData data = NomData.get(giver.server);
        NomData.PlayerRecord offered = data.player(giver.getUUID());
        NomData.PlayerRecord received = data.player(recipient.getUUID());
        offered.foodsFed = increment(offered.foodsFed);
        received.feedingsReceived = increment(received.feedingsReceived);
        awardCooperation(giver, offered, "feed", offered.foodsFed, new int[] {1, 10, 50}, "Meals fed");
        data.dirty();
        NomNetwork.sync(giver);
        NomNetwork.sync(recipient);
    }

    /** Both participants earn sharing credit; recipient counters additionally record received meals. */
    public static void recordSharing(ServerPlayer giver, ServerPlayer recipient) {
        if (giver.getUUID().equals(recipient.getUUID())) return;
        NomData data = NomData.get(giver.server);
        NomData.PlayerRecord offered = data.player(giver.getUUID());
        NomData.PlayerRecord received = data.player(recipient.getUUID());
        offered.foodsShared = increment(offered.foodsShared);
        received.foodsShared = increment(received.foodsShared);
        received.sharesReceived = increment(received.sharesReceived);
        awardCooperation(giver, offered, "share", offered.foodsShared, new int[] {1, 10, 25}, "Meals shared");
        awardCooperation(recipient, received, "share", received.foodsShared, new int[] {1, 10, 25}, "Meals shared");
        data.dirty();
        NomNetwork.sync(giver);
        NomNetwork.sync(recipient);
    }

    public static void setProgressPercent(ServerPlayer player, int percent) {
        if (percent < 0 || percent > 100) throw new IllegalArgumentException("Progress must be between 0 and 100 percent");
        FoodCatalog.Catalog catalog = FoodCatalog.snapshot(player.server);
        NomData.PlayerRecord record = NomData.get(player.server).player(player.getUUID());
        int target = (int) Math.round(catalog.size() * percent / 100.0);
        record.progressOffset = target - discovered(record, catalog);
        afterProgressAdjustment(player);
    }

    public static void addProgressPercent(ServerPlayer player, int percentagePoints) {
        if (percentagePoints < -100 || percentagePoints > 100)
            throw new IllegalArgumentException("Adjustment must be between -100 and 100 percentage points");
        FoodCatalog.Catalog catalog = FoodCatalog.snapshot(player.server);
        NomData.PlayerRecord record = NomData.get(player.server).player(player.getUUID());
        long target = Math.round(effective(record, catalog) + catalog.size() * percentagePoints / 100.0);
        record.progressOffset = clampCount(target, catalog.size()) - discovered(record, catalog);
        afterProgressAdjustment(player);
    }

    public static void addPermanentHearts(ServerPlayer player, double hearts) {
        if (!Double.isFinite(hearts) || hearts <= 0)
            throw new IllegalArgumentException("Heart grant must be a positive finite number");
        NomData data = NomData.get(player.server);
        NomData.PlayerRecord record = data.player(player.getUUID());
        double next = record.grantedHearts + hearts;
        if (!Double.isFinite((next + record.earnedHearts) * 2.0))
            throw new IllegalArgumentException("Heart total is too large");
        record.grantedHearts = next;
        data.dirty();
        applyHearts(player);
        NomNetwork.sync(player);
    }

    /** Safe on login/respawn: replaces only our own modifier and never rewrites base health. */
    public static void applyHearts(ServerPlayer player) {
        AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth == null) return;
        double healthPoints = NomData.get(player.server).player(player.getUUID()).bonusHearts() * 2.0;
        AttributeModifier current = maxHealth.getModifier(HEARTS_MODIFIER);
        if (healthPoints <= 0) {
            if (current != null) maxHealth.removeModifier(HEARTS_MODIFIER);
            return;
        }
        if (current != null && current.amount() == healthPoints
            && current.operation() == AttributeModifier.Operation.ADD_VALUE) return;
        if (current != null) maxHealth.removeModifier(HEARTS_MODIFIER);
        maxHealth.addPermanentModifier(new AttributeModifier(HEARTS_MODIFIER, healthPoints,
            AttributeModifier.Operation.ADD_VALUE));
    }

    /** Re-evaluates adaptive milestones after settings/catalog changes, preserving prior awards. */
    public static void refresh(ServerPlayer player) {
        evaluateMilestones(player);
        applyHearts(player);
        NomNetwork.sync(player);
    }

    public static Snapshot snapshot(ServerPlayer player) {
        NomData data = NomData.get(player.server);
        NomSettings settings = data.settings();
        NomData.PlayerRecord record = data.player(player.getUUID());
        FoodCatalog.Catalog catalog = FoodCatalog.snapshot(player.server);
        int discovered = discovered(record, catalog);
        int effective = effective(record, catalog);
        List<Milestone> milestones = new ArrayList<>();
        int next = 0;
        for (Rule rule : rules(settings, catalog.size())) {
            boolean earned = record.earnedMilestones.contains(rule.key());
            milestones.add(new Milestone(rule.key(), rule.count(), settings.heartsPerMilestone, earned));
            if (!earned && next == 0) next = rule.count();
        }
        List<FoodEntry> foods = catalog.entries().stream().map(food -> {
            boolean tasted = record.discoveredFoods.contains(food.id().toString());
            return new FoodEntry(food.id().toString(), tasted || settings.showUndiscoveredNames ? food.name() : "???",
                food.namespace(), food.nutrition(), tasted);
        }).toList();
        return new Snapshot(catalog.size(), discovered, effective,
            catalog.size() == 0 ? 0 : effective * 100.0 / catalog.size(), record.bonusHearts(), next,
            next == 0 ? 0 : Math.max(0, next - effective), record.allowFeeding,
            record.foodsFed, record.foodsShared, milestones, foods);
    }

    private static void afterProgressAdjustment(ServerPlayer player) {
        NomData.get(player.server).dirty();
        evaluateMilestones(player);
        applyHearts(player);
        NomNetwork.sync(player);
    }

    private static void evaluateMilestones(ServerPlayer player) {
        NomData data = NomData.get(player.server);
        NomData.PlayerRecord record = data.player(player.getUUID());
        FoodCatalog.Catalog catalog = FoodCatalog.snapshot(player.server);
        if (catalog.size() == 0) return;
        int effective = effective(record, catalog);
        int awarded = 0;
        double newHearts = 0;
        for (Rule rule : rules(data.settings(), catalog.size())) {
            if (effective >= rule.count() && record.earnedMilestones.add(rule.key())) {
                record.earnedHearts += data.settings().heartsPerMilestone;
                newHearts += data.settings().heartsPerMilestone;
                awarded++;
            }
        }
        if (awarded > 0) {
            data.dirty();
            player.sendSystemMessage(Component.literal("NomNomUwU: " + awarded + " food milestone"
                + (awarded == 1 ? "" : "s") + " reached! +" + format(newHearts) + " permanent heart"
                + (newHearts == 1 ? "" : "s") + ".").withStyle(ChatFormatting.LIGHT_PURPLE));
        }
    }

    private static List<Rule> rules(NomSettings settings, int catalogSize) {
        if (catalogSize == 0) return List.of();
        TreeSet<Integer> thresholds = new TreeSet<>();
        if (!settings.explicitMilestones.isEmpty()) {
            thresholds.addAll(settings.explicitMilestones);
        } else {
            thresholds.add(settings.firstMilestone);
            for (int percent : new TreeSet<>(settings.laterPercentages)) {
                int count = Math.max(settings.firstMilestone, (int) Math.ceil(catalogSize * percent / 100.0));
                thresholds.add(count);
            }
        }
        // Award identities follow milestone rank, not editable percentages/counts/mode.
        // Reconfiguring already-reached milestones cannot mint the same reward again.
        List<Rule> rules = new ArrayList<>();
        int rank = 0;
        for (int count : thresholds) rules.add(new Rule("milestone:" + rank++, count));
        return List.copyOf(rules);
    }

    private static int discovered(NomData.PlayerRecord record, FoodCatalog.Catalog catalog) {
        int count = 0;
        for (ResourceLocation id : catalog.ids()) {
            if (record.discoveredFoods.contains(id.toString())) count++;
        }
        return count;
    }

    private static int effective(NomData.PlayerRecord record, FoodCatalog.Catalog catalog) {
        return clampCount((long) discovered(record, catalog) + record.progressOffset, catalog.size());
    }

    private static int clampCount(long value, int total) {
        return (int) Math.max(0, Math.min(total, value));
    }

    private static void awardCooperation(ServerPlayer player, NomData.PlayerRecord record,
        String kind, int count, int[] thresholds, String label) {
        for (int threshold : thresholds) {
            String award = kind + "_" + threshold;
            if (count < threshold || !record.earnedAwards.add(award)) continue;
            AdvancementHolder advancement = player.server.getAdvancements()
                .get(ResourceLocation.fromNamespaceAndPath("nomnomuwu", award));
            if (advancement != null) {
                var progress = player.getAdvancements().getOrStartProgress(advancement);
                for (String criterion : progress.getRemainingCriteria())
                    player.getAdvancements().award(advancement, criterion);
            }
            player.sendSystemMessage(Component.literal("NomNomUwU: " + label + " — " + threshold + "! >⩊<")
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        }
    }

    private static int increment(int value) {
        return value == Integer.MAX_VALUE ? value : value + 1;
    }

    private static String format(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }
}
