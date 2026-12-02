package bubble;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class VisitBubbleResetTest {
    @Test public void resetDoesNotKeepOldPenalties() {
        VisitBubble b = new VisitBubble(50, 50);
        b.visit(25, 25);
        assertEquals(2, b.get(25 + 25 * 50));
        b.clear();
        assertEquals(0, b.get(25 + 25 * 50));
        b.visit(25, 25);
        assertEquals(2, b.get(25 + 25 * 50));
    }

    @Test public void manyResetsKeepWorking() {
        VisitBubble b = new VisitBubble(4, 4);
        for (int i = 0; i < 8300; i++) {
            b.clear();
            assertEquals(0, b.get(5));
            b.visit(1, 1);
            assertEquals(2, b.get(5));
        }
    }
}
