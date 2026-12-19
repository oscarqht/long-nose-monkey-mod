package com.longnosemonkey;

import com.longnosemonkey.CreatureEngine.Movement;
import org.joml.Vector3d;

/** Per-mob steering. Never teleport: the platform resolves the actual displacement. */
public final class SpatialMotion {
    public static final int FLIGHT = 5, SWIM = 6, CLIMB = 7;
    public interface Terrain {
        // Test the whole swept body, not a ray through the eyes.
        boolean clear(double dx, double dy, double dz);
        boolean water(double dx, double dy, double dz);
    }
    private final Movement profile;
    private Vector3d destination;
    private double pace = 1;
    private boolean water, fighting;
    private int pose, impulseTicks;

    // Do not overwrite platform knockback immediately after taking damage.
    public void interrupt() { impulseTicks = 3; }
    public static float gaitSpeed(int pose, float measured) {
        return switch (pose) {
            case FLIGHT -> 0;
            case SWIM, CLIMB -> .5f;
            default -> measured;
        };
    }

    public SpatialMotion(Movement profile) { this.profile = profile; }
    public int pose() { return pose; }
    public void sync(int pose) { this.pose = pose; }
    public boolean suspended() { return pose == FLIGHT || pose == SWIM; }
    public void route(Vector3d to, double pace) {
        destination = to == null ? null : new Vector3d(to);
        this.pace = pace;
    }
    /** Request a new path immediately on crossing a shoreline or changing combat mode. */
    public boolean environment(boolean water, boolean fighting) {
        boolean previous = nativePath();
        this.water = water;
        this.fighting = fighting;
        if (previous == nativePath()) return false;
        route(null, 1);
        return true;
    }
    public boolean nativePath() {
        return switch (profile.type()) {
            case "amphibious" -> !water;
            case "climb" -> true;
            case "swim" -> false;
            default -> Boolean.TRUE.equals(profile.combatOnly()) && !fighting;
        };
    }
    private boolean pass(Terrain terrain, double x, double y, double z) {
        return terrain.clear(x, y, z) && (!profile.type().equals("swim") || terrain.water(x, y, z));
    }

    // Count a lake's surface as terrain, even if the lake is shallower than
    // the requested clearance. Solid collision remains a full body sweep.
    private static boolean above(Terrain terrain, double height) {
        if (!terrain.clear(0, -height, 0)) return false;
        for (double down = height; down > 0; down -= 1)
            if (terrain.water(0, -down, 0)) return false;
        return true;
    }

    /** Null hands movement back to native physics (including land, falling and riding). */
    public Vector3d steer(Vector3d feet, double speed, boolean resting, boolean paused, Terrain terrain) {
        boolean climbing = pose == CLIMB;
        pose = 0;
        boolean interrupted = impulseTicks > 0;
        if (interrupted) impulseTicks--;
        if (resting) return null;
        Vector3d delta = destination == null ? new Vector3d() : new Vector3d(destination).sub(feet);
        double distance = Math.hypot(delta.x, delta.z);
        double rate = Math.min(.55, speed * pace);
        double factor = distance < .1 ? 0 : Math.min(1, rate / distance);
        double x = delta.x * factor, z = delta.z * factor;
        if (profile.type().equals("climb")) {
            if (interrupted || paused || water || factor == 0) return null;
            if (terrain.clear(x, 0, z)) {
                // Carry across the lip for one tick before returning to the ground navigator.
                return climbing ? new Vector3d(x, 0, z) : null;
            }
            double rise = Math.min(rate, .22);
            if (!terrain.clear(0, rise, 0)) return null;
            pose = CLIMB;
            return new Vector3d(0, rise, 0);
        }
        if (nativePath() || profile.aquatic() && !water) return null;
        pose = profile.aquatic() ? SWIM : FLIGHT;
        if (interrupted) return null;
        if (paused) return new Vector3d();
        double vertical = Math.min(rate, .3);
        double y;
        if (pose == SWIM) {
            y = Math.clamp(delta.y, -vertical, vertical);
        } else {
            // Terrain-relative cruise avoids cumulative altitude gain on successive wander targets.
            boolean hover = profile.type().equals("hover");
            double height = profile.altitude();
            if (hover) vertical = Math.min(.12, vertical);
            if (fighting && destination != null && distance < 4) {
                y = Math.clamp(delta.y + .5, -vertical, vertical);
            } else if (fighting && destination == null) {
                // A ranged attack may start on the same tick as takeoff.
                y = above(terrain, .5 - vertical / 2) ? 0 : vertical;
            } else if (water || !above(terrain, height - vertical / 2)) {
                y = vertical;
            } else {
                y = above(terrain, height + vertical / 2) ? -vertical : 0;
            }
            if (hover && y != 0) { x *= .6; z *= .6; }
        }
        if (pass(terrain, x, y, z)) return new Vector3d(x, y, z);
        if (factor != 0 && pass(terrain, x, 0, z)) return new Vector3d(x, 0, z);
        if (factor != 0 || y > 0) {
            // Slide along a wall before attempting to rise above it.
            if (Math.abs(x) > .01 && Math.abs(z) > .01) {
                if (pass(terrain, x, 0, 0)) return new Vector3d(x, 0, 0);
                if (pass(terrain, 0, 0, z)) return new Vector3d(0, 0, z);
            }
            if (pass(terrain, 0, vertical, 0)) return new Vector3d(0, vertical, 0);
            if (pose == SWIM && pass(terrain, 0, -vertical, 0)) return new Vector3d(0, -vertical, 0);
            if (pass(terrain, -z, 0, x)) return new Vector3d(-z, 0, x);
            if (pass(terrain, z, 0, -x)) return new Vector3d(z, 0, -x);
        }
        return new Vector3d();
    }
}
