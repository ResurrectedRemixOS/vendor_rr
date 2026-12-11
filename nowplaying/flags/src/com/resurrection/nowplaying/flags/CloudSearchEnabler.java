package com.resurrection.nowplaying.flags;

import android.Manifest;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.DeviceConfig;
import android.provider.Settings;
import android.util.Log;

/**
 * Keeps Android System Intelligence's Now Playing flags applied on a non-Pixel
 * device. Recognition itself is SoftwareMusicHal. This package re-applies the
 * flags at boot and after Play updates, skips Pixel's setup wizard, lets ASI read
 * the call state, and turns listening on through ASI's own switch until ASI has it on.
 */
public final class CloudSearchEnabler {
    private static final String TAG = "NowPlayingFlags";
    private static final String NAMESPACE = "device_personalization_services";
    private static final String ASI = "com.google.android.as";
    private static final String ASI_RECEIVER =
            "com.google.intelligence.sense.ambientmusic.InternalBroadcastReceiver";
    private static final String ACTION_TOGGLE =
            "com.google.intelligence.sense.ambientmusic.TOGGLE_SETTINGS";
    private static final String EXTRA_TOGGLE_STATE = "android.app.slice.extra.TOGGLE_STATE";
    private static final String KEY_TURNED_ON = "rr_now_playing_turned_on";
    private static final String KEY_TURN_ON_TRIES = "rr_now_playing_turn_on_tries";
    // ASI's copy of its switch, which it writes back whenever it starts.
    private static final String KEY_ASI_SWITCH = "now_playing_enabled";
    static final String ACTION_TURN_ON = "com.resurrection.nowplaying.flags.TURN_ON";
    private static final int MAX_TURN_ON_TRIES = 3;
    // ASI loads the library its switch needs from a background task as it starts. A toggle
    // that gets there first crashes it before the switch is saved.
    private static final long TURN_ON_DELAY_MS = 90_000;
    // Long enough for ASI to come back from that crash and write its switch back, short
    // enough not to undo someone who turns it off.
    private static final long TURN_ON_CHECK_DELAY_MS = 60_000;
    private static final String NOW_PLAYING = "com.google.android.apps.pixel.nowplaying";
    // Only Play's full app has this; the ROM ships a stub.
    private static final ComponentName NOW_PLAYING_MAIN = new ComponentName(NOW_PLAYING,
            NOW_PLAYING + ".mainscreen.NowPlayingMainActivity");
    // The stub's launcher entry, off by default. It opens ASI's history.
    private static final ComponentName STUB_HISTORY = new ComponentName(NOW_PLAYING,
            NOW_PLAYING + ".history.NowPlayingHistoryActivity");
    private static final String HISTORY_ENTRY_MARKER = "rr_now_playing_history_entry";
    private static final String REDIRECT = "NowPlaying__redirect_astrea_min_version";
    private static final String SYSTEMUI = "systemui";
    private static final String EXTENDED =
            "com.google.android.systemui.now_playing_lockscreen_extended_interaction";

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
        boolean fullApp = hasFullApp(context.getPackageManager());
        if (setRedirect(fullApp)) {
            setExtended();
        }
        setHistoryEntry(context, fullApp);
        if (context.getSystemService(UserManager.class).isUserUnlocked()) {
            allowCallState(context);
            turnOnLater(context, TURN_ON_DELAY_MS);
        }
    }

    private static boolean hasFullApp(PackageManager pm) {
        try {
            pm.getActivityInfo(NOW_PLAYING_MAIN, PackageManager.MATCH_DISABLED_COMPONENTS
                    | PackageManager.MATCH_DIRECT_BOOT_AWARE
                    | PackageManager.MATCH_DIRECT_BOOT_UNAWARE);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private static boolean setRedirect(boolean fullApp) {
        String ours = String.valueOf(Long.MAX_VALUE);
        try {
            if (!fullApp) {
                DeviceConfig.setProperty(NAMESPACE, REDIRECT, ours, true);
                DeviceConfig.setLocalOverride(NAMESPACE, REDIRECT, ours);
            } else if (ours.equals(DeviceConfig.getProperty(NAMESPACE, REDIRECT))) {
                DeviceConfig.clearLocalOverride(NAMESPACE, REDIRECT);
                if (ours.equals(DeviceConfig.getProperty(NAMESPACE, REDIRECT))) {
                    DeviceConfig.deleteProperty(NAMESPACE, REDIRECT);
                }
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "Unable to set the history redirect", t);
            return false;
        }
    }

    private static void setExtended() {
        try {
            DeviceConfig.setProperty(SYSTEMUI, EXTENDED, "true", true);
            DeviceConfig.setLocalOverride(SYSTEMUI, EXTENDED, "true");
        } catch (Throwable t) {
            Log.w(TAG, "Unable to set DeviceConfig " + EXTENDED, t);
        }
    }

    /**
     * Play swaps the stub for the full Now Playing app only on Pixels. Everywhere else ASI
     * keeps the history itself, and the stub's launcher entry opens it.
     */
    private static void setHistoryEntry(Context context, boolean fullApp) {
        PackageManager pm = context.getPackageManager();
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

    private static void turnOnLater(Context context, long delayMillis) {
        try {
            if (Settings.Secure.getInt(context.getContentResolver(), KEY_TURNED_ON, 0) != 0) {
                return;
            }
            PendingIntent turnOn = PendingIntent.getBroadcast(context, 0,
                    new Intent(ACTION_TURN_ON).setClass(context, BootReceiver.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            context.getSystemService(AlarmManager.class).set(AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + delayMillis, turnOn);
        } catch (Throwable t) {
            Log.w(TAG, "Unable to schedule turning Now Playing on", t);
        }
    }

    /**
     * Sends ASI its toggle, then comes back to see that it took. It is done once ASI has the
     * switch on, or after the last try, which leaves the switch to the user.
     */
    static void turnOn(Context context) {
        ContentResolver resolver = context.getContentResolver();
        try {
            if (Settings.Secure.getInt(resolver, KEY_TURNED_ON, 0) != 0) {
                return;
            }
            int tries = Settings.Secure.getInt(resolver, KEY_TURN_ON_TRIES, 0);
            if (Settings.Secure.getInt(resolver, KEY_ASI_SWITCH, 0) == 1
                    || tries >= MAX_TURN_ON_TRIES) {
                Settings.Secure.putInt(resolver, KEY_TURNED_ON, 1);
                return;
            }
            Settings.Secure.putInt(resolver, KEY_TURN_ON_TRIES, tries + 1);
            Log.i(TAG, "Turning Now Playing on, try " + (tries + 1));
            context.sendBroadcast(new Intent(ACTION_TOGGLE)
                    .setClassName(ASI, ASI_RECEIVER)
                    .putExtra(EXTRA_TOGGLE_STATE, true));
            turnOnLater(context, TURN_ON_CHECK_DELAY_MS);
        } catch (Throwable t) {
            Log.w(TAG, "Unable to turn Now Playing on", t);
        }
    }
}
