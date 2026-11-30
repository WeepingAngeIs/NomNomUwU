package dev.anya.nomnomuwu.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.anya.nomnomuwu.NomNetwork;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** One operator screen for the server's food, milestone, and multiplayer settings. */
final class NomSettingsScreen extends Screen {
    private static final List<Field> FIELDS = List.of(
            new Field("firstMilestone", "First heart: foods tasted", "An easy first goal before the percentage milestones.", Kind.INTEGER, "3"),
            new Field("laterPercentages", "Later milestones: percentages", "Percent of counted foods; comma-separated values from 1 to 100.", Kind.INTEGER_LIST, "10,20,35,50,70,90"),
            new Field("explicitMilestones", "Exact thresholds (optional)", "Leave blank for automatic scaling. Otherwise use food counts.", Kind.INTEGER_LIST, ""),
            new Field("heartsPerMilestone", "Hearts per milestone", "Permanent bonus hearts awarded when a new goal is reached.", Kind.DECIMAL, "1"),
            new Field("minNutrition", "Minimum nutrition to count", "Only foods at or above this hunger value count for variety.", Kind.INTEGER, "1"),
            new Field("excludedIds", "Excluded food IDs", "Comma-separated IDs, for example minecraft:rotten_flesh.", Kind.TEXT_LIST, ""),
            new Field("excludedNamespaces", "Excluded mod namespaces", "Comma-separated namespaces; applies to all their foods.", Kind.TEXT_LIST, ""),
            new Field("showUndiscoveredNames", "Names of untried foods", "OFF shows category hints; ON lists names in Discover.", Kind.BOOLEAN, "false"),
            new Field("feedingEnabled", "Player feeding", "Ordinary right-click feeds a nearby player who accepts food.", Kind.BOOLEAN, "true"),
            new Field("sharingEnabled", "Shared meals", "Sneak + right-click splits one meal between two players.", Kind.BOOLEAN, "true"),
            new Field("defaultAllowFeeding", "New players accept food", "Sets only the default. Existing personal choices are preserved.", Kind.BOOLEAN, "true"),
            new Field("feedRange", "Feeding range: blocks", "Server maximum distance for both feeding and sharing.", Kind.DECIMAL, "3"),
            new Field("cooldownTicks", "Interaction cooldown: ticks", "20 ticks is one second. Prevents repeated food interactions.", Kind.INTEGER, "20"),
            new Field("hungerBars", "Nearby hunger bars", "Allow small hunger bars above visible nearby players.", Kind.BOOLEAN, "true"),
            new Field("hungerRange", "Hunger bar range: blocks", "Maximum visibility range. Players can hide bars locally.", Kind.DECIMAL, "8"),
            new Field("hungerVisibility", "Hunger bar visibility", "Targeted shows only the player under your crosshair.", Kind.VISIBILITY, "targeted")
    );

    private final JsonObject values;
    private final Map<String, EditBox> inputs = new LinkedHashMap<>();
    private final Map<String, String> drafts = new LinkedHashMap<>();
    private final Map<AbstractWidget, Field> fieldWidgets = new LinkedHashMap<>();
    private final boolean canConfigure;
    private final BookUi.Turn turn = new BookUi.Turn();
    private BookUi.Frame frame;
    private BookUi.Rect formPage;
    private BookButton saveButton;
    private int page, rows, fieldsY;
    private String notice = "Only operators can save server settings.";
    private boolean saving, noticeImportant;

    NomSettingsScreen(JsonObject snapshot) {
        super(Component.literal("NomNomUwU — Server settings"));
        values = UiJson.object(snapshot, "settings").deepCopy();
        canConfigure = UiJson.flag(snapshot, "canConfigure", false);
        String message = UiJson.text(snapshot, "message", "");
        if (!message.isBlank()) {
            notice = message;
            noticeImportant = true;
        }
        for (Field field : FIELDS) {
            if (!values.has(field.key)) putParsed(field, field.fallback);
        }
        values.addProperty("safeSpecialFoodsOnly", true);
    }

    void serverNotice(String message) {
        if (!message.isBlank()) {
            notice = message;
            saving = false;
            noticeImportant = true;
            updateSaveHelp();
        }
    }

