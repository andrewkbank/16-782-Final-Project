package pathplanner;

import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import battlecode.common.RobotInfo;
import battlecode.common.UnitType;

/**
 * Shared benchmark target arrival check that allows robots to "reach" targets
 * located on unstandable tiles (walls, dirt, or stationary Rat Kings) by
 * arriving at the closest standable perimeter cell.
 */
public final class BenchTarget {
    private BenchTarget() {}

    public static boolean isReached(RobotController rc, MapLocation target) throws GameActionException {
        if (target == null) return false;
        MapLocation loc = rc.getLocation();
        if (loc.equals(target)) return true;

        int dist = Math.max(Math.abs(loc.x - target.x), Math.abs(loc.y - target.y));
        if (dist > 3) return false;
        if (!rc.canSenseLocation(target) || !isUnstandable(rc, target)) return false;
        if (dist == 1) return true;

        // For interior wall/king cells (dist 2..3), reached once every strictly
        // closer on-map tile around target is sensed and unstandable.
        int r = dist - 1;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                if (dx == 0 && dy == 0) continue;
                MapLocation cell = new MapLocation(target.x + dx, target.y + dy);
                if (!rc.onTheMap(cell)) continue;
                if (!rc.canSenseLocation(cell) || !isUnstandable(rc, cell)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isUnstandable(RobotController rc, MapLocation loc) throws GameActionException {
        if (!rc.sensePassability(loc)) return true;
        RobotInfo robot = rc.senseRobotAtLocation(loc);
        return robot != null && robot.getType() == UnitType.RAT_KING;
    }
}
