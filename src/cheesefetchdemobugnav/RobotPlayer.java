package cheesefetchdemobugnav;

import battlecode.common.RobotController;
import cheesefetch.CheeseFetcher;

public final class RobotPlayer {
    public static void run(RobotController rc) { CheeseFetcher.run(rc, 0, 8); }
}
