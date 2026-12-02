package cheesefetch;

import battlecode.common.*;
import hybrid.HybridNavigator;
import pathplanner.BugNav;
import rtaa.RealTimeAdaptiveAStar;
import lrta.LearningRealTimeAStar;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Shared cheese-fetching economy & foraging harness comparing BugNav (planner=0)
 * against HybridNavigator (planner=1) on identical decision logic.
 */
public final class CheeseFetcher {
    private static final int CARRY_THRESHOLD = 30;
    private static final int KING_RESERVE_CHEESE = 120;
    private static final int MAX_SHARED_MINES = 16;
    private static final int SLOT_KING_X = 0;
    private static final int SLOT_KING_Y = 1;
    private static final int SLOT_MINE_COUNT = 2;
    private static final int SLOT_MINE_BASE = 3; // 2 slots per mine (x, y)
    static int SEED_OFFSET = 0;

    private CheeseFetcher() {}

    /** planner: 0=BugNav, 1=HybridNavigator (uncapped rats) */
    public static void run(RobotController rc, int planner) {
        run(rc, planner, Integer.MAX_VALUE);
    }

    /** planner: 0=BugNav, 1=HybridNavigator, maxRats: cap per team for readable demos */
    public static void run(RobotController rc, int planner, int maxRats) {
        if (rc.getType() == UnitType.RAT_KING) {
            runKing(rc, planner, maxRats);
        } else {
            runBaby(rc, planner);
        }
    }

    private static void runKing(RobotController rc, int planner, int maxRats) {
        MapLocation kingLoc = rc.getLocation();
        int ratsBuilt = 0;
        int spawnCursor = 0;
        MapLocation[] spawnRing = null;
        String plannerName = plannerName(planner);

        while (true) {
            try {
                if (spawnRing == null) {
                    spawnRing = rc.getAllLocationsWithinRadiusSquared(kingLoc, 8);
                    spawnCursor = Math.floorMod(SEED_OFFSET * 3, Math.max(1, spawnRing.length));
                }
                if (rc.getRoundNum() == 1) {
                    rc.writeSharedArray(SLOT_KING_X, kingLoc.x);
                    rc.writeSharedArray(SLOT_KING_Y, kingLoc.y);
                    rc.writeSharedArray(SLOT_MINE_COUNT, 0);
                }

                // Listen for baby-rat mine squeaks and publish to shared array.
                for (Message msg : rc.readSqueaks(-1)) {
                    int val = msg.getBytes();
                    if (val > 0) {
                        int mx = val & 63;
                        int my = (val >>> 6) & 63;
                        if (mx < rc.getMapWidth() && my < rc.getMapHeight()) {
                            publishMine(rc, mx, my);
                        }
                    }
                }

                // Collect any cheese within reach of the king.
                for (MapInfo info : rc.senseNearbyMapInfos()) {
                    MapLocation loc = info.getMapLocation();
                    if (info.getCheeseAmount() > 0 && rc.canPickUpCheese(loc)) {
                        rc.pickUpCheese(loc);
                    }
                }

                // Progressively spawn baby rats whenever affordable up to maxRats.
                if (ratsBuilt < maxRats
                        && rc.getGlobalCheese() >= rc.getCurrentRatCost() + KING_RESERVE_CHEESE) {
                    for (int i = 0; i < spawnRing.length; i++) {
                        MapLocation spot = spawnRing[(spawnCursor + i) % spawnRing.length];
                        if (rc.canBuildRat(spot)) {
                            rc.buildRat(spot);
                            ratsBuilt++;
                            spawnCursor = (spawnCursor + i + 1) % spawnRing.length;
                            break;
                        }
                    }
                }

                rc.setIndicatorString("KING(" + plannerName + ") cheese=" + rc.getGlobalCheese()
                        + " rats=" + ratsBuilt);

                if (rc.getRoundNum() == 2000 || rc.getRoundNum() % 500 == 0) {
                    System.out.println("KING_STAT team=" + rc.getTeam()
                            + " planner=" + plannerName
                            + " round=" + rc.getRoundNum()
                            + " global_cheese=" + rc.getGlobalCheese()
                            + " rats_built=" + ratsBuilt);
                }
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                Clock.yield();
            }
        }
    }

