package bubble;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class VisitBubbleTest {
    @Test public void bubbleIsCappedAndDoesNotAccumulateWhileWaiting() {
        VisitBubble b = new VisitBubble(5, 5);
        b.visit(2, 2);
        assertEquals(3, b.get(2 + 2 * 5));
        assertEquals(1, b.get(1 + 1 * 5));
        b.visit(2, 2);
        assertEquals(3, b.get(2 + 2 * 5));
        for (int i = 0; i < 20; i++) { b.visit(2, 1); b.visit(2, 2); }
        assertEquals(6, b.get(2 + 2 * 5));
        b.clear();
        assertEquals(0, b.get(2 + 2 * 5));
    }

    @Test public void edgeDoesNotWrapAround() {
        VisitBubble b = new VisitBubble(5, 5);
        b.visit(0, 0);
        assertEquals(3, b.get(0));
        assertEquals(1, b.get(1));
        assertEquals(0, b.get(4));
    }
}
