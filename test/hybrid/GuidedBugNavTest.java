package hybrid;

import battlecode.common.*;
import lrta.LearningRealTimeAStar;
import org.junit.Test;
import java.lang.reflect.*;
import java.util.*;
import static org.junit.Assert.*;

public class GuidedBugNavTest {
    private static class World implements InvocationHandler {
        MapLocation location = new MapLocation(5, 5);
        Direction facing = Direction.NORTH;
        boolean ready = true, turning = true;
        final Set<MapLocation> walls = new HashSet<>(), robots = new HashSet<>(), kings = new HashSet<>();
        RobotController controller() {
            return (RobotController) Proxy.newProxyInstance(RobotController.class.getClassLoader(),
                    new Class<?>[]{RobotController.class}, this);
        }
        boolean onMap(MapLocation p) { return p.x >= 0 && p.y >= 0 && p.x < 20 && p.y < 20; }
        boolean legal(Direction d) {
            MapLocation p = location.add(d);
            return ready && d != Direction.CENTER && onMap(p)
                    && !walls.contains(p) && !robots.contains(p) && !kings.contains(p);
        }
        public Object invoke(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "getMapWidth", "getMapHeight" -> 20;
                case "getTeam" -> Team.A;
                case "getLocation" -> location;
                case "getDirection" -> facing;
                case "isMovementReady" -> ready;
                case "isTurningReady", "canTurn" -> turning;
                case "onTheMap", "canSenseLocation" -> onMap((MapLocation) args[0]);
                case "sensePassability" -> !walls.contains(args[0]);
                case "isLocationOccupied" -> robots.contains(args[0]) || kings.contains(args[0]);
                case "senseRobotAtLocation" -> {
                    MapLocation loc = (MapLocation) args[0];
                    if (kings.contains(loc)) {
                        yield new RobotInfo(1, Team.A, UnitType.RAT_KING, 100, loc, Direction.NORTH, 0, 0, null);
                    }
                    if (robots.contains(loc)) {
                        yield new RobotInfo(2, Team.B, UnitType.BABY_RAT, 10, loc, Direction.SOUTH, 0, 0, null);
                    }
                    yield null;
                }
                case "canMove" -> legal((Direction) args[0]);
                case "canMoveForward" -> legal(facing);
                case "turn" -> { facing = (Direction) args[0]; yield null; }
                case "moveForward" -> { location = location.add(facing); yield null; }
                default -> throw new UnsupportedOperationException(method.getName());
            };
        }
    }

    private static void field(Object object, String name, Object value) throws Exception {
        Field f = object.getClass().getDeclaredField(name); f.setAccessible(true); f.set(object, value);
    }
    private static Object field(Object object, String name) throws Exception {
        Field f = object.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(object);
    }

    @Test public void learnedValuesSelectSideAndRemainStickyWithinEncounter() throws Exception {
        World w = new World(); w.walls.add(new MapLocation(5, 6));
        RobotController rc = w.controller();
        LearningRealTimeAStar learner = new LearningRealTimeAStar(rc);
        MapLocation goal = new MapLocation(5, 10); learner.reset(goal);
        StringBuilder values = (StringBuilder) field(learner, "adaptiveHeuristic");
        values.setCharAt(6 * 20 + 6, (char) 31); // penalize clockwise NE
        GuidedBugNav bug = new GuidedBugNav(rc, learner);
        bug.moveTo(goal);
        assertEquals(new MapLocation(4, 6), w.location);
        assertEquals(Boolean.FALSE, field(bug, "rotateRight"));
        values.setCharAt(6 * 20 + 4, (char) 50);
        Method choose = GuidedBugNav.class.getDeclaredMethod("chooseWallFollowSide");
        choose.setAccessible(true); choose.invoke(bug);
        assertEquals(Boolean.FALSE, field(bug, "rotateRight"));
        bug.reset();
        assertNull(field(bug, "rotateRight"));
    }

    @Test public void proposalBreaksEqualEstimateTieInWallFollowSide() throws Exception {
        World w = new World(); w.walls.add(new MapLocation(5, 6));
        RobotController rc = w.controller();
        LearningRealTimeAStar learner = new LearningRealTimeAStar(rc);
        MapLocation goal = new MapLocation(5, 10); learner.reset(goal);
        GuidedBugNav bug = new GuidedBugNav(rc, learner);
        bug.suggestedDirection = Direction.NORTHWEST;
        bug.moveTo(goal);
        assertEquals(new MapLocation(4, 6), w.location);
        assertEquals(Boolean.FALSE, field(bug, "rotateRight"));
    }

    @Test public void mapEdgeTrapReportsFailedScanDespiteOpenExit() throws Exception {
        World w = new World(); w.location = new MapLocation(0, 5);
        w.walls.add(new MapLocation(0, 3)); w.walls.add(new MapLocation(0, 4));
        RobotController rc = w.controller(); LearningRealTimeAStar learner = new LearningRealTimeAStar(rc);
        MapLocation goal = new MapLocation(0, 2); learner.reset(goal);
        GuidedBugNav bug = new GuidedBugNav(rc, learner);
        bug.moveTo(goal); assertEquals(new MapLocation(1, 4), w.location);
        bug.moveTo(goal); assertEquals("SCAN_EXHAUSTED", bug.failure);
        assertTrue(w.legal(Direction.SOUTH));
    }

    @Test public void movingBabyRatSignalsImmediateRecoveryWhileKingIsWallFollowed() throws Exception {
        World w = new World(); w.robots.add(new MapLocation(5, 6));
        RobotController rc = w.controller(); LearningRealTimeAStar learner = new LearningRealTimeAStar(rc);
        MapLocation goal = new MapLocation(5, 10); learner.reset(goal);
        GuidedBugNav bug = new GuidedBugNav(rc, learner);
        bug.moveTo(goal);
        assertTrue(bug.robotBlocked);
        assertEquals("ROBOT_BLOCK", bug.failure);
        assertEquals(new MapLocation(5, 5), w.location);

        // Stationary Rat King should be wall-followed by BugNav without ROBOT_BLOCK recovery.
        World kw = new World(); kw.kings.add(new MapLocation(5, 6));
        RobotController krc = kw.controller(); LearningRealTimeAStar klearner = new LearningRealTimeAStar(krc);
        klearner.reset(goal);
        GuidedBugNav kbug = new GuidedBugNav(krc, klearner);
        kbug.moveTo(goal);
        assertFalse(kbug.robotBlocked);
        assertNull(kbug.failure);
        assertNotEquals(new MapLocation(5, 5), kw.location);
    }

    @Test public void babyRatBlockingWallFollowScanTriggersRobotBlock() throws Exception {
        World w = new World();
        w.walls.add(new MapLocation(5, 6));   // Wall directly north (initial obstacle)
        w.robots.add(new MapLocation(6, 6));  // Moving baby rat on NE wall-follow step
        RobotController rc = w.controller();
        LearningRealTimeAStar learner = new LearningRealTimeAStar(rc);
        MapLocation goal = new MapLocation(5, 10); learner.reset(goal);
        GuidedBugNav bug = new GuidedBugNav(rc, learner);
        field(bug, "previousTarget", goal);
        field(bug, "minDistToTarget", 1);
        field(bug, "lastObstacleFound", new MapLocation(5, 6));
        field(bug, "rotateRight", Boolean.TRUE);
        bug.moveTo(goal);
        assertTrue(bug.robotBlocked);
        assertEquals("ROBOT_BLOCK", bug.failure);
        assertEquals(new MapLocation(5, 5), w.location);
    }

    @Test public void repeatedStateSignalsBeforeHistoryIsErased() throws Exception {
        World w = new World(); RobotController rc = w.controller();
        LearningRealTimeAStar learner = new LearningRealTimeAStar(rc);
        GuidedBugNav bug = new GuidedBugNav(rc, learner);
        field(bug, "lastObstacleFound", new MapLocation(5, 6));
        Method check = GuidedBugNav.class.getDeclaredMethod("checkForLoop"); check.setAccessible(true);
        check.invoke(bug); assertNull(bug.failure);
        check.invoke(bug); assertEquals("LOOP", bug.failure);
        assertNotNull(field(bug, "lastObstacleFound"));
    }

    @Test public void recoveryHandsBackAfterEscapeDespiteMovementCooldownAndKeepsLearning() throws Exception {
        World w = new World();
        HybridNavigator hybrid = new HybridNavigator(w.controller());
        LearningRealTimeAStar learner = (LearningRealTimeAStar) field(hybrid, "learner");
        MapLocation goal = new MapLocation(5, 15); learner.reset(goal);
        StringBuilder values = (StringBuilder) field(learner, "adaptiveHeuristic");
        values.setCharAt(0, (char) 42);
        Method enter = HybridNavigator.class.getDeclaredMethod("enterRecovery", String.class);
        Method record = HybridNavigator.class.getDeclaredMethod("recordMove", MapLocation.class, MapLocation.class);
        enter.setAccessible(true); record.setAccessible(true);
        enter.invoke(hybrid, "LOOP");
        w.ready = false; // Engine sets movement cooldown after EVERY move.
        for (int i = 1; i <= 4; i++) {
            w.location = new MapLocation(5, 5 + i);
            record.invoke(hybrid, w.location, goal);
            assertEquals(i < 4, hybrid.isRecovering());
        }
        assertEquals(42, values.charAt(0));
        assertNull(field(field(hybrid, "bug"), "rotateRight"));

        // Transient ROBOT_BLOCK recovery hands back after 2 clear moves outside escapeRegion.
        enter.invoke(hybrid, "ROBOT_BLOCK");
        w.location = new MapLocation(5, 10); record.invoke(hybrid, w.location, goal);
        assertTrue(hybrid.isRecovering());
        w.location = new MapLocation(5, 11); record.invoke(hybrid, w.location, goal);
        assertFalse(hybrid.isRecovering());
    }

    @Test public void lrtaOscillationWithoutProgressHandsBackToBugNav() throws Exception {
        World w = new World();
        w.walls.add(new MapLocation(5, 7)); // Block direct path so clearMoves handback cannot trigger.
        HybridNavigator hybrid = new HybridNavigator(w.controller());
        MapLocation goal = new MapLocation(5, 15);
        Method enter = HybridNavigator.class.getDeclaredMethod("enterRecovery", String.class);
        Method record = HybridNavigator.class.getDeclaredMethod("recordMove", MapLocation.class, MapLocation.class);
        enter.setAccessible(true); record.setAccessible(true);
        // Set bestDistance closer than the oscillating pair so neither move counts as progress.
        field(hybrid, "bestDistance", 1);
        enter.invoke(hybrid, "ROBOT_BLOCK");
        w.location = new MapLocation(5, 5); record.invoke(hybrid, w.location, goal);
        w.location = new MapLocation(5, 6); record.invoke(hybrid, w.location, goal);
        w.location = new MapLocation(5, 5); record.invoke(hybrid, w.location, goal);
        w.location = new MapLocation(5, 6); record.invoke(hybrid, w.location, goal);
        assertTrue(hybrid.isRecovering());
        w.location = new MapLocation(5, 5); record.invoke(hybrid, w.location, goal);
        assertFalse(hybrid.isRecovering());
    }

    @Test public void productiveDetourClearsOldRevisitsButOscillationTriggers() throws Exception {
        World w = new World(); HybridNavigator hybrid = new HybridNavigator(w.controller());
        MapLocation goal = new MapLocation(5, 15);
        Method record = HybridNavigator.class.getDeclaredMethod("recordMove", MapLocation.class, MapLocation.class);
        record.setAccessible(true);
        for (int y : new int[]{5, 6, 5, 7, 5, 7}) {
            w.location = new MapLocation(5, y); record.invoke(hybrid, w.location, goal);
            assertFalse(hybrid.isRecovering());
        }
        w.location = new MapLocation(5, 5); record.invoke(hybrid, w.location, goal);
        assertFalse(hybrid.isRecovering());
        w.location = new MapLocation(5, 7); record.invoke(hybrid, w.location, goal);
        assertEquals("REVISIT", hybrid.getLastReason());
        assertTrue(hybrid.isRecovering());
    }

    @Test public void idleAtGoalDoesNotRepeatPreviousExpansionTelemetry() throws Exception {
        World w = new World(); HybridNavigator hybrid = new HybridNavigator(w.controller());
        field(hybrid, "target", w.location);
        field(hybrid, "lastExpansionCount", 9);
        hybrid.moveTo(w.location);
        assertEquals(0, hybrid.getLastExpansionCount());
        assertEquals(new MapLocation(5, 5), w.location);
    }
}
