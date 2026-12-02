package trafficbubblelrtaopposed8;

import battlecode.common.RobotController;
import trafficbench.TrafficTrial;

/** The existing opposed-eight traffic trial with only the planner changed. */
public final class RobotPlayer {
    public static void run(RobotController rc) { TrafficTrial.run(rc, 3, 5); }
}
