package com.vone.vmq;

import android.content.Context;
import android.content.SharedPreferences;

import org.robolectric.RuntimeEnvironment;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.List;
import java.util.UUID;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class PendingPushesTest {
    private Context context;
    private SharedPreferences prefs;

    @Before public void reset() {
        context = RuntimeEnvironment.getApplication();
        prefs = context.getSharedPreferences("monitor_outbox", Context.MODE_PRIVATE);
        assertTrue(prefs.edit().clear().commit());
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

    @Test public void receiptHistoryIsNewestFirstAndConfirmsOnlyTheAcknowledgedEvent() {
        PendingPushes writer = new PendingPushes(context);
        PendingPushes reader = new PendingPushes(context);
        assertTrue(reader.recentReceipts().isEmpty());
        assertTrue(writer.add("1", "1.00", "one"));
        String olderId = writer.first().eventId;
        assertTrue(writer.add("1", "1.00", "two"));
        assertFalse(writer.add("1", "1.00", "one"));

        List<PendingPushes.Receipt> before = reader.recentReceipts();
        assertEquals(2, before.size());
        PendingPushes.Receipt newer = before.get(0);
        PendingPushes.Receipt older = before.get(1);
        assertNotEquals(olderId, newer.eventId);
        assertEquals(olderId, older.eventId);
        assertEquals("1", older.type);
        assertEquals("1.00", older.price);
        assertEquals(older.price, newer.price);
        assertTrue(older.receivedAtMillis > 0);
        assertFalse(newer.confirmed);
        assertFalse(older.confirmed);

        assertFalse(reader.remove("nonexistent"));
        assertTrue(reader.remove(olderId));
        assertFalse(reader.remove(olderId));
        List<PendingPushes.Receipt> after = new PendingPushes(context).recentReceipts();
        assertEquals(2, after.size());
        assertEquals(newer.eventId, after.get(0).eventId);
        assertFalse(after.get(0).confirmed);
        assertEquals(olderId, after.get(1).eventId);
        assertEquals(older.receivedAtMillis, after.get(1).receivedAtMillis);
        assertTrue(after.get(1).confirmed);
        assertFalse(before.get(1).confirmed);
        assertEquals(newer.eventId, writer.first().eventId);
    }

    @Test public void capsHistoryWithoutEvictingTheOldestPendingPayment() {
        PendingPushes queue = new PendingPushes(context);
        for (int i = 1; i <= 31; i++) {
            assertTrue(queue.add("2", i + ".00", null));
        }

        List<PendingPushes.Receipt> receipts = queue.recentReceipts();
        assertEquals(30, receipts.size());
        for (int i = 0; i < receipts.size(); i++) {
            assertEquals((31 - i) + ".00", receipts.get(i).price);
        }
        assertEquals("1.00", queue.first().price);
        assertTrue(queue.remove(queue.first().eventId));
        assertEquals("2.00", queue.first().price);
        assertEquals(30, queue.recentReceipts().size());
        assertFalse(queue.recentReceipts().get(29).confirmed);
    }

    @Test public void corruptHistoryCannotBlockLegacyAcknowledgementOrNewPayments() {
        assertTrue(prefs.edit().putString("items", "[{\"eventId\":\"legacy\",\"type\":\"1\",\"price\":\"1.00\"}]")
                .putString(PendingPushes.HISTORY, "not json").commit());
        PendingPushes queue = new PendingPushes(context);
        assertTrue(queue.recentReceipts().isEmpty());
        assertEquals("legacy", queue.first().eventId);
        assertTrue(queue.remove("legacy"));
        assertNull(queue.first());
        assertTrue(queue.recentReceipts().isEmpty());

        assertTrue(queue.add("2", "2.00", null));
        assertEquals(queue.first().eventId, queue.recentReceipts().get(0).eventId);
        assertTrue(queue.remove(queue.first().eventId));
        assertTrue(queue.recentReceipts().get(0).confirmed);
    }
}
