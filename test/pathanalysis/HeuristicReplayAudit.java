package pathanalysis;

import battlecode.schema.*;
import battlecode.world.GameMapIO;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.GZIPInputStream;
import java.awt.Color;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

/** Audits actual recorded indicators and verifies that the views do not change behavior. */
public final class HeuristicReplayAudit {
    // Generated Turn.actions accepts Table, although indicator dots are structs.
    // Decode the union's two inline ints without interpreting a table vtable.
    private static final class DotView extends com.google.flatbuffers.Table {
        @Override protected void __reset(int position, ByteBuffer buffer) { bb_pos = position; bb = buffer; }
        int loc() { return bb.getInt(bb_pos); }
        int colorHex() { return bb.getInt(bb_pos + 4); }
    }
    record Frame(int round, int id, int x, int y, int dir, int move, int turn, int action,
                 int bytecodes, String text, int[] dots, int dotCount) {}
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]), report = Path.of(args[2]);
        var map = GameMapIO.loadMap(args[1], new File("maps"), true);
        int cells = map.getWidth() * map.getHeight();
        List<Frame> control = read(dir.resolve("00-control.bc26"), cells);
        List<Frame> full = read(dir.resolve("01-full.bc26"), cells);
        List<Frame> updates = read(dir.resolve("02-updates.bc26"), cells);
        check(control.size() == full.size() && full.size() == updates.size(), "Different turn counts");
        Set<Integer> highlighted = new HashSet<>();
        for (Frame f : full) if (f.text.startsWith("LRTA_DEBUG")) highlighted.add(f.id);
        check(highlighted.size() == 1, "Expected one highlighted team-A rat");
        long fullDots = 0, updateDots = 0; int frames = 0, peak = 0;
        Files.createDirectories(report);
        try (var out = Files.newBufferedWriter(report.resolve("frames.csv"))) {
            out.write("round,robot_id,x,y,expanded,raised,h0,heuristic_hash,full_dots,updated_dots,bytecodes\n");
            for (int i = 0; i < full.size(); i++) {
                Frame c = control.get(i), f = full.get(i), u = updates.get(i);
                same(c, f); same(c, u);
                check(c.dotCount == 0, "Control has dots");
                check(f.bytecodes < 17500, "Bytecode limit reached");
                peak = Math.max(peak, f.bytecodes);
                if (!highlighted.contains(f.id)) {
                    check(f.dotCount == 0 && u.dotCount == 0, "Overlay on another robot"); continue;
                }
                boolean debug = f.text.startsWith("LRTA_DEBUG");
                boolean assignment = f.text.startsWith("PATH_TARGET:");
                check(debug || assignment, "Missing frame metadata");
                int raised = debug ? number(f.text, "raised") : 0;
                check(f.dotCount == cells, "Full view must cover every tile");
                check(u.dotCount == raised, "Update view must contain exactly the raised cells");
                if (u.dots != null) for (int cell = 0; cell < cells; cell++) {
                    if (u.dots[cell] >= 0) check(u.dots[cell] == f.dots[cell], "Views use different colors");
                }
                frames++; fullDots += f.dotCount; updateDots += u.dotCount;
                out.write(f.round + "," + f.id + "," + f.x + "," + f.y + ","
                    + (debug ? number(f.text, "k") : 0) + "," + raised + ","
                    + (debug ? number(f.text, "h0") : "") + ","
                    + (debug ? number(f.text, "hash") : "") + "," + f.dotCount + "," + u.dotCount + "," + f.bytecodes + "\n");
            }
        }
        check(updateDots > 0, "No learning observed");
        String result = String.format(Locale.ROOT,
            "map,highlighted_frames,full_dots,updated_dots,peak_bytecodes,identical_trajectories,identical_heuristics,identical_bytecodes\n%s,%d,%d,%d,%d,true,true,true\n",
            args[1], frames, fullDots, updateDots, peak);
        Files.writeString(report.resolve("audit.csv"), result);
        legend(report.getParent().resolve("legend.png"));
        System.out.print(result);
    }
    private static void same(Frame a, Frame b) {
        check(a.round == b.round && a.id == b.id && a.x == b.x && a.y == b.y && a.dir == b.dir
            && a.move == b.move && a.turn == b.turn && a.action == b.action, "Replay behavior differs");
        check(a.bytecodes == b.bytecodes, "Debug modes have different bytecode costs");
        check(a.text.replaceAll("mode=[012]", "mode=X").equals(b.text.replaceAll("mode=[012]", "mode=X")),
            "Search/heuristic metadata differs");
    }
    private static int number(String s, String key) {
        Matcher m = Pattern.compile("(?:^| )" + key + "=(-?\\d+)").matcher(s);
        check(m.find(), "Missing " + key); return Integer.parseInt(m.group(1));
    }
    private static List<Frame> read(Path path, int cells) throws Exception {
        byte[] data;
        try (var in = new GZIPInputStream(Files.newInputStream(path))) { data = in.readAllBytes(); }
        GameWrapper game = GameWrapper.getRootAsGameWrapper(ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN));
        List<Frame> result = new ArrayList<>();
        for (int e = 0; e < game.eventsLength(); e++) {
            EventWrapper event = game.events(e); if (event.eType() != Event.Round) continue;
            Round round = (Round) event.e(new Round());
            for (int t = 0; t < round.turnsLength(); t++) {
                Turn turn = round.turns(t); String text = ""; int[] dots = null; int count = 0;
                for (int a = 0; a < turn.actionsLength(); a++) {
                    if (turn.actionsType(a) == Action.IndicatorStringAction) {
                        text = ((IndicatorStringAction) turn.actions(new IndicatorStringAction(), a)).value();
                    } else if (turn.actionsType(a) == Action.IndicatorDotAction) {
                        if (dots == null) { dots = new int[cells]; Arrays.fill(dots, -1); }
                        DotView dot = (DotView) turn.actions(new DotView(), a);
                        check(dot.loc() >= 0 && dot.loc() < cells, "Dot outside map");
                        check(dots[dot.loc()] == -1, "Duplicate tile dot");
                        dots[dot.loc()] = dot.colorHex(); count++;
                    }
                }
                result.add(new Frame(round.roundId(), turn.robotId(), turn.x(), turn.y(), turn.dir(),
                    turn.moveCooldown(), turn.turningCooldown(), turn.actionCooldown(), turn.bytecodesUsed(), text, dots, count));
            }
        }
        return result;
    }
    private static void check(boolean ok, String message) { if (!ok) throw new IllegalStateException(message); }
    private static void legend(Path file) throws Exception {
        BufferedImage image = new BufferedImage(950, 160, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics(); g.setColor(Color.WHITE); g.fillRect(0, 0, 950, 160);
        g.setColor(Color.BLACK); g.drawString("POST-backup h relative to h0 at the search origin. h0 is printed in the robot indicator.", 16, 22);
        for (int d = -8; d <= 8; d++) {
            int r = d <= 0 ? 240 + 25 * d : 240;
            int green = d <= 0 ? 240 + 17 * d : 240 - 24 * d;
            int b = d <= 0 ? 240 - d : 240 - 26 * d;
            int x = 16 + (d + 8) * 52;
            g.setColor(new Color(r, green, b)); g.fillRect(x, 38, 50, 35);
            g.setColor(Color.BLACK); g.drawString((d > 0 ? "+" : "") + d, x + 15, 92);
        }
        g.drawString("Blue = lower h; white = h0; red = higher h. Values beyond +/-8 saturate. Known walls = gray.", 16, 118);
        g.drawString("White lines = selected lookahead path; cyan = actual step; magenta cross = target. Updated-only dots = numeric h increases.", 16, 143);
        g.dispose(); ImageIO.write(image, "png", file.toFile());
    }
}
