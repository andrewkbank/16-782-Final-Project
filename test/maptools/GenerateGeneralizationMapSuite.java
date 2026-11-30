package maptools;

import battlecode.common.Direction;
import battlecode.common.MapLocation;
import battlecode.common.RobotInfo;
import battlecode.common.Team;
import battlecode.common.UnitType;
import battlecode.world.GameMapIO;
import battlecode.world.LiveMap;
import battlecode.world.MapSymmetry;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/**
 * Generates 32 held-out generalization maps across 8 unseen topologies and
 * varied scales (24x24 to 54x54) to prevent overfitting to PathSuite/Concave.
 */
public final class GenerateGeneralizationMapSuite {
    public static final int MAP_COUNT = 32;
    private static final int KING_OFFSET = 3;
    private static final String[] FAMILIES = {
        "Caves", "Pillars", "Maze", "ChokeRooms",
        "Switchbacks", "DiagRidges", "Pockets", "Sparse"
    };

    private GenerateGeneralizationMapSuite() {}

    public static void main(String[] args) throws Exception {
        File outputDirectory = new File(args.length == 0 ? "maps" : args[0]);
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
            throw new IllegalStateException("Could not create " + outputDirectory);
        }

        Set<String> fingerprints = new HashSet<>();
        StringBuilder manifest = new StringBuilder();

        // Varied sizes from compact 24x24 to large 54x54, including non-square.
        int[] widths = {28, 36, 44, 52};
        int[] heights = {28, 32, 40, 48};

