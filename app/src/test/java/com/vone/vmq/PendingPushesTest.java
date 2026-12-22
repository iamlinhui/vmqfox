package com.vone.vmq;

import android.content.Context;

import org.robolectric.RuntimeEnvironment;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.UUID;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class PendingPushesTest {
    private Context context;

    @Before public void reset() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("monitor_outbox", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test public void survivesRecreationWithStableEventIdAndRemovesOnlyAcknowledgedItem() {
        PendingPushes queue = new PendingPushes(context);
        assertTrue(queue.add("1", "1.00", "notification-1"));
        PendingPushes.Item first = queue.first();
        assertNotNull(first);
        UUID.fromString(first.eventId);
        assertEquals(first.eventId, new PendingPushes(context).first().eventId);
        assertEquals("1.00", first.price);
        assertTrue(queue.add("1", "1.00", "notification-2"));
        assertFalse(queue.add("1", "1.00", "notification-1"));
        assertFalse(queue.remove("nonexistent"));
        assertEquals(first.eventId, queue.first().eventId);
        assertTrue(queue.remove(first.eventId));
        assertNotEquals(first.eventId, new PendingPushes(context).first().eventId);
    }

    @Test public void independentEventsWithoutFingerprintRemainSeparate() {
        PendingPushes queue = new PendingPushes(context);
        assertTrue(queue.add("2", "2.00", null));
        assertTrue(queue.add("2", "2.00", null));
        String first = queue.first().eventId;
        assertTrue(queue.remove(first));
        assertNotEquals(first, queue.first().eventId);
    }
}
