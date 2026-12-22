package com.vone.vmq;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/** Synchronous durable outbox: commit before any network request, remove only after server acceptance. */
final class PendingPushes {
    private static final String TAG = "PendingPushes";
    private static final String PREFS = "monitor_outbox";
    private static final String ITEMS = "items";
    private static final String SEEN = "notification_fingerprints";
    private static final long SEEN_WINDOW_MS = 7L * 24 * 60 * 60 * 1000;

    static final class Item {
        final String eventId;
        final String type;
        final String price;
        Item(String eventId, String type, String price) {
            this.eventId = eventId;
            this.type = type;
            this.price = price;
        }
    }

    private final SharedPreferences prefs;

    PendingPushes(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Fingerprint identifies the original notification, never just its amount. */
    synchronized boolean add(String type, String price, String fingerprint) {
        try {
            JSONArray items = array(ITEMS);
            JSONObject seen = new JSONObject(prefs.getString(SEEN, "{}"));
            long now = System.currentTimeMillis();
            if (fingerprint != null && !fingerprint.isEmpty() && seen.has(fingerprint)) {
                return false;
            }
            JSONObject item = new JSONObject();
            item.put("eventId", UUID.randomUUID().toString());
            item.put("type", type);
            item.put("price", price);
            items.put(item);
            if (fingerprint != null && !fingerprint.isEmpty()) {
                JSONArray names = seen.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        String name = names.optString(i);
                        if (now - seen.optLong(name, 0) > SEEN_WINDOW_MS) seen.remove(name);
                    }
                }
                seen.put(fingerprint, now);
            }
            boolean saved = prefs.edit().putString(ITEMS, items.toString())
                    .putString(SEEN, seen.toString()).commit();
            if (!saved) Log.e(TAG, "无法持久化到账事件；未发送，避免丢失重试标识");
            return saved;
        } catch (JSONException e) {
            Log.e(TAG, "待发送队列损坏；保留原数据并拒绝发送", e);
            return false;
        }
    }

    synchronized Item first() {
        try {
            JSONArray items = array(ITEMS);
            if (items.length() == 0) return null;
            JSONObject item = items.getJSONObject(0);
            return new Item(item.getString("eventId"), item.getString("type"), item.getString("price"));
        } catch (JSONException e) {
            Log.e(TAG, "待发送队列损坏；不会删除", e);
            return null;
        }
    }

    synchronized boolean remove(String eventId) {
        try {
            JSONArray items = array(ITEMS);
            JSONArray remainder = new JSONArray();
            boolean found = false;
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                if (eventId.equals(item.optString("eventId"))) found = true;
                else remainder.put(item);
            }
            return found && prefs.edit().putString(ITEMS, remainder.toString()).commit();
        } catch (JSONException e) {
            Log.e(TAG, "无法更新待发送队列；保留原数据", e);
            return false;
        }
    }

    private JSONArray array(String key) throws JSONException {
        return new JSONArray(prefs.getString(key, "[]"));
    }
}
