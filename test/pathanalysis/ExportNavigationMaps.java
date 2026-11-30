package pathanalysis;

import battlecode.common.*;
import battlecode.world.*;
import java.io.File;
import java.nio.file.*;
import java.util.*;

/** Export actual serialized terrain and initial king footprints for replay plots. */
public final class ExportNavigationMaps {
    public static void main(String[] args) throws Exception {
        List<String> maps = new ArrayList<>();
        File[] files = new File("maps").listFiles((dir, name) -> name.endsWith(".map26"));
        Arrays.sort(files, Comparator.comparing(File::getName));
        for (File file : files) {
            String name = file.getName().replace(".map26", "");
            LiveMap map = GameMapIO.loadMap(name, new File("maps"), true);
            List<Integer> walls = new ArrayList<>(), dirt = new ArrayList<>(), kings = new ArrayList<>();
            for (int i = 0; i < map.getWidth() * map.getHeight(); i++) {
                if (map.getWallArray()[i]) walls.add(i);
                if (map.getDirtArray()[i]) dirt.add(i);
            }
            for (RobotInfo body : map.getInitialBodies()) {
                for (MapLocation cell : body.getType().getAllTypeLocations(body.getLocation()))
                    if (map.onTheMap(cell)) kings.add(map.locationToIndex(cell));
            }
            maps.add("\"" + name + "\":{\"width\":" + map.getWidth() + ",\"height\":" + map.getHeight()
                    + ",\"walls\":" + walls + ",\"dirt\":" + dirt + ",\"kings\":" + kings + "}");
        }
        Path output = Path.of(args[0]);
        Files.createDirectories(output.getParent());
        Files.writeString(output, "{" + String.join(",", maps) + "}\n");
    }
}
