package dev.anya.nomnomuwu;

import com.mojang.logging.LogUtils;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Global world data, keyed by UUID rather than replaceable player entities. */
public final class NomData extends SavedData {
    private static final SavedData.Factory<NomData> FACTORY =
        new SavedData.Factory<>(NomData::new, NomData::load);

    private NomSettings settings = new NomSettings();
    private final Map<UUID, PlayerRecord> players = new LinkedHashMap<>();

    public static NomData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "nomnomuwu");
    }

    public NomSettings settings() {
        return settings;
    }

    public PlayerRecord player(UUID id) {
        PlayerRecord record = players.get(id);
        if (record == null) {
            record = new PlayerRecord(settings.defaultAllowFeeding);
            players.put(id, record);
            setDirty();
        }
        return record;
    }

    public void dirty() {
        setDirty();
    }

    public static NomData load(CompoundTag tag, HolderLookup.Provider registries) {
        NomData data = new NomData();
        data.settings = NomSettings.load(tag.getCompound("settings"));
        ListTag storedPlayers = tag.getList("players", Tag.TAG_COMPOUND);
        for (int i = 0; i < storedPlayers.size(); i++) {
            CompoundTag stored = storedPlayers.getCompound(i);
            if (!stored.hasUUID("uuid")) {
                LogUtils.getLogger().warn("NomNomUwU skipped a player record with no valid UUID");
                continue;
            }
            data.players.put(stored.getUUID("uuid"), PlayerRecord.load(stored, data.settings.defaultAllowFeeding));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema", 1);
        tag.put("settings", settings.save());
        ListTag list = new ListTag();
        players.forEach((id, record) -> {
            CompoundTag stored = record.save();
            stored.putUUID("uuid", id);
            list.add(stored);
        });
        tag.put("players", list);
        return tag;
    }

    public static final class PlayerRecord {
        public boolean allowFeeding;
        public boolean introduced = false;
        public final Set<String> discoveredFoods = new LinkedHashSet<>();
        public int progressOffset = 0;
        public double earnedHearts = 0;
        public double grantedHearts = 0;
        public final Set<String> earnedMilestones = new LinkedHashSet<>();
        public final Set<String> earnedAwards = new LinkedHashSet<>();
        public int foodsFed = 0;
        public int foodsShared = 0;
        public int feedingsReceived = 0;
        public int sharesReceived = 0;
        public int halfNutritionRemainder = 0;

        public PlayerRecord(boolean allowFeeding) {
            this.allowFeeding = allowFeeding;
        }

        public double bonusHearts() {
            return earnedHearts + grantedHearts;
        }

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putBoolean("allowFeeding", allowFeeding);
            tag.putBoolean("introduced", introduced);
            tag.put("discoveredFoods", strings(discoveredFoods));
            tag.putInt("progressOffset", progressOffset);
            tag.putDouble("earnedHearts", earnedHearts);
            tag.putDouble("grantedHearts", grantedHearts);
            tag.put("earnedMilestones", strings(earnedMilestones));
            tag.put("earnedAwards", strings(earnedAwards));
            tag.putInt("foodsFed", foodsFed);
            tag.putInt("foodsShared", foodsShared);
            tag.putInt("feedingsReceived", feedingsReceived);
            tag.putInt("sharesReceived", sharesReceived);
            tag.putInt("halfNutritionRemainder", halfNutritionRemainder);
            return tag;
        }

        public static PlayerRecord load(CompoundTag tag, boolean defaultAllowFeeding) {
            PlayerRecord record = new PlayerRecord(tag.contains("allowFeeding")
                ? tag.getBoolean("allowFeeding") : defaultAllowFeeding);
            record.introduced = tag.getBoolean("introduced");
            readStrings(tag, "discoveredFoods", record.discoveredFoods);
            record.progressOffset = tag.getInt("progressOffset");
            record.earnedHearts = validHearts(tag.getDouble("earnedHearts"));
            record.grantedHearts = validHearts(tag.getDouble("grantedHearts"));
            readStrings(tag, "earnedMilestones", record.earnedMilestones);
            readStrings(tag, "earnedAwards", record.earnedAwards);
            record.foodsFed = Math.max(0, tag.getInt("foodsFed"));
            record.foodsShared = Math.max(0, tag.getInt("foodsShared"));
            record.feedingsReceived = Math.max(0, tag.getInt("feedingsReceived"));
            record.sharesReceived = Math.max(0, tag.getInt("sharesReceived"));
            record.halfNutritionRemainder = Math.floorMod(tag.getInt("halfNutritionRemainder"), 2);
            return record;
        }

        private static double validHearts(double value) {
            return Double.isFinite(value) && value >= 0 ? value : 0;
        }

        private static ListTag strings(Set<String> values) {
            ListTag out = new ListTag();
            values.forEach(value -> out.add(StringTag.valueOf(value)));
            return out;
        }

        private static void readStrings(CompoundTag tag, String key, Set<String> target) {
            ListTag list = tag.getList(key, Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) target.add(list.getString(i));
        }
    }
}