    @Override
    protected void init() {
        stashDrafts();
        captureInputs(false);
        frame = BookUi.frame(width, height);
        formPage = frame.spread() ? frame.rightPage() : frame.content();
        fieldsY = formPage.y() + 19;
        rows = Math.max(1, (formPage.height() - (frame.spread() ? 25 : 64)) / 35);
        page = Math.max(0, Math.min(page, pages() - 1));
        buildWidgets();
    }

    private void buildWidgets() {
        Field previousField = fieldWidgets.get(getFocused());
        String previousButton = getFocused() instanceof Button button ? button.getMessage().getString() : "";
        clearWidgets();
        setFocused(null);
        inputs.clear();
        fieldWidgets.clear();
        int begin = page * rows;
        int end = Math.min(FIELDS.size(), begin + rows);
        for (int index = begin; index < end; index++) {
            Field field = FIELDS.get(index);
            int y = fieldsY + (index - begin) * 35;
            AbstractWidget widget;
            if (field.kind == Kind.BOOLEAN) {
                BookButton toggle = BookButton.of(formPage.x() + 1, y + 12, formPage.width() - 2, 18,
                        booleanLabel(field), button -> {
                            values.addProperty(field.key, !UiJson.flag(values, field.key, Boolean.parseBoolean(field.fallback)));
                            button.setMessage(booleanLabel(field));
                            noticeImportant = false;
                        }).tone(BookButton.Tone.RIBBON)
                        .narration(Component.literal(field.label + ". " + field.help))
                        .tooltip(Component.literal(field.label + ". " + field.help));
                toggle.active = canConfigure;
                widget = addRenderableWidget(toggle);
            } else if (field.kind == Kind.VISIBILITY) {
                BookButton visibility = BookButton.of(formPage.x() + 1, y + 12, formPage.width() - 2, 18,
                        Component.literal(displayValue(field)), button -> {
                            String next = switch (UiJson.text(values, field.key, "targeted")) {
                                case "targeted" -> "nearby";
                                case "nearby" -> "off";
                                default -> "targeted";
                            };
                            values.addProperty(field.key, next);
                            button.setMessage(Component.literal(next));
                            noticeImportant = false;
                        }).tone(BookButton.Tone.RIBBON)
                        .narration(Component.literal(field.label + ". " + field.help + " Values cycle through targeted, nearby and off."))
                        .tooltip(Component.literal(field.label + ". " + field.help + " Nearby shows all eligible visible players; off hides the bars."));
                visibility.active = canConfigure;
                widget = addRenderableWidget(visibility);
            } else {
                EditBox input = new EditBox(font, formPage.x() + 5, y + 17, formPage.width() - 10, 12,
                        Component.literal(field.label + ". " + field.help));
                input.setMaxLength(4096);
                input.setValue(drafts.getOrDefault(field.key, displayValue(field)));
                input.setEditable(canConfigure);
                input.setBordered(false);
                input.setTextColor(BookUi.INK);
                input.setTextColorUneditable(BookUi.MUTED);
                input.setTooltip(Tooltip.create(Component.literal(field.label + ". " + field.help)));
                input.setResponder(raw -> {
                    drafts.put(field.key, raw);
                    noticeImportant = false;
                });
                inputs.put(field.key, input);
                widget = addRenderableWidget(input);
            }
            fieldWidgets.put(widget, field);
        }
        BookUi.Rect content = frame.content();
        int navY = frame.footerY();
        BookButton previous = addRenderableWidget(BookButton.of(content.x(), navY, 90, 18,
                Component.literal("Previous page"), button -> changePage(-1)).tone(BookButton.Tone.PAPER)
                .narration(Component.literal("Previous settings page. Page Up also turns back."))
                .tooltip(Component.literal("Previous page. Current text must be valid before the page can turn.")));
        previous.active = page > 0;
        BookButton next = addRenderableWidget(BookButton.of(content.right() - 80, navY, 80, 18,
                Component.literal("Next page"), button -> changePage(1)).tone(BookButton.Tone.RIBBON)
                .narration(Component.literal("Next settings page. Page Down also turns forward."))
                .tooltip(Component.literal("Next page. Current text must be valid before the page can turn.")));
        next.active = page + 1 < pages();
        int half = (content.width() - 6) / 2;
        addRenderableWidget(BookButton.of(content.x(), navY + 22, half, 18,
                Component.literal("Back to journal"), button -> onClose()).tone(BookButton.Tone.PAPER)
                .narration(Component.literal("Return to the journal without saving unsaved edits. Escape also goes back."))
                .tooltip(Component.literal("Return to the journal. Unsaved changes are not sent to the server.")));
        saveButton = addRenderableWidget(BookButton.of(content.x() + half + 6, navY + 22, half, 18,
                Component.literal("Save settings"), button -> save()).tone(BookButton.Tone.PLUM)
                .narration(Component.literal("Operators only. Submit all settings together for server validation.")));
        saveButton.active = canConfigure && !saving;
        updateSaveHelp();
        // Keep keyboard navigation on the newly created control, never a removed page's widget.
        if (previousButton.equals("Next page")) setFocused(next.active ? next : previous);
        else if (previousButton.equals("Previous page")) setFocused(previous.active ? previous : next);
        else if (previousField != null) {
            AbstractWidget restored = fieldWidgets.entrySet().stream()
                    .filter(entry -> entry.getValue().key.equals(previousField.key))
                    .map(Map.Entry::getKey).findFirst().orElse(null);
            if (restored == null && !fieldWidgets.isEmpty()) restored = fieldWidgets.keySet().iterator().next();
            if (restored != null) setFocused(restored);
        }
    }

