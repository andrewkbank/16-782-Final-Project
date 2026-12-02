package navigationrepro;

import battlecode.common.*;
import hybrid.HybridNavigator;
import lrta.LearningRealTimeAStar;
import pathplanner.BugNav;
import rtaa.RealTimeAdaptiveAStar;

/** Controlled repros on the existing BugNavSingleAgentTrap map; no planner edits. */
public final class NavigationRepro {
    private NavigationRepro() {}

    /** planner: 0=hybrid, 1=Bugnav, 2=LRTA; scenario: 0=straight, 1=wall, 2=king goal, 3=diagonal. */
    public static void run(RobotController rc, int planner, int scenario) {
        boolean king = rc.getType() == UnitType.RAT_KING;
        MapLocation spawn = scenario == 1 ? new MapLocation(0, 5)
                : scenario == 3 ? new MapLocation(4, 5) : new MapLocation(4, 7);
        MapLocation goal = switch (scenario) {
            case 0 -> new MapLocation(0, 7);
            case 1 -> new MapLocation(0, 4);
            case 2 -> new MapLocation(2, 7);
            case 3 -> new MapLocation(0, 8);
            default -> throw new IllegalArgumentException("Unknown scenario");
        };
        HybridNavigator hybrid = !king && planner == 0 ? new HybridNavigator(rc) : null;
        BugNav bug = !king && planner == 1 ? new BugNav(rc) : null;
        LearningRealTimeAStar lrta = !king && planner == 2 ? new LearningRealTimeAStar(rc) : null;
        RealTimeAdaptiveAStar bubbleRtaa = !king && planner == 3 ? new RealTimeAdaptiveAStar(rc, true) : null;
        LearningRealTimeAStar bubbleLrta = !king && planner == 4 ? new LearningRealTimeAStar(rc, true) : null;
        boolean built = false, announced = false;
        while (true) {
            try {
                if (king) {
                    for (MapInfo info : rc.senseNearbyMapInfos()) {
                        if (info.getCheeseAmount() > 0 && rc.canPickUpCheese(info.getMapLocation()))
                            rc.pickUpCheese(info.getMapLocation());
                    }
                    if (rc.getTeam() == Team.A && !built && rc.canBuildRat(spawn)) {
                        rc.buildRat(spawn); built = true;
                    }
                } else {
                    rc.setIndicatorDot(goal, 255, 64, 255);
                    if (!announced) {
                        // Controlled diagonal encounter: make the king visible
                        // before the first navigation decision (rather than a blind obstruction).
                        if (scenario == 3 && rc.canTurn(spawn.directionTo(goal))) rc.turn(spawn.directionTo(goal));
                        rc.setIndicatorString("PATH_TARGET:" + goal.x + "," + goal.y);
                        announced = true;
                    } else {
                        switch (planner) {
                            case 0 -> hybrid.moveTo(goal);
                            case 1 -> bug.moveTo(goal);
                            case 2 -> lrta.moveTo(goal);
                            case 3 -> bubbleRtaa.moveTo(goal);
                            case 4 -> bubbleLrta.moveTo(goal);
                        }
                        String mode = planner == 0 ? (hybrid.isRecovering() ? "LRTA_RECOVERY" : "BUGNAV")
                                + ":" + hybrid.getLastReason() : planner == 1 ? "BUGNAV" : "LRTA";
                        String detail = planner == 2 ? " hHere=" + lrta.estimate(rc.getLocation())
                                + " hKingEdge=" + lrta.estimate(new MapLocation(3, 7)) : "";
                        rc.setIndicatorString(mode + detail);
                        if (rc.getRoundNum() <= 20 || rc.getRoundNum() >= 1998)
                            System.out.println("REPRO round=" + rc.getRoundNum() + " at=" + rc.getLocation()
                                    + " mode=" + mode + detail);
                    }
                }
            } catch (Exception e) { e.printStackTrace(); }
            finally { Clock.yield(); }
        }
    }
}
