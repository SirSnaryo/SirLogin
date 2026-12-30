package xyz.sirsnaryo.sirlogin.security;

import xyz.sirsnaryo.sirlogin.config.Settings;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Guard {
    private static final class Record {
        int failures;
        long lastFailure;
        final Deque<Long> joins = new ArrayDeque<>();
    }

    private final Settings settings;
    private final Deque<Long> allJoins = new ArrayDeque<>();
    private final Map<String, Record> records = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Record> eldest) {
            return size() > 10_000;
        }
    };

    public Guard(Settings settings) {
        this.settings = settings;
    }

    public synchronized boolean lockedOut(String ip) {
        Record record = records.get(ip);
        int max = settings.config().getInt("security.lockout.max-failures", 8);
        if (record == null || max <= 0) return false;
        long length = settings.config().getLong("security.lockout.minutes", 10) * 60_000;
        if (System.currentTimeMillis() - record.lastFailure > length) record.failures = 0;
        return record.failures >= max;
    }

    public synchronized void fail(String ip) {
        lockedOut(ip);
        Record record = records.computeIfAbsent(ip, k -> new Record());
        record.failures++;
        record.lastFailure = System.currentTimeMillis();
    }

    public synchronized void succeed(String ip) {
        Record record = records.get(ip);
        if (record != null) record.failures = 0;
    }

    public synchronized boolean admit(String ip) {
        long now = System.currentTimeMillis();
        long window = settings.config().getLong("security.join-limit.seconds", 10) * 1000;
        Record record = records.computeIfAbsent(ip, k -> new Record());
        return count(record.joins, now, window, settings.config().getInt("security.join-limit.per-ip", 4))
                && count(allJoins, now, window, settings.config().getInt("security.join-limit.global", 40));
    }

    private static boolean count(Deque<Long> times, long now, long window, int limit) {
        if (limit <= 0) return true;
        while (!times.isEmpty() && now - times.peekFirst() > window) times.pollFirst();
        if (times.size() >= limit) return false;
        times.addLast(now);
        return true;
    }
}
