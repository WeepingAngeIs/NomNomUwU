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
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/** A client-only illustrated journal over the same server-owned discovery snapshot. */
public final class NomJournalScreen extends Screen {
    static final int INK = BookUi.INK;
    static final int MUTED = BookUi.MUTED;
    static final int PINK = BookUi.PINK;
    private static final String[] TABS = {"Tried", "Discover", "Cookbook", "Together"};
    private final BookUi.Turn turn = new BookUi.Turn();
    private final List<Row> rows = new ArrayList<>();
    private final List<BookButton> recipeButtons = new ArrayList<>();
    private final List<BookButton> tabButtons = new ArrayList<>();
    private final List<TogetherRow> togetherRows = new ArrayList<>();
    private final List<Integer> togetherPageStarts = new ArrayList<>();
    private JsonObject snapshot;
    private BookUi.Frame book;
    private BookUi.Rect listArea;
    private BookUi.Rect searchArea;
    private int tab;
    private int page;
    private int rowCount;
    private int rowsY;
    private int pagerY;
    private EditBox search;
    private BookButton previous;
    private BookButton next;
    private BookButton allowButton;
    private BookButton hungerButton;
    private BookButton motionButton;
    private String query = "";

    public NomJournalScreen(JsonObject snapshot, int tab) {
        super(Component.literal("NomNomUwU — Food journal"));
        this.snapshot = snapshot.deepCopy();
        this.tab = Math.max(0, Math.min(3, tab));
    }

    void update(JsonObject update) {
        snapshot = update.deepCopy();
        rebuildRows();
    }

    public boolean pageTurnActive() { return turn.active(); }
    public float pageTurnProgress() { return turn.progress(); }

    @Override
    public void removed() {
        super.removed();
        // The base screen close returns to the world without clearing native speech.
        // Stop this book's utterance when its screen leaves the active UI lifecycle.
        minecraft.getNarrator().clear();
    }

    @Override
    protected void init() {
        book = BookUi.frame(width, height);
        tabButtons.clear();
        recipeButtons.clear();
        BookUi.Rect content = book.content();
        if (book.spread()) {
            BookUi.Rect left = book.leftPage();
            int tabWidth = (left.width() - 4) / 2;
            for (int index = 0; index < TABS.length; index++) {
                addChapter(index, left.x() + (index % 2) * (tabWidth + 4),
                        left.bottom() - 44 + (index / 2) * 22, tabWidth);
            }
            listArea = book.rightPage();
            searchArea = new BookUi.Rect(listArea.x(), listArea.y() + 29, listArea.width(), 18);
            rowsY = listArea.y() + 53;
        } else {
            int tabWidth = (content.width() - 12) / 4;
            for (int index = 0; index < TABS.length; index++) {
                addChapter(index, content.x() + index * (tabWidth + 4), content.y() + 18, tabWidth);
            }
            listArea = content;
            searchArea = new BookUi.Rect(content.x(), content.y() + 40, content.width(), 18);
            rowsY = content.y() + 62;
        }
        pagerY = listArea.bottom() - 20;
        rowCount = Math.max(1, (pagerY - rowsY - 3) / 26);
        search = new EditBox(font, searchArea.x() + 5, searchArea.y() + 5,
                searchArea.width() - 10, 12, Component.literal("Search this chapter. Control F focuses this field."));
        search.setBordered(false);
        search.setTextColor(INK);
        search.setTextColorUneditable(MUTED);
        search.setMaxLength(80);
        search.setHint(Component.literal("Find a food or recipe..."));
        search.setValue(query);
        search.setResponder(value -> {
            query = value;
            page = 0;
            rebuildRows();
        });
        addRenderableWidget(search);
        previous = addRenderableWidget(BookButton.of(listArea.x(), pagerY, 22, 18,
                Component.literal("<"), button -> changePage(-1))
                .tooltip(Component.literal("Previous page · Left arrow or Page Up"))
                .narration(Component.literal("Previous page")));
        next = addRenderableWidget(BookButton.of(listArea.right() - 22, pagerY, 22, 18,
                Component.literal(">"), button -> changePage(1))
                .tooltip(Component.literal("Next page · Right arrow or Page Down"))
                .narration(Component.literal("Next page")));
        addFooter();
        rebuildRows();
    }

