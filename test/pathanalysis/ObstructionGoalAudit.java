package pathanalysis;

import battlecode.common.*;
import battlecode.world.*;
import java.io.File;
import java.nio.file.*;
import java.util.*;

/** Classify the existing hybrid benchmark's goals using the actual serialized maps. */
public final class ObstructionGoalAudit {
    public static void main(String[] args) throws Exception {
        List<String> input = Files.readAllLines(Path.of(args[0]));
        List<String> headers = Arrays.asList(input.get(0).split(","));
        List<String> output = new ArrayList<>();
        output.add("map,robot_id,assignment_round,target_x,target_y,classification");
        Map<String, LiveMap> maps = new HashMap<>();
        Map<String, Integer> counts = new TreeMap<>();
        for (String line : input.subList(1, input.size())) {
            String[] row = line.split(",", -1);
            if (!row[headers.indexOf("group")].equals("suite") || !row[headers.indexOf("planner")].equals("hybrid")) continue;
            String name = row[headers.indexOf("map")];
            LiveMap map = maps.get(name);
            if (map == null) { map = GameMapIO.loadMap(name, new File("maps"), true); maps.put(name, map); }
            int x = Integer.parseInt(row[headers.indexOf("target_x")]);
            int y = Integer.parseInt(row[headers.indexOf("target_y")]);
            MapLocation target = new MapLocation(x, y);
            int index = map.locationToIndex(target);
            String category = "reachable";
            if (map.getWallArray()[index]) category = "wall";
            else if (map.getDirtArray()[index]) category = "dirt";
            else {
                for (RobotInfo body : map.getInitialBodies()) {
                    if (Arrays.asList(body.getType().getAllTypeLocations(body.getLocation())).contains(target)) {
                        category = body.getType() == UnitType.RAT_KING ? "king_footprint" : "initial_body";
                        break;
                    }
                }
            }
            boolean reachable = !row[headers.indexOf("optimal_steps")].isEmpty();
            if (category.equals("reachable") && !reachable) category = "disconnected_free_tile";
            if (!category.equals("reachable") && reachable) throw new AssertionError("Unexpected reachable blocked goal: " + line);
            counts.merge(category, 1, Integer::sum);
            output.add(name + "," + row[headers.indexOf("robot_id")] + "," + row[headers.indexOf("assignment_round")]
                    + "," + x + "," + y + "," + category);
        }
        Path destination = Path.of(args[1]);
        Files.createDirectories(destination.getParent());
        Files.write(destination, output);
        System.out.println(counts);
    }
}
