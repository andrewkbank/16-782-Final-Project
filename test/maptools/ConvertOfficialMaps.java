package maptools;

import battlecode.common.*;
import battlecode.world.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Converts all official Battlecode 2026 maps bundled in the engine JAR into
 * navigation benchmark maps:
 *  - Removes all Cats and non-king initial bodies + cat waypoints.
 *  - Places a cheese mine under every Rat King and stocks each king's 3x3
 *    footprint with 127 cheese so kings survive 2,000 rounds.
 *  - Accounts for dirt: keeps dirt intact when it leaves >=85% of non-wall
 *    tiles reachable from every king (and every king can spawn); otherwise
 *    clears dirt so sealed/dig-only maps remain navigable without a digging bot.
 */
public final class ConvertOfficialMaps {
    private ConvertOfficialMaps() {}

    public static void main(String[] args) throws Exception {
        File outDir = new File(args.length > 0 ? args[0] : "maps");
        File engineJar = new File(args.length > 1 ? args[1] : findEngineJar());
        outDir.mkdirs();

        List<String> officialNames = new ArrayList<>();
        try (JarFile jar = new JarFile(engineJar)) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                String entry = entries.nextElement().getName();
                if (entry.startsWith("battlecode/world/resources/") && entry.endsWith(".map26")) {
                    String base = entry.substring("battlecode/world/resources/".length(), entry.length() - ".map26".length());
                    officialNames.add(base);
                }
            }
        }
        Collections.sort(officialNames);

        StringBuilder manifest = new StringBuilder();
        int keptDirtCount = 0;
        int clearedDirtCount = 0;
        int skippedCount = 0;

        for (String origName : officialNames) {
            LiveMap src = GameMapIO.loadMap(origName, outDir, true);
            int w = src.getWidth();
            int h = src.getHeight();
            int n = w * h;
            boolean[] walls = src.getWallArray().clone();
            boolean[] dirt = src.getDirtArray().clone();
            boolean[] mines = src.getCheeseMineArray().clone();
            int[] cheese = src.getCheeseArray().clone();

            // 1. Remove Cats (and any non-RAT_KING initial bodies).
            List<RobotInfo> kingList = new ArrayList<>();
            int catsRemoved = 0;
            for (RobotInfo r : src.getInitialBodies()) {
                if (r.getType() == UnitType.RAT_KING) {
                    kingList.add(r);
                } else {
                    catsRemoved++;
                }
            }
            if (kingList.isEmpty()) {
                System.out.println("SKIP (no kings): " + origName);
                skippedCount++;
                continue;
            }
            RobotInfo[] kings = kingList.toArray(new RobotInfo[0]);

            // 2. Put a cheese mine on every Rat King + 127 cheese under its 3x3 footprint.
            for (RobotInfo k : kings) {
                MapLocation loc = k.getLocation();
                mines[idx(w, loc.x, loc.y)] = true;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        int cx = loc.x + dx, cy = loc.y + dy;
                        if (cx >= 0 && cx < w && cy >= 0 && cy < h) {
                            int c = idx(w, cx, cy);
                            if (!walls[c]) {
                                cheese[c] = 127;
                                // Ensure king footprint has no dirt either
                                dirt[c] = false;
                            }
                        }
                    }
                }
            }

            // 3. Account for dirt: check reachability with dirt vs without dirt.
            int origDirt = countTrue(dirt);
            String dirtAction = "none";
            if (origDirt > 0) {
                boolean okWithDirt = checkAllKingsConnected(walls, dirt, kings, w, h, 0.85);
                if (okWithDirt) {
                    dirtAction = "kept(" + origDirt + ")";
                    keptDirtCount++;
                } else {
                    Arrays.fill(dirt, false);
                    dirtAction = "cleared(" + origDirt + ")";
                    clearedDirtCount++;
                }
            }

            // Also verify every king has at least one legal spawn tile (Chebyshev dist 2, non-wall, non-dirt).
            boolean canSpawnAll = checkAllKingsCanSpawn(walls, dirt, kings, w, h);
            if (!canSpawnAll && countTrue(dirt) > 0) {
                Arrays.fill(dirt, false);
                dirtAction = "cleared-spawn(" + origDirt + ")";
                clearedDirtCount++;
                keptDirtCount--;
                canSpawnAll = checkAllKingsCanSpawn(walls, dirt, kings, w, h);
            }
            if (!canSpawnAll) {
                System.out.println("SKIP (king cannot spawn): " + origName);
                skippedCount++;
                continue;
            }

            String newName = "Official_" + origName;
            LiveMap converted = new LiveMap(
                    w, h,
                    src.getOrigin(),
                    6_147,
                    2000,
                    newName,
                    src.getSymmetry(),
                    walls,
                    dirt,
                    mines,
                    cheese,
                    new ArrayList<>(),
                    new ArrayList<>(),
                    kings);
            try {
                converted.assertIsValid();
            } catch (Exception e) {
                // If symmetry check fails due to clearing dirt asymmetrically or cheese, retry with original cheese + mine only
                System.out.println("WARN " + newName + " failed assertIsValid (" + e.getMessage() + "), skipping.");
                skippedCount++;
                continue;
            }

            GameMapIO.writeMap(converted, outDir);
            manifest.append(newName).append('\n');
            System.out.printf("Wrote %-35s %2dx%2d kings=%d catsRemoved=%d walls=%3d dirt=%s%n",
                    newName, w, h, kings.length, catsRemoved, countTrue(walls), dirtAction);
        }

        File manifestFile = new File(outDir, "official-suite-maps.txt");
        Files.writeString(manifestFile.toPath(), manifest.toString(), StandardCharsets.UTF_8);
        System.out.printf("Converted %d official maps (keptDirt=%d, clearedDirt=%d, skipped=%d); manifest: %s%n",
                officialNames.size() - skippedCount, keptDirtCount, clearedDirtCount, skippedCount, manifestFile);
    }

    private static boolean checkAllKingsCanSpawn(boolean[] walls, boolean[] dirt, RobotInfo[] kings, int w, int h) {
        boolean[] kingFoot = kingFootprint(kings, w, h);
        for (RobotInfo k : kings) {
            MapLocation loc = k.getLocation();
            boolean hasSpot = false;
            for (int dx = -2; dx <= 2 && !hasSpot; dx++) {
                for (int dy = -2; dy <= 2 && !hasSpot; dy++) {
                    if (dx * dx + dy * dy > 8) continue;
                    int x = loc.x + dx, y = loc.y + dy;
                    if (x < 0 || x >= w || y < 0 || y >= h) continue;
                    int c = idx(w, x, y);
                    if (!walls[c] && !dirt[c] && !kingFoot[c]) hasSpot = true;
                }
            }
            if (!hasSpot) return false;
        }
        return true;
    }

    private static boolean checkAllKingsConnected(boolean[] walls, boolean[] dirt, RobotInfo[] kings, int w, int h, double minFraction) {
        boolean[] kingFoot = kingFootprint(kings, w, h);
        boolean[] blocked = new boolean[w * h];
        int totalOpen = 0;
        for (int i = 0; i < w * h; i++) {
            blocked[i] = walls[i] || dirt[i] || kingFoot[i];
            if (!walls[i] && !kingFoot[i]) totalOpen++;
        }
        for (RobotInfo k : kings) {
            MapLocation loc = k.getLocation();
            int start = -1;
            for (int dx = -2; dx <= 2 && start < 0; dx++) {
                for (int dy = -2; dy <= 2 && start < 0; dy++) {
                    if (dx * dx + dy * dy > 8) continue;
                    int x = loc.x + dx, y = loc.y + dy;
                    if (x < 0 || x >= w || y < 0 || y >= h) continue;
                    int c = idx(w, x, y);
                    if (!blocked[c]) start = c;
                }
            }
            if (start < 0) return false;
            int reached = bfsCount(blocked, w, h, start);
            if (reached < totalOpen * minFraction) return false;
        }
        return true;
    }

    private static boolean[] kingFootprint(RobotInfo[] kings, int w, int h) {
        boolean[] foot = new boolean[w * h];
        for (RobotInfo k : kings) {
            for (MapLocation p : k.getType().getAllTypeLocations(k.getLocation())) {
                if (p.x >= 0 && p.x < w && p.y >= 0 && p.y < h) foot[idx(w, p.x, p.y)] = true;
            }
        }
        return foot;
    }

    private static int bfsCount(boolean[] blocked, int w, int h, int start) {
        boolean[] seen = new boolean[w * h];
        ArrayDeque<Integer> q = new ArrayDeque<>();
        seen[start] = true;
        q.add(start);
        int count = 1;
        while (!q.isEmpty()) {
            int c = q.removeFirst();
            int cx = c % w, cy = c / w;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (dx == 0 && dy == 0) continue;
                    int nx = cx + dx, ny = cy + dy;
                    if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                    int next = idx(w, nx, ny);
                    if (!blocked[next] && !seen[next]) {
                        seen[next] = true;
                        count++;
                        q.addLast(next);
                    }
                }
            }
        }
        return count;
    }

    private static int countTrue(boolean[] arr) {
        int c = 0;
        for (boolean b : arr) if (b) c++;
        return c;
    }

    private static int idx(int w, int x, int y) { return y * w + x; }

    private static String findEngineJar() throws Exception {
        String ver = Files.readString(new File("engine_version.txt").toPath()).trim();
        return "build/battlecode26-java-" + ver + ".jar";
    }
}
