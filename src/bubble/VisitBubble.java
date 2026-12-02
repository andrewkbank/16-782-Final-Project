package bubble;

import java.util.Arrays;

/** Small, capped penalties around cells visited by the current rat. */
public final class VisitBubble {
    private static final int MAX_PENALTY = 4;
    private final int width, height;

    // High bits: current target number. Low three bits: visit penalty (0..4).
    // This avoids clearing the entire map every time the target changes.
    private final char[] cells;
    private int generation = 1;
    private int lastCell = -1;

    public VisitBubble(int width, int height) {
        this.width = width;
        this.height = height;
        cells = new char[width * height];
    }

    // Each new position adds +2 to itself and +1 to adjacent cells.
    public void visit(int x, int y) {
        int cell = y * width + x;
        if (cell == lastCell) return; // Waiting is not another visit.
        lastCell = cell;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int nx = x + dx, ny = y + dy;
                if (nx < 0 || nx >= width || ny < 0 || ny >= height) continue;
                int i = ny * width + nx;
                int amount = dx == 0 && dy == 0 ? 2 : 1;
                int newValue = Math.min(MAX_PENALTY, get(i) + amount);
                cells[i] = (char) ((generation << 3) | newValue);
            }
        }
    }

    public int get(int cell) {
        int value = cells[cell];
        return (value >>> 3) == generation ? value & 7 : 0;
    }

    public void clear() {
        lastCell = -1;
        generation++; // Constant-time reset: old cells now count as zero.
        if (generation == 8192) { // Unlikely: more than 8,000 goal changes.
            Arrays.fill(cells, (char) 0);
            generation = 1;
        }
    }
}
