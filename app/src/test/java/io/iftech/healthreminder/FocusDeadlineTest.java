package io.iftech.healthreminder;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public final class FocusDeadlineTest {
    @Test public void changingWallClockCannotExtendCountdown() {
        FocusDeadline deadline = FocusDeadline.read("60000:30000:3");
        assertEquals(5000, deadline.remaining(10000, 25000, 3));
        assertEquals(0, deadline.remaining(10000, 30000, 3));
        assertEquals(0, deadline.remaining(60000, 29000, 3));
    }

    @Test public void restartEndsFocusAndOldTimersStillDecodeWithoutADeadline() {
        FocusDeadline deadline = FocusDeadline.read("60000:30000:3");
        assertEquals("60000:30000:3", deadline.encode());
        assertEquals(0, deadline.remaining(10000, 20000, 4));
        assertNull(FocusDeadline.read(""));
        assertNull(FocusDeadline.read("broken:value"));
    }

    @Test public void lateWakeDoesNotInflateSavedTime() {
        FocusDeadline deadline = FocusDeadline.read("60000:30000:3");
        assertEquals(40000, deadline.recordedEnd(20000, 40000));
        assertEquals(60000, deadline.recordedEnd(20000, 85000));
        assertEquals(20001, deadline.recordedEnd(20000, 10000));
    }
}
