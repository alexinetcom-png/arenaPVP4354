package ru.arenapvp.pvo;

final class Grid {
    private Grid() {}
    static int zoom(int radius, int level) { return Math.max(16, radius >> level); }
    static int slot(double x, double z, int radius) {
        if (x*x + z*z > (double)radius * radius) return -1;
        return 2 + axis(x, radius) + 9 * axis(z, radius);
    }
    private static int axis(double value, int radius) {
        return Math.clamp((int)Math.floor(2.5 + value * 2.5 / radius), 0, 4);
    }
    private static final String[] COMPASS = {"С","СВ","В","ЮВ","Ю","ЮЗ","З","СЗ"};
    static String direction(double x, double z) {
        if (x*x + z*z < 1) return "Центр";
        return COMPASS[Math.floorMod((int)Math.round(Math.atan2(x, -z) * 4 / Math.PI), 8)];
    }
}
