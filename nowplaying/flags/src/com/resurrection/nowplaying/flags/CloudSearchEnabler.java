package com.resurrection.nowplaying.flags;

import android.Manifest;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.DeviceConfig;
import android.provider.Settings;
import android.util.Log;

/**
 * Keeps Android System Intelligence's Now Playing flags applied on a non-Pixel
 * device. Recognition itself is SoftwareMusicHal. This package re-applies the
 * flags at boot and after Play updates, skips Pixel's setup wizard, lets ASI read
 * the call state, and turns listening on once through ASI's own switch.
 */
public final class CloudSearchEnabler {
    private static final String TAG = "NowPlayingFlags";
    private static final String NAMESPACE = "device_personalization_services";
    private static final String ASI = "com.google.android.as";
    private static final String NOW_PLAYING = "com.google.android.apps.pixel.nowplaying";
    // Only Play's full app has this; the ROM ships a stub.
    private static final ComponentName NOW_PLAYING_MAIN = new ComponentName(NOW_PLAYING,
            NOW_PLAYING + ".mainscreen.NowPlayingMainActivity");
    // The stub's launcher entry, off by default. It opens ASI's history.
    private static final ComponentName STUB_HISTORY = new ComponentName(NOW_PLAYING,
            NOW_PLAYING + ".history.NowPlayingHistoryActivity");
    // ASI hands its history to the full app once Astrea is this new. Without the app it
    // shows a Play Store prompt instead, and both buttons close the history.
    private static final String HISTORY_REDIRECT = "NowPlaying__redirect_astrea_min_version";
    private static final String NO_REDIRECT = String.valueOf(Long.MAX_VALUE);
    private static final String HISTORY_ENTRY_MARKER = "rr_now_playing_history_entry";

    private static final String[][] FLAGS = {
        {"NowPlaying__now_playing_allowed", "true"},
        {"NowPlaying__enable_now_playing_for_main_user", "true"},
        {"NowPlaying__ambient_music_use_dsp_audio_source", "true"},
        {"NowPlaying__ambient_music_on_demand_enabled", "true"},
        {"NowPlaying__ambient_music_on_demand_classic_enabled_by_default", "true"},
        {"NowPlaying__cloud_api_allowed", "true"},
        {"NowPlaying__ambient_music_show_album_art", "true"},
        {"NowPlaying__ambient_music_download_album_art_via_astrea", "true"},
        {"NowPlaying__ambient_music_use_metadata_shards_database", "true"},
        {"NowPlaying__ambient_music_use_enhanced_matches_database", "true"},
        {"NowPlaying__on_demand_hide_if_fingerprinter_install_not_confirmed", "false"},
        {"NowPlaying__ambient_music_on_demand_search_use_new_opt_in_flow", "false"},
        {"NowPlaying__enable_now_playing_lock_screen_update", "true"},
        {"NowPlaying__enable_now_playing_sysui_updates", "true"},
        {"NowPlaying__enable_now_playing_updates", "true"},
        {"NowPlaying__enable_now_playing_quick_affordance", "true"},
        {"NowPlaying__enable_now_playing_quick_settings", "false"},
        {"PccNext__use_astrea_feature_setting_writer", "true"},
    };

    private CloudSearchEnabler() {}

    public static void apply(Context context) {
        try {
            Settings.Secure.putInt(context.getContentResolver(),
                    "now_playing_suw_visited_by_user", 1);
        } catch (Throwable t) {
            Log.w(TAG, "Unable to set secure NP settings", t);
        }
        for (String[] flag : FLAGS) {
            try {
                DeviceConfig.setProperty(NAMESPACE, flag[0], flag[1], /* makeDefault */ true);
                // Where Play services writes this namespace it replaces it whole;
                // an override keeps our value.
                DeviceConfig.setLocalOverride(NAMESPACE, flag[0], flag[1]);
            } catch (Throwable t) {
                Log.w(TAG, "Unable to set DeviceConfig " + flag[0], t);
            }
        }
        Log.i(TAG, "Applied Now Playing DeviceConfig flags");
        keepHistoryInAsi(context);
        if (context.getSystemService(UserManager.class).isUserUnlocked()) {
            allowCallState(context);
        }
    }

    /**
     * Play swaps the stub for the full Now Playing app only on Pixels. Everywhere else ASI
     * keeps the history itself, and the stub's launcher entry opens it.
     */
    private static void keepHistoryInAsi(Context context) {
        PackageManager pm = context.getPackageManager();
        boolean fullApp;
        try {
            pm.getActivityInfo(NOW_PLAYING_MAIN, PackageManager.MATCH_DISABLED_COMPONENTS
                    | PackageManager.MATCH_DIRECT_BOOT_AWARE
                    | PackageManager.MATCH_DIRECT_BOOT_UNAWARE);
            fullApp = true;
        } catch (PackageManager.NameNotFoundException e) {
            fullApp = false;
        }
        try {
            if (fullApp) {
                DeviceConfig.clearLocalOverride(NAMESPACE, HISTORY_REDIRECT);
                if (NO_REDIRECT.equals(DeviceConfig.getProperty(NAMESPACE, HISTORY_REDIRECT))) {
                    DeviceConfig.deleteProperty(NAMESPACE, HISTORY_REDIRECT);
                }
            } else {
                DeviceConfig.setProperty(NAMESPACE, HISTORY_REDIRECT, NO_REDIRECT,
                        /* makeDefault */ true);
                DeviceConfig.setLocalOverride(NAMESPACE, HISTORY_REDIRECT, NO_REDIRECT);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Unable to set the history redirect", t);
        }
        try {
            pm.getApplicationInfo(NOW_PLAYING, PackageManager.MATCH_DISABLED_COMPONENTS);
        } catch (PackageManager.NameNotFoundException e) {
            return;
        }
        ContentResolver cr = context.getContentResolver();
        try {
            if (!fullApp) {
                if (pm.getComponentEnabledSetting(STUB_HISTORY)
                        == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                    pm.setComponentEnabledSetting(STUB_HISTORY,
                            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                            PackageManager.DONT_KILL_APP);
                    Settings.Secure.putInt(cr, HISTORY_ENTRY_MARKER, 1);
                }
            } else if (Settings.Secure.getInt(cr, HISTORY_ENTRY_MARKER, 0) == 1) {
                Settings.Secure.putInt(cr, HISTORY_ENTRY_MARKER, 0);
                pm.setComponentEnabledSetting(STUB_HISTORY,
                        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                        PackageManager.DONT_KILL_APP);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Unable to set the Now Playing launcher entry", t);
        }
    }

    private static void allowCallState(Context context) {
        PackageManager pm = context.getPackageManager();
        UserHandle user = context.getUser();
        try {
            int flags = pm.getPermissionFlags(Manifest.permission.READ_PHONE_STATE, ASI, user);
            if ((flags & (PackageManager.FLAG_PERMISSION_USER_SET
                    | PackageManager.FLAG_PERMISSION_USER_FIXED)) == 0) {
                pm.grantRuntimePermission(ASI, Manifest.permission.READ_PHONE_STATE, user);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Unable to grant ASI the call state", t);
        }
    }
}
