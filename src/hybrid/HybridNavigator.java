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
    // Switch to LRTA* when BugNav wall-follows uphill for this many consecutive
    // moves while LRTA* proposes a strictly downhill step (<=0 disables).
    static int UPHILL_DIVERGE_TRIGGER = 0;
    // Maximum moves an UPHILL probe may spend without improving bestDistance
    // before aborting back to BugNav with concavityLatch enabled.
    static int UPHILL_PROBE_BUDGET = 6;

    private final RobotController rc;
    private final LearningRealTimeAStar learner;
    private final GuidedBugNav bug;
    private final int[] recent = new int[WINDOW];
    private final int[] escapeRegion = new int[WINDOW];
    private MapLocation target;
    private int cursor, bestDistance, stalled, recoveryMoves, recoveries, clearMoves, uphillDiverge;
    private int lastExpansionCount;
    private boolean recovering;
    private boolean robotRecovery;
    private boolean uphillRecovery;
    private boolean concavityLatch;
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
        cursor = stalled = recoveryMoves = recoveries = clearMoves = uphillDiverge = 0;
        bestDistance = Integer.MAX_VALUE;
        recovering = false;
        robotRecovery = false;
        uphillRecovery = false;
        concavityLatch = false;
        reason = "NONE";
        lastExpansionCount = 0;
    }

    public int getLastExpansionCount() { return lastExpansionCount; }
    public boolean isRecovering() { return recovering; }
    public String getLastReason() { return reason; }

    public void moveTo(MapLocation goal) throws GameActionException {
        lastExpansionCount = 0;
        if (goal == null) return;
        if (target == null || goal.distanceSquaredTo(target) > 4) {
            reset();
            target = goal;
            learner.reset(goal);
            remember(rc.getLocation());
            bestDistance = rc.getLocation().distanceSquaredTo(goal);
        } else if (!goal.equals(target)) {
            // Minor target shift (e.g. adjacent cheese pile or moving target):
            // keep visit history, recovery state, and BugNav handedness to prevent ping-ponging.
            target = goal;
            learner.reset(goal);
            bestDistance = Math.min(bestDistance, rc.getLocation().distanceSquaredTo(goal));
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
        int hBefore = learner.estimate(before);
        boolean proposalDownhill = executable(proposal)
                && learner.estimate(before.add(proposal)) < hBefore;
        boolean wasWallFollowing = !recovering && bug.isWallFollowing();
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
        boolean bugWentUphill = wasWallFollowing && !recovering
                && learner.estimate(after) >= hBefore && proposalDownhill;
        recordMove(after, goal, bugWentUphill);
    }

    private void recordMove(MapLocation after, MapLocation goal) throws GameActionException {
        recordMove(after, goal, false);
    }

    private void recordMove(MapLocation after, MapLocation goal, boolean bugWentUphill) throws GameActionException {
        stalled = 0;
        int distance = after.distanceSquaredTo(goal);
        boolean progress = distance < bestDistance;
        bestDistance = Math.min(bestDistance, distance);
        if (progress) {
            concavityLatch = false;
            uphillDiverge = 0;
        }
        // Progress starts a fresh visit window; normal backtracking after a
        // productive detour must not inherit old repeated-cell counts.
        if (progress && !recovering) {
            Arrays.fill(recent, -1);
            cursor = 0;
        }
        int visits = occurrences(recent, cell(after));
        remember(after);
        if (!recovering) {
            if (visits >= REVISIT_TRIGGER && !progress) {
                enterRecovery("REVISIT");
            } else if (UPHILL_DIVERGE_TRIGGER > 0 && !concavityLatch && bugWentUphill && !progress) {
                if (++uphillDiverge >= UPHILL_DIVERGE_TRIGGER) {
                    enterRecovery("UPHILL");
                }
            } else {
                uphillDiverge = 0;
            }
        } else {
            recoveryMoves++;
            if (uphillRecovery && progress) {
                // Probe succeeded in improving bestDistance; promote to normal recovery.
                uphillRecovery = false;
            }
            // If LRTA* oscillates without progress, or an UPHILL probe fails to improve
            // bestDistance within UPHILL_PROBE_BUDGET moves, abort back to BugNav and
            // latch concavity protection until distance progress resumes.
            if ((visits >= LRTA_BAILOUT_REVISITS && !progress)
                    || (uphillRecovery && recoveryMoves >= UPHILL_PROBE_BUDGET)) {
                if (uphillRecovery) concavityLatch = true;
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
        uphillRecovery = false;
        uphillDiverge = 0;
        bug.reset();
        Arrays.fill(recent, -1);
        cursor = 0;
        remember(after);
    }

    private void enterRecovery(String cause) {
        recovering = true;
        reason = cause;
        robotRecovery = "ROBOT_BLOCK".equals(cause);
        uphillRecovery = "UPHILL".equals(cause);
        recoveries++;
        recoveryMoves = clearMoves = stalled = uphillDiverge = 0;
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
