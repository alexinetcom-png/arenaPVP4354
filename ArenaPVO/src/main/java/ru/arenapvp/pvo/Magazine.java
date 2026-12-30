package ru.arenapvp.pvo;

import java.util.function.IntPredicate;

// Timestamps are server ticks. State belongs to coordinates, not to an open inventory.
final class Magazine {
    private final long[] ready = new long[4];
    private long next;
    private int cursor;

    long waitFor(int i, long now) { return Math.max(0, ready[i] - now); }
    long delay(long now) { return Math.max(0, next - now); }
    int count(long now) {
        int n = 0;
        for (long r : ready) if (r <= now) n++;
        return n;
    }
    boolean idle(long now) { return count(now) == 4 && now >= next; }

    int choose(long now, IntPredicate clear) {
        if (now < next) return -1;
        for (int j=0; j<4; j++) {
            int i = (cursor+j)%4;
            if (now >= ready[i] && clear.test(i)) return i;
        }
        return -1;
    }

    void spend(int i, long now, Settings s) {
        ready[i] = now + s.recharge();
        next = now + s.launchDelay();
        cursor = (i+1)%4;
    }
}