    private void updateSaveHelp() {
        if (saveButton == null) return;
        saveButton.active = canConfigure && !saving;
        saveButton.tooltip(Component.literal("The server validates every setting together before applying any change. " + notice));
    }

    private void stashDrafts() {
        inputs.forEach((key, input) -> drafts.put(key, input.getValue()));
    }

    private Component booleanLabel(Field field) {
        return Component.literal(UiJson.flag(values, field.key, Boolean.parseBoolean(field.fallback)) ? "ON" : "OFF");
    }

    private String displayValue(Field field) {
        JsonElement value = values.get(field.key);
        if (value == null) return field.fallback;
        if (value.isJsonArray()) {
            StringBuilder text = new StringBuilder();
            for (JsonElement item : value.getAsJsonArray()) {
                if (!text.isEmpty()) text.append(", ");
                text.append(item.getAsString());
            }
            return text.toString();
        }
        return value.getAsString();
    }

    private boolean captureInputs(boolean reportErrors) {
        JsonObject before = values.deepCopy();
        try {
            for (Field field : FIELDS) {
                EditBox input = inputs.get(field.key);
                if (input != null) putParsed(field, input.getValue());
            }
            return true;
        } catch (RuntimeException exception) {
            List.copyOf(values.keySet()).forEach(values::remove);
            before.entrySet().forEach(entry -> values.add(entry.getKey(), entry.getValue()));
            if (reportErrors) {
                notice = "Check the numbers on this page; lists use commas.";
                noticeImportant = true;
                updateSaveHelp();
            }
            return false;
        }
    }

    private void putParsed(Field field, String raw) {
        String text = raw.trim();
        switch (field.kind) {
            case INTEGER -> values.addProperty(field.key, Integer.parseInt(text));
            case DECIMAL -> {
                double number = Double.parseDouble(text);
                if (!Double.isFinite(number)) throw new IllegalArgumentException("Finite numbers only");
                values.addProperty(field.key, number);
            }
            case BOOLEAN -> values.addProperty(field.key, Boolean.parseBoolean(text));
            case VISIBILITY -> values.addProperty(field.key, text);
            case INTEGER_LIST, TEXT_LIST -> {
                JsonArray array = new JsonArray();
                if (!text.isBlank()) for (String element : text.split(",")) {
                    if (element.isBlank()) continue;
                    if (field.kind == Kind.INTEGER_LIST) array.add(Integer.parseInt(element.trim()));
                    else array.add(element.trim());
                }
                values.add(field.key, array);
            }
        }
    }

    private int pages() { return Math.max(1, (FIELDS.size() + Math.max(1, rows) - 1) / Math.max(1, rows)); }

