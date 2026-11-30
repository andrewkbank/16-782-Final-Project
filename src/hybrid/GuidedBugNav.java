package hybrid;

import lrta.LearningRealTimeAStar;

import battlecode.common.Direction;
import battlecode.common.GameActionException;
import battlecode.common.MapLocation;
import battlecode.common.RobotController;
import battlecode.common.RobotInfo;

/**
 * Hybrid-only Bugnav with learned initial handedness and explicit failure events.
 *
 * <p>Adapted from Ivan Geffner's BC26 {@code basic51/BugNav.java}, commit
 * 70b3f40cebefcca9dc858771715d78088e7ae520:
 * https://github.com/IvanGeffner/BC26/blob/70b3f40cebefcca9dc858771715d78088e7ae520/basic51/BugNav.java
 *
 * <p>The obstacle/rotation/reset logic is kept intentionally close to the
 * upstream implementation. The movement primitive is specialized for this
 * project: the rat turns toward the selected direction, re-checks that a
 * forward move is legal, and only then moves forward.
 */
final class GuidedBugNav {
    private static final int INF = 1_000_000;
    private static final int MAX_TURNS_MOVING_TO_OBSTACLE = 3;

    private final RobotController rc;
    private final LearningRealTimeAStar learner;
    String failure;
    boolean robotBlocked;
    private int robotBlocks;
    // Direct-address loop history avoids HashSet collision/treeification spikes
    // when many boundary cells share the low bits of Bugnav's packed key.
    private final String emptyStates;
    private final StringBuilder states;

    private int turnsMovingToObstacle;
    private Boolean rotateRight = true;
    private MapLocation lastObstacleFound;
    private int minDistToTarget = INF;
    private MapLocation previousTarget;
    Direction suggestedDirection;

    GuidedBugNav(RobotController rc, LearningRealTimeAStar learner) {
        this.rc = rc;
        this.learner = learner;
        emptyStates = String.valueOf((char) 0).repeat(rc.getMapWidth() * rc.getMapHeight() * 18);
        states = new StringBuilder(emptyStates);
    }

    public void moveTo(MapLocation target) throws GameActionException {
        failure = null;
        robotBlocked = false;
        if (target == null || rc.getLocation().equals(target)) {
            return;
        }
        if (!rc.isMovementReady()) {
            return;
        }

        int distanceBetweenTargets = 0;
        if (previousTarget == null) {
            resetPathfinding(true);
        } else {
            distanceBetweenTargets = previousTarget.distanceSquaredTo(target);
        }
        previousTarget = target;

        if (distanceBetweenTargets > 2) {
            resetPathfinding(true);
        } else if (distanceBetweenTargets > 0) {
            resetPathfinding(false);
        }

        checkForLoop();
        if (failure != null) return;

        MapLocation current = rc.getLocation();
        int distance = current.distanceSquaredTo(target);
        if (distance < minDistToTarget) {
            resetPathfinding(false);
            minDistToTarget = distance;
        }

        Direction direction = current.directionTo(target);
        if (lastObstacleFound != null) {
            direction = current.directionTo(lastObstacleFound);
        }

        if (canStep(direction)) {
            robotBlocks = 0;
            if (step(direction) && lastObstacleFound != null) {
                turnsMovingToObstacle++;
                lastObstacleFound = rc.getLocation().add(direction);
                if (turnsMovingToObstacle >= MAX_TURNS_MOVING_TO_OBSTACLE
                        || !rc.onTheMap(lastObstacleFound)) {
                    resetPathfinding(false);
                }
            }
            return;
        }
        turnsMovingToObstacle = 0;
        MapLocation intended = current.add(direction);
        boolean occupied = rc.onTheMap(intended) && rc.canSenseLocation(intended)
                && rc.sensePassability(intended) && rc.isLocationOccupied(intended);
        if (occupied && HybridNavigator.TREAT_KING_AS_WALL) {
            RobotInfo occupant = rc.senseRobotAtLocation(intended);
            if (occupant != null && occupant.getType() == battlecode.common.UnitType.RAT_KING) {
                occupied = false; // Let BugNav wall-follow around stationary 3x3 kings.
            }
        }
        robotBlocked = occupied;
        if (robotBlocked) {
            robotBlocks++;
            if (robotBlocks >= HybridNavigator.ROBOT_BLOCK_PATIENCE) failure = "ROBOT_BLOCK";
            return; // Wait up to ROBOT_BLOCK_PATIENCE-1 eligible decisions before recovery.
        }
        robotBlocks = 0;
        chooseWallFollowSide();
        if (rotateRight == null) { failure = "SCAN_EXHAUSTED"; return; }

        // Try both wall-follow directions if the map edge forces a side swap.
        for (int i = 0; i < 16; i++) {
            if (canStep(direction)) {
                step(direction);
                return;
            }

            MapLocation blocked = current.add(direction);
            if (!rc.onTheMap(blocked.add(direction))) {
                rotateRight = !rotateRight;
            } else {
                lastObstacleFound = blocked;
            }
            direction = rotateRight ? direction.rotateRight() : direction.rotateLeft();
        }
        failure = "SCAN_EXHAUSTED";
    }