    private static void publishMine(RobotController rc, int mx, int my) throws GameActionException {
        int count = rc.readSharedArray(SLOT_MINE_COUNT);
        for (int i = 0; i < count && i < MAX_SHARED_MINES; i++) {
            int base = SLOT_MINE_BASE + i * 2;
            if (rc.readSharedArray(base) == mx && rc.readSharedArray(base + 1) == my) {
                return;
            }
        }
        if (count < MAX_SHARED_MINES) {
            int base = SLOT_MINE_BASE + count * 2;
            rc.writeSharedArray(base, mx);
            rc.writeSharedArray(base + 1, my);
            rc.writeSharedArray(SLOT_MINE_COUNT, count + 1);
        }
    }

    private static void runBaby(RobotController rc, int planner) {
        BugNav bug = planner == 0 ? new BugNav(rc) : null;
        HybridNavigator hybrid = planner == 1 ? new HybridNavigator(rc) : null;
        RealTimeAdaptiveAStar bubbleRtaa = planner == 2 ? new RealTimeAdaptiveAStar(rc, true) : null;
        LearningRealTimeAStar bubbleLrta = planner == 3 ? new LearningRealTimeAStar(rc, true) : null;
        Random rng = new Random(6147L + SEED_OFFSET * 100_003L + rc.getID() * 31L);
        String plannerName = plannerName(planner);

        MapLocation kingLoc = null;
        MapLocation target = null;
        boolean targetIsMine = false;
        int targetAge = 0;
        boolean returning = false;
        int minePick = Math.floorMod(rc.getID() + SEED_OFFSET * 7, 97);
        List<MapLocation> localMines = new ArrayList<>();
        MapLocation pendingSqueakMine = null;

        while (true) {
            try {
                if (kingLoc == null) {
                    int kx = rc.readSharedArray(SLOT_KING_X);
                    int ky = rc.readSharedArray(SLOT_KING_Y);
                    kingLoc = new MapLocation(kx, ky);
                }

                // 1. Sense nearby tiles: record mines & pick up cheese outside king's 3x3.
                MapLocation nearestCheese = null;
                int nearestCheeseDist = Integer.MAX_VALUE;
                MapLocation cur = rc.getLocation();

                for (MapInfo info : rc.senseNearbyMapInfos()) {
                    MapLocation loc = info.getMapLocation();
                    boolean inKingFootprint = Math.abs(loc.x - kingLoc.x) <= 1
                            && Math.abs(loc.y - kingLoc.y) <= 1;

                    if (info.hasCheeseMine() && !inKingFootprint && !isKingAt(rc, loc) && !localMines.contains(loc)) {
                        localMines.add(loc);
                        pendingSqueakMine = loc;
                    }

                    int amt = info.getCheeseAmount();
                    if (amt > 0 && !inKingFootprint && !isKingAt(rc, loc)) {
                        if (rc.getRawCheese() < CARRY_THRESHOLD && rc.canPickUpCheese(loc)) {
                            rc.pickUpCheese(loc);
                        } else if (rc.getRawCheese() < CARRY_THRESHOLD) {
                            int d = cur.distanceSquaredTo(loc);
                            if (d < nearestCheeseDist) {
                                nearestCheeseDist = d;
                                nearestCheese = loc;
                            }
                        }
                    }
                }

                // 2. Deliver raw cheese to Rat King whenever adjacent to any tile of its 3x3 body.
                int carrying = rc.getRawCheese();
                if (carrying > 0 && tryDeliverToKing(rc, kingLoc, carrying)) {
                    if (pendingSqueakMine != null) {
                        rc.squeak(((pendingSqueakMine.y & 63) << 6) | (pendingSqueakMine.x & 63));
                        pendingSqueakMine = null;
                    }
                    System.out.println("DELIVERY team=" + rc.getTeam()
                            + " planner=" + plannerName
                            + " round=" + rc.getRoundNum()
                            + " robot=" + rc.getID()
                            + " amount=" + carrying);
                    carrying = 0;
                    returning = false;
                    target = null;
                    targetIsMine = false;
                    targetAge = 0;
                    minePick++;
                }

                // 3. Choose state and navigation target.
                if (carrying >= CARRY_THRESHOLD
                        || (carrying > 0 && cur.distanceSquaredTo(kingLoc) <= 25)) {
                    if (!returning) {
                        returning = true;
                        target = kingLoc;
                        targetIsMine = false;
                        targetAge = 0;
                        resetNav(planner, bug, hybrid, bubbleRtaa, bubbleLrta, target);
                    }
                } else {
                    returning = false;
                    boolean targetStillHasCheese = target != null
                            && rc.canSenseLocation(target)
                            && rc.senseMapInfo(target).getCheeseAmount() > 0;
                    // Only chase stray cheese if not committed to a distant mine
                    // (or if the cheese is right next to our target mine).
                    boolean canChaseStray = !targetIsMine
                            || (target != null && nearestCheese != null
                                && nearestCheese.distanceSquaredTo(target) <= 8);
                    int maxAge = targetIsMine ? 220 : 120;
                    if (nearestCheese != null && canChaseStray && !targetStillHasCheese && targetAge < 60) {
                        if (!nearestCheese.equals(target)) {
                            target = nearestCheese;
                            targetIsMine = false;
                        }
                    } else if (target == null
                            || cur.equals(target)
                            || targetAge >= maxAge
                            || isBlockedStatic(rc, target)) {
                        target = pickForageTarget(rc, rng, kingLoc, localMines, minePick++);
                        targetIsMine = isKnownMine(rc, target, localMines);
                        targetAge = 0;
                        resetNav(planner, bug, hybrid, bubbleRtaa, bubbleLrta, target);
                    }
                }

                targetAge++;

                // 4. Move using the assigned planner.
                if (target != null) {
                    if (planner == 0) {
                        bug.moveTo(target);
                    } else if (planner == 1) {
                        hybrid.moveTo(target);
                    } else if (planner == 2) {
                        bubbleRtaa.moveTo(target);
                    } else {
                        bubbleLrta.moveTo(target);
                    }

                    // 4b. Deliver immediately if our step just brought us adjacent to the King's 3x3.
                    carrying = rc.getRawCheese();
                    if (carrying > 0 && tryDeliverToKing(rc, kingLoc, carrying)) {
                        if (pendingSqueakMine != null) {
                            rc.squeak(((pendingSqueakMine.y & 63) << 6) | (pendingSqueakMine.x & 63));
                            pendingSqueakMine = null;
                        }
                        System.out.println("DELIVERY team=" + rc.getTeam()
                                + " planner=" + plannerName
                                + " round=" + rc.getRoundNum()
                                + " robot=" + rc.getID()
                                + " amount=" + carrying);
                        carrying = 0;
                        returning = false;
                        target = null;
                        targetIsMine = false;
                        targetAge = 0;
                        minePick++;
                    }

                    // 5. Draw clear visual indicators.
                    MapLocation indTarget = target != null ? target : kingLoc;
                    boolean recovering = planner == 1 && hybrid.isRecovering();
                    if (recovering) {
                        rc.setIndicatorDot(indTarget, 255, 100, 0);
                        rc.setIndicatorLine(rc.getLocation(), indTarget, 255, 100, 0);
                        rc.setIndicatorString((returning ? "RET" : "FOR")
                                + " carry=" + carrying + " LRTA:" + hybrid.getLastReason());
                    } else if (returning) {
                        rc.setIndicatorDot(indTarget, 255, 215, 0);
                        rc.setIndicatorLine(rc.getLocation(), indTarget, 255, 215, 0);
                        rc.setIndicatorString("RET carry=" + carrying + " " + plannerName);
                    } else {
                        rc.setIndicatorDot(indTarget, 255, 64, 255);
                        rc.setIndicatorLine(rc.getLocation(), indTarget, 0, 200, 255);
                        rc.setIndicatorString("FOR carry=" + carrying + " " + plannerName);
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                Clock.yield();
            }
        }
    }

    private static void resetNav(int planner, BugNav bug, HybridNavigator hybrid,
            RealTimeAdaptiveAStar bubbleRtaa, LearningRealTimeAStar bubbleLrta, MapLocation target) {
        if (planner == 0) bug.reset();
        else if (planner == 1) hybrid.reset();
        else if (planner == 2) bubbleRtaa.reset(target);
        else bubbleLrta.reset(target);
    }

    private static String plannerName(int planner) {
        return switch (planner) {
            case 0 -> "bugnav";
            case 1 -> "hybrid";
            case 2 -> "bubblertaa";
            case 3 -> "bubblelrta";
            default -> "unknown";
        };
    }

    /** Transfers raw cheese to any tile of the Rat King's 3x3 footprint within reach. */
    private static boolean tryDeliverToKing(RobotController rc, MapLocation kingLoc, int carrying)
            throws GameActionException {
        if (carrying <= 0 || kingLoc == null) return false;
        if (rc.canTransferCheese(kingLoc, carrying)) {
            rc.transferCheese(kingLoc, carrying);
            return true;
        }
        int w = rc.getMapWidth(), h = rc.getMapHeight();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx == 0 && dy == 0) continue;
                int x = kingLoc.x + dx, y = kingLoc.y + dy;
                if (x < 0 || x >= w || y < 0 || y >= h) continue;
                MapLocation tile = new MapLocation(x, y);
                if (rc.canTransferCheese(tile, carrying)) {
                    rc.transferCheese(tile, carrying);
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isKnownMine(RobotController rc, MapLocation loc, List<MapLocation> localMines)
            throws GameActionException {
        if (loc == null) return false;
        if (localMines.contains(loc)) return true;
        int sharedCount = rc.readSharedArray(SLOT_MINE_COUNT);
        for (int i = 0; i < sharedCount && i < MAX_SHARED_MINES; i++) {
            int base = SLOT_MINE_BASE + i * 2;
            if (rc.readSharedArray(base) == loc.x && rc.readSharedArray(base + 1) == loc.y) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBlockedStatic(RobotController rc, MapLocation loc) throws GameActionException {
        if (!rc.canSenseLocation(loc)) return false;
        return !rc.sensePassability(loc) || isKingAt(rc, loc);
    }

    private static boolean isKingAt(RobotController rc, MapLocation loc) throws GameActionException {
        if (!rc.canSenseLocation(loc)) return false;
        RobotInfo r = rc.senseRobotAtLocation(loc);
        return r != null && r.getType() == UnitType.RAT_KING;
    }

    private static MapLocation pickForageTarget(
            RobotController rc, Random rng, MapLocation kingLoc,
            List<MapLocation> localMines, int pickIndex) throws GameActionException {
        int sharedCount = rc.readSharedArray(SLOT_MINE_COUNT);
        // 70% chance to visit a known cheese mine once discovered; 30% explore for new mines.
        if (rng.nextInt(10) < 7) {
            if (sharedCount > 0) {
                int slot = Math.floorMod(pickIndex, sharedCount);
                int base = SLOT_MINE_BASE + slot * 2;
                MapLocation mine = new MapLocation(
                        rc.readSharedArray(base), rc.readSharedArray(base + 1));
                if (!mine.equals(rc.getLocation())) return mine;
            } else if (!localMines.isEmpty()) {
                MapLocation mine = localMines.get(Math.floorMod(pickIndex, localMines.size()));
                if (!mine.equals(rc.getLocation())) return mine;
            }
        }
        int w = rc.getMapWidth(), h = rc.getMapHeight();
        for (int tries = 0; tries < 16; tries++) {
            MapLocation cand = new MapLocation(rng.nextInt(w), rng.nextInt(h));
            if (!cand.equals(rc.getLocation()) && cand.distanceSquaredTo(kingLoc) > 16) {
                return cand;
            }
        }
        return new MapLocation(rng.nextInt(w), rng.nextInt(h));
    }
}