    private void changePage(int offset) {
        if (!captureInputs(true)) return;
        stashDrafts();
        int next = Math.max(0, Math.min(pages() - 1, page + offset));
        if (next == page) return;
        turn.start(Integer.compare(next, page));
        page = next;
        buildWidgets();
    }

    private void save() {
        if (!canConfigure || saving) return;
        stashDrafts();
        if (!captureAllDrafts()) return;
        JsonObject data = new JsonObject();
        data.add("values", values.deepCopy());
        NomNetwork.sendAction("settings", data);
        notice = "Waiting for the server to validate and save…";
        saving = true;
        noticeImportant = true;
        updateSaveHelp();
    }

    /** A resize can move a draft onto another page; Save validates the entire retained draft. */
    private boolean captureAllDrafts() {
        JsonObject before = values.deepCopy();
        Field checking = null;
        try {
            for (Field field : FIELDS) {
                String raw = drafts.get(field.key);
                if (raw != null) {
                    checking = field;
                    putParsed(field, raw);
                }
            }
            return true;
        } catch (RuntimeException exception) {
            List.copyOf(values.keySet()).forEach(values::remove);
            before.entrySet().forEach(entry -> values.add(entry.getKey(), entry.getValue()));
            notice = checking == null ? "Check your setting values before saving."
                    : "Check " + checking.label + ". Numbers must be valid; lists use commas.";
            noticeImportant = true;
            if (checking != null) {
                int targetPage = FIELDS.indexOf(checking) / Math.max(1, rows);
                if (targetPage != page) turn.start(Integer.compare(targetPage, page));
                page = targetPage;
                buildWidgets();
                EditBox input = inputs.get(checking.key);
                if (input != null) setFocused(input);
            }
            updateSaveHelp();
            return false;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        BookUi.drawBook(graphics, frame);
        BookUi.title(graphics, font, frame, "NomNomUwU · Server settings");
        int begin = page * rows;
        graphics.drawString(font, canConfigure ? "The keeper's kitchen rules" : "Server rules · read only",
                formPage.x(), formPage.y() + 2, BookUi.PLUM, false);
        if (!frame.spread()) {
            graphics.pose().pushPose();
            graphics.pose().translate(formPage.right() - 18, formPage.y() - 1, 0);
            graphics.pose().scale(0.5F, 0.5F, 1);
            BookUi.art(graphics, BookUi.Art.UTENSILS, 0, 0, 1);
            graphics.pose().popPose();
        }
        BookUi.rule(graphics, formPage.x(), formPage.y() + 13, formPage.width());
        Field hovered = null;
        for (int index = begin; index < Math.min(FIELDS.size(), begin + rows); index++) {
            Field field = FIELDS.get(index);
            int y = fieldsY + (index - begin) * 35;
            graphics.drawString(font, font.plainSubstrByWidth(field.label, formPage.width()), formPage.x(), y, BookUi.INK, false);
            EditBox input = inputs.get(field.key);
            if (input != null) drawInputPaper(graphics, input, y);
            if (mouseX >= formPage.x() && mouseX < formPage.right() && mouseY >= y && mouseY < y + 32) hovered = field;
        }
        Field focused = fieldWidgets.get(getFocused());
        Field help = hovered != null ? hovered : focused;
        String explanation = noticeImportant || help == null ? notice : help.label + ". " + help.help;
        if (frame.spread()) drawGuidePage(graphics, explanation);
        else {
            int helpY = fieldsY + rows * 35 + 3;
            BookUi.rule(graphics, formPage.x(), helpY - 3, formPage.width());
            graphics.enableScissor(formPage.x(), helpY, formPage.right(), formPage.bottom());
            graphics.drawWordWrap(font, Component.literal(explanation), formPage.x(), helpY,
                    formPage.width(), BookUi.MUTED);
            graphics.disableScissor();
        }
        BookUi.Rect content = frame.content();
        String pageLabel = (page + 1) + " / " + pages();
        int middleLeft = content.x() + 94;
        int middleWidth = content.width() - 178;
        graphics.drawString(font, pageLabel, middleLeft + (middleWidth - font.width(pageLabel)) / 2,
                frame.footerY() + 5, BookUi.PAPER, false);
        super.render(graphics, mouseX, mouseY, partialTick);
        turn.render(graphics, frame);
        if (hovered != null && mouseY < fieldsY + ((FIELDS.indexOf(hovered) - begin) * 35) + 11) {
            graphics.renderTooltip(font, Component.literal(hovered.label + ". " + hovered.help), mouseX, mouseY);
        } else if (!frame.spread() && formPage.contains(mouseX, mouseY) && mouseY >= fieldsY + rows * 35 + 3) {
            graphics.renderTooltip(font, Component.literal(explanation), mouseX, mouseY);
        }
    }

    private void drawInputPaper(GuiGraphics graphics, EditBox input, int rowY) {
        int x = formPage.x() + 1;
        int y = rowY + 12;
        int right = formPage.right() - 1;
        int bottom = y + 18;
        int border = input.isFocused() ? BookUi.PLUM : BookUi.BORDER;
        graphics.fill(x, y, right, bottom, border);
        graphics.fill(x + 1, y + 1, right - 1, bottom - 1, canConfigure ? 0xFFFFF9ED : 0xFFE8DFD0);
        if (input.isFocused()) graphics.renderOutline(x - 1, y - 1, right - x + 2, bottom - y + 2, BookUi.GOLD);
    }

    private void drawGuidePage(GuiGraphics graphics, String explanation) {
        BookUi.Rect page = frame.leftPage();
        graphics.drawString(font, "A shared table", page.x(), page.y() + 2, BookUi.PLUM, false);
        graphics.drawWordWrap(font, Component.literal("Milestones, counted foods and multiplayer defaults."),
                page.x(), page.y() + 17, page.width(), BookUi.MUTED);
        int scale = page.height() >= 215 ? 2 : 1;
        int artY = page.y() + 48;
        BookUi.art(graphics, BookUi.Art.UTENSILS, page.x() + (page.width() - scale * 32) / 2, artY, scale);
        if (page.width() >= 180) {
            BookUi.art(graphics, BookUi.Art.HEART, page.x() + 4, artY + 9, 1);
            BookUi.art(graphics, BookUi.Art.LEAF, page.right() - 37, artY + 7, 1);
        }
        int helpY = Math.min(page.bottom() - 45, artY + scale * 32 + 15);
        BookUi.rule(graphics, page.x(), helpY - 6, page.width());
        graphics.enableScissor(page.x(), helpY, page.right(), page.bottom() - 15);
        graphics.drawWordWrap(font, Component.literal(explanation), page.x(), helpY, page.width(), BookUi.INK);
        graphics.disableScissor();
        graphics.drawString(font, font.plainSubstrByWidth("Personal meal choices always win.", page.width()),
                page.x(), page.bottom() - 10, BookUi.MUTED, false);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_PAGE_UP) { changePage(-1); return true; }
        if (keyCode == GLFW.GLFW_KEY_PAGE_DOWN) { changePage(1); return true; }
        if (!(getFocused() instanceof EditBox)) {
            if (keyCode == GLFW.GLFW_KEY_HOME) { changePage(-pages()); return true; }
            if (keyCode == GLFW.GLFW_KEY_END) { changePage(pages()); return true; }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (vertical != 0) changePage(vertical < 0 ? 1 : -1);
        return true;
    }

    @Override
    public Component getNarrationMessage() {
        return Component.literal("NomNomUwU server settings. Page " + (page + 1) + " of " + pages() + ". "
                + (canConfigure ? "Operator editing is available. " : "Read only; operator permission is required to save. ")
                + "Use Tab to focus a setting and hear its full help. Page Up and Page Down change pages. "
                + "All changes are validated together by the server. " + notice);
    }

    @Override
    public void onClose() {
        if (minecraft != null && minecraft.player != null && minecraft.getConnection() != null) NomClient.open("journal");
        else super.onClose();
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // BookUi owns the backdrop. Do not blur the already-rendered paper and controls.
    }

    @Override public boolean isPauseScreen() { return false; }

    private enum Kind { INTEGER, DECIMAL, INTEGER_LIST, TEXT_LIST, BOOLEAN, VISIBILITY }
    private record Field(String key, String label, String help, Kind kind, String fallback) {}
}
