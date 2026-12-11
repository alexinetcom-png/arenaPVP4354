package io.github.arenapvp.boatgp;

import java.util.regex.Pattern;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

record Livery(String code) {
    static final int WIDTH = 24;
    static final int HEIGHT = 6;
    static final int PIXELS_PER_SIDE = WIDTH * HEIGHT;
    static final String PREFIX = "BG1-";
    static final int CODE_LENGTH = PREFIX.length() + 2 * PIXELS_PER_SIDE;
    private static final Pattern CODE = Pattern.compile("BG1-[0-9A-G]{" + (PIXELS_PER_SIDE * 2) + "}");
    private static final String SYMBOLS = "0123456789ABCDEFG";
    private static final int[] COLORS = {
        0, 0x141820, 0x3E4653, 0xA9AEB9, 0xFFFFFF, 0xAA1E32, 0xF1464E,
        0xFF7424, 0xFFC52F, 0xF9EF75, 0x30794B, 0x70D35A, 0x1BCBBF,
        0x438DE8, 0x263EA7, 0x934ECF, 0xFF7EC7
    };
    private static final Key FONT = Key.key("boatgp", "livery");

    Livery {
        if (!CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("Некорректный код рисунка");
        }
    }

    boolean hasPaint(int side) {
        int start = PREFIX.length() + side * PIXELS_PER_SIDE;
        for (int index = start; index < start + PIXELS_PER_SIDE; index++) {
            if (code.charAt(index) != '0') {
                return true;
            }
        }
        return false;
    }

    Component render(int side) {
        int start = PREFIX.length() + side * PIXELS_PER_SIDE;
        var drawing = Component.text().font(FONT);
        for (int row = 0; row < HEIGHT; row++) {
            if (row > 0) {
                drawing.append(Component.newline());
            }
            int offset = start + row * WIDTH;
            int column = 0;
            while (column < WIDTH) {
                char pixel = code.charAt(offset + column);
                int runEnd = column + 1;
                while (runEnd < WIDTH && code.charAt(offset + runEnd) == pixel) {
                    runEnd++;
                }
                int count = runEnd - column;
                if (pixel == '0') {
                    drawing.append(Component.text("\uE002".repeat(count)));
                } else {
                    drawing.append(Component.text("\uE000\uE001".repeat(count),
                            TextColor.color(COLORS[SYMBOLS.indexOf(pixel)])));
                }
                column = runEnd;
            }
        }
        return drawing.build();
    }
}
