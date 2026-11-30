package maptools;

import battlecode.common.*;
import battlecode.world.*;
import multiagentbench.MultiAgentTrial;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Generates six diverse isolated multi-agent topologies (40x40, rotationally
 * symmetric) covering intersections, doorway swaps, dual routes, open plazas,
 * staggered multi-room chambers, and king-adjacent bottlenecks.
 */
public final class GenerateMultiAgentSuite {
    private static final String[] NAMES = {
        "MA01_Crossroads",
        "MA02_DoorwaySwap",
        "MA03_DualRoute",
        "MA04_OpenPlaza",
        "MA05_StaggeredChambers",
        "MA06_KingBottleneck"
    };

    private GenerateMultiAgentSuite() {}

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "maps");
        dir.mkdirs();
        int w = MultiAgentTrial.WIDTH;
        int h = MultiAgentTrial.HEIGHT;
        StringBuilder manifest = new StringBuilder();

        for (int layout = 0; layout < NAMES.length; layout++) {
            String name = NAMES[layout];
            boolean[] walls = new boolean[w * h];

            switch (layout) {
                case 0 -> buildCrossroads(walls, w, h);
                case 1 -> buildDoorwaySwap(walls, w, h);
                case 2 -> buildDualRoute(walls, w, h);
                case 3 -> buildOpenPlaza(walls, w, h);
                case 4 -> buildStaggeredChambers(walls, w, h);
                case 5 -> buildKingBottleneck(walls, w, h);
                default -> throw new AssertionError(layout);
            }

            // Clear spawns, goals, and king footprints symmetrically.
            clearProtected(walls, w, h);

            boolean[] mines = new boolean[w * h];
            int[] cheese = new int[w * h];
            RobotInfo[] kings = new RobotInfo[2];
            for (int side = 0; side < 2; side++) {
                boolean teamA = side == 0;
                MapLocation k = MultiAgentTrial.king(teamA);
                mines[idx(w, k.x, k.y)] = true;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        cheese[idx(w, k.x + dx, k.y + dy)] = 127;
                    }
                }
                kings[side] = new RobotInfo(
                        side + 1, teamA ? Team.A : Team.B,
                        UnitType.RAT_KING, UnitType.RAT_KING.health, k,
                        teamA ? Direction.NORTHEAST : Direction.SOUTHWEST, side, 0, null);
            }

            LiveMap map = new LiveMap(
                    w, h, new MapLocation(0, 0), 6147, MultiAgentTrial.ROUNDS,
                    name, MapSymmetry.ROTATIONAL, walls, new boolean[w * h], mines,
                    cheese, new ArrayList<>(), new ArrayList<>(), kings);
            map.assertIsValid();

            // Verify every spawn can reach its goal (accounting for king footprints).
            boolean[] blocked = walls.clone();
            for (RobotInfo k : kings) {
                for (MapLocation p : k.getType().getAllTypeLocations(k.getLocation())) {
                    if (walls[idx(w, p.x, p.y)]) {
                        throw new IllegalStateException("Wall inside king footprint on " + name);
                    }
                    blocked[idx(w, p.x, p.y)] = true;
                }
            }
            for (int side = 0; side < 2; side++) {
                boolean teamA = side == 0;
                for (int rank = 0; rank < 6; rank++) {
                    MapLocation s = MultiAgentTrial.spawn(teamA, rank);
                    MapLocation g = MultiAgentTrial.goal(teamA, rank);
                    int d = bfs(blocked, w, h, s)[idx(w, g.x, g.y)];
                    if (d < 0) {
                        throw new IllegalStateException("Unreachable route on " + name + " rank " + rank);
                    }
                }
            }

            GameMapIO.writeMap(map, dir);
            manifest.append(name).append('\n');
            int wallCount = 0;
            for (boolean b : walls) if (b) wallCount++;
            System.out.printf("Wrote %-24s %dx%d, %3d walls (%4.1f%%)%n",
                    name, w, h, wallCount, 100.0 * wallCount / (w * h));
        }

        File manifestFile = new File(dir, "multiagent-suite-maps.txt");
        Files.writeString(manifestFile.toPath(), manifest.toString(), StandardCharsets.UTF_8);
        System.out.println("Generated " + NAMES.length + " multi-agent maps; manifest: " + manifestFile);
    }

    /** Four corner blocks forming a central 4-way crossroads intersection. */
    private static void buildCrossroads(boolean[] walls, int w, int h) {
        // Central 4-way intersection: walls frame a 4-wide N-S and E-W cross
        for (int x = 15; x <= 17; x++) {
            for (int y = 22; y <= 24; y++) setSym(walls, w, h, x, y, true);
        }
        for (int x = 14; x <= 17; x++) setSym(walls, w, h, x, 17, true);
        for (int y = 14; y <= 17; y++) setSym(walls, w, h, 17, y, true);
        // Outer funnel walls guiding into the crossroads
        for (int i = 0; i < 6; i++) {
            setSym(walls, w, h, 18 - i, 25 + i, true);
            setSym(walls, w, h, 18 - i, 26 + i, true);
        }
    }

    /** Diagonal dividing wall with a single 2-wide central doorway. */
    private static void buildDoorwaySwap(boolean[] walls, int w, int h) {
        for (int x = 2; x < w - 2; x++) {
            int y = h - 1 - x;
            // Leave a 2-wide central doorway around (19,20) and (20,19)
            if (Math.abs(x - 19) <= 1 && Math.abs(y - 19) <= 1) continue;
            setSym(walls, w, h, x, y, true);
            if (x + 1 < w - 2) setSym(walls, w, h, x + 1, y, true);
        }
    }

    /** Dividing barrier with a 1-wide direct choke and two wider side bypasses. */
    private static void buildDualRoute(boolean[] walls, int w, int h) {
        for (int x = 1; x < w - 1; x++) {
            int y = h - 1 - x;
            // Center 1-wide narrow choke at (19,20)-(20,19)
            if ((x == 19 && y == 20) || (x == 20 && y == 19)) continue;
            // Two wider 3-wide bypasses near (10,29) and (29,10)
            if (Math.abs(x - 9) <= 1 || Math.abs(x - 30) <= 1) continue;
            setSym(walls, w, h, x, y, true);
            if (x + 1 < w - 1) setSym(walls, w, h, x + 1, y, true);
        }
        // Funnel flanks near the central choke to create a 3-cell tunnel
        setSym(walls, w, h, 18, 19, true);
        setSym(walls, w, h, 19, 18, true);
    }

    /** Open plaza with scattered 2x2 pillars for dense multi-agent crossing. */
    private static void buildOpenPlaza(boolean[] walls, int w, int h) {
        int[][] pillars = {{15, 19}, {19, 15}, {19, 19}, {14, 24}, {24, 14}, {16, 13}, {13, 16}};
        for (int[] p : pillars) {
            for (int dx = 0; dx < 2; dx++) {
                for (int dy = 0; dy < 2; dy++) {
                    setSym(walls, w, h, p[0] + dx, p[1] + dy, true);
                }
            }
        }
    }

    /** Two staggered dividing walls with offset 2-wide doorways (S-curve). */
    private static void buildStaggeredChambers(boolean[] walls, int w, int h) {
        for (int y = 2; y < h - 2; y++) {
            // Left vertical wall at x=16, door at y=24..26
            if (y < 24 || y > 26) setSym(walls, w, h, 16, y, true);
        }
        for (int x = 17; x <= 22; x++) {
            // Central horizontal baffle forcing S-turn
            if (x != 19 && x != 20) setSym(walls, w, h, x, 19, true);
        }
    }

    /** Funnel walls pushing traffic right around the stationary 3x3 rat kings. */
    private static void buildKingBottleneck(boolean[] walls, int w, int h) {
        // Vertical walls beside King A (11,11) leaving narrow bypasses around the 3x3 king
        for (int y = 2; y <= 18; y++) {
            if (y < 9 || y > 13) setSym(walls, w, h, 8, y, true);
        }
        for (int x = 2; x <= 18; x++) {
            if (x < 9 || x > 13) setSym(walls, w, h, x, 8, true);
        }
        // Central corridor directing opposing streams past each other's kings
        for (int i = 0; i < 10; i++) {
            setSym(walls, w, h, 14 + i, 20 + i, true);
            setSym(walls, w, h, 13 + i, 20 + i, true);
        }
    }

    private static void clearProtected(boolean[] walls, int w, int h) {
        for (int side = 0; side < 2; side++) {
            boolean teamA = side == 0;
            MapLocation k = MultiAgentTrial.king(teamA);
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = -2; dy <= 2; dy++) {
                    setSym(walls, w, h, k.x + dx, k.y + dy, false);
                }
            }
            for (int rank = 0; rank < 6; rank++) {
                MapLocation s = MultiAgentTrial.spawn(teamA, rank);
                MapLocation g = MultiAgentTrial.goal(teamA, rank);
                setSym(walls, w, h, s.x, s.y, false);
                setSym(walls, w, h, g.x, g.y, false);
            }
        }
    }

    private static void setSym(boolean[] walls, int w, int h, int x, int y, boolean val) {
        if (x >= 0 && x < w && y >= 0 && y < h) {
            walls[idx(w, x, y)] = val;
            walls[idx(w, w - 1 - x, h - 1 - y)] = val;
        }
    }

    private static int idx(int w, int x, int y) { return y * w + x; }

    private static int[] bfs(boolean[] blocked, int w, int h, MapLocation start) {
        int[] d = new int[w * h];
        Arrays.fill(d, -1);
        int root = idx(w, start.x, start.y);
        if (blocked[root]) throw new IllegalStateException("Blocked spawn: " + start);
        ArrayDeque<Integer> q = new ArrayDeque<>();
        q.add(root);
        d[root] = 0;
        while (!q.isEmpty()) {
            int c = q.removeFirst();
            int cx = c % w, cy = c / w;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (dx == 0 && dy == 0) continue;
                    int nx = cx + dx, ny = cy + dy;
                    if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                    int next = idx(w, nx, ny);
                    if (!blocked[next] && d[next] < 0) {
                        d[next] = d[c] + 1;
                        q.addLast(next);
                    }
                }
            }
        }
        return d;
    }
}
