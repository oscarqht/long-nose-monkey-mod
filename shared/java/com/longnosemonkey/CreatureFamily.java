package com.longnosemonkey;

import com.longnosemonkey.Habitat.Body;
import com.longnosemonkey.Habitat.Point;
import java.util.List;
import java.util.UUID;

/** Ancestry belongs to the individual, not the species, owner or nearest adult. */
public final class CreatureFamily {
    public record Parent(UUID id, Point feet, Body body, boolean available, boolean grounded) { }
    public interface Host extends Habitat {
        Parent parent(UUID id);
        boolean mount(UUID id);
        boolean release(Point landing);
        void approach(Point target);
        void protectFall();
    }
    private List<UUID> parents = List.of();
    private boolean carried;
    private int retry;

    public void born(UUID a, UUID b) { parents = a.equals(b) ? List.of() : List.of(a, b); }
    public boolean recognizes(UUID id) { return id != null && parents.contains(id); }
    public String save() { return parents.isEmpty() ? "" : parents.get(0) + "," + parents.get(1); }
    public void load(String saved) {
        parents = List.of();
        String[] pair = saved.split(",", -1);
        if (pair.length == 2) {
            try { born(UUID.fromString(pair[0]), UUID.fromString(pair[1])); }
            catch (IllegalArgumentException malformed) { /* Never adopt an unrelated baby. */ }
        }
    }

    /** Returns true while the family sequence owns navigation. The host resolves only local, living conspecifics. */
    public boolean tick(Host host, boolean enabled, int age, Point here, Body size, UUID vehicle,
                        boolean grounded, boolean busy) {
        if (parents.isEmpty()) return false;
        boolean dependent = enabled && age < -12000;
        if (recognizes(vehicle)) {
            carried = true;
            Parent parent = host.parent(vehicle);
            if (parent == null) host.protectFall();
            else if ((!dependent || busy || !host.clear(parent.feet, parent.body.withRider(size))) && parent.grounded) {
                Point landing = host.landing(parent.feet, parent.body, size);
                if (landing != null && host.release(landing)) {
                    carried = false;
                    retry = 40;
                }
            }
            return true;
        }
        if (vehicle != null) return false; // Never evict a boat rider or another passenger.
        if (carried) {
            // Vanilla can eject riders on death or removal before the next AI step.
            host.protectFall();
            if (!grounded) return true;
            carried = false;
            retry = 20;
        }
        if (!dependent || busy) return false;
        if (retry > 0) { retry--; return false; }
        Parent nearest = null;
        double distance = 16;
        for (UUID id : parents) {
            Parent p = host.parent(id);
            if (p == null || !p.available || !p.grounded || Math.abs(p.feet.y() - here.y()) > 3) continue;
            double d = here.horizontal(p.feet);
            if (d < distance && host.clear(p.feet, p.body.withRider(size))) {
                nearest = p;
                distance = d;
            }
        }
        if (nearest == null) { retry = 10; return false; }
        if (distance > 1.45 || Math.abs(here.y() - nearest.feet.y()) > 1) {
            host.approach(nearest.feet);
            return true;
        }
        carried = host.mount(nearest.id);
        if (!carried) retry = 10;
        return carried;
    }
}
