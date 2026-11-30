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
import org.lwjgl.glfw.GLFW;

/** A revealed recipe keeps its server-supplied ingredients and method on a readable paper page. */
final class NomRecipeScreen extends Screen {
    private final Screen parent;
    private final JsonObject recipe;
    private final List<Line> lines = new ArrayList<>();
    private final List<String> narratedDetails = new ArrayList<>();
    private final BookUi.Turn turn = new BookUi.Turn();
    private BookUi.Frame frame;
    private BookUi.Rect readingPage;
    private int textY, visibleLines, scroll;
    private String notice = "";

    NomRecipeScreen(Screen parent, JsonObject recipe) {
        super(Component.literal(UiJson.text(recipe, "title", "Discovered recipe")));
        this.parent = parent;
        this.recipe = recipe.deepCopy();
    }

    @Override
    protected void init() {
        frame = BookUi.frame(width, height);
        readingPage = frame.spread() ? frame.rightPage() : frame.content();
        textY = readingPage.y() + (frame.spread() ? 23 : 44);
        visibleLines = Math.max(1, (readingPage.bottom() - 15 - textY) / 11);
        lines.clear();
        narratedDetails.clear();
        List<String> ingredients = strings("ingredients");
        List<String> details = strings("details");
        if (!ingredients.isEmpty()) {
            addLines("Ingredients", true);
            for (String ingredient : ingredients) addLines("• " + ingredient, false);
        }
        if (!details.isEmpty()) {
            if (!ingredients.isEmpty()) addLines("", false);
            addLines("Method & notes", true);
            for (String detail : details) addLines(detail, false);
        }
        if (ingredients.isEmpty() && details.isEmpty()) {
            addLines("A special preparation", true);
            addLines("This recipe uses a custom method. Check its mod's workstation or open the revealed entry in EMI.", false);
        }
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        BookUi.Rect content = frame.content();
        int half = (content.width() - 6) / 2;
        int buttonsY = frame.footerY() + 22;
        addRenderableWidget(BookButton.of(content.x(), buttonsY, half, 18,
                Component.literal("Back to cookbook"), button -> onClose()).tone(BookButton.Tone.PAPER)
                .narration(Component.literal("Return to the cookbook. Escape also goes back."))
                .tooltip(Component.literal("Return to the cookbook without closing your journal.")));
        boolean emiAvailable = EmiBridge.available();
        Button emi = addRenderableWidget(BookButton.of(content.x() + half + 6, buttonsY, half, 18,
                Component.literal(emiAvailable ? "View in EMI" : "EMI not installed"), button -> {
                    if (!EmiBridge.open(UiJson.text(recipe, "id", ""), UiJson.text(recipe, "resultId", ""))) {
                        notice = "EMI could not open this recipe. Its details remain here.";
                    }
                }).tone(BookButton.Tone.RIBBON)
                .narration(Component.literal("Open the revealed recipe in EMI when available. External viewers may reveal other recipes."))
                .tooltip(Component.literal(emiAvailable
                        ? "Open this recipe in EMI. External recipe viewers may reveal other recipes."
                        : "EMI is optional and is not installed. All supplied recipe details remain on this page.")));
        emi.active = emiAvailable;
    }

    private List<String> strings(String key) {
        List<String> result = new ArrayList<>();
        for (JsonElement value : UiJson.array(recipe, key)) {
            if (value.isJsonPrimitive()) result.add(value.getAsString());
        }
        return result;
    }

