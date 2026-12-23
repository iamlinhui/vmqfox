package com.vone.vmq;

import android.Manifest;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.appcompat.app.AppCompatActivity;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Button;

import com.google.android.material.textfield.TextInputEditText;
import com.google.zxing.activity.CaptureActivity;

import com.vone.qrcode.BuildConfig;
import com.vone.qrcode.R;
import com.vone.vmq.util.Constant;

import org.json.JSONObject;

import java.io.IOException;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Request;
import okhttp3.Response;

public class MainActivity extends AppCompatActivity implements ThemeChangeListener {

    private static final int MAX_VISIBLE_LOG_CHARS = 24_000;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextInputEditText edtHost;
    private TextInputEditText edtKey;
    private TextView logTextView;
    private ScrollView logScrollView;
    private TextView statusConnection;
    private TextView statusTransport;
    private TextView statusHint;
    private TextView statusHeartbeat;
    private TextView configurationHint;
    private View configurationPanel;
    private TextView configurationToggle;
    private View logEmpty;
    private View dashboardHome;
    private View dashboardSettings;
    private Button overlayButton;
    private android.widget.ImageButton settingsButton;
    private TextView dashboardTitle;
    private androidx.activity.OnBackPressedCallback settingsBack;
    private PendingPushes receiptStore;
    private TextView paymentAmount;
    private TextView paymentDetail;
    private TextView paymentDelivery;
    private View paymentHistoryEmpty;
    private LinearLayout paymentHistory;
    private final SharedPreferences.OnSharedPreferenceChangeListener receiptListener = (prefs, changed) -> {
        if (PendingPushes.HISTORY.equals(changed) || changed == null) renderReceipts();
    };
    private com.google.android.material.button.MaterialButton btnClearLogsInline;
    private LogBroadcastReceiver logBroadcastReceiver;

    private boolean isOk = false;
    private static String TAG = "MainActivity";
    private PerformanceMonitor performanceMonitor;
    private CompatibilityChecker compatibilityChecker;
    private UserGuideHelper userGuideHelper;

    private static String host;
    private static String key;
    private boolean validationInProgress;
    private int configurationGeneration;
    private Call validationCall;
    private boolean applyingConfiguration;
    private final Runnable refreshStatusTask = new Runnable() {
        @Override public void run() {
            refreshStatus();
            handler.postDelayed(this, 3000L);
        }
    };
    int id = 0;

    // Activity Result Launchers - 替换过时的startActivityForResult
    private ActivityResultLauncher<Intent> qrCodeLauncher;
    private ActivityResultLauncher<Intent> manageStoragePermissionLauncher;
    
    // 启动画面诊断相关
    private SplashScreenDiagnostic splashScreenDiagnostic;
    private SplashScreenErrorHandler splashScreenErrorHandler;
    private LegacySplashScreenHelper legacySplashScreenHelper;
    private SplashScreenThemeAdapter splashScreenThemeAdapter;
    private SplashScreenPerformanceOptimizer performanceOptimizer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // 动态颜色必须在 Activity 创建前应用，不能在 super.onCreate() 后重复叠加主题。
        ThemeUtils.applyThemeToActivity(this);
        super.onCreate(savedInstanceState);
        
        // 初始化性能监控
        performanceMonitor = PerformanceMonitor.getInstance(this);
        performanceMonitor.recordApplicationStart();
        
        // 初始化兼容性检查器和用户引导助手
        compatibilityChecker = new CompatibilityChecker(this);
        userGuideHelper = new UserGuideHelper(this);
        
        // 检查设备兼容性
        CompatibilityChecker.CompatibilityResult compatibilityResult = compatibilityChecker.checkCompatibility();
        if (!compatibilityResult.isAndroidVersionSupported) {
            userGuideHelper.showFeatureUnavailableGuide(
                "设备兼容性",
                "您的Android版本过低（当前：" + compatibilityResult.androidVersion + "，最低要求：23）",
                "请升级到Android 6.0或更高版本"
            );
        }
        
        // 主题已在 super.onCreate() 前应用。

        // 启动画面诊断和错误处理
        initializeSplashScreenDiagnostics();
        
        setContentView(R.layout.activity_main);