    private void addChapter(int index, int x, int y, int chapterWidth) {
        BookButton button = addRenderableWidget(BookButton.of(x, y, chapterWidth, 18,
                Component.literal(TABS[index]), ignored -> selectTab(index))
                .tone(BookButton.Tone.RIBBON).selected(index == tab));
        tabButtons.add(button);
    }

    private void addFooter() {
        int x = book.x() + 12;
        int available = book.width() - 24;
        int half = (available - 4) / 2;
        int y = book.footerY();
        allowButton = addRenderableWidget(BookButton.of(x, y, half, 18, Component.empty(), button -> {
            JsonObject data = new JsonObject();
            data.addProperty("enabled", !UiJson.flag(UiJson.object(snapshot, "player"), "allowFeeding", true));
            NomNetwork.sendAction("feeding", data);
        }).tone(BookButton.Tone.RIBBON)
                .tooltip(Component.literal("Your saved choice. OFF blocks both feeding and sharing immediately."))
                .narration(Component.literal("Whether other players may feed or share a meal with you. Your choice is saved.")));
        hungerButton = addRenderableWidget(BookButton.of(x + half + 4, y, available - half - 4, 18,
                Component.empty(), button -> NomClient.toggleHunger())
                .tooltip(Component.literal("Show or hide nearby hunger bars on this device.")));
        int motionWidth = Math.min(150, Math.max(110, (available - 8) / 3));
        motionButton = addRenderableWidget(BookButton.of(x, y + 22, motionWidth, 18, motionLabel(), button -> {
            NomClient.toggleReducedMotion();
            button.setMessage(motionLabel());
        }).tooltip(Component.literal("Reduced motion disables page curls. Remembered on this device."))
                .narration(Component.literal("Local accessibility setting. Reduced motion removes page-turn animation.")));
        int doneWidth = UiJson.flag(snapshot, "canConfigure", false) ? Math.max(50, available / 5) : available - motionWidth - 4;
        addRenderableWidget(BookButton.of(x + motionWidth + 4, y + 22, doneWidth, 18,
                Component.literal("Done"), button -> onClose()));
        if (UiJson.flag(snapshot, "canConfigure", false)) {
            int settingsX = x + motionWidth + doneWidth + 8;
            int settingsWidth = x + available - settingsX;
            addRenderableWidget(BookButton.of(settingsX, y + 22, settingsWidth, 18,
                    Component.literal(settingsWidth < 94 ? "Settings" : "Server settings"), button -> NomClient.open("settings"))
                    .tone(BookButton.Tone.PLUM).narration(Component.literal("Operator-only server settings")));
        }
    }

    private static Component motionLabel() {
        return Component.literal(NomClient.reducedMotion() ? "Motion: reduced" : "Motion: on");
    }

