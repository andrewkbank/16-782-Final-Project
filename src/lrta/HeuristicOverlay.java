package lrta;

import battlecode.common.*;

/** Read-only renderer. Call only inside a void debug_ method so drawing cannot
 * consume the planner's bytecode budget. Never calls the caching heuristic(). */
final class HeuristicOverlay {
    private final RobotController rc;
    private final int width, height;
    private int[] previous;
    private MapLocation previousTarget, previousLocation;

    HeuristicOverlay(RobotController rc, int width, int height) {
        this.rc = rc; this.width = width; this.height = height;
    }

    static int value(StringBuilder cached, int cell, int width, MapLocation target) {
        int h = cached.charAt(cell) - 1;
        return h >= 0 ? h : Math.max(Math.abs(cell % width - target.x), Math.abs(cell / width - target.y));
    }

    // Local contrast: <=h0-8 blue, h0 white, >=h0+8 red; one shared scale per frame.
    static int color(int delta) {
        int d = Math.max(-8, Math.min(8, delta));
        int r, g, b;
        if (d <= 0) { r = 240 + 25 * d; g = 240 + 17 * d; b = 240 - d; }
        else { r = 240; g = 240 - 24 * d; b = 240 - 26 * d; }
        return (r << 16) | (g << 8) | b;
    }

    void draw(int mode, boolean searchTurn, MapLocation target, StringBuilder cached,
              byte[] terrain, int[] state, long[] priority, int[] parent,
              byte[] status, int nodeCount, int expandedCount) throws GameActionException {
        if (mode < 0 || mode > 2) throw new IllegalArgumentException("Unknown overlay mode");
        MapLocation here = rc.getLocation();
        boolean sameTarget = target.equals(previousTarget) && previous != null;
        boolean searched = searchTurn && expandedCount > 0;
        MapLocation origin = searched ? location(state[0]) : here;
        int anchor = value(cached, origin.y * width + origin.x, width, target);
        int[] current = new int[width * height];
        int changed = 0, walls = 0, hash = 1;
        for (int cell = 0; cell < current.length; cell++) {
            int h = value(cached, cell, width, target);
            current[cell] = h;
            hash = 31 * hash + h;
            boolean raised = searchTurn && sameTarget && h > previous[cell];
            if (raised) changed++;
            boolean blocked = terrain[cell] >= 2;
            if (blocked) walls++;
            if (mode == 1 || mode == 2 && raised) {
                int rgb = blocked ? 0x505050 : color(h - anchor);
                rc.setIndicatorDot(location(cell), rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255);
            }
        }
        int frontier = -1;
        if (searched) {
            // The selected frontier is still OPEN after backup. A popped goal
            // also remains OPEN, so this includes the early goal termination.
            for (int i = 0; i < nodeCount; i++) {
                if (status[i] == 1 && (frontier < 0 || priority[i] < priority[frontier])) frontier = i;
            }
        }
        MapLocation planned = origin;
        if (frontier >= 0) {
            int n = frontier;
            while (parent[n] != n) {
                int p = parent[n];
                if (mode > 0) rc.setIndicatorLine(location(state[p]), location(state[n]), 255, 255, 255);
                if (p == 0) planned = location(state[n]);
                n = p;
            }
        }
        MapLocation before = previousLocation == null ? here : previousLocation;
        if (mode > 0) {
            if (!before.equals(here)) rc.setIndicatorLine(before, here, 0, 255, 255);
            // Goal cross uses lines, never an extra dot in updated-only mode.
            rc.setIndicatorLine(new MapLocation(Math.max(0, target.x - 1), target.y),
                    new MapLocation(Math.min(width - 1, target.x + 1), target.y), 255, 0, 255);
            rc.setIndicatorLine(new MapLocation(target.x, Math.max(0, target.y - 1)),
                    new MapLocation(target.x, Math.min(height - 1, target.y + 1)), 255, 0, 255);
        }
        // Preserve PATH_TARGET on assignment frames. Other frames expose exact
        // pre-backup frontier g/h/f, post-backup origin h, and all neighbor h's.
        if (searchTurn) {
            String detail = "LRTA_DEBUG mode=" + mode + " h0=" + anchor + " raised=" + changed
                    + " walls=" + walls + " hash=" + hash + " k=" + expandedCount;
            if (frontier >= 0) {
                int oldH = (int) ((priority[frontier] >>> 12) & 4095);
                int f = (int) (priority[frontier] >>> 24);
                detail += " F=" + location(state[frontier]) + " g/h/f=" + (f - oldH) + "/" + oldH + "/" + f;
            }
            detail += " step=" + before.directionTo(here) + (searched && !here.equals(planned) ? " fallback/wait" : "");
            detail += " N,NE,E,SE,S,SW,W,NW=";
            Direction d = Direction.NORTH;
            for (int i = 0; i < 8; i++, d = d.rotateRight()) {
                MapLocation p = origin.add(d);
                if (i > 0) detail += ",";
                detail += p.x < 0 || p.y < 0 || p.x >= width || p.y >= height ? "X"
                        : terrain[p.y * width + p.x] >= 2 ? "#" : Integer.toString(current[p.y * width + p.x]);
            }
            rc.setIndicatorString(detail);
        }
        previous = current; previousTarget = target; previousLocation = here;
    }

    private MapLocation location(int cell) { return new MapLocation(cell % width, cell / width); }
}
