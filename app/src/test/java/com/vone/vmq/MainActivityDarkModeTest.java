package com.vone.vmq;

import android.content.res.Configuration;
import android.os.Environment;

import androidx.core.content.ContextCompat;

import com.vone.qrcode.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 31, 34}, qualifiers = "night", shadows = MainActivityDarkModeTest.GrantAllFilesAccessShadow.class)
public class MainActivityDarkModeTest {

    @Implements(Environment.class)
    public static class GrantAllFilesAccessShadow {
        @Implementation
        protected static boolean isExternalStorageManager() {
            return true;
        }
    }

    @Test
    public void mainActivityLaunchesInDarkMode() {
        // The night qualifier already provides dark resources. Don't enqueue a global
        // AppCompat recreation while Robolectric is attaching the API 28 test window.
        ThemeUtils.setThemeMode(RuntimeEnvironment.getApplication(), ThemeUtils.THEME_MODE_SYSTEM);

        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();

        assertNotNull(activity.findViewById(R.id.edt_host));
        assertNotNull(activity.findViewById(R.id.status_heartbeat));
        assertEquals(Configuration.UI_MODE_NIGHT_YES,
                activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK);
        assertEquals(ContextCompat.getColor(activity, R.color.md_theme_dark_background),
                ContextCompat.getColor(activity, R.color.backgroundColor));
    }

    @Test
    @Config(qualifiers = "notnight")
    public void mainActivitySurvivesSystemThemeChange() {
        // 深色颜色即使被浅色启动诊断读取，也必须有默认资源，不能抛 NotFoundException。
        assertEquals((int) 0xFFD0BCFF,
                ContextCompat.getColor(RuntimeEnvironment.getApplication(), R.color.md_theme_dark_primary));
        ThemeUtils.setThemeMode(RuntimeEnvironment.getApplication(), ThemeUtils.THEME_MODE_SYSTEM);
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();

        Configuration darkConfiguration = new Configuration(controller.get().getResources().getConfiguration());
        darkConfiguration.uiMode = (darkConfiguration.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | Configuration.UI_MODE_NIGHT_YES;
        controller.configurationChange(darkConfiguration);

        assertEquals(Configuration.UI_MODE_NIGHT_YES,
                controller.get().getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK);
    }
}