    private void selectTab(int selected) {
        if (selected == tab) return;
        turn.start(selected - tab);
        tab = selected;
        page = 0;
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
                        category + (tried ? " · Tasted" : " · Not yet tasted"),
                        UiJson.text(food, "id", ""), null));
            }
            hidden.forEach((category, foods) -> rows.add(new Row(category + " — " + foods.size() + " undiscovered",
                    UiJson.text(foods.getFirst(), "hint", "Explore, cook, and taste something new."), "", null)));
            rows.sort(Comparator.comparing(Row::title, String.CASE_INSENSITIVE_ORDER));
        } else if (tab == 2) {
            for (JsonElement value : UiJson.array(snapshot, "recipes")) {
                if (!value.isJsonObject()) continue;
                JsonObject recipe = value.getAsJsonObject();
                rows.add(new Row(UiJson.text(recipe, "title", "Discovered recipe"),
                        UiJson.text(recipe, "kind", "Recipe") + " · Read recipe",
                        UiJson.text(recipe, "resultId", ""), recipe));
            }
            rows.sort(Comparator.comparing(Row::title, String.CASE_INSENSITIVE_ORDER));
        } else {
            JsonObject player = UiJson.object(snapshot, "player");
            int feeds = UiJson.number(player, "feeds", 0);
            int meals = UiJson.number(player, "sharedMeals", 0);
            rows.add(new Row("Feed: right-click a nearby player", "Hold food; the recipient gets one meal.", "", null));
            rows.add(new Row("Share: sneak + right-click", "Half each; one meal; first taste counts for both.", "", null));
            achievement("A little kindness", feeds, 1, "Feed another player once.");
            achievement("Helpful hands", feeds, 10, "Feed another player 10 times.");
            achievement("Community cook", feeds, 50, "Feed another player 50 times.");
            achievement("One meal, two smiles", meals, 1, "Share your first meal.");
            achievement("Picnic pals", meals, 10, "Share 10 meals.");
            achievement("A table for two", meals, 25, "Share 25 meals.");
            rows.add(new Row("Your choice is remembered", "Accept food OFF blocks both feeding and sharing immediately.", "", null));
            rows.add(new Row("Special foods stay personal", "Harmful or special-effect meals must be eaten normally.", "", null));
        }
        String needle = query.trim().toLowerCase(Locale.ROOT);
        if (!needle.isEmpty()) rows.removeIf(row -> !(row.title + " " + row.subtitle).toLowerCase(Locale.ROOT).contains(needle));
        layoutTogetherRows();
        page = Math.max(0, Math.min(page, pages() - 1));
        updatePage();
    }

    private void achievement(String title, int count, int goal, String description) {
        rows.add(new Row((count >= goal ? "Completed: " : "") + title,
                Math.min(count, goal) + "/" + goal + " · " + description, "", null));
    }

    private void layoutTogetherRows() {
        togetherRows.clear();
        togetherPageStarts.clear();
        if (tab != 3 || listArea == null) return;
        int textWidth = Math.max(1, listArea.width() - 10);
        int availableHeight = Math.max(1, pagerY - rowsY - 3);
        int used = 0;
        for (int index = 0; index < rows.size(); index++) {
            Row row = rows.get(index);
            List<FormattedCharSequence> title = font.split(Component.literal(row.title), textWidth);
            List<FormattedCharSequence> subtitle = font.split(Component.literal(row.subtitle), textWidth);
            int height = 6 + (title.size() + subtitle.size()) * (font.lineHeight + 2);
            if (index == 0 || used + height > availableHeight) {
                togetherPageStarts.add(index);
                used = 0;
            }
            togetherRows.add(new TogetherRow(title, subtitle, height));
            used += height;
        }
    }

    private int pages() {
        return tab == 3 ? Math.max(1, togetherPageStarts.size())
                : Math.max(1, (rows.size() + Math.max(1, rowCount) - 1) / Math.max(1, rowCount));
    }

    private int firstRow() {
        return tab == 3 ? (togetherPageStarts.isEmpty() ? 0 : togetherPageStarts.get(page)) : page * rowCount;
    }

    private int endRow() {
        return tab == 3 ? (page + 1 < togetherPageStarts.size() ? togetherPageStarts.get(page + 1) : rows.size())
                : Math.min(rows.size(), firstRow() + rowCount);
    }

    private void changePage(int delta) {
        int destination = Math.max(0, Math.min(pages() - 1, page + delta));
        if (destination == page) return;
        turn.start(destination - page);
        page = destination;
        updatePage();
    }

    private void updatePage() {
        if (previous == null || listArea == null) return;
        previous.active = page > 0;
        next.active = page + 1 < pages();
        for (int index = 0; index < tabButtons.size(); index++) {
            tabButtons.get(index).selected(index == tab).tooltip(Component.literal(chapterSummary(index)))
                    .narration(Component.literal(chapterSummary(index)));
        }
        String focusedRecipe = getFocused() instanceof RecipeButton button ? UiJson.text(button.row.recipe, "id", "") : null;
        if (focusedRecipe != null) setFocused(null);
        for (BookButton button : recipeButtons) removeWidget(button);
        recipeButtons.clear();
        if (tab != 2) return;
        int first = firstRow();
        int end = endRow();
        for (int index = first; index < end; index++) {
            Row row = rows.get(index);
            RecipeButton button = new RecipeButton(listArea.x(), rowsY + (index - first) * 26, listArea.width(), row,
                    ignored -> { if (minecraft != null) minecraft.setScreen(new NomRecipeScreen(this, row.recipe)); });
            addRenderableWidget(button);
            recipeButtons.add(button);
            if (focusedRecipe != null && focusedRecipe.equals(UiJson.text(row.recipe, "id", ""))) setFocused(button);
        }
    }

    private String chapterSummary(int chapter) {
        JsonObject player = UiJson.object(snapshot, "player");
        int tried = UiJson.number(player, "triedCount", 0);
        int total = UiJson.number(player, "eligibleCount", 0);
        return switch (chapter) {
            case 0 -> tried + " foods tried";
            case 1 -> Math.max(0, total - tried) + " foods left to discover";
            case 2 -> UiJson.array(snapshot, "recipes").size() + " revealed · "
                    + UiJson.number(snapshot, "lockedRecipes", 0) + " hidden";
            default -> UiJson.number(player, "feeds", 0) + " feeds · "
                    + UiJson.number(player, "sharedMeals", 0) + " shared meals";
        };
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        BookUi.drawBook(graphics, book);
        BookUi.title(graphics, font, book, "NomNomUwU · Food & friends");
        if (book.spread()) drawStoryPage(graphics);
        else drawCompactProgress(graphics);
        if (book.spread()) {
            graphics.drawString(font, TABS[tab], listArea.x(), listArea.y(), INK, false);
            graphics.drawString(font, font.plainSubstrByWidth(chapterSummary(tab), listArea.width()),
                    listArea.x(), listArea.y() + 13, MUTED, false);
        }
        drawSearch(graphics);
        Row hovered = null;
        int first = firstRow();
        int end = endRow();
        int entryY = rowsY;
        if (tab != 2) for (int index = first; index < end; index++) {
            Row row = rows.get(index);
            int height = tab == 3 ? togetherRows.get(index).height : 26;
            boolean over = mouseX >= listArea.x() && mouseX < listArea.right()
                    && mouseY >= entryY && mouseY < entryY + height;
            if (tab == 3) drawTogetherEntry(graphics, listArea.x(), entryY, listArea.width(), togetherRows.get(index), over);
            else drawEntry(graphics, font, listArea.x(), entryY, listArea.width(), row, over);
            if (over) hovered = row;
            entryY += height;
        }
        if (rows.isEmpty()) drawEmpty(graphics);
        String label = (page + 1) + " / " + pages();
        if (!book.spread()) {
            String detail = tab == 2 ? UiJson.number(snapshot, "lockedRecipes", 0) + " hidden"
                    : (query.isBlank() ? rows.size() + (tab == 1 ? " hints" : " entries") : rows.size() + " matches");
            label += " · " + detail;
        }
        graphics.drawString(font, font.plainSubstrByWidth(label, listArea.width() - 54),
                listArea.x() + 28, pagerY + 5, MUTED, false);
        JsonObject player = UiJson.object(snapshot, "player");
        allowButton.setMessage(Component.literal("Accept food: " + (UiJson.flag(player, "allowFeeding", true) ? "ON" : "OFF")));
        hungerButton.setMessage(Component.literal("Hunger bars: " + (NomClient.showHunger() ? "shown" : "hidden")));
        motionButton.setMessage(motionLabel());
        turn.render(graphics, book);
        super.render(graphics, mouseX, mouseY, partialTick);
        // Together already displays and narrates every wrapped line. A duplicate
        // single-line tooltip would obscure that text and overflow narrow windows.
        if (hovered != null && tab != 3)
            graphics.renderTooltip(font, Component.literal(hovered.title + " — " + hovered.subtitle), mouseX, mouseY);
    }

    private void drawCompactProgress(GuiGraphics graphics) {
        BookUi.Rect content = book.content();
        JsonObject player = UiJson.object(snapshot, "player");
        int tried = UiJson.number(player, "triedCount", 0);
        int total = UiJson.number(player, "eligibleCount", 0);
        int progress = UiJson.number(player, "progressCount", tried);
        int goal = UiJson.number(player, "nextMilestone", 0);
        String hearts = UiJson.compact(UiJson.decimal(player, "earnedHearts", 0));
        String nextText = goal > 0 ? "Next " + progress + "/" + goal : "All goals earned";
        int nextWidth = font.width(nextText);
        String summary = tried + "/" + total + " tasted · +" + hearts + " hearts";
        graphics.drawString(font, font.plainSubstrByWidth(summary, Math.max(40, content.width() - nextWidth - 8)),
                content.x(), content.y(), INK, false);
        graphics.drawString(font, nextText, content.right() - nextWidth, content.y(), MUTED, false);
        drawProgress(graphics, content.x(), content.y() + 12, content.width(), progress, goal);
    }

    private void drawStoryPage(GuiGraphics graphics) {
        BookUi.Rect left = book.leftPage();
        graphics.drawString(font, "A little food story", left.x(), left.y(), INK, false);
        BookUi.rule(graphics, left.x(), left.y() + 12, left.width());
        int scale = Math.min(3, Math.max(1, (left.height() - 138) / 32));
        int artX = left.x() + Math.max(0, (left.width() - (32 * scale + 58)) / 2);
        int artY = left.y() + 20;
        BookUi.art(graphics, BookUi.Art.POT, artX, artY, scale);
        BookUi.art(graphics, BookUi.Art.BREAD, artX + 32 * scale + 10, artY + 17, 1);
        BookUi.art(graphics, BookUi.Art.BERRIES, artX + 32 * scale + 23, artY - 3, 1);
        int statsY = artY + Math.max(32 * scale, 49) + 11;
        JsonObject player = UiJson.object(snapshot, "player");
        int tried = UiJson.number(player, "triedCount", 0);
        int total = UiJson.number(player, "eligibleCount", 0);
        int progress = UiJson.number(player, "progressCount", tried);
        int goal = UiJson.number(player, "nextMilestone", 0);
        graphics.drawString(font, font.plainSubstrByWidth(tried + " / " + total + " foods tasted", left.width()), left.x(), statsY, INK, false);
        graphics.drawString(font, font.plainSubstrByWidth("+" + UiJson.compact(UiJson.decimal(player, "earnedHearts", 0)) + " permanent bonus hearts", left.width()),
                left.x(), statsY + 12, INK, false);
        String nextText = goal > 0 ? "Next heart: " + progress + " / " + goal : "Every milestone earned!";
        graphics.drawString(font, font.plainSubstrByWidth(nextText, left.width()), left.x(), statsY + 24, MUTED, false);
        drawProgress(graphics, left.x(), statsY + 37, left.width(), progress, goal);
        if (left.bottom() - 50 - (statsY + 51) >= 45) {
            graphics.drawWordWrap(font, Component.literal("Try something new. Feed a friend. Keep a little record of every good meal."),
                    left.x(), statsY + 51, left.width(), MUTED);
            BookUi.art(graphics, BookUi.Art.MOON, left.right() - 34, left.bottom() - 83, 1);
        }
    }

    private static void drawProgress(GuiGraphics graphics, int x, int y, int width, int progress, int goal) {
        graphics.fill(x, y, x + width, y + 3, 0xFFDAC9B4);
        double ratio = goal > 0 ? Math.min(1, Math.max(0, (double) progress / goal)) : 1;
        graphics.fill(x, y, x + (int) Math.round(width * ratio), y + 3, 0xFFA46B91);
    }

    private void drawSearch(GuiGraphics graphics) {
        graphics.fill(searchArea.x(), searchArea.y(), searchArea.right(), searchArea.bottom(), 0xFFB39B8B);
        graphics.fill(searchArea.x() + 1, searchArea.y() + 1, searchArea.right() - 1, searchArea.bottom() - 1, 0xFFFFF7E8);
        if (search.isFocused()) graphics.renderOutline(searchArea.x() - 1, searchArea.y() - 1,
                searchArea.width() + 2, searchArea.height() + 2, INK);
    }

    private void drawEmpty(GuiGraphics graphics) {
        String empty = switch (tab) {
            case 0 -> "Taste a new food to begin your journal.";
            case 1 -> "No undiscovered foods match this search.";
            case 2 -> "Taste a recipe's result to reveal its cookbook entry.";
            default -> "No matching achievements.";
        };
        int textWidth = Math.max(40, listArea.width() - 12);
        int y = rowsY + 4;
        for (var line : font.split(Component.literal(empty), textWidth)) {
            if (y + 9 > pagerY - 3) break;
            graphics.drawString(font, line, listArea.x() + 6, y, MUTED, false);
            y += 11;
        }
    }

    private static void drawEntry(GuiGraphics graphics, Font font, int x, int y, int width, Row row, boolean hover) {
        graphics.fill(x, y, x + width, y + 24, hover ? 0xA5ECD4CA : 0x55E5D6C1);
        graphics.fill(x + 3, y + 23, x + width - 3, y + 24, 0x77C6AD94);
        drawEntryContents(graphics, font, x, y, width, row);
    }

    private void drawTogetherEntry(GuiGraphics graphics, int x, int y, int width, TogetherRow row, boolean hover) {
        graphics.fill(x, y, x + width, y + row.height - 2, hover ? 0xA5ECD4CA : 0x55E5D6C1);
        graphics.fill(x + 3, y + row.height - 3, x + width - 3, y + row.height - 2, 0x77C6AD94);
        int lineY = y + 3;
        for (FormattedCharSequence line : row.title) {
            graphics.drawString(font, line, x + 5, lineY, INK, false);
            lineY += font.lineHeight + 2;
        }
        for (FormattedCharSequence line : row.subtitle) {
            graphics.drawString(font, line, x + 5, lineY, MUTED, false);
            lineY += font.lineHeight + 2;
        }
    }

    private static void drawEntryContents(GuiGraphics graphics, Font font, int x, int y, int width, Row row) {
        ItemStack icon = icon(row.itemId);
        int textX = x + 5;
        if (!icon.isEmpty()) {
            graphics.renderItem(icon, x + 3, y + 4);
            textX += 20;
        }
        int textWidth = x + width - 5 - textX;
        graphics.drawString(font, font.plainSubstrByWidth(row.title, textWidth), textX, y + 3, INK, false);
        graphics.drawString(font, font.plainSubstrByWidth(row.subtitle, textWidth), textX, y + 14, MUTED, false);
    }

    static ItemStack icon(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        return id != null && BuiltInRegistries.ITEM.containsKey(id) ? new ItemStack(BuiltInRegistries.ITEM.get(id)) : ItemStack.EMPTY;
    }

    @Override
    public Component getNarrationMessage() {
        MutableComponent message = Component.literal("NomNomUwU. " + TABS[tab] + ". " + chapterSummary(tab)
                + ". Page " + (page + 1) + " of " + pages() + ". ");
        int first = firstRow();
        int end = endRow();
        if (rows.isEmpty()) {
            message.append("No matching entries on this page. ");
        } else {
            message.append("Visible entries: ");
            for (int index = first; index < end; index++) {
                Row row = rows.get(index);
                message.append(row.title).append(". ").append(row.subtitle).append(". ");
            }
        }
        return message.append("Use Tab to move between controls, Enter to open a recipe, Control F to search, "
                + "and Page Up or Page Down to turn pages.");
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_F && (hasControlDown()
                || (modifiers & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SUPER)) != 0)) {
            setFocused(search);
            search.setFocused(true);
            return true;
        }
        if (!search.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_PAGE_UP) { changePage(-1); return true; }
            if (keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_PAGE_DOWN) { changePage(1); return true; }
            if (keyCode == GLFW.GLFW_KEY_HOME) { changePage(-pages()); return true; }
            if (keyCode == GLFW.GLFW_KEY_END) { changePage(pages()); return true; }
            if (keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_4) {
                selectTab(keyCode - GLFW.GLFW_KEY_1);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (book.paper().contains(mouseX, mouseY) && vertical != 0) {
            changePage(vertical < 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // The original book backdrop is drawn first; never blur the content in Screen.render.
    }

    @Override public boolean isPauseScreen() { return false; }

    private record Row(String title, String subtitle, String itemId, JsonObject recipe) {}
    private record TogetherRow(List<FormattedCharSequence> title, List<FormattedCharSequence> subtitle, int height) {}

    private static final class RecipeButton extends BookButton {
        private final Row row;

        RecipeButton(int x, int y, int width, Row row, Button.OnPress press) {
            super(x, y, width, 24, Component.literal(row.title), press);
            this.row = row;
            narration(Component.literal(row.subtitle + ". Press Enter or Space to open this revealed recipe."));
            tooltip(Component.literal(row.title + " — " + row.subtitle));
        }

        @Override
        protected void renderContents(GuiGraphics graphics, Font font) {
            drawEntryContents(graphics, font, getX(), getY(), getWidth(), row);
        }
    }
}
