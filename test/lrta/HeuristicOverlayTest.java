package lrta;

import battlecode.common.*;
import java.lang.reflect.Proxy;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class HeuristicOverlayTest {
    @Test public void renderingIsReadOnlyAndUpdatesMeanNumericalIncreases() throws Exception {
        List<Integer> dots = new ArrayList<>();
        List<String> messages = new ArrayList<>();
        MapLocation[] position = {new MapLocation(1, 1)};
        RobotController rc = (RobotController) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[]{RobotController.class}, (p, method, args) -> {
                if (method.getName().equals("getLocation")) return position[0];
                if (method.getName().equals("setIndicatorDot")) {
                    MapLocation loc = (MapLocation) args[0]; dots.add(loc.y * 4 + loc.x);
                }
                if (method.getName().equals("setIndicatorString")) messages.add((String) args[0]);
                return null;
            });
        HeuristicOverlay overlay = new HeuristicOverlay(rc, 4, 4);
        StringBuilder cached = new StringBuilder("\0".repeat(16));
        byte[] terrain = new byte[16]; terrain[0] = 2;
        int[] state = {5, 6, 7}, parent = {0, 0, 1};
        long[] priority = {0, 0, (5L << 24) | (3L << 12) | 7};
        byte[] status = {3, 3, 1};
        MapLocation target = new MapLocation(3, 3);
        overlay.draw(1, false, target, cached, terrain, state, priority, parent, status, 0, 0);
        assertEquals(16, dots.size());
        assertEquals("\0".repeat(16), cached.toString()); // drawing must not populate the cache
        dots.clear();
        cached.setCharAt(5, (char) 10); cached.setCharAt(6, (char) 5);
        cached.setCharAt(7, (char) 3); // caches the default h=2; NOT a heuristic increase
        String before = cached.toString();
        position[0] = new MapLocation(2, 1);
        overlay.draw(2, true, target, cached, terrain, state, priority, parent, status, 3, 2);
        assertEquals(List.of(5, 6), dots);
        assertEquals(before, cached.toString());
        assertTrue(messages.getLast().contains("raised=2"));
        assertTrue(messages.getLast().contains("g/h/f=2/3/5"));
        assertTrue(messages.getLast().contains("step=EAST"));
        assertTrue(messages.getLast().length() <= GameConstants.INDICATOR_STRING_MAX_LENGTH);
        dots.clear();
        overlay.draw(2, true, target, cached, terrain, state, priority, parent, status, 0, 0);
        assertTrue(dots.isEmpty()); // no ghost updates on the next idle frame
        dots.clear();
        cached.replace(0, 16, "\0".repeat(16));
        overlay.draw(2, false, new MapLocation(0, 0), cached, terrain, state, priority, parent, status, 0, 0);
        assertTrue(dots.isEmpty()); // target resets aren't learning
    }

    @Test public void colorsHaveSharedAnchorAndSaturate() {
        assertEquals(0xF0F0F0, HeuristicOverlay.color(0));
        assertEquals(HeuristicOverlay.color(-8), HeuristicOverlay.color(-100));
        assertEquals(HeuristicOverlay.color(8), HeuristicOverlay.color(100));
        assertNotEquals(HeuristicOverlay.color(-1), HeuristicOverlay.color(0));
        assertNotEquals(HeuristicOverlay.color(1), HeuristicOverlay.color(0));
    }
}
