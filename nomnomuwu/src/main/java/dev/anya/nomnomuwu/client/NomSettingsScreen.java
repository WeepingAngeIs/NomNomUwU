package dev.anya.nomnomuwu.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.anya.nomnomuwu.NomNetwork;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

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
    private final boolean canConfigure;
    private int page;
    private int left, top, panelWidth, panelHeight, rows;
    private String notice = "Only operators can save server settings.";
    private boolean saving;

    NomSettingsScreen(JsonObject snapshot) {
        super(Component.literal("NomNomUwU — Server settings"));
        values = UiJson.object(snapshot, "settings").deepCopy();
        canConfigure = UiJson.flag(snapshot, "canConfigure", false);
        String message = UiJson.text(snapshot, "message", "");
        if (!message.isBlank()) notice = message;
        for (Field field : FIELDS) {
            if (!values.has(field.key)) putParsed(field, field.fallback);
        }
        values.addProperty("safeSpecialFoodsOnly", true);
    }

    void serverNotice(String message) {
        if (!message.isBlank()) {
            notice = message;
            saving = false;
        }
    }

    @Override
    protected void init() {
        captureInputs(false);
        panelWidth = Math.min(590, width - 12);
        panelHeight = Math.min(400, height - 12);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        rows = Math.max(1, (panelHeight - 118) / 43);
        page = Math.min(page, pages() - 1);
        buildWidgets();
    }

    private void buildWidgets() {
        clearWidgets();
        inputs.clear();
        int begin = page * rows;
        int end = Math.min(FIELDS.size(), begin + rows);
        for (int index = begin; index < end; index++) {
            Field field = FIELDS.get(index);
            int y = top + 58 + (index - begin) * 43;
            if (field.kind == Kind.BOOLEAN) {
                addRenderableWidget(Button.builder(booleanLabel(field), button -> {
                    values.addProperty(field.key, !UiJson.flag(values, field.key, Boolean.parseBoolean(field.fallback)));
                    button.setMessage(booleanLabel(field));
                }).bounds(left + 12, y + 12, panelWidth - 24, 18).build()).active = canConfigure;
            } else if (field.kind == Kind.VISIBILITY) {
                addRenderableWidget(Button.builder(Component.literal(displayValue(field)), button -> {
                    String next = switch (UiJson.text(values, field.key, "targeted")) {
                        case "targeted" -> "nearby";
                        case "nearby" -> "off";
                        default -> "targeted";
                    };
                    values.addProperty(field.key, next);
                    button.setMessage(Component.literal(next));
                }).bounds(left + 12, y + 12, panelWidth - 24, 18).build()).active = canConfigure;
            } else {
                EditBox input = new EditBox(font, left + 12, y + 12, panelWidth - 24, 18, Component.literal(field.label));
                input.setMaxLength(4096);
                input.setValue(displayValue(field));
                input.setEditable(canConfigure);
                inputs.put(field.key, input);
                addRenderableWidget(input);
            }
        }
        Button previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> changePage(-1))
                .bounds(left + 12, top + panelHeight - 62, 26, 18).build());
        previous.active = page > 0;
        Button next = addRenderableWidget(Button.builder(Component.literal(">"), button -> changePage(1))
                .bounds(left + panelWidth - 38, top + panelHeight - 62, 26, 18).build());
        next.active = page + 1 < pages();
        int half = (panelWidth - 28) / 2;
        addRenderableWidget(Button.builder(Component.literal("Back to journal"), button -> NomClient.open("journal"))
                .bounds(left + 12, top + panelHeight - 28, half, 20).build());
        Button save = addRenderableWidget(Button.builder(Component.literal("Save server settings"), button -> save())
                .bounds(left + 16 + half, top + panelHeight - 28, half, 20).build());
        save.active = canConfigure;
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
            if (reportErrors) notice = "Check the numbers on this page; lists use commas.";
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
        page = Math.max(0, Math.min(pages() - 1, page + offset));
        buildWidgets();
    }

    private void save() {
        if (!canConfigure || saving || !captureInputs(true)) return;
        JsonObject data = new JsonObject();
        data.add("values", values.deepCopy());
        NomNetwork.sendAction("settings", data);
        notice = "Waiting for the server to validate and save…";
        saving = true;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xB0080B17);
        graphics.fillGradient(left, top, left + panelWidth, top + panelHeight, 0xFC272441, 0xFC131D35);
        graphics.fill(left, top, left + panelWidth, top + 2, NomJournalScreen.PINK);
        graphics.drawString(font, "NomNomUwU · Server settings", left + 12, top + 11, NomJournalScreen.PINK, false);
        graphics.drawWordWrap(font, Component.literal("Milestones, counted foods, and multiplayer defaults. Personal opt-outs always win."),
                left + 12, top + 26, panelWidth - 24, NomJournalScreen.MUTED);
        int begin = page * rows;
        Field hovered = null;
        for (int index = begin; index < Math.min(FIELDS.size(), begin + rows); index++) {
            Field field = FIELDS.get(index);
            int y = top + 58 + (index - begin) * 43;
            graphics.drawString(font, font.plainSubstrByWidth(field.label, panelWidth - 24), left + 12, y, NomJournalScreen.INK, false);
            graphics.drawString(font, font.plainSubstrByWidth(field.help, panelWidth - 24), left + 12, y + 32, NomJournalScreen.MUTED, false);
            if (mouseX >= left + 12 && mouseX <= left + panelWidth - 12 && mouseY >= y && mouseY <= y + 41) hovered = field;
        }
        graphics.drawCenteredString(font, (page + 1) + " / " + pages(), width / 2, top + panelHeight - 57, NomJournalScreen.MUTED);
        graphics.drawString(font, font.plainSubstrByWidth(notice, panelWidth - 24), left + 12, top + panelHeight - 40, NomJournalScreen.MUTED, false);
        super.render(graphics, mouseX, mouseY, partialTick);
        if (hovered != null && mouseY >= top + 58 + ((FIELDS.indexOf(hovered) - begin) * 43) + 30) {
            graphics.renderTooltip(font, Component.literal(hovered.help), mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (vertical != 0) changePage(vertical < 0 ? 1 : -1);
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // This screen draws its own dim backdrop before its content. Screen.render calls
        // renderBackground again before widgets; the vanilla blur would blur our text.
    }

    @Override public boolean isPauseScreen() { return false; }

    private enum Kind { INTEGER, DECIMAL, INTEGER_LIST, TEXT_LIST, BOOLEAN, VISIBILITY }
    private record Field(String key, String label, String help, Kind kind, String fallback) {}
}
