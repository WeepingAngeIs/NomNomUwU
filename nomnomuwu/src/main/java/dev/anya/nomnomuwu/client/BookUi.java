package dev.anya.nomnomuwu.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Original, code-drawn stationery and food illustrations shared by the client book screens. */
public final class BookUi {
    public static final int INK = 0xFF493747;
    public static final int MUTED = 0xFF796371;
    public static final int PAPER = 0xFFF7EDD9;
    public static final int PLUM = 0xFF573B52;
    public static final int PINK = 0xFFE9B6CD;
    public static final int SAGE = 0xFFB8C5A1;
    public static final int BORDER = 0xFFAA8D82;
    public static final int GOLD = 0xFFDABF85;
    private static final int EDGE = 0xFFCFB996;

    private BookUi() {}

    public static Frame frame(int screenWidth, int screenHeight) {
        // Leave real world on both sides. Compact windows retain full-size text
        // and a 272-pixel reading surface instead of scaling the font down.
        int width = Math.max(240, Math.min(screenWidth - 32,
                Math.max(272, Math.min(640, screenWidth * 4 / 5))));
        int height = Math.max(200, Math.min(420, screenHeight - 16));
        return new Frame((screenWidth - width) / 2, (screenHeight - height) / 2,
                width, height, width >= 384 && height >= 264);
    }

