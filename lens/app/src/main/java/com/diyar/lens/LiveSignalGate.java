package com.diyar.lens;

/** Rate-limits notifications for stable changes in visible chart direction. */
final class LiveSignalGate {
    private static final long COOLDOWN_MS=5000L;
    private String lastNotifiedDirection="WAIT";
    private long lastNotifiedAt=Long.MIN_VALUE;

    synchronized boolean shouldNotify(String direction,long elapsedRealtime) {
        if(!"UP".equals(direction) && !"DOWN".equals(direction)) return false;
        if(direction.equals(lastNotifiedDirection)) return false;
        if(lastNotifiedAt!=Long.MIN_VALUE &&
                (elapsedRealtime<lastNotifiedAt || elapsedRealtime-lastNotifiedAt<COOLDOWN_MS)) return false;
        lastNotifiedDirection=direction;
        lastNotifiedAt=elapsedRealtime;
        return true;
    }
}
