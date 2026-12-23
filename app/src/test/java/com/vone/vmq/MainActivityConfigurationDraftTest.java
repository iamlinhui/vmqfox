package com.vone.vmq;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputEditText;
import com.vone.qrcode.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MainActivityConfigurationDraftTest {
    @Test
    public void editingIncompleteDraftDoesNotOverwriteSavedConfiguration() {
        SharedPreferences preferences = RuntimeEnvironment.getApplication()
                .getSharedPreferences("vone", Context.MODE_PRIVATE);
        preferences.edit().putString("host", "https://saved.example")
                .putString("key", "saved-secret").commit();

        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertEquals(View.GONE, activity.findViewById(R.id.dashboard_settings).getVisibility());
        activity.findViewById(R.id.btn_dashboard_theme).performClick();
        assertEquals(View.GONE, activity.findViewById(R.id.dashboard_home).getVisibility());
        activity.clearLogs(activity.findViewById(R.id.btn_clear_logs_inline));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.log_scroll_view).getVisibility());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.log_empty).getVisibility());
        assertFalse(activity.findViewById(R.id.btn_clear_logs_inline).isEnabled());
        View panel = activity.findViewById(R.id.panel_configuration);
        View toggle = activity.findViewById(R.id.btn_toggle_configuration);
        assertEquals(View.GONE, panel.getVisibility());
        toggle.performClick();
        assertEquals(View.VISIBLE, panel.getVisibility());
        TextInputEditText host = activity.findViewById(R.id.edt_host);
        TextInputEditText key = activity.findViewById(R.id.edt_key);

        host.setText("https://new-");
        key.setText("half-");
        toggle.performClick();
        assertEquals(View.GONE, panel.getVisibility());
        toggle.performClick();
        assertEquals("https://new-", host.getText().toString());

        assertEquals("https://saved.example", preferences.getString("host", ""));
        assertEquals("saved-secret", preferences.getString("key", ""));
        android.content.Intent launch = new android.content.Intent(activity, MainActivity.class)
                .setAction(MonitorOverlay.ACTION_OPEN_HOME);
        activity.onNewIntent(launch);
        assertEquals(View.VISIBLE, activity.findViewById(R.id.dashboard_home).getVisibility());
    }

    @Test
    public void receiptIsShownOnlyOnceAndChangesToConfirmedAfterAcknowledgement() {
        Context context = RuntimeEnvironment.getApplication();
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        TextView amount = activity.findViewById(R.id.payment_amount);
        TextView delivery = activity.findViewById(R.id.payment_delivery);
        assertEquals("—", amount.getText().toString());
        PendingPushes outbox = new PendingPushes(context);
        org.junit.Assert.assertTrue(outbox.add("2", "12.30", "payment-test"));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals("¥12.30", amount.getText().toString());
        assertEquals("待上报", delivery.getText().toString());
        assertFalse(outbox.add("2", "12.30", "payment-test"));
        org.junit.Assert.assertTrue(outbox.remove(outbox.first().eventId));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals("服务端已确认", delivery.getText().toString());
        assertEquals(1, ((android.view.ViewGroup) activity.findViewById(R.id.payment_history)).getChildCount());
    }
}