    public record Rect(int x, int y, int width, int height) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }
        public boolean contains(double px, double py) {
            return px >= x && px < right() && py >= y && py < bottom();
        }
    }

    public record Frame(int x, int y, int width, int height, boolean spread) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }
        public int footerY() { return bottom() - 44; }
        public Rect paper() { return new Rect(x + 10, y + 28, width - 20, height - 74); }
        public Rect content() { return new Rect(x + 18, y + 34, width - 36, height - 86); }
        public Rect leftPage() {
            return spread ? new Rect(x + 20, y + 36, width / 2 - 32, height - 90) : content();
        }
        public Rect rightPage() {
            return spread ? new Rect(x + width / 2 + 12, y + 36, width / 2 - 32, height - 90) : content();
        }
    }

    public static void drawBook(GuiGraphics graphics, Frame frame) {
        int x = frame.x, y = frame.y, right = frame.right(), bottom = frame.bottom();
        // Opaque paper and a local shadow only; never tint or blur the world.
        graphics.fill(x + 4, y + 5, right + 4, bottom + 5, 0x6608060D);
        graphics.fill(x + 2, y, right - 2, bottom, 0xFF352637);
        graphics.fill(x, y + 2, right, bottom - 2, 0xFF352637);
        graphics.fill(x + 3, y + 3, right - 3, bottom - 3, PLUM);
        graphics.fill(x + 7, y + 7, right - 7, y + 25, 0xFF463247);
        graphics.fill(x + 7, bottom - 46, right - 7, bottom - 7, 0xFF65465E);
        for (int sx = x + 9; sx < right - 9; sx += 6) {
            graphics.fill(sx, y + 4, sx + 2, y + 5, GOLD);
            graphics.fill(sx, bottom - 5, sx + 2, bottom - 4, GOLD);
        }
        for (int sy = y + 10; sy < bottom - 9; sy += 6) {
            graphics.fill(x + 4, sy, x + 5, sy + 2, GOLD);
            graphics.fill(right - 5, sy, right - 4, sy + 2, GOLD);
        }

        Rect page = frame.paper();
        graphics.fill(page.x + 1, page.y + 2, page.right() + 1, page.bottom() + 3, 0xFFAA8D72);
        graphics.fill(page.x, page.y + 1, page.right(), page.bottom() + 2, EDGE);
        graphics.fill(page.x + 1, page.bottom(), page.right() - 1, page.bottom() + 1, 0xFFF0DDBD);
        graphics.fillGradient(page.x, page.y, page.right(), page.bottom(), 0xFFFBF1DF, 0xFFF2E4CC);
        // Very faint fixed paper fibres; they never animate or obscure the normal-size font.
        for (int py = page.y + 5; py < page.bottom() - 5; py += 13) {
            for (int px = page.x + 6; px < page.right() - 6; px += 17) {
                int offset = ((px + py) / 3) % 4;
                graphics.fill(px, py + offset, px + 2, py + offset + 1, 0x07AA8D72);
            }
        }
        if (frame.spread) {
            int middle = x + frame.width / 2;
            graphics.fill(middle - 6, page.y, middle - 3, page.bottom(), 0xFFE9D7B9);
            graphics.fill(middle - 3, page.y, middle - 1, page.bottom(), 0xFFC5AA86);
            graphics.fill(middle - 1, page.y, middle + 1, page.bottom(), 0xFFAE8E70);
            graphics.fill(middle + 1, page.y, middle + 3, page.bottom(), 0xFFD5BB98);
            graphics.fill(middle + 3, page.y, middle + 6, page.bottom(), 0xFFF7E9CF);
        } else {
            graphics.fill(page.x, page.y, page.x + 2, page.bottom(), 0xFFD9C09D);
            graphics.fill(page.x + 2, page.y, page.x + 4, page.bottom(), 0xFFEAD5B5);
        }
        corner(graphics, page.x + 3, page.y + 3, 1, 1);
        corner(graphics, page.right() - 4, page.y + 3, -1, 1);
        corner(graphics, page.x + 3, page.bottom() - 4, 1, -1);
        corner(graphics, page.right() - 4, page.bottom() - 4, -1, -1);
        // An original little ribbon sewn into the top edge, clear of the page content.
        int ribbon = page.right() - 21;
        graphics.fill(ribbon, page.y - 4, ribbon + 9, page.y + 4, 0xFFB97C9D);
        graphics.fill(ribbon + 1, page.y - 4, ribbon + 8, page.y + 3, PINK);
        graphics.fill(ribbon + 3, page.y + 2, ribbon + 6, page.y + 4, PAPER);
    }

    private static void corner(GuiGraphics graphics, int x, int y, int dx, int dy) {
        for (int i = 0; i < 6; i++) {
            pixel(graphics, x + i * dx, y, BORDER);
            pixel(graphics, x, y + i * dy, BORDER);
        }
        pixel(graphics, x + 3 * dx, y + 3 * dy, 0xFFD0AE83);
    }

    private static void pixel(GuiGraphics graphics, int x, int y, int color) {
        graphics.fill(x, y, x + 1, y + 1, color);
    }

    public static void title(GuiGraphics graphics, Font font, Frame frame, String title) {
        String text = font.plainSubstrByWidth(title, frame.width - 44);
        graphics.drawString(font, text, frame.x + (frame.width - font.width(text)) / 2,
                frame.y + 12, PAPER, false);
    }

    public static void rule(GuiGraphics graphics, int x, int y, int width) {
        if (width <= 0) return;
        graphics.fill(x, y, x + width, y + 1, 0xFFD8C3A7);
        graphics.fill(x, y - 1, x + 2, y + 2, 0xFFBA998B);
        graphics.fill(x + width - 2, y - 1, x + width, y + 2, 0xFFBA998B);
    }

    public enum Art { POT, BREAD, BERRIES, UTENSILS, MOON, HEART, LEAF }

    /** Draws a newly authored 16x16 pixel motif at 32x32 logical pixels for scale 1. */
    public static void art(GuiGraphics graphics, Art art, int x, int y, int scale) {
        int unit = Math.max(1, scale) * 2;
        String[] sprite = switch (art) {
            case POT -> new String[]{
                "                ", "    s     s     ", "   s     s      ", "    s     s     ",
                "       oo       ", "    oooPPooo    ", "   oPPPPPPPPo   ", "  ooHHHHHHHHoo  ",
                " ooPPPPPPPPPPoo ", "oPoPppppppppPoPo", "oPoPpLLLLpppPoPo", " ooPpLLLLpppPoo ",
                "   oPppppppPo   ", "   oPPPPPPPPo   ", "    oooooooo    ", "     oo  oo     "};
            case BREAD -> new String[]{
                "                ", "                ", "       ooo      ", "    oooGGGoo    ",
                "   oGGLGGGGGo   ", "  oGGLGGGLGGGo  ", " oGGLGGGLGGGGGo ", " oGGGGGLGGGLGGo ",
                " oGGGGGGGGLGGGo ", " oGGGGGGGLGGGGo ", " ooGGGGGGGGGGoo ", " oDooooooooooDo ",
                "  oDDDDDDDDDDo  ", "   oooooooooo   ", "                ", "                "};
            case BERRIES -> new String[]{
                "                ", "        o       ", "   ooooovo      ", "    vvvvovooo   ",
                "     vvovvvv    ", "   ooooovvv     ", "  oRRRRooo      ", " oRLlRRRoRRo    ",
                " oRRRRRRoLrRo   ", "  oRRRRoRRRRo   ", "   ooooRRRRo    ", "     oRRRRo     ",
                "      oooo      ", "                ", "                ", "                "};
            case UTENSILS -> new String[]{
                "                ", "   o o o  ooo   ", "   o o o oLLLo  ", "   ooooo oLLLo  ",
                "    ooo  oLLLo  ", "     o    ooo   ", "     o     o    ", "     o     o    ",
                "     o     o    ", "    oPo   oPo   ", "    oPo   oPo   ", "    oPo   oPo   ",
                "    oPo   oPo   ", "    oPo   oPo   ", "     o     o    ", "                "};
            case MOON -> new String[]{
                "                ", "       oooo     ", "     ooPPo      ", "    oPPPo       ",
                "   oPPPo        ", "  oPPPo         ", "  oPPPo    g    ", "  oPPPo   ggg   ",
                "  oPPPo    g    ", "   oPPPo        ", "   oPPPoo       ", "    oPPPPooo    ",
                "     ooPPPPPo   ", "       ooooo    ", "                ", "                "};
            case HEART -> new String[]{
                "                ", "                ", "   oooo oooo    ", "  oPPPPoPPPPo   ",
                " oPLLPPPPPPPPo  ", " oPLPPPPPPPPPo  ", " oPPPPPPPPPPPo  ", " oPPPPPPPPPPPo  ",
                "  oPPPPPPPPPo   ", "   oPPPPPPPo    ", "    oPPPPPo     ", "     oPPPo      ",
                "      oPo       ", "       o        ", "                ", "                "};
            case LEAF -> new String[]{
                "                ", "          ooo   ", "        oovvo   ", "      oovvvvo   ",
                "     ovvLvvvo   ", "    ovvLvvvvo   ", "   ovvLvvvvo    ", "   ovLvvvvo     ",
                "   ooLvvoo      ", "    oooo        ", "     o          ", "    o           ",
                "   o            ", "                ", "                ", "                "};
        };
        for (int row = 0; row < sprite.length; row++) {
            String line = sprite[row];
            for (int column = 0; column < line.length();) {
                char symbol = line.charAt(column);
                int end = column + 1;
                while (end < line.length() && line.charAt(end) == symbol) end++;
                int color = switch (symbol) {
                    case 'o' -> INK;
                    case 'P' -> 0xFFE5A7C2;
                    case 'p' -> 0xFFC882A6;
                    case 'H', 'L', 'l' -> 0xFFFFF2DC;
                    case 'G' -> 0xFFDCA56E;
                    case 'D' -> 0xFFAD7958;
                    case 'R' -> 0xFFBD668E;
                    case 'r' -> 0xFFD88CAA;
                    case 'v' -> 0xFF8AA284;
                    case 's' -> 0xFFB1A1B1;
                    case 'g' -> GOLD;
                    default -> 0;
                };
                if (color != 0) graphics.fill(x + column * unit, y + row * unit,
                        x + end * unit, y + (row + 1) * unit, color);
                column = end;
            }
        }
    }

    /** A brief decorative page-corner curl; clickable rectangles never move. */
    public static final class Turn {
        private static final long DURATION_NANOS = 180_000_000L;
        private long started;
        private int direction = 1;

        public void start(int direction) {
            this.direction = direction < 0 ? -1 : 1;
            started = NomClient.reducedMotion() ? 0 : System.nanoTime();
        }

        public boolean active() {
            if (NomClient.reducedMotion()) {
                started = 0;
                return false;
            }
            return started != 0 && System.nanoTime() - started < DURATION_NANOS;
        }

        public float progress() {
            if (!active()) return 1;
            return Math.max(0, Math.min(1, (float) (System.nanoTime() - started) / DURATION_NANOS));
        }

        public void render(GuiGraphics graphics, Frame frame) {
            if (!active()) return;
            Rect paper = frame.paper();
            int curl = 2 + (int) (Math.sin(progress() * Math.PI) * 18);
            int edge = direction > 0 ? paper.right() - 1 : paper.x();
            int bottom = paper.bottom() - 1;
            for (int line = 0; line < curl; line++) {
                int width = curl - line;
                int left = direction > 0 ? edge - width : edge;
                graphics.fill(left, bottom - line, left + width, bottom - line + 1,
                        line == 0 ? 0xFFB69B7D : 0xFFE4CDAA);
                if (width > 2) graphics.fill(left + 1, bottom - line, left + width - 1,
                        bottom - line + 1, 0xFFFFF4E2);
            }
        }
    }
}