    private void addLines(String text, boolean heading) {
        narratedDetails.add(text);
        if (text.isBlank()) {
            lines.add(new Line(FormattedCharSequence.EMPTY, false));
        } else {
            for (FormattedCharSequence line : font.split(Component.literal(text), Math.max(20, readingPage.width() - 13))) {
                lines.add(new Line(line, heading));
            }
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        BookUi.drawBook(graphics, frame);
        BookUi.title(graphics, font, frame, "NomNomUwU · Cookbook");
        if (frame.spread()) drawRecipeIllustration(graphics);
        else drawCompactHeading(graphics);
        if (frame.spread()) {
            graphics.drawString(font, "Ingredients & method", readingPage.x(), readingPage.y() + 2, BookUi.PLUM, false);
            BookUi.rule(graphics, readingPage.x(), readingPage.y() + 16, readingPage.width());
        }
        graphics.enableScissor(readingPage.x(), textY, readingPage.right() - 7, textY + visibleLines * 11);
        for (int index = scroll; index < Math.min(lines.size(), scroll + visibleLines); index++) {
            Line line = lines.get(index);
            graphics.drawString(font, line.text(), readingPage.x() + 1,
                    textY + (index - scroll) * 11, line.heading() ? BookUi.PLUM : BookUi.INK, false);
        }
        graphics.disableScissor();
        drawScrollIndicator(graphics);
        String range = lines.isEmpty() ? "No further notes" : (scroll + 1) + "–"
                + Math.min(lines.size(), scroll + visibleLines) + " / " + lines.size() + " lines";
        graphics.drawString(font, range, readingPage.x(), readingPage.bottom() - 10, BookUi.MUTED, false);
        if (maxScroll() > 0) {
            String hint = "↑ ↓  PgUp / PgDn";
            if (font.width(range) + font.width(hint) + 10 <= readingPage.width())
                graphics.drawString(font, hint, readingPage.right() - font.width(hint), readingPage.bottom() - 10, BookUi.MUTED, false);
        }
        String footer = notice.isBlank()
                ? "EMI may reveal other recipes. Scroll or use arrow keys to read more."
                : notice;
        BookUi.Rect content = frame.content();
        graphics.enableScissor(content.x(), frame.footerY(), content.right(), frame.footerY() + 20);
        graphics.drawWordWrap(font, Component.literal(footer), content.x(), frame.footerY() + 1,
                content.width(), BookUi.PAPER);
        graphics.disableScissor();
        super.render(graphics, mouseX, mouseY, partialTick);
        turn.render(graphics, frame);
        if (mouseX >= content.x() && mouseX < content.right() && mouseY >= frame.footerY()
                && mouseY < frame.footerY() + 20) {
            graphics.renderTooltip(font, Component.literal(footer), mouseX, mouseY);
        }
    }

    private void drawCompactHeading(GuiGraphics graphics) {
        ItemStack icon = NomJournalScreen.icon(UiJson.text(recipe, "resultId", ""));
        if (!icon.isEmpty()) graphics.renderItem(icon, readingPage.x(), readingPage.y() + 2);
        BookUi.art(graphics, BookUi.Art.UTENSILS, readingPage.right() - 34, readingPage.y() + 1, 1);
        graphics.drawString(font, font.plainSubstrByWidth(title.getString(), readingPage.width() - 62),
                readingPage.x() + 23, readingPage.y() + 2, BookUi.INK, false);
        graphics.drawString(font, font.plainSubstrByWidth(UiJson.text(recipe, "kind", "Recipe"), readingPage.width() - 62),
                readingPage.x() + 23, readingPage.y() + 14, BookUi.MUTED, false);
        graphics.drawString(font, "Kitchen notes", readingPage.x(), readingPage.y() + 29, BookUi.PLUM, false);
        BookUi.rule(graphics, readingPage.x(), readingPage.y() + 39, readingPage.width());
    }

    private void drawRecipeIllustration(GuiGraphics graphics) {
        BookUi.Rect page = frame.leftPage();
        graphics.drawString(font, "A discovered recipe", page.x(), page.y() + 2, BookUi.MUTED, false);
        graphics.enableScissor(page.x(), page.y() + 17, page.right(), page.y() + 44);
        graphics.drawWordWrap(font, title, page.x(), page.y() + 17, page.width(), BookUi.INK);
        graphics.disableScissor();
        int scale = page.height() >= 185 ? 2 : 1;
        int artX = page.x() + (page.width() - 32 * scale) / 2;
        int artY = page.y() + 53;
        BookUi.art(graphics, BookUi.Art.POT, artX, artY, scale);
        if (page.width() >= 180) {
            BookUi.art(graphics, BookUi.Art.LEAF, page.x() + 3, artY + 22, 1);
            BookUi.art(graphics, BookUi.Art.UTENSILS, page.right() - 35, artY + 18, 1);
        }
        ItemStack icon = NomJournalScreen.icon(UiJson.text(recipe, "resultId", ""));
        int iconY = Math.min(page.bottom() - 49, artY + 32 * scale + 13);
        int iconX = page.x() + page.width() / 2 - 8;
        graphics.fill(iconX - 6, iconY - 5, iconX + 22, iconY + 21, BookUi.BORDER);
        graphics.fill(iconX - 5, iconY - 4, iconX + 21, iconY + 20, BookUi.PAPER);
        if (!icon.isEmpty()) graphics.renderItem(icon, iconX, iconY);
        BookUi.rule(graphics, page.x() + 12, page.bottom() - 27, page.width() - 24);
        graphics.drawString(font, font.plainSubstrByWidth(UiJson.text(recipe, "kind", "Recipe"), page.width()),
                page.x(), page.bottom() - 16, BookUi.MUTED, false);
    }

    private void drawScrollIndicator(GuiGraphics graphics) {
        if (maxScroll() <= 0) return;
        int x = readingPage.right() - 3;
        int height = visibleLines * 11;
        graphics.fill(x, textY, x + 2, textY + height, BookUi.BORDER);
        int thumb = Math.max(8, height * visibleLines / Math.max(1, lines.size()));
        int y = textY + (height - thumb) * scroll / maxScroll();
        graphics.fill(x - 1, y, x + 3, y + thumb, BookUi.PLUM);
    }

    private int maxScroll() { return Math.max(0, lines.size() - visibleLines); }

    private boolean scrollTo(int requested) {
        int next = Math.max(0, Math.min(maxScroll(), requested));
        if (next != scroll) {
            turn.start(Integer.compare(next, scroll));
            scroll = next;
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return switch (keyCode) {
            case GLFW.GLFW_KEY_UP -> scrollTo(scroll - 1);
            case GLFW.GLFW_KEY_DOWN -> scrollTo(scroll + 1);
            case GLFW.GLFW_KEY_PAGE_UP -> scrollTo(scroll - Math.max(1, visibleLines - 1));
            case GLFW.GLFW_KEY_PAGE_DOWN -> scrollTo(scroll + Math.max(1, visibleLines - 1));
            case GLFW.GLFW_KEY_HOME -> scrollTo(0);
            case GLFW.GLFW_KEY_END -> scrollTo(maxScroll());
            default -> super.keyPressed(keyCode, scanCode, modifiers);
        };
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        return scrollTo(scroll + (vertical < 0 ? 2 : vertical > 0 ? -2 : 0));
    }

    @Override
    public Component getNarrationMessage() {
        return Component.literal(title.getString() + ". " + String.join(". ", narratedDetails)
                + ". Use Up, Down, Page Up, Page Down, Home or End to read. Escape returns to the cookbook. "
                + (EmiBridge.available() ? "EMI is available; external viewers may reveal other recipes." : "EMI is not installed.")
                + (notice.isBlank() ? "" : " " + notice));
    }

    @Override public void onClose() { if (minecraft != null) minecraft.setScreen(parent); }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // BookUi owns the backdrop. Do not run the vanilla blur over our rendered paper and text.
    }

    @Override public boolean isPauseScreen() { return false; }
    private record Line(FormattedCharSequence text, boolean heading) {}
}
