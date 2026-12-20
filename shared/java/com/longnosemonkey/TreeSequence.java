package com.longnosemonkey;

import com.longnosemonkey.CreatureEngine.Behavior;
import com.longnosemonkey.Habitat.Body;
import com.longnosemonkey.Habitat.Point;
import com.longnosemonkey.Habitat.Tree;

/** Per-animal action sequence. Never disables gravity or teleports a climber. */
public final class TreeSequence {
    public interface Host extends Habitat {
        void approach(Point target);
        void grip(double dx, double dy, double dz, float yaw);
    }
    public enum Step { FREE, APPROACH, ASCEND, REST, DESCEND }
    private Step step = Step.FREE;
    private Tree tree;
    private int elapsed, cooldown, quiet;
    public Step step() { return step; }
    public boolean gripping() { return step != Step.FREE && step != Step.APPROACH; }
    public boolean resting() { return step == Step.REST; }
    private void enter(Step next) { step = next; elapsed = 0; }
    private void finish() {
        enter(Step.FREE);
        tree = null;
        quiet = 0;
        cooldown = 100;
    }

    public void tick(Host host, Behavior config, Point here, Body body, boolean grounded,
                     boolean danger, boolean occupied, boolean fighting) {
        boolean escape = danger && !config.treeSeeking().equals("idle");
        boolean interrupt = occupied || (fighting || danger) && !escape;
        if (step == Step.FREE) {
            if (cooldown > 0) cooldown--;
            if (interrupt || !grounded) { quiet = 0; return; }
            if (!escape && (config.treeSeeking().equals("danger") || ++quiet < 100)) return;
            if (cooldown > 0) return;
            tree = host.nearestTree(here, body, config.maxClimbHeight());
            if (tree == null) { cooldown = escape ? 20 : 80; return; }
            enter(Step.APPROACH);
        }
        elapsed++;
        Point foot = tree.foot();
        double d = foot.horizontal(here), rise = here.y() - foot.y();
        double dx = foot.x() - here.x(), dz = foot.z() - here.z();
        float yaw = (float)Math.toDegrees(Math.atan2(foot.x() - tree.x() - .5, tree.z() + .5 - foot.z()));
        if (step == Step.APPROACH) {
            if (interrupt || elapsed > 160 || host.cell(tree.x(), (int)foot.y(), tree.z()) != Habitat.Cell.LOG) {
                finish();
                return;
            }
            if (d > 1.8 || Math.abs(rise) > .12 || !grounded) {
                host.approach(foot);
                return;
            }
            // Native navigation stops at block centers. Align before taking any vertical step.
            if (d > .025) {
                double fraction = Math.min(1, .15 / d);
                Point next = new Point(here.x() + dx * fraction, foot.y(), here.z() + dz * fraction);
                if (host.supported(next, body)) host.grip(dx * fraction, -.08, dz * fraction, yaw);
                else host.approach(foot);
                return;
            }
            enter(Step.ASCEND);
        }
        if (d > .65 || rise < -.2 || rise > tree.rise() + 1) { finish(); return; }
        if (step != Step.DESCEND && (interrupt || host.cell(tree.x(), (int)Math.floor(here.y()), tree.z()) != Habitat.Cell.LOG
            || !host.foliage(tree.x(), tree.crownY(), tree.z()) || !host.clear(here, body)
            || step == Step.ASCEND && elapsed > 200)) enter(Step.DESCEND);
        double dy = 0;
        if (step == Step.ASCEND) {
            dy = Math.min(.18, tree.rise() - rise);
            if (dy < .005) { enter(Step.REST); dy = 0; }
            else if (!host.clear(here.up(dy), body)) enter(Step.DESCEND);
        }
        if (step == Step.REST && elapsed >= config.canopyTicks()) enter(Step.DESCEND);
        if (step == Step.DESCEND) {
            if (rise <= .02 || grounded || elapsed > 200) { finish(); return; }
            dy = -Math.min(.16, rise);
        }
        host.grip(dx, dy, dz, yaw);
    }
}
