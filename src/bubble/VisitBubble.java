package bubble;

import java.util.Arrays;

/** Small, capped penalties around cells visited by the current rat. */
public final class VisitBubble {
    private static final int MAX_PENALTY = 6;
    private final int width, height;
    private final byte[] penalty;
    private int lastCell = -1;

    public VisitBubble(int width, int height) {
        this.width = width;
        this.height = height;
        penalty = new byte[width * height];
    }

    // Each new position adds +3 to itself and +1 to adjacent cells.
    public void visit(int x, int y) {
        int cell = y * width + x;
        if (cell == lastCell) return; // Do not charge extra for waiting.
        lastCell = cell;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int nx = x + dx, ny = y + dy;
                if (nx < 0 || nx >= width || ny < 0 || ny >= height) continue;
                int i = ny * width + nx;
                int amount = dx == 0 && dy == 0 ? 3 : 1;
                penalty[i] = (byte) Math.min(MAX_PENALTY, penalty[i] + amount);
            }
        }
    }

    public int get(int cell) { return penalty[cell]; }

    public void clear() {
        Arrays.fill(penalty, (byte) 0);
        lastCell = -1;
    }
}
