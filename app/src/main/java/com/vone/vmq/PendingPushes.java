package com.vone.vmq;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Synchronous durable outbox: commit before any network request, remove only after server acceptance. */
final class PendingPushes {
    private static final String TAG = "PendingPushes";
    private static final String PREFS = "monitor_outbox";
    private static final String ITEMS = "items";
    private static final String SEEN = "notification_fingerprints";
    static final String HISTORY = "history";
    private static final int HISTORY_LIMIT = 30;
    private static final Object LOCK = new Object();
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

    static final class Receipt {
        final String eventId;
        final String type;
        final String price;
        final long receivedAtMillis;
        final boolean confirmed;

        private Receipt(JSONObject record) throws JSONException {
            eventId = record.getString("eventId");
            type = record.getString("type");
            price = record.getString("price");
            receivedAtMillis = record.getLong("receivedAtMillis");
            confirmed = record.getBoolean("confirmed");
        }
    }

    private final SharedPreferences prefs;
    private final Map<SharedPreferences.OnSharedPreferenceChangeListener,
            SharedPreferences.OnSharedPreferenceChangeListener> historyListeners = new IdentityHashMap<>();

    PendingPushes(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Fingerprint identifies the original notification, never just its amount. */
    boolean add(String type, String price, String fingerprint) {
        synchronized (LOCK) {
            try {
                JSONArray items = array(ITEMS);
                JSONObject seen = new JSONObject(prefs.getString(SEEN, "{}"));
                long now = System.currentTimeMillis();
                if (fingerprint != null && !fingerprint.isEmpty() && seen.has(fingerprint)) {
                    return false;
                }
                String eventId = UUID.randomUUID().toString();
                JSONObject item = new JSONObject();
                item.put("eventId", eventId);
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
                SharedPreferences.Editor editor = prefs.edit().putString(ITEMS, items.toString())
                        .putString(SEEN, seen.toString());
                prependReceipt(editor, eventId, type, price, now);
                boolean saved = editor.commit();
                if (!saved) Log.e(TAG, "无法持久化到账事件；未发送，避免丢失重试标识");
                return saved;
            } catch (JSONException e) {
                Log.e(TAG, "待发送队列损坏；保留原数据并拒绝发送", e);
                return false;
            }
        }
    }

    Item first() {
        synchronized (LOCK) {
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
    }

    boolean remove(String eventId) {
        synchronized (LOCK) {
            try {
                JSONArray items = array(ITEMS);
                JSONArray remainder = new JSONArray();
                boolean found = false;
                for (int i = 0; i < items.length(); i++) {
                    JSONObject item = items.getJSONObject(i);
                    if (eventId.equals(item.optString("eventId"))) found = true;
                    else remainder.put(item);
                }
                if (!found) return false;
                SharedPreferences.Editor editor = prefs.edit().putString(ITEMS, remainder.toString());
                confirmReceipt(editor, eventId);
                return editor.commit();
            } catch (JSONException e) {
                Log.e(TAG, "无法更新待发送队列；保留原数据", e);
                return false;
            }
        }
    }

    /** Returns an immutable snapshot, newest first. */
    List<Receipt> recentReceipts() {
        synchronized (LOCK) {
            List<Receipt> receipts = new ArrayList<>();
            JSONArray records = readHistory();
            for (int i = 0; i < records.length() && receipts.size() < HISTORY_LIMIT; i++) {
                JSONObject record = records.optJSONObject(i);
                if (record == null) continue;
                try {
                    receipts.add(new Receipt(record));
                } catch (JSONException ignored) {
                    // Skip corrupt display-only records.
                }
            }
            return Collections.unmodifiableList(receipts);
        }
    }

    /** Listen for changes to receipt history or a preferences clear. */
    void registerHistoryListener(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        synchronized (LOCK) {
            if (historyListeners.containsKey(listener)) return;
            SharedPreferences.OnSharedPreferenceChangeListener filtered = (changedPrefs, key) -> {
                if (key == null || HISTORY.equals(key)) listener.onSharedPreferenceChanged(changedPrefs, key);
            };
            historyListeners.put(listener, filtered);
            prefs.registerOnSharedPreferenceChangeListener(filtered);
        }
    }

    void unregisterHistoryListener(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        synchronized (LOCK) {
            SharedPreferences.OnSharedPreferenceChangeListener filtered = historyListeners.remove(listener);
            if (filtered != null) prefs.unregisterOnSharedPreferenceChangeListener(filtered);
        }
    }

    private void prependReceipt(SharedPreferences.Editor editor, String eventId, String type, String price, long now) {
        try {
            JSONObject record = new JSONObject();
            record.put("eventId", eventId);
            record.put("type", type);
            record.put("price", price);
            record.put("receivedAtMillis", now);
            record.put("confirmed", false);
            JSONArray previous = readHistory();
            JSONArray next = new JSONArray().put(record);
            for (int i = 0; i < previous.length() && next.length() < HISTORY_LIMIT; i++) {
                JSONObject existing = previous.optJSONObject(i);
                if (existing != null) next.put(existing);
            }
            editor.putString(HISTORY, next.toString());
        } catch (JSONException e) {
            Log.w(TAG, "无法保存到账历史；不影响待发送队列", e);
        }
    }

    private void confirmReceipt(SharedPreferences.Editor editor, String eventId) {
        JSONArray records = readHistory();
        for (int i = 0; i < records.length(); i++) {
            JSONObject record = records.optJSONObject(i);
            if (record == null || !eventId.equals(record.optString("eventId"))) continue;
            try {
                record.put("confirmed", true);
                if (records.length() <= HISTORY_LIMIT) {
                    editor.putString(HISTORY, records.toString());
                } else {
                    JSONArray capped = new JSONArray();
                    for (int j = 0; j < HISTORY_LIMIT; j++) capped.put(records.opt(j));
                    editor.putString(HISTORY, capped.toString());
                }
            } catch (JSONException e) {
                Log.w(TAG, "无法确认到账历史；不影响待发送队列", e);
            }
            return;
        }
    }

    private JSONArray readHistory() {
        try {
            return array(HISTORY);
        } catch (JSONException | ClassCastException e) {
            Log.w(TAG, "到账历史损坏；不影响待发送队列", e);
            return new JSONArray();
        }
    }

    private JSONArray array(String key) throws JSONException {
        return new JSONArray(prefs.getString(key, "[]"));
    }
}