    public void reset() {
        previousTarget = null;
        robotBlocks = 0;
        resetPathfinding(true);
    }

    boolean isWallFollowing() {
        return lastObstacleFound != null;
    }

    private boolean canStep(Direction direction) {
        return direction != null
                && direction != Direction.CENTER
                && rc.isMovementReady()
                && rc.canMove(direction)
                && (rc.getDirection() == direction
                    || (rc.isTurningReady() && rc.canTurn(direction)));
    }

    private boolean step(Direction direction) throws GameActionException {
        if (!canStep(direction)) {
            return false;
        }

        if (rc.getDirection() != direction) {
            if (!rc.isTurningReady() || !rc.canTurn(direction)) {
                return false;
            }
            rc.turn(direction);
        }

        // Turning can change the legality/cooldown state, so never rely only on
        // the earlier directional check.
        if (rc.isMovementReady() && rc.canMoveForward()) {
            rc.moveForward();
            return true;
        }
        return false;
    }

    private void resetPathfinding(boolean resetRotation) {
        lastObstacleFound = null;
        minDistToTarget = INF;
        turnsMovingToObstacle = 0;
        states.replace(0, emptyStates.length(), emptyStates);
        // Reset ends the encounter: consult learned values at the next hit.
        rotateRight = null;
    }

    private void checkForLoop() {
        if (lastObstacleFound == null) {
            return;
        }

        int side = Boolean.FALSE.equals(rotateRight) ? 1 : 0;
        Direction obstacleDirection = rc.getLocation().directionTo(lastObstacleFound);
        int code = (rc.getLocation().y * rc.getMapWidth() + rc.getLocation().x) * 18
                + side * 9 + obstacleDirection.ordinal();
        if (states.charAt(code) != 0) failure = "LOOP";
        else states.setCharAt(code, (char) 1);
    }

    private void chooseWallFollowSide() {
        if (rotateRight != null) {
            return;
        }

        MapLocation current = rc.getLocation();
        Direction direct = current.directionTo(previousTarget);
        Direction left = direct;
        Direction right = direct;
        MapLocation leftLocation = current;
        MapLocation rightLocation = current;

        for (int i = 0; i < 8; i++) {
            left = left.rotateLeft();
            leftLocation = current.add(left);
            if (canStep(left)) {
                break;
            }
        }
        for (int i = 0; i < 8; i++) {
            right = right.rotateRight();
            rightLocation = current.add(right);
            if (canStep(right)) {
                break;
            }
        }

        boolean leftLegal = canStep(left), rightLegal = canStep(right);
        if (!leftLegal && !rightLegal) return;
        if (!leftLegal) { rotateRight = true; return; }
        if (!rightLegal) { rotateRight = false; return; }
        int leftValue = learner.estimate(leftLocation);
        int rightValue = learner.estimate(rightLocation);
        if (leftValue == rightValue) {
            if (suggestedDirection != null) {
                if (suggestedDirection == left && suggestedDirection != right) { rotateRight = false; return; }
                if (suggestedDirection == right && suggestedDirection != left) { rotateRight = true; return; }
            }
            rotateRight = leftLocation.distanceSquaredTo(previousTarget) >= rightLocation.distanceSquaredTo(previousTarget);
        } else {
            rotateRight = leftValue > rightValue;
        }
    }
}
