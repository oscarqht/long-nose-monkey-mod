package com.longnosemonkey;

import com.longnosemonkey.CreatureEngine.Movement;

/** Navigation supplies a heading; the server still owns collision, gravity and external impulses. */
public final class MovementController {
    public record Path(double x, double z, double remaining, boolean obstructed) { }
    public record Point(double x, double z) { double length() { return Math.hypot(x, z); } }

    // A long hop can pass several walking nodes before vanilla updates its cursor.
    // Points are relative to the mob and already centered by the platform adapter.
    public static Path route(int cursor, int count, java.util.function.IntFunction<Point> point, boolean obstructed) {
        if (cursor < 0 || cursor >= count) return null;
        Point next = point.apply(cursor);
        for (int i = cursor + 1; i < count && i <= cursor + 8; i++) {
            Point ahead = point.apply(i);
            if (next.length() > .35 && next.length() < ahead.length() &&
                    next.x * (ahead.x - next.x) + next.z * (ahead.z - next.z) >= 0) break;
            next = ahead;
        }
        return new Path(next.x, next.z, point.apply(count - 1).length(), obstructed);
    }
    public record Velocity(double x, double y, double z) { }
    private final Movement profile;
    private final CreatureEvents events;
    private final double impulse, travel;
    private int nextHop, prepareUntil = -1;
    private boolean launched;
    private int preparedAt = -1;

    public boolean beganPreparation(int tick) { return preparedAt == tick; }

    MovementController(Movement profile, CreatureEvents events) {
        this.profile = profile;
        this.events = events;
        impulse = profile == null ? 0 : CreatureEngine.launchSpeed(profile.jumpHeight());
        // The launch tick uses ground friction, then native horizontal air drag.
        double y = 0, v = impulse, factor = 1, sum = 0;
        do {
            sum += factor;
            factor *= y == 0 ? .6 * .91 : .91;
            y += v;
            v = (v - .08) * .98;
        } while (y > 0);
        travel = sum;
    }

    /** Null leaves native velocity alone, including knockback while at rest. */
    public Velocity step(int tick, boolean grounded, boolean blocked, Path path, Velocity v) {
        boolean only = profile != null && profile.exclusive();
        boolean landed = launched && grounded;
        if (landed) {
            launched = false;
            if (only) nextHop = Math.max(nextHop, tick + ticks(profile.recovery()));
        }
        boolean navigating = path != null && path.remaining > .05 && Math.hypot(path.x, path.z) > .001;
        // Coalesce requests until a legal launch; sitting, riding and swimming cancel them.
        if (blocked) events.clearHop();
        boolean requested = events.hopRequested();
        if (profile == null && !requested) return null;
        if (only && launched && !blocked && navigating && profile.airSteering() > 0) {
            double steer = profile.airSteering(), scale = Math.hypot(v.x, v.z) / Math.hypot(path.x, path.z);
            return new Velocity(v.x + steer * (path.x * scale - v.x), v.y, v.z + steer * (path.z * scale - v.z));
        }
        Velocity brake = only && landed && !blocked ? new Velocity(0, v.y, 0) : null;
        if (blocked || !grounded || v.y > 0 || tick < nextHop || (!navigating && !requested)
                || (only && profile.avoidObstacles() && path != null && path.obstructed)) {
            prepareUntil = -1;
            return brake;
        }
        // A prepare rule may pause motion. Resume that preparation rather than firing it again.
        if (events.paused(tick)) return brake;
        if (only && prepareUntil < 0 && profile.preparation() > 0) {
            prepareUntil = tick + ticks(profile.preparation());
            preparedAt = tick;
            events.fire("prepare", tick);
        }
        if (tick < prepareUntil) return brake;
        prepareUntil = -1;
        events.clearHop();
        nextHop = tick + (profile == null ? 10 : ticks(profile.hopInterval()));
        if (!only) return new Velocity(v.x, profile == null ? .42 : impulse, v.z);
        launched = true;
        if (!navigating) return new Velocity(0, impulse, 0);
        double scale = Math.min(path.remaining, profile.distance()) / (travel * Math.hypot(path.x, path.z));
        return new Velocity(path.x * scale, impulse, path.z * scale);
    }
    private static int ticks(double seconds) { return (int)Math.ceil(seconds * 20); }
}
