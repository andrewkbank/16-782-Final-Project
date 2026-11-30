package hybrid;

import battlecode.common.*;
import lrta.LearningRealTimeAStar;
import java.util.Arrays;

/** Bugnav movement with background LSS-LRTA* learning and bounded recovery episodes. */
public final class HybridNavigator {
    private static final int WINDOW = 16;
    static final int ROBOT_BLOCK_PATIENCE = 1;
    static final boolean TREAT_KING_AS_WALL = true;
    private static final int STALL_PATIENCE = 2;
    private static final int REVISIT_TRIGGER = 2;
    private static final int LRTA_BAILOUT_REVISITS = 2;
    private static final int MIN_RECOVERY_BASE = 4;
    private static final int ROBOT_MIN_RECOVERY = 2;
    private static final int CLEAR_MOVES_REQUIRED = 2;

    private final RobotController rc;
    private final LearningRealTimeAStar learner;
    private final GuidedBugNav bug;
    private final int[] recent = new int[WINDOW];
    private final int[] escapeRegion = new int[WINDOW];
    private MapLocation target;
    private int cursor, bestDistance, stalled, recoveryMoves, recoveries, clearMoves;
    private int lastExpansionCount;
    private boolean recovering;
    private boolean robotRecovery;
    private String reason = "NONE";

    public HybridNavigator(RobotController rc) {
        this.rc = rc;
        learner = new LearningRealTimeAStar(rc);
        bug = new GuidedBugNav(rc, learner);
        reset();
    }

    public void reset() {
        target = null;
        bug.reset();
        Arrays.fill(recent, -1);
        Arrays.fill(escapeRegion, -1);
        cursor = stalled = recoveryMoves = recoveries = clearMoves = 0;
        bestDistance = Integer.MAX_VALUE;
        recovering = false;
        robotRecovery = false;
        reason = "NONE";
        lastExpansionCount = 0;
    }

    public int getLastExpansionCount() { return lastExpansionCount; }
    public boolean isRecovering() { return recovering; }
    public String getLastReason() { return reason; }

    public void moveTo(MapLocation goal) throws GameActionException {
        lastExpansionCount = 0;
        if (goal == null) return;
        if (!goal.equals(target)) {
            reset();
            target = goal;
            learner.reset(goal);
            remember(rc.getLocation());
            bestDistance = rc.getLocation().distanceSquaredTo(goal);
        }
        if (rc.getLocation().equals(goal)) return;
        // Complete learning before Bugnav reads the estimates or proposal. Extra
        // headroom covers arbitration, loop bookkeeping, and direction scanning.
        Direction proposal = learner.plan(goal, 3_500);
        lastExpansionCount = learner.getLastExpansionCount();
        if (!rc.isMovementReady()) return;
        MapLocation before = rc.getLocation();
        Direction facingBefore = rc.getDirection();
        boolean eligible = hasExecutableNeighbor();
        if (recovering) {
            learner.execute(proposal);
        } else {
            bug.suggestedDirection = proposal;
            bug.moveTo(goal);
            if (bug.failure != null && eligible) {
                enterRecovery(bug.failure);
                learner.execute(proposal);
            }
        }
        MapLocation after = rc.getLocation();
        boolean moved = !after.equals(before);
        if (!moved) {
            // A deliberate wait for a robot is counted by the occupancy trigger.
            if (eligible && rc.getDirection() == facingBefore
                    && !bug.robotBlocked && !recovering && ++stalled >= STALL_PATIENCE)
                enterRecovery("STALLED");
            return;
        }
        recordMove(after, goal);
    }

    private void recordMove(MapLocation after, MapLocation goal) throws GameActionException {
        stalled = 0;
        int distance = after.distanceSquaredTo(goal);
        boolean progress = distance < bestDistance;
        bestDistance = Math.min(bestDistance, distance);
        // Progress starts a fresh visit window; normal backtracking after a
        // productive detour must not inherit old repeated-cell counts.
        if (progress && !recovering) {
            Arrays.fill(recent, -1);
            cursor = 0;
        }
        int visits = occurrences(recent, cell(after));
        remember(after);
        if (!recovering && visits >= REVISIT_TRIGGER && !progress) {
            enterRecovery("REVISIT");
        } else if (recovering) {
            recoveryMoves++;
            // If LRTA* itself oscillates without distance progress, hand back to Bugnav.
            if (visits >= LRTA_BAILOUT_REVISITS && !progress) {
                handbackToBugNav(after);
                return;
            }
            MapLocation next = after.add(after.directionTo(goal));
            // This runs AFTER a move, when canMove is false due to cooldown.
            // Test observed geometry/occupancy, not current action readiness.
            boolean directClear = !after.equals(goal) && rc.onTheMap(next)
                    && rc.canSenseLocation(next) && rc.sensePassability(next)
                    && !rc.isLocationOccupied(next);
            clearMoves = directClear ? clearMoves + 1 : 0;
            int minMoves = robotRecovery ? ROBOT_MIN_RECOVERY : MIN_RECOVERY_BASE * Math.min(recoveries, 3);
            if (recoveryMoves >= minMoves
                    && occurrences(escapeRegion, cell(after)) == 0
                    && clearMoves >= CLEAR_MOVES_REQUIRED) {
                handbackToBugNav(after);
            }
        }
    }

    private void handbackToBugNav(MapLocation after) {
        recovering = false;
        robotRecovery = false;
        bug.reset();
        Arrays.fill(recent, -1);
        cursor = 0;
        remember(after);
    }

    private void enterRecovery(String cause) {
        recovering = true;
        reason = cause;
        robotRecovery = "ROBOT_BLOCK".equals(cause);
        recoveries++;
        recoveryMoves = clearMoves = stalled = 0;
        System.arraycopy(recent, 0, escapeRegion, 0, WINDOW);
    }

    private boolean executable(Direction direction) {
        return direction != null && direction != Direction.CENTER
                && rc.canMove(direction) && (rc.getDirection() == direction
                || (rc.isTurningReady() && rc.canTurn(direction)));
    }

    private boolean hasExecutableNeighbor() {
        Direction direction = Direction.NORTH;
        for (int i = 0; i < 8; i++, direction = direction.rotateRight())
            if (executable(direction)) return true;
        return false;
    }

    private int cell(MapLocation location) { return location.y * rc.getMapWidth() + location.x; }
    private void remember(MapLocation location) { recent[cursor++ % WINDOW] = cell(location); }
    private static int occurrences(int[] history, int cell) {
        int count = 0;
        for (int previous : history) if (previous == cell) count++;
        return count;
    }
}
