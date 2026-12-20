package com.longnosemonkey;

/** Conservative, loaded-block-only sensing shared by navigation and family actions. */
public interface Habitat {
    enum Cell { AIR, FLOOR, LOG, LEAVES, BLOCKED }
    Cell cell(int x, int y, int z);

    record Point(double x, double y, double z) {
        public double horizontal(Point p) { return Math.hypot(x - p.x, z - p.z); }
        public Point up(double dy) { return new Point(x, y + dy, z); }
    }
    record Body(double width, double height) {
        public Body withRider(Body rider) { return new Body(Math.max(width, rider.width), height + rider.height); }
    }
    record Tree(int x, int z, Point foot, double rise, int crownY) { }
    private static int floor(double value) { return (int)Math.floor(value); }

    default boolean clear(Point p, Body body) {
        // Never iterate an unbounded volume for giant custom models.
        if (body.width > 4 || body.height > 8) return false;
        double r = body.width / 2 - 1e-5;
        for (int x = floor(p.x - r); x <= floor(p.x + r); x++)
            for (int z = floor(p.z - r); z <= floor(p.z + r); z++)
                for (int y = floor(p.y + 1e-5); y <= floor(p.y + body.height - 1e-5); y++)
                    if (cell(x, y, z) != Cell.AIR) return false;
        return true;
    }

    default boolean supported(Point p, Body body) {
        if (!clear(p, body)) return false;
        double r = body.width / 2 - 1e-5;
        for (int x = floor(p.x - r); x <= floor(p.x + r); x++)
            for (int z = floor(p.z - r); z <= floor(p.z + r); z++)
                if (cell(x, floor(p.y) - 1, z) != Cell.FLOOR) return false;
        return true;
    }

    /** Never release onto leaves, into liquids or over a drop. Try all sides before deferring. */
    default Point landing(Point parent, Body adult, Body child) {
        double offset = (adult.width + child.width) / 2 + .15;
        if (offset > 4) return null;
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4;
            var p = new Point(parent.x + Math.cos(angle) * offset, Math.floor(parent.y + .05), parent.z + Math.sin(angle) * offset);
            if (supported(p, child)) return p;
        }
        return null;
    }

    default boolean foliage(int x, int y, int z) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
            if (cell(x + dx, y, z + dz) == Cell.LEAVES) return true;
        return false;
    }

    /** Find a continuous vertical trunk and an open side reaching its leafy crown. */
    default Tree nearestTree(Point here, Body body, int limit) {
        Tree best = null;
        double distance = 9;
        int base = floor(here.y + .05);
        for (int x = floor(here.x) - 8; x <= floor(here.x) + 8; x++) {
            for (int z = floor(here.z) - 8; z <= floor(here.z) + 8; z++) {
                if (cell(x, base, z) != Cell.LOG) continue;
                int crown = 1;
                while (crown <= limit && cell(x, base + crown, z) == Cell.LOG && !foliage(x, base + crown, z)) crown++;
                if (crown < 2 || crown > limit || !foliage(x, base + crown, z)) continue;
                for (int side = 0; side < 4; side++) {
                    double reach = .52 + body.width / 2;
                    var foot = new Point(x + .5 + (side == 0 ? reach : side == 1 ? -reach : 0), base,
                        z + .5 + (side == 2 ? reach : side == 3 ? -reach : 0));
                    if (foot.horizontal(here) >= distance || !supported(foot, body)) continue;
                    // Grip the trunk beside the leaves, or just under an overhanging crown.
                    double rise = Math.min(crown, limit);
                    for (int y = 1; y <= crown; y++) {
                        if (cell(x, base + y, z) != Cell.LOG || !clear(foot.up(y), body)) {
                            rise = Math.min(y - .1, crown - body.height - .05);
                            break;
                        }
                    }
                    if (rise < 1 || rise + body.height < crown - .1 || !clear(foot.up(rise), body)) continue;
                    distance = foot.horizontal(here);
                    best = new Tree(x, z, foot, rise, base + crown);
                }
            }
        }
        return best;
    }
}
