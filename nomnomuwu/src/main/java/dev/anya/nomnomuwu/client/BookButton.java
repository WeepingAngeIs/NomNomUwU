package dev.anya.nomnomuwu.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Readable, keyboard-native stationery buttons with a visible focus ring. */
public class BookButton extends Button {
    public enum Tone { PAPER, RIBBON, PLUM }
    private Tone tone = Tone.PAPER;
    private boolean selected;
    private Component extraNarration = Component.empty();

    public BookButton(int x, int y, int width, int height, Component message, OnPress press) {
        super(x, y, width, height, message, press, DEFAULT_NARRATION);
    }

    public static BookButton of(int x, int y, int width, int height, Component message, OnPress press) {
        return new BookButton(x, y, width, height, message, press);
    }

    public BookButton tone(Tone tone) { this.tone = tone; return this; }
    public BookButton selected(boolean selected) { this.selected = selected; return this; }
    public BookButton narration(Component context) { extraNarration = context; return this; }
    public BookButton tooltip(Component tooltip) { setTooltip(Tooltip.create(tooltip)); return this; }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int x = getX(), y = getY(), right = x + getWidth(), bottom = y + getHeight();
        int edge = !active ? 0xFFB6A597 : BookUi.INK;
        int fill = switch (tone) {
            case PAPER -> 0xFFF8ECD8;
            case RIBBON -> 0xFFE9B6CD;
            case PLUM -> 0xFF6A4965;
        };
        if (selected) fill = 0xFFDFA6C1;
        if (!active) fill = 0xFFDDCFC0;
        else if (isHoveredOrFocused()) fill = tone == Tone.PLUM ? 0xFF805D7A : 0xFFF2D4DC;
        graphics.fill(x + 1, y + 2, right + 1, bottom + 1, 0x443C283B);
        graphics.fill(x + 1, y, right - 1, bottom, edge);
        graphics.fill(x, y + 1, right, bottom - 1, edge);
        graphics.fill(x + 1, y + 1, right - 1, bottom - 1, fill);
        graphics.fill(x + 2, y + 1, right - 2, y + 2, tone == Tone.PLUM ? 0xFF99758E : 0xFFFFF5E4);
        if (selected) graphics.fill(x + 3, bottom - 3, right - 3, bottom - 2, 0xFF925875);
        if (isFocused()) {
            graphics.renderOutline(x - 1, y - 1, getWidth() + 2, getHeight() + 2, BookUi.INK);
            graphics.renderOutline(x + 2, y + 2, Math.max(1, getWidth() - 4), Math.max(1, getHeight() - 4), BookUi.GOLD);
        }
        renderContents(graphics, Minecraft.getInstance().font);
    }

    protected int foregroundColor() {
        return !active ? 0xFF8C7E75 : tone == Tone.PLUM && !selected ? BookUi.PAPER : BookUi.INK;
    }

    protected void renderContents(GuiGraphics graphics, Font font) {
        String label = font.plainSubstrByWidth(getMessage().getString(), Math.max(1, getWidth() - 8));
        graphics.drawString(font, label, getX() + (getWidth() - font.width(label)) / 2,
                getY() + (getHeight() - 8) / 2, foregroundColor(), false);
    }

    @Override
    public MutableComponent createNarrationMessage() {
        MutableComponent message = super.createNarrationMessage();
        if (selected) message.append(". Selected");
        if (!extraNarration.getString().isBlank()) message.append(". ").append(extraNarration);
        return message;
    }
}
