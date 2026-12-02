package multiagentbench;

import battlecode.common.*;
import hybrid.HybridNavigator;
import lrta.LearningRealTimeAStar;
import pathplanner.BugNav;
import rtaa.RealTimeAdaptiveAStar;

/**
 * Isolated multi-agent benchmark harness spanning solo controls, same-team
 * platoons, and dense opposing crossings across six diverse topologies.
 */
public final class MultiAgentTrial {
    public static final int WIDTH = 40, HEIGHT = 40, RELEASE = 25, ROUNDS = 600;
    public static final String[] MODES = {"solo", "platoon6", "opposed4", "opposed12"};

    private MultiAgentTrial() {}

    public static int count(int mode, boolean teamA) {
        return switch (mode) {
            case 0 -> teamA ? 1 : 0;   // solo control
            case 1 -> teamA ? 6 : 0;   // same-team platoon/funnel
            case 2 -> 2;               // 2v2 opposing
            case 3 -> 6;               // 6v6 dense opposing
            default -> throw new IllegalArgumentException("Unknown mode: " + mode);
        };
    }

    public static MapLocation king(boolean teamA) {
        return teamA ? new MapLocation(11, 11) : new MapLocation(28, 28);
    }

    public static MapLocation spawn(boolean teamA, int rank) {
        int x, y;
        switch (rank) {
            case 0 -> { x = 13; y = 11; }
            case 1 -> { x = 13; y = 12; }
            case 2 -> { x = 13; y = 10; }
            case 3 -> { x = 12; y = 13; }
            case 4 -> { x = 11; y = 13; }
            case 5 -> { x = 13; y = 13; }
            default -> throw new IllegalArgumentException("Invalid rank: " + rank);
        }
        return teamA ? new MapLocation(x, y) : new MapLocation(WIDTH - 1 - x, HEIGHT - 1 - y);
    }

    public static MapLocation goal(boolean teamA, int rank) {
        int x = 34 + 2 * (rank / 3);
        int y = 31 + 2 * (rank % 3);
        return teamA ? new MapLocation(x, y) : new MapLocation(WIDTH - 1 - x, HEIGHT - 1 - y);
    }

    /** planner: 0=BugNav, 1=LRTA*, 2=Hybrid */
    public static void run(RobotController rc, int mode, int planner) {
        boolean isKing = rc.getType() == UnitType.RAT_KING;
        boolean teamA = rc.getTeam() == Team.A;
        BugNav bug = !isKing && planner == 0 ? new BugNav(rc) : null;
        LearningRealTimeAStar lrta = !isKing && planner == 1 ? new LearningRealTimeAStar(rc) : null;
        HybridNavigator hybrid = !isKing && planner == 2 ? new HybridNavigator(rc) : null;
        RealTimeAdaptiveAStar bubbleRtaa = !isKing && planner == 3 ? new RealTimeAdaptiveAStar(rc, true) : null;
        LearningRealTimeAStar bubbleLrta = !isKing && planner == 4 ? new LearningRealTimeAStar(rc, true) : null;

        int rank = -1;
        int built = 0;
        if (!isKing) {
            for (int i = 0; i < count(mode, teamA); i++) {
                if (rc.getLocation().equals(spawn(teamA, i))) {
                    rank = i;
                    break;
                }
            }
            if (rank < 0) throw new IllegalStateException("Unexpected multi-agent spawn: " + rc.getLocation());
        }
        MapLocation target = isKing ? null : goal(teamA, rank);
        boolean announced = false;

        while (true) {
            try {
                if (isKing) {
                    if (rc.getRoundNum() > ROUNDS) rc.disintegrate();
                    for (MapInfo info : rc.senseNearbyMapInfos()) {
                        if (info.getCheeseAmount() > 0 && rc.canPickUpCheese(info.getMapLocation())) {
                            rc.pickUpCheese(info.getMapLocation());
                        }
                    }
                    if (built < count(mode, teamA) && rc.canBuildRat(spawn(teamA, built))) {
                        rc.buildRat(spawn(teamA, built));
                        built++;
                    }
                } else if (rc.getRoundNum() >= RELEASE && rc.getRoundNum() <= ROUNDS) {
                    if (!announced) {
                        switch (planner) {
                            case 0 -> bug.reset();
                            case 1 -> lrta.reset(target);
                            case 2 -> hybrid.reset();
                            case 3 -> bubbleRtaa.reset(target);
                            case 4 -> bubbleLrta.reset(target);
                        }
                        rc.setIndicatorString("PATH_TARGET:" + target.x + "," + target.y);
                        announced = true;
                    } else {
                        switch (planner) {
                            case 0 -> bug.moveTo(target);
                            case 1 -> lrta.moveTo(target);
                            case 2 -> {
                                hybrid.moveTo(target);
                                rc.setIndicatorString(hybrid.isRecovering()
                                        ? "LRTA_RECOVERY:" + hybrid.getLastReason() : "BUGNAV");
                            }
                            case 3 -> bubbleRtaa.moveTo(target);
                            case 4 -> bubbleLrta.moveTo(target);
                        }
                    }
                    boolean recovering = planner == 2 && hybrid.isRecovering();
                    if (recovering) {
                        rc.setIndicatorDot(target, 255, 120, 0);
                        rc.setIndicatorLine(rc.getLocation(), target, 255, 120, 0);
                    } else if (teamA) {
                        rc.setIndicatorDot(target, 255, 64, 255);
                        rc.setIndicatorLine(rc.getLocation(), target, 0, 200, 255);
                    } else {
                        rc.setIndicatorDot(target, 255, 220, 0);
                        rc.setIndicatorLine(rc.getLocation(), target, 255, 220, 0);
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                Clock.yield();
            }
        }
    }
}
