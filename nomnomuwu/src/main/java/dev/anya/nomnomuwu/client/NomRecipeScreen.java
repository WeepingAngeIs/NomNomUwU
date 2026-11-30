package dev.anya.nomnomuwu.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

final class NomRecipeScreen extends Screen {
    private final Screen parent;
    private final JsonObject recipe;
    private final List<FormattedCharSequence> lines = new ArrayList<>();
    private int left, top, panelWidth, panelHeight, scroll, visibleLines;
    private String notice = "";

    NomRecipeScreen(Screen parent, JsonObject recipe) {
        super(Component.literal(UiJson.text(recipe, "title", "Discovered recipe")));
        this.parent = parent;
        this.recipe = recipe.deepCopy();
    }

    @Override
    protected void init() {
        panelWidth = Math.min(520, width - 12);
        panelHeight = Math.min(340, height - 12);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        visibleLines = Math.max(1, (panelHeight - 120) / 12);
        lines.clear();
        addLines("Ingredients and method");
        for (JsonElement ingredient : UiJson.array(recipe, "ingredients")) {
            if (ingredient.isJsonPrimitive()) addLines("• " + ingredient.getAsString());
        }
        for (JsonElement detail : UiJson.array(recipe, "details")) {
            if (detail.isJsonPrimitive()) addLines(detail.getAsString());
        }
        if (lines.size() == 1) addLines("This recipe uses a custom method. Check its mod's workstation or open the revealed entry in EMI.");
        scroll = Math.max(0, Math.min(scroll, Math.max(0, lines.size() - visibleLines)));
        int half = (panelWidth - 24) / 2;
        addRenderableWidget(Button.builder(Component.literal("Back to cookbook"), button -> onClose())
                .bounds(left + 10, top + panelHeight - 28, half, 20).build());
        Button emi = addRenderableWidget(Button.builder(Component.literal(EmiBridge.available() ? "View in EMI" : "EMI not installed"), button -> {
            if (!EmiBridge.open(UiJson.text(recipe, "id", ""), UiJson.text(recipe, "resultId", ""))) {
                notice = "EMI could not open this recipe; its details remain here.";
            }
        }).bounds(left + 14 + half, top + panelHeight - 28, half, 20).build());
        emi.active = EmiBridge.available();
    }

    private void addLines(String text) {
        lines.addAll(font.split(Component.literal(text), panelWidth - 36));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xB0080B17);
        graphics.fillGradient(left, top, left + panelWidth, top + panelHeight, 0xFC272441, 0xFC131D35);
        graphics.fill(left, top, left + panelWidth, top + 2, NomJournalScreen.PINK);
        ItemStack icon = NomJournalScreen.icon(UiJson.text(recipe, "resultId", ""));
        if (!icon.isEmpty()) graphics.renderItem(icon, left + 12, top + 13);
        graphics.drawString(font, font.plainSubstrByWidth(title.getString(), panelWidth - 54), left + 35, top + 13, NomJournalScreen.PINK, false);
        graphics.drawString(font, font.plainSubstrByWidth(UiJson.text(recipe, "kind", "Recipe"), panelWidth - 54), left + 35, top + 27, NomJournalScreen.MUTED, false);
        graphics.fill(left + 10, top + 43, left + panelWidth - 10, top + 44, 0xFF514669);
        for (int index = scroll; index < Math.min(lines.size(), scroll + visibleLines); index++) {
            graphics.drawString(font, lines.get(index), left + 18, top + 52 + (index - scroll) * 12, NomJournalScreen.INK, false);
        }
        String footer = notice.isBlank() ? "External recipe viewers may reveal other recipes. Scroll to read more." : notice;
        graphics.drawWordWrap(font, Component.literal(footer), left + 12, top + panelHeight - 61, panelWidth - 24, NomJournalScreen.MUTED);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        scroll = Math.max(0, Math.min(Math.max(0, lines.size() - visibleLines), scroll + (vertical < 0 ? 2 : vertical > 0 ? -2 : 0)));
        return true;
    }

    @Override public void onClose() { if (minecraft != null) minecraft.setScreen(parent); }
    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // This screen draws its own dim backdrop before its content. Screen.render calls
        // renderBackground again before widgets; the vanilla blur would blur our text.
    }

    @Override public boolean isPauseScreen() { return false; }
}