        edtHost = (TextInputEditText) findViewById(R.id.edt_host);
        edtKey = (TextInputEditText) findViewById(R.id.edt_key);
        logTextView = (TextView) findViewById(R.id.log_text_view);
        logScrollView = (ScrollView) findViewById(R.id.log_scroll_view);
        btnClearLogsInline = (com.google.android.material.button.MaterialButton) findViewById(R.id.btn_clear_logs_inline);
        statusConnection = findViewById(R.id.status_connection);
        statusTransport = findViewById(R.id.status_transport);
        statusHint = findViewById(R.id.status_hint);
        statusHeartbeat = findViewById(R.id.status_heartbeat);
        configurationHint = findViewById(R.id.status_configuration_hint);
        configurationPanel = findViewById(R.id.panel_configuration);
        configurationToggle = findViewById(R.id.btn_toggle_configuration);
        logEmpty = findViewById(R.id.log_empty);
        setConfigurationExpanded(savedInstanceState != null
                && savedInstanceState.getBoolean("configuration_expanded"));
        configurationToggle.setOnClickListener(view ->
                setConfigurationExpanded(configurationPanel.getVisibility() != View.VISIBLE));
        dashboardHome = findViewById(R.id.dashboard_home);
        dashboardSettings = findViewById(R.id.dashboard_settings);
        dashboardTitle = findViewById(R.id.txt_title);
        settingsButton = findViewById(R.id.btn_dashboard_theme);
        paymentAmount = findViewById(R.id.payment_amount);
        paymentDetail = findViewById(R.id.payment_detail);
        paymentDelivery = findViewById(R.id.payment_delivery);
        paymentHistory = findViewById(R.id.payment_history);
        paymentHistoryEmpty = findViewById(R.id.payment_history_empty);
        receiptStore = new PendingPushes(this);
        settingsBack = new androidx.activity.OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed() { showSettings(false); }
        };
        getOnBackPressedDispatcher().addCallback(this, settingsBack);
        settingsButton.setOnClickListener(view -> showSettings(!settingsBack.isEnabled()));
        statusConnection.setOnClickListener(view -> showSettings(true));
        findViewById(R.id.btn_listener_permission).setOnClickListener(view -> gotoNotificationAccessSetting());
        findViewById(R.id.btn_battery_settings).setOnClickListener(view -> Utils.gotoBatterySetting(this));
        overlayButton = findViewById(R.id.btn_monitor_overlay);
        overlayButton.setOnClickListener(view -> toggleMonitorOverlay());
        showSettings(savedInstanceState != null && savedInstanceState.getBoolean("settings_open"));
        
        // 初始化清除按钮状态
        updateClearButtonState();

        // 读入保存的配置数据并显示在输入框中
        SharedPreferences read = getSharedPreferences("vone", MODE_PRIVATE);
        host = read.getString("host", "");
        key = read.getString("key", "");

        if (!TextUtils.isEmpty(host)) {
            edtHost.setText(host);
        }
        if (!TextUtils.isEmpty(key)) {
            edtKey.setText(key);
        }
        isOk = !TextUtils.isEmpty(host) && !TextUtils.isEmpty(key);
        if (isOk) {
            HeartbeatService.start(this);
        }

        TextWatcher draftWatcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (!applyingConfiguration) {
                    configurationGeneration++;
                    if (validationCall != null) validationCall.cancel();
                    validationCall = null;
                    validationInProgress = false;
                }
                refreshStatus();
            }
        };
        edtHost.addTextChangedListener(draftWatcher);
        edtKey.addTextChangedListener(draftWatcher);
        refreshStatus();

        // 权限由用户从设置主动开启，不在进首页时跳转。
        if (isNotificationListenersEnabled() && !NeNotificationService2.isRunning) {
            toggleNotificationListenerService(this);
        }


        // 注册广播接收器
        logBroadcastReceiver = new LogBroadcastReceiver();
        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(NeNotificationService2.ACTION_LOG_UPDATE);
        
        // 适配Android 13+的BroadcastReceiver注册要求
        // 使用RECEIVER_EXPORTED因为我们需要接收来自Service的广播
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(logBroadcastReceiver, intentFilter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(logBroadcastReceiver, intentFilter);
        }
        
        // 记录应用启动完成
        performanceMonitor.recordApplicationReady();
        
        // 开始内存监控
        performanceMonitor.monitorMemoryUsage();
        
        // 初始化Activity Result Launchers
        initializeActivityResultLaunchers();
        
        // 检查是否首次启动，显示欢迎引导
        if (userGuideHelper.isFirstLaunch()) {
            userGuideHelper.showWelcomeGuide();
        }
        
        // 执行启动画面诊断后处理
        performPostSplashScreenDiagnostics();
        
        // 记录MainActivity准备完成
        if (performanceOptimizer != null) {
            performanceOptimizer.recordMainActivityReady();
        }
    }

    /** Only a server-accepted heartbeat can promote a candidate to the active configuration. */
    private boolean commitConfiguration(String acceptedHost, String acceptedKey) {
        String normalizedHost = MonitorEndpoint.normalizeHost(acceptedHost);
        if (!getSharedPreferences("vone", MODE_PRIVATE).edit()
                .putString("host", normalizedHost).putString("key", acceptedKey).commit()) {
            Toast.makeText(this, "配置保存失败，请重试", Toast.LENGTH_SHORT).show();
            return false;
        }
        host = normalizedHost;
        key = acceptedKey;
        isOk = true;
        applyingConfiguration = true;
        try {
            edtHost.setText(acceptedHost);
            edtKey.setText(acceptedKey);
        } finally {
            applyingConfiguration = false;
        }
        HeartbeatService.start(this);
        setConfigurationExpanded(false);
        refreshStatus();
        return true;
    }

    private void refreshStatus() {
        if (statusConnection == null || statusTransport == null || statusHint == null) return;
        String draftHost = edtHost != null && edtHost.getText() != null ? edtHost.getText().toString().trim() : "";
        String draftKey = edtKey != null && edtKey.getText() != null ? edtKey.getText().toString().trim() : "";
        boolean hasDraft = !TextUtils.equals(MonitorEndpoint.normalizeHost(draftHost), host)
                || !TextUtils.equals(draftKey, key);
        MonitorTransport transport = isOk ? MonitorTransport.get(this) : null;
        String protocol = transport == null ? "" : transport.activeProtocol(host, key);
        long acknowledgedAt = protocol.isEmpty() ? 0L : transport.lastHeartbeatAckMillis();
        boolean listenerAllowed = isNotificationListenersEnabled();
        String headline = !listenerAllowed ? "通知监听未授权" : !NeNotificationService2.isRunning
                ? "通知监听待运行" : !isOk ? "监听中 · 待配置服务器" : acknowledgedAt == 0L
                ? "监听中 · 长连接待确认" : "监听中 · " + protocol;
        if (!TextUtils.equals(statusConnection.getText(), headline)) statusConnection.setText(headline);
        statusTransport.setText(!isOk ? "尚未绑定服务器" : protocol.isEmpty()
                ? "HTTP(S) 可回退" : "WSS".equals(protocol) ? "WSS · 已加密" : "WS · 未加密");
        statusHint.setText(!listenerAllowed ? "未授权" : NeNotificationService2.isRunning ? "监听中" : "已授权 · 待运行");
        statusHeartbeat.setText(acknowledgedAt > 0L
                ? android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(acknowledgedAt))
                : protocol.isEmpty() ? "未确认" : "等待确认");
        configurationHint.setVisibility(validationInProgress || hasDraft ? View.VISIBLE : View.GONE);
        configurationHint.setText(validationInProgress ? "正在验证配置…" : "有未保存的配置");
    }

    private void setConfigurationExpanded(boolean expanded) {
        configurationPanel.setVisibility(expanded ? View.VISIBLE : View.GONE);
        configurationToggle.setText(expanded ? "收起配置" : "展开配置");
    }

    private void showSettings(boolean shown) {
        if (!shown && settingsBack.isEnabled()) {
            View focus = getCurrentFocus();
            if (focus != null) {
                InputMethodManager keyboard = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (keyboard != null) keyboard.hideSoftInputFromWindow(focus.getWindowToken(), 0);
                focus.clearFocus();
            }
        }
        dashboardHome.setVisibility(shown ? View.GONE : View.VISIBLE);
        dashboardSettings.setVisibility(shown ? View.VISIBLE : View.GONE);
        settingsBack.setEnabled(shown);
        dashboardTitle.setText(shown ? R.string.vmq_desk_settings : R.string.vmq_desk_brand);
        settingsButton.setImageResource(shown ? R.drawable.vmq_desk_ic_back : R.drawable.vmq_desk_ic_settings);
        settingsButton.setContentDescription(getString(shown ? R.string.vmq_desk_back_to_home : R.string.vmq_desk_settings));
    }

    private void toggleMonitorOverlay() {
        if (MonitorOverlay.isEnabled(this)) {
            MonitorOverlay.setEnabled(this, false);
        } else if (!isOk) {
            Toast.makeText(this, "请先验证并保存服务器配置", Toast.LENGTH_SHORT).show();
            setConfigurationExpanded(true);
        } else if (!MonitorOverlay.canDraw(this)) {
            try {
                Intent permission = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.fromParts("package", getPackageName(), null));
                startActivity(permission);
                Toast.makeText(this, "授权后请回到设置，再点击开启悬浮球", Toast.LENGTH_LONG).show();
            } catch (android.content.ActivityNotFoundException | SecurityException e) {
                Toast.makeText(this, "请在系统设置中允许 V免签显示在其他应用上层", Toast.LENGTH_LONG).show();
            }
        } else {
            MonitorOverlay.setEnabled(this, true);
            HeartbeatService.start(this);
        }
        updateOverlayButton();
    }

    private void updateOverlayButton() {
        boolean enabled = MonitorOverlay.isEnabled(this);
        boolean authorized = MonitorOverlay.canDraw(this);
        String label = enabled ? authorized ? "关闭监控悬浮球" : "关闭悬浮球（权限已撤销）"
                : authorized ? "开启监控悬浮球" : "开启悬浮球（需授权）";
        if (!TextUtils.equals(overlayButton.getText(), label)) overlayButton.setText(label);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (MonitorOverlay.ACTION_OPEN_HOME.equals(intent.getAction())) showSettings(false);
    }

    private void renderReceipts() {
        java.util.List<PendingPushes.Receipt> receipts = receiptStore.recentReceipts();
        paymentHistory.removeAllViews();
        paymentHistoryEmpty.setVisibility(receipts.isEmpty() ? View.VISIBLE : View.GONE);
        if (receipts.isEmpty()) {
            paymentAmount.setText("—");
            paymentDetail.setText("等待收款通知");
            paymentDelivery.setText("—");
            return;
        }
        PendingPushes.Receipt latest = receipts.get(0);
        paymentAmount.setText("¥" + latest.price);
        paymentDetail.setText(receiptDetail(latest));
        paymentDelivery.setText(latest.confirmed ? "服务端已确认" : "待上报");
        for (PendingPushes.Receipt receipt : receipts) {
            View row = getLayoutInflater().inflate(R.layout.dashboard_payment_row, paymentHistory, false);
            ((TextView) row.findViewById(R.id.row_amount)).setText("¥" + receipt.price);
            ((TextView) row.findViewById(R.id.row_detail)).setText(receiptDetail(receipt));
            ((TextView) row.findViewById(R.id.row_delivery)).setText(receipt.confirmed ? "已确认" : "待上报");
            paymentHistory.addView(row);
        }
    }

    private String receiptDetail(PendingPushes.Receipt receipt) {
        String channel = "1".equals(receipt.type) ? "微信" : "2".equals(receipt.type) ? "支付宝" : "其他渠道";
        if (receipt.receivedAtMillis <= 0L) return channel;
        java.util.Date date = new java.util.Date(receipt.receivedAtMillis);
        return channel + " · " + android.text.format.DateFormat.getDateFormat(this).format(date)
                + " " + android.text.format.DateFormat.getTimeFormat(this).format(date);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBoolean("configuration_expanded", configurationPanel.getVisibility() == View.VISIBLE);
        outState.putBoolean("settings_open", settingsBack.isEnabled());
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateOverlayButton();
        receiptStore.registerHistoryListener(receiptListener);
        renderReceipts();
        handler.removeCallbacks(refreshStatusTask);
        refreshStatusTask.run();
    }

    @Override
    protected void onPause() {
        receiptStore.unregisterHistoryListener(receiptListener);
        handler.removeCallbacks(refreshStatusTask);
        super.onPause();
    }

    /**
     * 点击编辑框外部区域时自动清除焦点并收起软键盘（离开编辑模式）
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            View currentFocus = getCurrentFocus();
            if (currentFocus instanceof EditText) {
                int[] location = new int[2];
                currentFocus.getLocationOnScreen(location);
                float x = ev.getRawX();
                float y = ev.getRawY();
                int left = location[0];
                int top = location[1];
                int right = left + currentFocus.getWidth();
                int bottom = top + currentFocus.getHeight();

                if (x < left || x > right || y < top || y > bottom) {
                    currentFocus.clearFocus();
                    InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.hideSoftInputFromWindow(currentFocus.getWindowToken(), 0);
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    // 在Activity销毁时取消注册
    @Override
    protected void onDestroy() {
        handler.removeCallbacks(refreshStatusTask);
        configurationGeneration++;
        if (validationCall != null) validationCall.cancel();
        super.onDestroy();
        if (logBroadcastReceiver != null) {
            try {
                unregisterReceiver(logBroadcastReceiver);
            } catch (IllegalArgumentException ignored) {
                // 主题/配置变化重建时，系统可能已先注销旧 Activity 的接收器。
            }
            logBroadcastReceiver = null;
        }
        
        // 清理启动画面相关资源
        try {
            if (legacySplashScreenHelper != null) {
                legacySplashScreenHelper.cleanup();
            }
            if (performanceOptimizer != null) {
                performanceOptimizer.cleanup();
            }
        } catch (Exception e) {
            Log.w(TAG, "清理启动画面资源失败: " + e.getMessage());
        }
    }

    /**
     * 初始化Activity Result Launchers
     */
    private void initializeActivityResultLaunchers() {
        // 二维码扫描结果处理
        qrCodeLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultCallback<ActivityResult>() {
                @Override
                public void onActivityResult(ActivityResult result) {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        Bundle bundle = result.getData().getExtras();
                        if (bundle != null) {
                            String scanResult = bundle.getString(Constant.INTENT_EXTRA_KEY_QR_SCAN);
                            handleQrCodeResult(scanResult);
                        }
                    }
                }
            }
        );

        // 管理存储权限设置结果处理
        manageStoragePermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultCallback<ActivityResult>() {
                @Override
                public void onActivityResult(ActivityResult result) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        if (Environment.isExternalStorageManager()) {
                            Toast.makeText(MainActivity.this, "文件管理权限已授予", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(MainActivity.this, "文件管理权限未授予，扫码功能可能无法正常使用", Toast.LENGTH_LONG).show();
                        }
                    }
                }
            }
        );
    }

    /**
     * 处理二维码扫描结果
     */
    private void handleQrCodeResult(String scanResult) {
        if (scanResult == null || scanResult.isEmpty()) {
            Toast.makeText(this, "扫码结果为空", Toast.LENGTH_SHORT).show();
            return;
        }

        String[] tmp = MonitorEndpoint.parseConfiguration(scanResult);
        if (tmp == null) {
            Toast.makeText(MainActivity.this, "二维码错误，请您扫描网站上显示的二维码!", Toast.LENGTH_SHORT).show();
            return;
        }

        verifyConfiguration(tmp, null, null);
    }

    private void verifyConfiguration(String[] candidate, android.app.Dialog dialog, EditText dialogInput) {
        if (candidate[0].contains("localhost")) {
            Toast.makeText(this, "请使用本机局域网 IP 获取配置，不支持 localhost", Toast.LENGTH_LONG).show();
            return;
        }
        if (validationCall != null) validationCall.cancel();
        final int generation = ++configurationGeneration;
        final String originalDraftHost = edtHost.getText() == null ? "" : edtHost.getText().toString();
        final String originalDraftKey = edtKey.getText() == null ? "" : edtKey.getText().toString();
        final String originalDialogInput = dialogInput == null || dialogInput.getText() == null
                ? null : dialogInput.getText().toString();
        final Button confirm = dialog == null ? null : dialog.findViewById(android.R.id.button1);
        if (confirm != null) confirm.setEnabled(false);
        validationInProgress = true;
        refreshStatus();
        try {
            String timestamp = MonitorSign.timestamp();
            Request request = new Request.Builder().url(MonitorEndpoint.heartbeat(candidate[0], timestamp,
                    MonitorSign.heartbeat(timestamp, candidate[1]))).get().build();
            validationCall = Utils.getOkHttpClient().newCall(request);
            validationCall.enqueue(new Callback() {
                @Override public void onFailure(Call call, IOException e) {
                    handler.post(() -> finishValidation(generation, originalDraftHost, originalDraftKey,
                            candidate, dialog, dialogInput, originalDialogInput, confirm, false, "网络连接失败"));
                }

                @Override public void onResponse(Call call, Response response) {
                    boolean accepted = false;
                    String summary;
                    try {
                        MonitorResponse result = MonitorResponse.from(response);
                        accepted = result.isSuccessful();
                        summary = result.summary();
                    } catch (Exception e) {
                        summary = "响应解析失败";
                    } finally {
                        response.close();
                    }
                    final boolean success = accepted;
                    final String detail = summary;
                    handler.post(() -> finishValidation(generation, originalDraftHost, originalDraftKey,
                            candidate, dialog, dialogInput, originalDialogInput, confirm, success, detail));
                }
            });
        } catch (RuntimeException e) {
            finishValidation(generation, originalDraftHost, originalDraftKey, candidate,
                    dialog, dialogInput, originalDialogInput, confirm, false, "服务器地址无效");
        }
    }

    private void finishValidation(int generation, String draftHost, String draftKey,
                                  String[] candidate, android.app.Dialog dialog, EditText dialogInput,
                                  String originalDialogInput, Button confirm,
                                  boolean accepted, String detail) {
        if (generation != configurationGeneration) return;
        validationCall = null;
        validationInProgress = false;
        if (confirm != null) confirm.setEnabled(true);
        if (isDestroyed()
                || (dialog != null && !dialog.isShowing())
                || (dialogInput != null && !TextUtils.equals(originalDialogInput, dialogInput.getText()))
                || !TextUtils.equals(draftHost, edtHost.getText())
                || !TextUtils.equals(draftKey, edtKey.getText())) {
            refreshStatus();
            return;
        }
        if (accepted) {
            if (commitConfiguration(candidate[0], candidate[1])) {
                Toast.makeText(this, "配置验证成功", Toast.LENGTH_SHORT).show();
                appendLog("配置验证成功");
                if (dialog != null && dialog.isShowing()) dialog.dismiss();
            }
        } else {
            Toast.makeText(this, "配置验证失败：" + detail, Toast.LENGTH_LONG).show();
            appendLog("配置验证失败：" + detail);
        }
        refreshStatus();
    }

    private void appendLog(final String message) {
        // 在release版本中过滤启动画面相关日志
        if (!BuildConfig.DEBUG && shouldFilterLogMessage(message)) {
            return;
        }
        
        handler.post(new Runnable() {
            @Override
            public void run() {
                boolean followLatest = !logScrollView.canScrollVertically(1);
                logTextView.append(logTextView.length() == 0 ? message : "\n" + message);
                if (logTextView.length() > MAX_VISIBLE_LOG_CHARS) {
                    CharSequence log = logTextView.getText();
                    logTextView.setText(log.subSequence(log.length() - MAX_VISIBLE_LOG_CHARS, log.length()));
                }
                updateClearButtonState();
                if (followLatest) logScrollView.post(() -> logScrollView.scrollTo(0, logScrollView.getChildAt(0).getBottom()));
            }
        });
    }
    
    /**
     * 判断是否应该过滤日志消息（仅在release版本中使用）
     * @param message 日志消息
     * @return true表示应该过滤掉，false表示应该显示
     */
    private boolean shouldFilterLogMessage(String message) {
        if (message == null) {
            return false;
        }
        
        // 启动画面相关的关键词，这些日志在release版本中不显示
        String[] splashScreenKeywords = {
            "启动画面",
            "诊断",
            "性能优化",
            "主题适配",
            "内存优化",
            "资源预加载",
            "SplashScreen",
            "启动画面测试",
            "配置检查",
            "兼容性",
            "Material You",
            "动态颜色"
        };
        
        String lowerMessage = message.toLowerCase();
        for (String keyword : splashScreenKeywords) {
            if (message.contains(keyword) || lowerMessage.contains(keyword.toLowerCase())) {
                return true;
            }
        }
        
        // 保留的核心业务日志关键词
        String[] coreBusinessKeywords = {
            "心跳",
            "推送",
            "通知",
            "监听",
            "配置成功",
            "配置失败",
            "扫码",
            "权限",
            "电池",
            "服务",
            "网络",
            "连接",
            "支付宝",
            "微信",
            "到账",
            "匹配成功",
            "应用检测",
            "白名单",
            "兼容性检查",
            "Android版本"
        };
        
        // 如果包含核心业务关键词，则不过滤
        for (String keyword : coreBusinessKeywords) {
            if (message.contains(keyword) || lowerMessage.contains(keyword.toLowerCase())) {
                return false;
            }
        }
        
        // 默认情况下，在release版本中过滤掉大部分技术性日志
        return true;
    }

    // 广播接收器，用于接收来自Service的日志
    private class LogBroadcastReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && NeNotificationService2.ACTION_LOG_UPDATE.equals(intent.getAction())) {
                String logMessage = intent.getStringExtra("log_message");
                if (logMessage != null) {
                    appendLog(logMessage);
                }
            }
        }
    }

    //扫码配置
    public void startQrCode(View v) {
        // 添加触觉反馈
        if (v != null) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        
        // 检查相机权限
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            showPermissionExplanationDialog(
                "相机权限",
                "应用需要相机权限来扫描二维码。",
                new String[]{Manifest.permission.CAMERA},
                Constant.REQ_PERM_CAMERA
            );
            return;
        }
        
        // 检查存储权限
        if (!hasStoragePermission()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                showManageStoragePermissionDialog();
            } else {
                showPermissionExplanationDialog(
                    "存储权限",
                    "应用需要存储权限来保存扫码结果。",
                    new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    Constant.REQ_PERM_EXTERNAL_STORAGE
                );
            }
            return;
        }
        
        try {
            // 启动二维码扫描
            Intent intent = new Intent(MainActivity.this, CaptureActivity.class);
            // 添加启动标志，防止白屏问题
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            qrCodeLauncher.launch(intent);
        } catch (Exception e) {
            Log.e(TAG, "启动扫码界面失败: " + e.getMessage(), e);
            Toast.makeText(this, "启动扫码界面失败，请重试", Toast.LENGTH_SHORT).show();
        }
    }
 
   //手动配置
    public void doInput(View v) {
        // 添加触觉反馈
        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        showConfigurationInputDialog();
    }

    /** Explicitly validate the two editable fields before replacing the active configuration. */
    public void saveConfiguration(View view) {
        if (view != null) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        String candidateHost = edtHost.getText() == null ? "" : edtHost.getText().toString().trim();
        String candidateKey = edtKey.getText() == null ? "" : edtKey.getText().toString().trim();
        if (MonitorEndpoint.normalizeHost(candidateHost).isEmpty() || candidateKey.isEmpty()) {
            Toast.makeText(this, "请输入完整的服务器地址和通讯密钥", Toast.LENGTH_SHORT).show();
            return;
        }
        verifyConfiguration(new String[]{candidateHost, candidateKey}, null, null);
    }
    
    /**
     * 显示配置输入对话框 - 使用Material 3设计
     */
    private void showConfigurationInputDialog() {
        // 创建Material 3风格的输入布局
        com.google.android.material.textfield.TextInputLayout inputLayout = 
            new com.google.android.material.textfield.TextInputLayout(this);
        inputLayout.setBoxBackgroundMode(com.google.android.material.textfield.TextInputLayout.BOX_BACKGROUND_OUTLINE);
        inputLayout.setHint("请输入配置数据");
        inputLayout.setHelperText("格式：服务器地址/通讯密钥");
        inputLayout.setCounterEnabled(true);
        inputLayout.setCounterMaxLength(200);
        
        // 创建EditText
        com.google.android.material.textfield.TextInputEditText inputServer = 
            new com.google.android.material.textfield.TextInputEditText(this);
        inputServer.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        inputServer.setSingleLine(true);
        
        // 设置布局参数
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 
            LinearLayout.LayoutParams.WRAP_CONTENT);
        layoutParams.setMargins(48, 24, 48, 24);
        inputLayout.setLayoutParams(layoutParams);
        
        // 将EditText添加到TextInputLayout
        inputLayout.addView(inputServer);
        
        // 创建Material 3风格的对话框
        com.google.android.material.dialog.MaterialAlertDialogBuilder builder = 
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(this);
        builder.setTitle("手动配置")
               .setMessage("请输入从网站获取的配置数据")
               .setView(inputLayout)
               .setNegativeButton("取消", null);
        
         builder.setPositiveButton("确认", null);
         androidx.appcompat.app.AlertDialog dialog = builder.create();
         dialog.setOnShowListener(ignored -> dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(button -> {
             String scanResult = inputServer.getText() == null ? "" : inputServer.getText().toString().trim();
             if (scanResult.isEmpty()) {
                 inputLayout.setError("配置数据不能为空");
                 return;
             }
             String[] candidate = MonitorEndpoint.parseConfiguration(scanResult);
             if (candidate == null) {
                 inputLayout.setError("请输入网站显示的服务器地址/通讯密钥");
                 return;
             }
             inputLayout.setError(null);
             verifyConfiguration(candidate, dialog, inputServer);
         }));
         dialog.setOnDismissListener(ignored -> {
             if (validationCall != null) {
                 configurationGeneration++;
                 validationCall.cancel();
                 validationCall = null;
                 validationInProgress = false;
                 refreshStatus();
             }
         });
         inputServer.addTextChangedListener(new TextWatcher() {
             @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
             @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
             @Override public void afterTextChanged(Editable s) {
                 if (validationCall != null) {
                     configurationGeneration++;
                     validationCall.cancel();
                     validationCall = null;
                     validationInProgress = false;
                     Button confirm = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
                     if (confirm != null) confirm.setEnabled(true);
                     refreshStatus();
                 }
             }
         });
         dialog.show();

    }

    //检测心跳
    public void doStart(View view) {
        // 添加触觉反馈
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        
        if (!isOk) {
            Toast.makeText(MainActivity.this, "请您先配置!", Toast.LENGTH_SHORT).show();
            return;
        }

        appendLog("开始检测心跳...");
        String t = MonitorSign.timestamp();
        String sign = MonitorSign.heartbeat(t, key);

        Request request = new Request.Builder().url(MonitorEndpoint.heartbeat(host, t, sign)).method("GET", null).build();
        Call call = Utils.getOkHttpClient().newCall(request);
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, final IOException e) {
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(MainActivity.this, "心跳状态错误，请检查配置是否正确!", Toast.LENGTH_SHORT).show();
                        appendLog("心跳请求失败: " + e.getMessage());
                    }
                });
            }

            @Override
            public void onResponse(Call call, final Response response) throws IOException {
                try {
                    // 在网络线程中读取响应体
                    final String responseBody = response.body().string();
                    final int httpCode = response.code();

                    // 切换到UI线程处理结果
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                appendLog("心跳返回: " + responseBody);
                                Log.d(TAG, "心跳返回原始数据: " + responseBody);
                                Log.d(TAG, "HTTP状态码: " + httpCode);

                                JSONObject jsonObject = new JSONObject(responseBody);
                                Log.d(TAG, "JSON解析成功");

                                // 兼容新旧两种返回格式
                                // 新格式：{"code": 200, "msg": "消息", "data": null}
                                // 旧格式：{"code": 0, "msg": "消息"}
                                int code = jsonObject.getInt("code");
                                String msg = jsonObject.getString("msg");

                                Log.d(TAG, "解析到的code: " + code + ", msg: " + msg);

                                if (code == 200 || code == 0 || code == 1) {
                                    // 成功状态 (兼容code=1的情况)
                                    Toast.makeText(MainActivity.this, "心跳返回：" + msg, Toast.LENGTH_LONG).show();
                                    appendLog("心跳成功: " + msg);
                                    Log.d(TAG, "心跳成功");
                                } else {
                                    // 错误状态
                                    Toast.makeText(MainActivity.this, "心跳错误：" + msg, Toast.LENGTH_LONG).show();
                                    appendLog("心跳失败: " + msg);
                                    Log.d(TAG, "心跳失败，code: " + code);
                                }
                            } catch (Exception e) {
                                Log.e(TAG, "心跳数据解析异常: " + e.getMessage(), e);
                                e.printStackTrace();
                                Toast.makeText(MainActivity.this, "心跳返回数据解析失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
                                appendLog("心跳返回数据解析异常: " + e.getMessage());
                            }
                        }
                    });
                } catch (Exception e) {
                    Log.e(TAG, "网络响应读取异常: " + e.getMessage(), e);
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this, "网络响应读取失败", Toast.LENGTH_LONG).show();
                            appendLog("心跳请求读取网络响应失败");
                        }
                    });
                }
            }
        });
    }

    public void clearLogs(View view) {
        // 添加触觉反馈
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        logTextView.setText("");
        // 更新清除按钮状态
        updateClearButtonState();
    }

    /**
     * 更新清除按钮的状态
     */
    private void updateClearButtonState() {
        if (btnClearLogsInline != null && logTextView != null) {
            // 检查日志内容是否为空
            boolean hasContent = logTextView.getText().toString().trim().length() > 0;
            btnClearLogsInline.setEnabled(hasContent);
            logEmpty.setVisibility(hasContent ? View.GONE : View.VISIBLE);
            logTextView.setVisibility(hasContent ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * 主题切换功能
     */
    public void toggleTheme(View view) {
        // 显示主题选择对话框
        showThemeSelectionDialog();
    }

    /**
     * 显示主题选择对话框
     */
    private void showThemeSelectionDialog() {
        String[] themeOptions = {"跟随系统", "浅色模式", "深色模式"};
        int currentThemeMode = ThemeUtils.getSavedThemeMode(this);
        
        new AlertDialog.Builder(this)
            .setTitle("选择主题模式")
            .setSingleChoiceItems(themeOptions, currentThemeMode, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    if (which != currentThemeMode) {
                        ThemeUtils.setThemeMode(MainActivity.this, which);

                        // setDefaultNightMode 会自动触发重建，不能再次 recreate()。
                        String themeName = themeOptions[which];
                        Toast.makeText(MainActivity.this, "已切换到" + themeName, Toast.LENGTH_SHORT).show();
                    }
                    dialog.dismiss();
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }

    /**
     * 显示动态颜色设置对话框
     */
    public void toggleDynamicColor(View view) {
        if (!ThemeUtils.isDynamicColorSupported()) {
            Toast.makeText(this, "您的设备不支持动态颜色功能（需要Android 12+）", Toast.LENGTH_LONG).show();
            return;
        }
        
        boolean currentEnabled = ThemeUtils.isDynamicColorEnabled(this);
        String message = currentEnabled ? 
            "当前已启用动态颜色，是否关闭？\n\n动态颜色会根据您的壁纸自动调整应用颜色主题。" :
            "当前已关闭动态颜色，是否启用？\n\n动态颜色会根据您的壁纸自动调整应用颜色主题。";
        
        new AlertDialog.Builder(this)
            .setTitle("动态颜色设置")
            .setMessage(message)
            .setPositiveButton(currentEnabled ? "关闭" : "启用", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    ThemeUtils.setDynamicColorEnabled(MainActivity.this, !currentEnabled);
                    String statusText = currentEnabled ? "已关闭" : "已启用";
                    Toast.makeText(MainActivity.this, statusText + "动态颜色", Toast.LENGTH_SHORT).show();
                    
                    // 重新创建Activity以应用变化
                    recreate();
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }
    
    public void checkPush(View v) {
        // 添加触觉反馈
        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (!isNotificationListenersEnabled()) {
            gotoNotificationAccessSetting();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            showPermissionExplanationDialog("通知权限", "检测监听需要发送一条本机测试通知。",
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, Constant.REQ_PERM_POST_NOTIFICATIONS);
            return;
        }
        
        // 添加日志记录
        appendLog("发送测试通知，检测监听权限...");
        
        Notification mNotification;
        NotificationManager mNotificationManager;
        mNotificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel("1",
                    "Channel1", NotificationManager.IMPORTANCE_DEFAULT);
            channel.enableLights(true);
            channel.setLightColor(Color.GREEN);
            channel.setShowBadge(true);
            mNotificationManager.createNotificationChannel(channel);

            Notification.Builder builder = new Notification.Builder(this, "1");

            mNotification = builder
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setTicker("这是一条测试推送信息，如果程序正常，则会提示监听权限正常")
                    .setContentTitle("V免签测试推送")
                    .setContentText("这是一条测试推送信息，如果程序正常，则会提示监听权限正常")
                    .build();
        } else {
            mNotification = new Notification.Builder(MainActivity.this)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setTicker("这是一条测试推送信息，如果程序正常，则会提示监听权限正常")
                    .setContentTitle("V免签测试推送")
                    .setContentText("这是一条测试推送信息，如果程序正常，则会提示监听权限正常")
                    .build();
        }

        mNotificationManager.notify(id++, mNotification);
    }

    /**
     * 显示权限说明对话框 - 使用改进的用户引导
     */
    private void showPermissionExplanationDialog(String title, String message, String[] permissions, int requestCode) {
        // 使用Material 3风格的对话框和更好的用户引导
        com.google.android.material.dialog.MaterialAlertDialogBuilder builder = 
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(this);
        builder.setTitle("需要" + title)
               .setMessage(message + "\n\n这个权限对应用的正常运行非常重要。")
               .setPositiveButton("授权", new DialogInterface.OnClickListener() {
                   @Override
                   public void onClick(DialogInterface dialog, int which) {
                       ActivityCompat.requestPermissions(MainActivity.this, permissions, requestCode);
                   }
               })
               .setNegativeButton("取消", new DialogInterface.OnClickListener() {
                   @Override
                   public void onClick(DialogInterface dialog, int which) {
                       // 使用用户引导助手显示权限被拒绝的处理
                       userGuideHelper.showPermissionDeniedGuide(title, message);
                   }
               })
               .setNeutralButton("了解更多", new DialogInterface.OnClickListener() {
                   @Override
                   public void onClick(DialogInterface dialog, int which) {
                       userGuideHelper.showDetailedPermissionGuide();
                   }
               })
               .setCancelable(false)
               .show();
    }

    /**
     * 显示管理所有文件权限对话框 (Android 11+)
     */
    private void showManageStoragePermissionDialog() {
        new AlertDialog.Builder(this)
            .setTitle("需要文件管理权限")
            .setMessage("为了正常使用扫码功能，应用需要访问设备存储。请在设置中允许访问所有文件。")
            .setPositiveButton("去设置", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    try {
                        Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                        intent.setData(Uri.parse("package:" + getPackageName()));
                        manageStoragePermissionLauncher.launch(intent);
                    } catch (Exception e) {
                        // 如果无法打开特定设置页面，打开通用的应用设置页面
                        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                        intent.setData(Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                        Toast.makeText(MainActivity.this, "请在权限设置中允许访问所有文件", Toast.LENGTH_LONG).show();
                    }
                }
            })
            .setNegativeButton("取消", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    Toast.makeText(MainActivity.this, "文件权限被拒绝，扫码功能可能无法正常使用", Toast.LENGTH_LONG).show();
                }
            })
            .setCancelable(false)
            .show();
    }

    /**
     * 检查是否有存储权限
     */
    private boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) 
                == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    //各种权限的判断
    private void toggleNotificationListenerService(Context context) {
        PackageManager pm = context.getPackageManager();
        pm.setComponentEnabledSetting(new ComponentName(context, NeNotificationService2.class),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);

        pm.setComponentEnabledSetting(new ComponentName(context, NeNotificationService2.class),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
    }

    public boolean isNotificationListenersEnabled() {
        String pkgName = getPackageName();
        final String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        if (!TextUtils.isEmpty(flat)) {
            final String[] names = flat.split(":");
            for (int i = 0; i < names.length; i++) {
                final ComponentName cn = ComponentName.unflattenFromString(names[i]);
                if (cn != null) {
                    if (TextUtils.equals(pkgName, cn.getPackageName())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    protected boolean gotoNotificationAccessSetting() {
        try {
            Intent intent = new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException e) {//普通情况下找不到的时候需要再特殊处理找一次
            try {
                Intent intent = new Intent();
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ComponentName cn = new ComponentName("com.android.settings", "com.android.settings.Settings$NotificationAccessSettingsActivity");
                intent.setComponent(cn);
                intent.putExtra(":settings:show_fragment", "NotificationAccessSettings");
                startActivity(intent);
                return true;
            } catch (Exception e1) {
                e1.printStackTrace();
            }
            Toast.makeText(this, "对不起，您的手机暂不支持", Toast.LENGTH_SHORT).show();
            e.printStackTrace();
            return false;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        
        // 处理管理所有文件权限设置返回
        if (requestCode == Constant.REQ_PERM_MANAGE_EXTERNAL_STORAGE) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (Environment.isExternalStorageManager()) {
                    Toast.makeText(this, "文件管理权限已授予", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "文件管理权限未授予，扫码功能可能无法正常使用", Toast.LENGTH_LONG).show();
                }
            }
            return;
        }
        
        // 兼容旧扫码入口，使用相同的服务端验证流程。
        if (requestCode == Constant.REQ_QR_CODE && resultCode == RESULT_OK && data != null
                && data.getExtras() != null) {
            handleQrCodeResult(data.getExtras().getString(Constant.INTENT_EXTRA_KEY_QR_SCAN));
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        switch (requestCode) {
            case Constant.REQ_PERM_CAMERA:
                // 摄像头权限申请
                if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this, "相机权限已授予", Toast.LENGTH_SHORT).show();
                    // 重新检查扫码所需的所有权限
                    startQrCode(null);
                } else {
                    Toast.makeText(this, "相机权限被拒绝，无法使用扫码功能", Toast.LENGTH_LONG).show();
                }
                break;
                
            case Constant.REQ_PERM_EXTERNAL_STORAGE:
                // 文件读写权限申请
                if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this, "存储权限已授予", Toast.LENGTH_SHORT).show();
                    // 重新检查扫码所需的所有权限
                    startQrCode(null);
                } else {
                    Toast.makeText(this, "存储权限被拒绝，扫码功能可能无法正常使用", Toast.LENGTH_LONG).show();
                }
                break;
                
            case Constant.REQ_PERM_POST_NOTIFICATIONS:
                // 通知权限申请 (Android 13+)
                if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    checkPush(findViewById(R.id.btn_checkpush));
                } else {
                    Toast.makeText(this, "通知权限被拒绝，可能无法正常显示通知", Toast.LENGTH_LONG).show();
                }
                break;
        }
    }

    // 实现ThemeChangeListener接口
    @Override
    public void onThemeChanged(android.content.res.Configuration newConfig) {
        // 配置变化会重建 Activity；不要在现有 Activity 上再次叠加动态主题。
        Log.d(TAG, "系统主题配置已变化");
    }

    @Override
    public void onDynamicColorChanged(boolean enabled) {
        Log.d(TAG, "动态颜色设置已变化: " + enabled);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        
        // 检查是否是主题相关的配置变化
        if ((newConfig.uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) != 
            (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)) {
            // 主题模式发生了变化
            onThemeChanged(newConfig);
        }
    }
    
    /**
     * 初始化启动画面诊断功能
     */
    private void initializeSplashScreenDiagnostics() {
        try {
            Log.d(TAG, "初始化启动画面诊断功能");
            
            // 记录启动画面开始
            SplashScreenLogger.logStartup("启动画面诊断初始化开始");
            
            // 创建错误处理器（release版本也需要）
            splashScreenErrorHandler = new SplashScreenErrorHandler(this);
            
            // 创建主题适配器
            splashScreenThemeAdapter = new SplashScreenThemeAdapter(this);
            splashScreenThemeAdapter.applySplashScreenThemeAdaptation(this);
            
            // 创建性能优化器并开始优化
            performanceOptimizer = new SplashScreenPerformanceOptimizer(this);
            performanceOptimizer.startOptimization(this);
            
            // 初始化传统启动画面辅助类
            if (LegacySplashScreenHelper.needsLegacyHandling()) {
                legacySplashScreenHelper = new LegacySplashScreenHelper(this);
                legacySplashScreenHelper.setupLegacySplashScreen();
                SplashScreenLogger.logStartup("传统启动画面辅助类初始化完成");
            }
            
            // 详细诊断功能仅在debug版本中启用
            if (BuildConfig.DEBUG) {
                // 创建诊断工具
                splashScreenDiagnostic = new SplashScreenDiagnosticImpl(this);
                
                // 记录设备信息
                SplashScreenSupport support = splashScreenDiagnostic.getSplashScreenSupport();
                SplashScreenLogger.logDeviceInfo(support);
                
                // 记录主题适配信息
                SplashScreenLogger.logInfo(splashScreenThemeAdapter.getThemeAdaptationSummary());
                
                // 执行快速诊断检查
                performQuickDiagnosticCheck();
            }
            
            SplashScreenLogger.logStartup("启动画面诊断功能初始化完成");
            Log.d(TAG, "启动画面诊断功能初始化完成");
            
        } catch (Exception e) {
            Log.e(TAG, "启动画面诊断初始化失败: " + e.getMessage(), e);
            SplashScreenLogger.logError("启动画面诊断初始化失败", e);
            
            // 即使诊断失败，也不应该影响应用正常启动
            if (splashScreenErrorHandler != null) {
                splashScreenErrorHandler.handleGeneralError(e, "诊断初始化");
            }
        }
    }
    
    /**
     * 执行快速诊断检查
     */
    private void performQuickDiagnosticCheck() {
        try {
            if (splashScreenDiagnostic == null) return;
            
            // 验证资源完整性
            boolean resourcesValid = splashScreenDiagnostic.validateSplashScreenResources();
            if (!resourcesValid) {
                Log.w(TAG, "启动画面资源验证失败");
                appendLog("启动画面资源验证失败，可能影响启动体验");
                
                if (splashScreenErrorHandler != null) {
                    splashScreenErrorHandler.handleResourceError(
                        new android.content.res.Resources.NotFoundException("启动画面资源验证失败")
                    );
                }
            }
            
            // 获取支持信息
            SplashScreenSupport support = splashScreenDiagnostic.getSplashScreenSupport();
            Log.d(TAG, "启动画面支持: " + support.getSupportedType().getDescription());
            
        } catch (Exception e) {
            Log.w(TAG, "快速诊断检查失败: " + e.getMessage());
        }
    }
    
    /**
     * 执行启动画面诊断后处理
     */
    private void performPostSplashScreenDiagnostics() {
        try {
            if (legacySplashScreenHelper != null) {
                // 对于传统启动画面，执行过渡动画
                int duration = LegacySplashScreenHelper.getRecommendedSplashDuration(this);
                legacySplashScreenHelper.performSplashTransition(duration, () -> {
                    Log.d(TAG, "传统启动画面过渡完成");
                });
            }
            
            // 在后台执行完整的诊断检查
            new Thread(() -> {
                try {
                    performCompleteDiagnosticCheck();
                } catch (Exception e) {
                    Log.w(TAG, "后台诊断检查失败: " + e.getMessage());
                }
            }).start();
            
        } catch (Exception e) {
            Log.w(TAG, "启动画面诊断后处理失败: " + e.getMessage());
        }
    }
    
    /**
     * 执行完整的诊断检查（后台执行）
     */
    private void performCompleteDiagnosticCheck() {
        try {
            if (splashScreenDiagnostic == null) return;
            
            Log.d(TAG, "开始完整启动画面诊断检查");
            
            // 执行完整配置检查
            DiagnosticResult result = splashScreenDiagnostic.checkSplashScreenConfiguration();
            
            // 记录诊断结果
            Log.d(TAG, "诊断结果: " + result.toString());
            
            if (result.hasIssues()) {
                // 在主线程中更新UI
                handler.post(() -> {
                    String message = "发现启动画面配置问题 " + result.getIssueCount() + " 个";
                    appendLog(message);
                    
                    // 显示问题详情
                    for (String issue : result.getIssues()) {
                        appendLog("问题: " + issue);
                    }
                    for (String recommendation : result.getRecommendations()) {
                        appendLog("建议: " + recommendation);
                    }
                });
                
                // 尝试自动修复一些问题
                attemptAutoFix(result);
            } else {
                handler.post(() -> {
                    appendLog("启动画面配置检查通过");
                });
            }
            
            Log.d(TAG, "完整启动画面诊断检查完成");
            
        } catch (Exception e) {
            Log.e(TAG, "完整诊断检查异常: " + e.getMessage(), e);
            handler.post(() -> {
                appendLog("启动画面诊断检查异常: " + e.getMessage());
            });
        }
    }
    
    /**
     * 尝试自动修复启动画面问题
     */
    private void attemptAutoFix(DiagnosticResult result) {
        try {
            if (splashScreenErrorHandler == null) return;
            
            Log.d(TAG, "尝试自动修复启动画面问题");
            
            for (String issue : result.getIssues()) {
                if (issue.contains("资源")) {
                    splashScreenErrorHandler.handleResourceError(
                        new android.content.res.Resources.NotFoundException(issue)
                    );
                } else if (issue.contains("主题") || issue.contains("配置")) {
                    splashScreenErrorHandler.handleThemeError(
                        new RuntimeException(issue)
                    );
                } else if (issue.contains("兼容性")) {
                    splashScreenErrorHandler.handleCompatibilityError(
                        new UnsupportedOperationException(issue)
                    );
                }
            }
            
            // 记录修复尝试
            handler.post(() -> {
                appendLog("已尝试自动修复启动画面问题");
            });
            
        } catch (Exception e) {
            Log.w(TAG, "自动修复失败: " + e.getMessage());
        }
    }
    
    /**
     * 手动触发启动画面诊断
     * 可以通过UI按钮调用（详细诊断仅在debug版本中可用）
     */
    public void triggerSplashScreenDiagnostic(View view) {
        try {
            // 添加触觉反馈
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            
            if (!BuildConfig.DEBUG) {
                appendLog("详细诊断功能仅在debug版本中可用");
                appendLog("Release版本仅提供基础启动画面优化");
                return;
            }
            
            appendLog("开始手动启动画面诊断...");
            
            new Thread(() -> {
                try {
                    if (splashScreenDiagnostic != null) {
                        DiagnosticResult result = splashScreenDiagnostic.checkSplashScreenConfiguration();
                        SplashScreenSupport support = splashScreenDiagnostic.getSplashScreenSupport();
                        
                        handler.post(() -> {
                            // 显示诊断结果
                            appendLog("=== 启动画面诊断结果 ===");
                            appendLog("设备支持: " + support.getSupportedType().getDescription());
                            appendLog("配置有效: " + (result.isConfigurationValid() ? "是" : "否"));
                            appendLog("资源有效: " + (result.areResourcesValid() ? "是" : "否"));
                            appendLog("问题数量: " + result.getIssueCount());
                            
                            if (result.hasIssues()) {
                                appendLog("--- 发现的问题 ---");
                                for (String issue : result.getIssues()) {
                                    appendLog("• " + issue);
                                }
                                
                                appendLog("--- 修复建议 ---");
                                for (String recommendation : result.getRecommendations()) {
                                    appendLog("• " + recommendation);
                                }
                            }
                            
                            appendLog("=== 诊断完成 ===");
                        });
                    }
                } catch (Exception e) {
                    handler.post(() -> {
                        appendLog("手动诊断失败: " + e.getMessage());
                    });
                }
            }).start();
            
        } catch (Exception e) {
            Log.e(TAG, "触发手动诊断失败: " + e.getMessage(), e);
            appendLog("触发诊断失败: " + e.getMessage());
        }
    }
    
    /**
     * 启动启动画面测试工具
     * 可以通过UI按钮调用（仅在debug版本中可用）
     */
    public void launchSplashScreenTestTool(View view) {
        if (!BuildConfig.DEBUG) {
            appendLog("测试工具仅在debug版本中可用");
            return;
        }
        
        try {
            // 添加触觉反馈
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            
            appendLog("启动启动画面测试工具...");
            
            Intent intent = new Intent(this, SplashScreenTestActivity.class);
            startActivity(intent);
            
        } catch (Exception e) {
            Log.e(TAG, "启动测试工具失败: " + e.getMessage(), e);
            appendLog("启动测试工具失败: " + e.getMessage());
        }
    }
    
}
