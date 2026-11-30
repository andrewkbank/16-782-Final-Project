package donothing;

import battlecode.common.Clock;
import battlecode.common.GameActionException;
import battlecode.common.MapInfo;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import battlecode.common.UnitType;

/**
 * Passive opponent bot for presentation replays.
 *
 * <p>The rat king stays stationary on its mine and picks up adjacent cheese so
 * it does not starve before the 2,000-round limit, but never spawns baby rats
 * or moves.
 */
public final class RobotPlayer {
    private RobotPlayer() {}

    @SuppressWarnings("unused")
    public static void run(RobotController rc) throws GameActionException {
        while (true) {
            try {
                if (rc.getType() == UnitType.RAT_KING) {
                    for (MapInfo info : rc.senseNearbyMapInfos()) {
                        MapLocation location = info.getMapLocation();
                        if (info.getCheeseAmount() > 0 && rc.canPickUpCheese(location)) {
                            rc.pickUpCheese(location);
                        }
                    }
                    rc.setIndicatorString("Do-nothing opponent: stationary king (no units spawned)");
                }
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                Clock.yield();
            }
        }
    }
}
