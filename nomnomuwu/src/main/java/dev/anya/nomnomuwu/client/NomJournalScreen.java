package dev.anya.nomnomuwu.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.anya.nomnomuwu.NomNetwork;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** A compact paged journal; it contains only recipe details sent by the server. */
final class NomJournalScreen extends Screen {
    static final int INK = 0xFFF2EAF8;
    static final int MUTED = 0xFFADA4C6;
    static final int PINK = 0xFFF3B6D7;
    private static final String[] TABS = {"Tried", "Discover", "Cookbook", "Together"};
    private JsonObject snapshot;
    private final List<Row> rows = new ArrayList<>();
    private int tab;
    private int page;
    private int left;
    private int top;
    private int panelWidth;
    private int panelHeight;
    private int rowCount;
    private EditBox search;
    private Button previous;
    private Button next;
    private Button allowButton;
    private Button hungerButton;
    private String query = "";

    NomJournalScreen(JsonObject snapshot, int tab) {
        super(Component.literal("NomNomUwU — Food journal"));
        this.snapshot = snapshot.deepCopy();
        this.tab = Math.max(0, Math.min(3, tab));
    }

    void update(JsonObject update) {
        this.snapshot = update.deepCopy();
        rebuildRows();
    }

    @Override
    protected void init() {
        panelWidth = Math.min(560, width - 12);
        panelHeight = Math.min(360, height - 12);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        rowCount = Math.max(1, (panelHeight - 174) / 26);
        int tabWidth = (panelWidth - 20 - 9) / 4;
        for (int index = 0; index < TABS.length; index++) {
            final int selected = index;
            addRenderableWidget(Button.builder(Component.literal(TABS[index]), button -> {
                tab = selected;
                page = 0;
                rebuildRows();
            }).bounds(left + 10 + index * (tabWidth + 3), top + 49, tabWidth, 18).build());
        }
        search = new EditBox(font, left + 11, top + 73, panelWidth - 22, 18, Component.literal("Search journal"));
        search.setMaxLength(80);
        search.setHint(Component.literal("Search names, categories, or hints"));
        search.setValue(query);
        search.setResponder(value -> {
            query = value;
            page = 0;
            rebuildRows();
        });
        addRenderableWidget(search);
        previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> {
            page = Math.max(0, page - 1);
            updatePagination();
        }).bounds(left + 10, top + panelHeight - 72, 24, 18).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), button -> {
            page = Math.min(pages() - 1, page + 1);
            updatePagination();
        }).bounds(left + panelWidth - 34, top + panelHeight - 72, 24, 18).build());
        int half = (panelWidth - 24) / 2;
        allowButton = addRenderableWidget(Button.builder(Component.empty(), button -> {
            JsonObject data = new JsonObject();
            data.addProperty("enabled", !UiJson.flag(UiJson.object(this.snapshot, "player"), "allowFeeding", true));
            NomNetwork.sendAction("feeding", data);
        }).bounds(left + 10, top + panelHeight - 49, half, 20).build());
        hungerButton = addRenderableWidget(Button.builder(Component.empty(), button -> NomClient.toggleHunger())
                .bounds(left + 14 + half, top + panelHeight - 49, half, 20).build());
        int bottomWidth = UiJson.flag(snapshot, "canConfigure", false) ? half : panelWidth - 20;
        addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
                .bounds(left + 10, top + panelHeight - 25, bottomWidth, 20).build());
        if (UiJson.flag(snapshot, "canConfigure", false)) {
            addRenderableWidget(Button.builder(Component.literal("Server settings"), button -> NomClient.open("settings"))
                    .bounds(left + 14 + half, top + panelHeight - 25, half, 20).build());
        }
        rebuildRows();
    }

    private void rebuildRows() {
        rows.clear();
        boolean showNames = UiJson.flag(UiJson.object(snapshot, "settings"), "showUndiscoveredNames", false);
        if (tab == 0 || tab == 1) {
            Map<String, List<JsonObject>> hidden = new LinkedHashMap<>();
            for (JsonElement value : UiJson.array(snapshot, "foods")) {
                if (!value.isJsonObject()) continue;
                JsonObject food = value.getAsJsonObject();
                boolean tried = UiJson.flag(food, "tried", false);
                if (tried != (tab == 0)) continue;
                String category = UiJson.text(food, "category", "Other foods");
                if (!tried && !showNames) {
                    hidden.computeIfAbsent(category, ignored -> new ArrayList<>()).add(food);
                    continue;
                }
                rows.add(new Row(UiJson.text(food, "name", "Food"),
                        category + (tried ? "  ·  Tasted" : "  ·  Not yet tasted"),
                        UiJson.text(food, "id", ""), null));
            }
            hidden.forEach((category, foods) -> {
                String hint = UiJson.text(foods.getFirst(), "hint", "Explore, cook, and taste something new.");
                rows.add(new Row(category + " — " + foods.size() + " undiscovered", hint, "", null));
            });
            rows.sort(Comparator.comparing(Row::title, String.CASE_INSENSITIVE_ORDER));
        } else if (tab == 2) {
            for (JsonElement value : UiJson.array(snapshot, "recipes")) {
                if (!value.isJsonObject()) continue;
                JsonObject recipe = value.getAsJsonObject();
                rows.add(new Row(UiJson.text(recipe, "title", "Discovered recipe"),
                        UiJson.text(recipe, "kind", "Recipe") + "  ·  Click to read",
                        UiJson.text(recipe, "resultId", ""), recipe));
            }
            rows.sort(Comparator.comparing(Row::title, String.CASE_INSENSITIVE_ORDER));
        } else {
            JsonObject player = UiJson.object(snapshot, "player");
            int feeds = UiJson.number(player, "feeds", 0);
            int meals = UiJson.number(player, "sharedMeals", 0);
            achievement("A little kindness", feeds, 1, "Feed another player once.");
            achievement("Helpful hands", feeds, 10, "Feed another player 10 times.");
            achievement("Community cook", feeds, 50, "Feed another player 50 times.");
            achievement("One meal, two smiles", meals, 1, "Share your first meal.");
            achievement("Picnic pals", meals, 10, "Share 10 meals.");
            achievement("A table for two", meals, 25, "Share 25 meals.");
            rows.add(new Row("Feed: right-click a nearby player", "Hold ordinary food; one meal goes to the recipient.", "", null));
            rows.add(new Row("Share: sneak + right-click", "One meal, half the nutrition each, first-taste credit for both.", "", null));
            rows.add(new Row("Your choice is remembered", "Accept food OFF blocks both feeding and sharing immediately.", "", null));
            rows.add(new Row("Special foods stay personal", "Harmful or special-effect meals must be eaten normally.", "", null));
        }
        String needle = query.trim().toLowerCase(Locale.ROOT);
        if (!needle.isEmpty()) rows.removeIf(row -> !(row.title + " " + row.subtitle).toLowerCase(Locale.ROOT).contains(needle));
        updatePagination();
    }

    private void achievement(String title, int count, int goal, String description) {
        rows.add(new Row((count >= goal ? "Completed: " : "") + title,
                Math.min(count, goal) + "/" + goal + "  ·  " + description, "", null));
    }

    private int pages() { return Math.max(1, (rows.size() + Math.max(1, rowCount) - 1) / Math.max(1, rowCount)); }

    private void updatePagination() {
        page = Math.max(0, Math.min(page, pages() - 1));
        if (previous != null) previous.active = page > 0;
        if (next != null) next.active = page + 1 < pages();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xAD080B17);
        graphics.fillGradient(left, top, left + panelWidth, top + panelHeight, 0xFC272441, 0xFC131D35);
        graphics.fill(left, top, left + panelWidth, top + 2, PINK);
        graphics.drawString(font, "NomNomUwU", left + 11, top + 10, PINK, false);
        String section = TABS[tab];
        graphics.drawString(font, section, left + panelWidth - 11 - font.width(section), top + 10, MUTED, false);
        JsonObject player = UiJson.object(snapshot, "player");
        int tried = UiJson.number(player, "triedCount", 0);
        int total = UiJson.number(player, "eligibleCount", 0);
        int progress = UiJson.number(player, "progressCount", tried);
        int milestone = UiJson.number(player, "nextMilestone", 0);
        String hearts = UiJson.compact(UiJson.decimal(player, "earnedHearts", 0));
        String stats = tried + "/" + total + " tasted  ·  +" + hearts + " hearts"
                + (milestone > 0 ? "  ·  Next: " + progress + "/" + milestone : "  ·  All milestones earned");
        graphics.drawString(font, font.plainSubstrByWidth(stats, panelWidth - 22), left + 11, top + 25, INK, false);
        graphics.fill(left + 11, top + 39, left + panelWidth - 11, top + 42, 0xFF524766);
        double fill = milestone > 0 ? Math.min(1, (double) progress / milestone) : 1;
        graphics.fill(left + 11, top + 39, left + 11 + (int) ((panelWidth - 22) * fill), top + 42, PINK);
        int tabWidth = (panelWidth - 29) / 4;
        graphics.fill(left + 11 + tab * (tabWidth + 3), top + 68,
                left + 9 + tab * (tabWidth + 3) + tabWidth, top + 69, PINK);

        int first = page * rowCount;
        int end = Math.min(rows.size(), first + rowCount);
        Row hovered = null;
        for (int index = first; index < end; index++) {
            Row row = rows.get(index);
            int y = top + 97 + (index - first) * 26;
            boolean hover = mouseX >= left + 10 && mouseX < left + panelWidth - 10 && mouseY >= y && mouseY < y + 24;
            graphics.fill(left + 10, y, left + panelWidth - 10, y + 24, hover ? 0xFF3B3654 : 0x773B3654);
            int textX = left + 17;
            ItemStack icon = icon(row.itemId);
            if (!icon.isEmpty()) {
                graphics.renderItem(icon, left + 14, y + 4);
                textX += 20;
            }
            int textWidth = left + panelWidth - 16 - textX;
            graphics.drawString(font, font.plainSubstrByWidth(row.title, textWidth), textX, y + 3, INK, false);
            graphics.drawString(font, font.plainSubstrByWidth(row.subtitle, textWidth), textX, y + 14, MUTED, false);
            if (hover) hovered = row;
        }
        if (rows.isEmpty()) {
            String empty = switch (tab) {
                case 0 -> "Taste a new food to begin your journal.";
                case 1 -> "No undiscovered foods match this search.";
                case 2 -> "Taste a recipe's result to reveal its cookbook entry.";
                default -> "No matching achievements.";
            };
            graphics.drawWordWrap(font, Component.literal(empty), left + 18, top + 103, panelWidth - 36, MUTED);
        }
        String pageLabel = (page + 1) + " / " + pages();
        if (tab == 2) pageLabel += "  ·  " + UiJson.number(snapshot, "lockedRecipes", 0) + " recipes still hidden";
        graphics.drawCenteredString(font, font.plainSubstrByWidth(pageLabel, panelWidth - 76), width / 2, top + panelHeight - 67, MUTED);
        allowButton.setMessage(Component.literal("Accept food: " + (UiJson.flag(player, "allowFeeding", true) ? "ON" : "OFF")));
        hungerButton.setMessage(Component.literal("Hunger bars: " + (NomClient.showHunger() ? "shown" : "hidden")));
        super.render(graphics, mouseX, mouseY, partialTick);
        if (hovered != null) graphics.renderTooltip(font, Component.literal(hovered.title + " — " + hovered.subtitle), mouseX, mouseY);
    }

    static ItemStack icon(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        return id != null && BuiltInRegistries.ITEM.containsKey(id) ? new ItemStack(BuiltInRegistries.ITEM.get(id)) : ItemStack.EMPTY;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button == 0 && tab == 2 && mouseX >= left + 10 && mouseX < left + panelWidth - 10
                && mouseY >= top + 97 && mouseY < top + 97 + rowCount * 26) {
            int index = page * rowCount + (int) (mouseY - top - 97) / 26;
            if (index < rows.size() && rows.get(index).recipe != null && minecraft != null) {
                minecraft.setScreen(new NomRecipeScreen(this, rows.get(index).recipe));
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (mouseX >= left && mouseX < left + panelWidth && mouseY >= top + 92 && mouseY < top + panelHeight - 50) {
            page += vertical < 0 ? 1 : vertical > 0 ? -1 : 0;
            updatePagination();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // This screen draws its own dim backdrop before its content. Screen.render calls
        // renderBackground again before widgets; the vanilla blur would blur our text.
    }

    @Override public boolean isPauseScreen() { return false; }

    private record Row(String title, String subtitle, String itemId, JsonObject recipe) {}
}
