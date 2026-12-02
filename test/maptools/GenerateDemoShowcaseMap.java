package maptools;

import battlecode.common.*;
import battlecode.world.*;

import java.io.File;
import java.util.*;

/**
 * Compact 30x26 "BugNav Showcase" classroom demo map (Demo_Showcase.map26):
 *  - No cheese mine under either Rat King, so inefficient pathfinding starves
 *    the Rat King and causes a direct KO loss before round 2000.
 *  - Showcases 1-wide dead-end chutes, 2-tile map-border wall chicanes at
 *    x=0 and x=29 (BugNavSingleAgentTrap edge-flip flaw), and a shared central
 *    corridor in a clean 8v8 arena.
 */
public final class GenerateDemoShowcaseMap {
    private GenerateDemoShowcaseMap() {}

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "maps");
        dir.mkdirs();
        int w = 30, h = 26;
        boolean[] walls = new boolean[w * h];
        boolean[] mines = new boolean[w * h];
        int[] cheese = new int[w * h];

        // 1. Horizontal mid-map barrier at y=14 (sym y=11) sealing x=1..28 so the
        //    ONLY crossings between upper and lower halves are the two border
        //    chicanes at x=0..1 and x=28..29!
        for (int x = 1; x <= 29; x++) {
            setSym(walls, w, h, x, 14, true);
        }
        // Leave the border chicane entry open at (0, 14) and (29, 11),
        // and place the 2-tile BugNav border-flip wall at (0, 12)-(0, 13) (sym (29, 12)-(29, 13))!
        setSym(walls, w, h, 0, 14, false);
        setSym(walls, w, h, 0, 13, true);
        setSym(walls, w, h, 0, 12, true);
        setSym(walls, w, h, 29, 14, false);
        // Second 2-tile border-flip wall just past the chicane on x=29 (sym x=0)
        setSym(walls, w, h, 29, 16, true);
        setSym(walls, w, h, 29, 17, true);

        // 2. Vertical divider at x=12 (sym x=17) from y=15..25 sealing each King's
        //    upper chamber from the upper-left mine (4, 21).
        for (int y = 15; y <= 25; y++) {
            setSym(walls, w, h, 12, y, true);
        }

        // 3. Crisp 1-wide dead-end chutes pointing straight West from King A (27,23)
        //    toward Mine (4,21): y=23 and y=21 (x=13..19)
        for (int x = 13; x <= 19; x++) {
            setSym(walls, w, h, x, 24, true);
            setSym(walls, w, h, x, 22, true);
            setSym(walls, w, h, x, 20, true);
        }

        // 4. Kings at (27, 23) and symmetric (2, 2) — NO mine under the King,
        //    so poor pathfinding starves the Rat King and causes a direct game loss!
        MapLocation kA = new MapLocation(27, 23);
        MapLocation kB = new MapLocation(w - 1 - 27, h - 1 - 23);
        for (MapLocation k : new MapLocation[]{kA, kB}) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = -2; dy <= 2; dy++) {
                    setSym(walls, w, h, k.x + dx, k.y + dy, false);
                }
            }
        }

        // 5. Two contested cheese mines: (4, 21) and symmetric (25, 4)
        int[][] mineCoords = {{4, 21}};
        for (int[] mc : mineCoords) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = -2; dy <= 2; dy++) {
                    setSym(walls, w, h, mc[0] + dx, mc[1] + dy, false);
                }
            }
            setSym(mines, w, h, mc[0], mc[1], true);
        }

        boolean[] blocked = walls.clone();
        for (MapLocation k : new MapLocation[]{kA, kB}) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    blocked[idx(w, k.x + dx, k.y + dy)] = true;
                }
            }
        }
        int d1 = bfsDist(blocked, w, h, new MapLocation(25, 23), new MapLocation(4, 21));
        int d2 = bfsDist(blocked, w, h, new MapLocation(25, 23), new MapLocation(25, 4));
        if (d1 < 0 || d2 < 0) throw new IllegalStateException("Mine unreachable: " + d1 + "," + d2);

        RobotInfo[] kings = {
            new RobotInfo(1, Team.A, UnitType.RAT_KING, UnitType.RAT_KING.health, kA, Direction.WEST, 0, 0, null),
            new RobotInfo(2, Team.B, UnitType.RAT_KING, UnitType.RAT_KING.health, kB, Direction.EAST, 1, 0, null)
        };

        LiveMap map = new LiveMap(
                w, h, new MapLocation(0, 0), 6147, 2000, "Demo_Showcase",
                MapSymmetry.ROTATIONAL, walls, new boolean[w * h], mines, cheese,
                new ArrayList<>(), new ArrayList<>(), kings);
        map.assertIsValid();
        GameMapIO.writeMap(map, dir);

        int wc = 0;
        for (boolean b : walls) if (b) wc++;
        System.out.printf("Wrote Demo_Showcase (%dx%d, %d walls = %.1f%%, d1=%d d2=%d)%n",
                w, h, wc, 100.0 * wc / (w * h), d1, d2);
    }

    private static int bfsDist(boolean[] blocked, int w, int h, MapLocation s, MapLocation g) {
        int[] d = new int[w * h];
        Arrays.fill(d, -1);
        ArrayDeque<Integer> q = new ArrayDeque<>();
        int si = idx(w, s.x, s.y), gi = idx(w, g.x, g.y);
        d[si] = 0; q.add(si);
        while (!q.isEmpty()) {
            int c = q.removeFirst();
            if (c == gi) return d[c];
            int cx = c % w, cy = c / w;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (dx == 0 && dy == 0) continue;
                    int nx = cx + dx, ny = cy + dy;
                    if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                    int ni = idx(w, nx, ny);
                    if (!blocked[ni] && d[ni] < 0) { d[ni] = d[c] + 1; q.addLast(ni); }
                }
            }
        }
        return -1;
    }

    private static void setSym(boolean[] arr, int w, int h, int x, int y, boolean v) {
        if (x >= 0 && x < w && y >= 0 && y < h) {
            arr[idx(w, x, y)] = v;
            arr[idx(w, w - 1 - x, h - 1 - y)] = v;
        }
    }

    private static int idx(int w, int x, int y) { return y * w + x; }
}