        for (int mapNumber = 1; mapNumber <= MAP_COUNT; mapNumber++) {
            int family = (mapNumber - 1) % FAMILIES.length;
            int variant = (mapNumber - 1) / FAMILIES.length;
            int width = widths[(variant + family) % widths.length] + ((family % 2 == 1) ? 2 : 0);
            int height = heights[(variant + family / 2) % heights.length] + ((variant % 2 == 1) ? 2 : 0);
            String name = String.format("Gen%02d_%s", mapNumber, FAMILIES[family]);
            Random random = new Random(987_654L + mapNumber * 13_337L);
            Layout layout = new Layout(width, height);

            double maxWallFraction = 0.17;
            switch (family) {
                case 0 -> { addCaves(layout, random, variant); maxWallFraction = 0.17; }
                case 1 -> { addPillars(layout, random, variant); maxWallFraction = 0.17; }
                case 2 -> { addMaze(layout, random, variant); maxWallFraction = 0.17; }
                case 3 -> { addChokeRooms(layout, random, variant); maxWallFraction = 0.17; }
                case 4 -> { addSwitchbacks(layout, random, variant); maxWallFraction = 0.17; }
                case 5 -> { addDiagRidges(layout, random, variant); maxWallFraction = 0.16; }
                case 6 -> { addPockets(layout, random, variant); maxWallFraction = 0.17; }
                case 7 -> { addSparse(layout, random, variant); maxWallFraction = 0.08; }
                default -> throw new AssertionError(family);
            }

            layout.clearProtectedZones();
            layout.limitWallDensity(maxWallFraction);
            layout.connectAllPassableCells();
            layout.clearProtectedZones();
            layout.assertConnected();

            String fingerprint = width + "x" + height + ":" + Arrays.toString(layout.walls);
            if (!fingerprints.add(fingerprint)) {
                throw new IllegalStateException("Duplicate wall layout: " + name);
            }

            boolean[] dirt = new boolean[width * height];
            boolean[] cheeseMines = new boolean[width * height];
            int[] cheese = new int[width * height];
            MapLocation kingA = new MapLocation(KING_OFFSET, KING_OFFSET);
            MapLocation kingB = new MapLocation(width - 1 - KING_OFFSET, height - 1 - KING_OFFSET);
            cheeseMines[layout.index(kingA.x, kingA.y)] = true;
            cheeseMines[layout.index(kingB.x, kingB.y)] = true;
            for (MapLocation king : new MapLocation[]{kingA, kingB}) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        cheese[layout.index(king.x + dx, king.y + dy)] = 127;
                    }
                }
            }

            RobotInfo[] kings = {
                new RobotInfo(1, Team.A, UnitType.RAT_KING,
                        UnitType.RAT_KING.health, kingA,
                        Direction.NORTHEAST, 0, 0, null),
                new RobotInfo(2, Team.B, UnitType.RAT_KING,
                        UnitType.RAT_KING.health, kingB,
                        Direction.SOUTHWEST, 1, 0, null)
            };

            LiveMap map = new LiveMap(
                    width, height,
                    new MapLocation(0, 0),
                    6_147,
                    2000,
                    name,
                    MapSymmetry.ROTATIONAL,
                    layout.walls,
                    dirt,
                    cheeseMines,
                    cheese,
                    new ArrayList<>(),
                    new ArrayList<>(),
                    kings);
            map.assertIsValid();
            GameMapIO.writeMap(map, outputDirectory);

            int walls = layout.wallCount();
            manifest.append(name).append('\n');
            System.out.printf("Wrote %-22s %2dx%2d, %3d walls (%4.1f%%)%n",
                    name, width, height, walls, 100.0 * walls / (width * height));
        }

        File manifestFile = new File(outputDirectory, "generalization-suite-maps.txt");
        Files.writeString(manifestFile.toPath(), manifest.toString(), StandardCharsets.UTF_8);
        System.out.printf("Generated %d unique generalization maps; manifest: %s%n",
                MAP_COUNT, manifestFile);
    }

    /** Cellular automata organic caves. */
    private static void addCaves(Layout layout, Random random, int variant) {
        double fillProb = 0.36 + 0.03 * variant;
        for (int y = 2; y < layout.height - 2; y++) {
            for (int x = 2; x <= layout.width / 2; x++) {
                if (random.nextDouble() < fillProb) {
                    layout.setSymmetric(x, y);
                }
            }
        }
        // 3 smoothing steps
        for (int step = 0; step < 3; step++) {
            boolean[] next = new boolean[layout.walls.length];
            for (int y = 1; y < layout.height - 1; y++) {
                for (int x = 1; x < layout.width - 1; x++) {
                    int neighbors = 0;
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dy = -1; dy <= 1; dy++) {
                            if (dx == 0 && dy == 0) continue;
                            if (layout.walls[layout.index(x + dx, y + dy)]) neighbors++;
                        }
                    }
                    boolean cur = layout.walls[layout.index(x, y)];
                    next[layout.index(x, y)] = cur ? (neighbors >= 4) : (neighbors >= 5);
                }
            }
            System.arraycopy(next, 0, layout.walls, 0, next.length);
            layout.enforceSymmetry();
        }
    }

    /** Scattered multi-size pillars and small islands. */
    private static void addPillars(Layout layout, Random random, int variant) {
        int count = (layout.width * layout.height) / (28 - 2 * variant);
        for (int i = 0; i < count; i++) {
            int pw = 1 + random.nextInt(3);
            int ph = 1 + random.nextInt(3);
            int x0 = 2 + random.nextInt(Math.max(1, layout.width / 2 - pw));
            int y0 = 2 + random.nextInt(Math.max(1, layout.height - 4 - ph));
            for (int dx = 0; dx < pw; dx++) {
                for (int dy = 0; dy < ph; dy++) {
                    layout.setSymmetric(x0 + dx, y0 + dy);
                }
            }
        }
    }

    /** Structured corridor maze with dead ends and extra cross-loops. */
    private static void addMaze(Layout layout, Random random, int variant) {
        int step = 3 + (variant % 2);
        // Lay grid walls
        for (int x = step; x < layout.width - 2; x += step) {
            for (int y = 2; y < layout.height - 2; y++) {
                layout.setSymmetric(x, y);
            }
        }
        for (int y = step; y < layout.height - 2; y += step) {
            for (int x = 2; x < layout.width - 2; x++) {
                layout.setSymmetric(x, y);
            }
        }
        // Carve spanning passages + extra loops on half-grid cells
        int cols = (layout.width - 4) / step;
        int rows = (layout.height - 4) / step;
        if (cols < 2 || rows < 2) return;
        boolean[][] visited = new boolean[cols][rows];
        ArrayDeque<int[]> stack = new ArrayDeque<>();
        stack.push(new int[]{0, 0});
        visited[0][0] = true;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!stack.isEmpty()) {
            int[] cur = stack.peek();
            int[][] shuffled = dirs.clone();
            for (int i = 3; i > 0; i--) {
                int j = random.nextInt(i + 1);
                int[] tmp = shuffled[i]; shuffled[i] = shuffled[j]; shuffled[j] = tmp;
            }
            boolean carved = false;
            for (int[] d : shuffled) {
                int nx = cur[0] + d[0], ny = cur[1] + d[1];
                if (nx >= 0 && nx < cols && ny >= 0 && ny < rows && !visited[nx][ny]) {
                    carveCellDoor(layout, cur[0], cur[1], nx, ny, step);
                    visited[nx][ny] = true;
                    stack.push(new int[]{nx, ny});
                    carved = true;
                    break;
                }
            }
            if (!carved) stack.pop();
        }
        // Open ~25% extra doors to create multi-path loops
        for (int cx = 0; cx < cols; cx++) {
            for (int cy = 0; cy < rows; cy++) {
                if (cx + 1 < cols && random.nextDouble() < 0.25) {
                    carveCellDoor(layout, cx, cy, cx + 1, cy, step);
                }
                if (cy + 1 < rows && random.nextDouble() < 0.25) {
                    carveCellDoor(layout, cx, cy, cx, cy + 1, step);
                }
            }
        }
    }

    private static void carveCellDoor(Layout layout, int x1, int y1, int x2, int y2, int step) {
        if (x1 != x2) {
            int wallX = Math.max(x1, x2) * step;
            int doorY = Math.min(y1, y2) * step + step / 2 + 1;
            layout.clearSymmetric(wallX, doorY);
            if (step >= 4) layout.clearSymmetric(wallX, doorY + 1);
        } else {
            int wallY = Math.max(y1, y2) * step;
            int doorX = Math.min(x1, x2) * step + step / 2 + 1;
            layout.clearSymmetric(doorX, wallY);
            if (step >= 4) layout.clearSymmetric(doorX + 1, wallY);
        }
    }

    /** Large open chambers connected by narrow 1-2 wide chokepoints. */
    private static void addChokeRooms(Layout layout, Random random, int variant) {
        int midX = layout.width / 2;
        int midY = layout.height / 2;
        int x1 = layout.width / 3;
        int y1 = layout.height / 3;
        // Vertical dividers
        for (int y = 1; y < layout.height - 1; y++) {
            layout.setSymmetric(x1, y);
            if (variant >= 2) layout.setSymmetric(midX, y);
        }
        // Horizontal dividers
        for (int x = 1; x < layout.width - 1; x++) {
            layout.setSymmetric(x, y1);
            if (variant % 2 == 1) layout.setSymmetric(x, midY);
        }
        // Narrow doors
        int doorWidth = (variant % 2 == 0) ? 1 : 2;
        int[] ys = {y1 / 2 + 1, y1 + (midY - y1) / 2 + 2, midY + (layout.height - midY) / 2 - 1};
        for (int dy : ys) {
            int jy = Math.max(3, Math.min(layout.height - 4, dy + random.nextInt(3) - 1));
            for (int k = 0; k < doorWidth; k++) {
                layout.clearSymmetric(x1, jy + k);
                if (variant >= 2) layout.clearSymmetric(midX, jy + k);
            }
        }
        int[] xs = {x1 / 2 + 1, x1 + (midX - x1) / 2 + 1, midX + (layout.width - midX) / 2 - 1};
        for (int dx : xs) {
            int jx = Math.max(3, Math.min(layout.width - 4, dx + random.nextInt(3) - 1));
            for (int k = 0; k < doorWidth; k++) {
                layout.clearSymmetric(jx + k, y1);
                if (variant % 2 == 1) layout.clearSymmetric(jx + k, midY);
            }
        }
    }

    /** Long horizontal or vertical switchbacks. */
    private static void addSwitchbacks(Layout layout, Random random, int variant) {
        boolean horizontal = (variant % 2 == 0);
        int spacing = 4 + (variant / 2);
        if (horizontal) {
            int idx = 0;
            for (int y = 5; y < layout.height / 2; y += spacing) {
                boolean openRight = (idx++ % 2 == 0);
                int startX = openRight ? 2 : 6;
                int endX = openRight ? layout.width - 7 : layout.width - 3;
                for (int x = startX; x <= endX; x++) {
                    layout.setSymmetric(x, y);
                }
                // Optional small side gap
                if (random.nextDouble() < 0.35) {
                    int gx = startX + 3 + random.nextInt(Math.max(1, endX - startX - 6));
                    layout.clearSymmetric(gx, y);
                }
            }
        } else {
            int idx = 0;
            for (int x = 5; x < layout.width / 2; x += spacing) {
                boolean openTop = (idx++ % 2 == 0);
                int startY = openTop ? 2 : 6;
                int endY = openTop ? layout.height - 7 : layout.height - 3;
                for (int y = startY; y <= endY; y++) {
                    layout.setSymmetric(x, y);
                }
                if (random.nextDouble() < 0.35) {
                    int gy = startY + 3 + random.nextInt(Math.max(1, endY - startY - 6));
                    layout.clearSymmetric(x, gy);
                }
            }
        }
    }

    /** Diagonal wall ridges with staggered gaps. */
    private static void addDiagRidges(Layout layout, Random random, int variant) {
        int spacing = 6 + (variant % 3);
        boolean slopePos = (variant % 2 == 0);
        for (int offset = -layout.height; offset < layout.width + layout.height; offset += spacing) {
            int gapPos = 3 + random.nextInt(Math.max(1, Math.min(layout.width, layout.height) - 6));
            int gapPos2 = 3 + random.nextInt(Math.max(1, Math.min(layout.width, layout.height) - 6));
            for (int x = 2; x < layout.width / 2 + 2; x++) {
                int y = slopePos ? (x + offset) : (layout.height - 1 - x + offset);
                if (y >= 2 && y < layout.height - 2) {
                    if (Math.abs(y - gapPos) > 1 && Math.abs(y - gapPos2) > 1) {
                        layout.setSymmetric(x, y);
                        // Make diagonal ridge impermeable to diagonal slipping
                        if (x + 1 < layout.width - 2) layout.setSymmetric(x + 1, y);
                    }
                }
            }
        }
    }

    /** Multiple medium U-shaped and L-shaped pockets facing varied directions. */
    private static void addPockets(Layout layout, Random random, int variant) {
        int count = 4 + variant * 2;
        for (int i = 0; i < count; i++) {
            int pw = 4 + random.nextInt(4);
            int ph = 4 + random.nextInt(4);
            int x0 = 3 + random.nextInt(Math.max(1, layout.width / 2 - pw - 2));
            int y0 = 3 + random.nextInt(Math.max(1, layout.height - ph - 6));
            int openSide = random.nextInt(4); // 0=N, 1=S, 2=E, 3=W
            for (int x = x0; x <= x0 + pw; x++) {
                if (openSide != 1) layout.setSymmetric(x, y0);
                if (openSide != 0) layout.setSymmetric(x, y0 + ph);
            }
            for (int y = y0; y <= y0 + ph; y++) {
                if (openSide != 3) layout.setSymmetric(x0, y);
                if (openSide != 2) layout.setSymmetric(x0 + pw, y);
            }
        }
    }

    /** Sparse open terrain with a few scattered barriers (regression guard). */
    private static void addSparse(Layout layout, Random random, int variant) {
        int bars = 3 + variant;
        for (int i = 0; i < bars; i++) {
            boolean horiz = random.nextBoolean();
            int len = 4 + random.nextInt(6);
            int x0 = 4 + random.nextInt(Math.max(1, layout.width / 2 - 6));
            int y0 = 4 + random.nextInt(Math.max(1, layout.height - 8));
            for (int k = 0; k < len; k++) {
                int x = horiz ? x0 + k : x0;
                int y = horiz ? y0 : y0 + k;
                if (x < layout.width - 2 && y < layout.height - 2) {
                    layout.setSymmetric(x, y);
                }
            }
        }
    }

    private static final class Layout {
        final int width;
        final int height;
        final boolean[] walls;

        Layout(int width, int height) {
            this.width = width;
            this.height = height;
            this.walls = new boolean[width * height];
        }

        int index(int x, int y) { return x + y * width; }

        void setSymmetric(int x, int y) {
            set(x, y, true);
            set(width - 1 - x, height - 1 - y, true);
        }

        void clearSymmetric(int x, int y) {
            set(x, y, false);
            set(width - 1 - x, height - 1 - y, false);
        }

        void enforceSymmetry() {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x <= width / 2; x++) {
                    boolean v = walls[index(x, y)];
                    walls[index(width - 1 - x, height - 1 - y)] = v;
                }
            }
        }

        private void set(int x, int y, boolean value) {
            if (x >= 0 && x < width && y >= 0 && y < height) {
                walls[index(x, y)] = value;
            }
        }

        void clearProtectedZones() {
            clearSquare(KING_OFFSET, KING_OFFSET, 4);
            clearSquare(width - 1 - KING_OFFSET, height - 1 - KING_OFFSET, 4);
        }

        private void clearSquare(int cx, int cy, int radius) {
            for (int x = cx - radius; x <= cx + radius; x++) {
                for (int y = cy - radius; y <= cy + radius; y++) {
                    clearSymmetric(x, y);
                }
            }
        }

        int wallCount() {
            int count = 0;
            for (boolean w : walls) if (w) count++;
            return count;
        }

        void limitWallDensity(double maximum) {
            int target = (int) Math.floor(walls.length * maximum);
            for (int phase = 0; phase < 5 && wallCount() > target; phase++) {
                for (int y = 0; wallCount() > target && y < height; y++) {
                    for (int x = 0; wallCount() > target && x < width; x++) {
                        if ((x * 31 + y * 17) % 5 == phase) {
                            clearSymmetric(x, y);
                        }
                    }
                }
            }
        }

        void connectAllPassableCells() {
            for (int repair = 0; repair < walls.length; repair++) {
                boolean[] reached = floodFrom(KING_OFFSET, KING_OFFSET);
                int disconnected = -1;
                for (int i = 0; i < walls.length; i++) {
                    if (!walls[i] && !reached[i]) {
                        disconnected = i;
                        break;
                    }
                }
                if (disconnected < 0) return;
                int x = disconnected % width;
                int y = disconnected / width;
                while (x != KING_OFFSET) {
                    clearSymmetric(x, y);
                    x += Integer.compare(KING_OFFSET, x);
                }
                while (y != KING_OFFSET) {
                    clearSymmetric(x, y);
                    y += Integer.compare(KING_OFFSET, y);
                }
                clearSymmetric(x, y);
            }
            throw new IllegalStateException("Could not connect passable cells");
        }

        void assertConnected() {
            boolean[] reached = floodFrom(KING_OFFSET, KING_OFFSET);
            for (int i = 0; i < walls.length; i++) {
                if (!walls[i] && !reached[i]) {
                    throw new IllegalStateException("Disconnected passable tile " + i);
                }
            }
        }

        private boolean[] floodFrom(int startX, int startY) {
            boolean[] reached = new boolean[walls.length];
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            int start = index(startX, startY);
            if (walls[start]) return reached;
            reached[start] = true;
            queue.add(start);
            while (!queue.isEmpty()) {
                int current = queue.removeFirst();
                int x = current % width;
                int y = current / width;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        if (dx == 0 && dy == 0) continue;
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || nx >= width || ny < 0 || ny >= height) continue;
                        int next = index(nx, ny);
                        if (!walls[next] && !reached[next]) {
                            reached[next] = true;
                            queue.addLast(next);
                        }
                    }
                }
            }
            return reached;
        }
    }
}
