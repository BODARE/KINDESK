package app.kindesk;

import android.content.Context;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * Where meeting sound plays, like the speaker button in a WhatsApp call: the loudspeaker, the phone's earpiece,
 * Bluetooth earbuds or wired earphones. When earbuds connect, sound moves to them by itself; when they go,
 * it comes back to the loudspeaker.
 */
final class AudioRoute {

    static final int SPEAKER = 0;
    static final int EARPIECE = 1;
    static final int BLUETOOTH = 2;
    static final int WIRED = 3;

    private static volatile int chosen = SPEAKER;
    private static AudioDeviceCallback watcher;
    private static Runnable changed;

    private AudioRoute() {
    }

    static String name(int route) {
        switch (route) {
            case EARPIECE:
                return "Phone";
            case BLUETOOTH:
                return "Bluetooth";
            case WIRED:
                return "Earphones";
            default:
                return "Speaker";
        }
    }

    static int icon(int route) {
        switch (route) {
            case EARPIECE:
                return Icon.EARPIECE;
            case BLUETOOTH:
                return Icon.BLUETOOTH;
            case WIRED:
                return Icon.HEADPHONES;
            default:
                return Icon.SPEAKER;
        }
    }

    private static AudioManager am(Context c) {
        return (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
    }

    private static int routeOf(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
            case 26: // TYPE_BLE_HEADSET (Android 13)
                return BLUETOOTH;
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_USB_HEADSET:
                return WIRED;
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE:
                return EARPIECE;
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:
                return SPEAKER;
            default:
                return -1;
        }
    }

    /** The places sound can go right now, speaker first. */
    static List<Integer> available(Context c) {
        List<Integer> out = new ArrayList<>();
        out.add(SPEAKER);
        out.add(EARPIECE);
        try {
            AudioManager am = am(c);
            AudioDeviceInfo[] devs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            for (AudioDeviceInfo d : devs) {
                int r = routeOf(d.getType());
                if (r == BLUETOOTH || r == WIRED) {
                    if (!out.contains(r)) out.add(r);
                }
            }
        } catch (RuntimeException ignored) {
            // Speaker and earpiece only.
        }
        return out;
    }

    /** The product name of the connected earbuds (e.g. "boAt Airdopes"), or null. */
    static String deviceName(Context c, int route) {
        try {
            for (AudioDeviceInfo d : am(c).getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (routeOf(d.getType()) == route) {
                    CharSequence n = d.getProductName();
                    if (n != null && n.length() > 0 && !Build.MODEL.contentEquals(n)) return n.toString();
                }
            }
        } catch (RuntimeException ignored) {
            // No name.
        }
        return null;
    }

    static int current() {
        return chosen;
    }

    private static android.os.PowerManager.WakeLock ear;

    /** Phone held to the ear: screen goes dark so the cheek doesn't tap buttons, like a normal call. */
    private static synchronized void earScreen(Context c, boolean on) {
        try {
            if (on) {
                if (ear == null) {
                    android.os.PowerManager pm = (android.os.PowerManager) c.getApplicationContext()
                            .getSystemService(Context.POWER_SERVICE);
                    if (!pm.isWakeLockLevelSupported(android.os.PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return;
                    ear = pm.newWakeLock(android.os.PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "kindesk:ear");
                }
                if (!ear.isHeld()) ear.acquire(4 * 60 * 60 * 1000L);
            } else if (ear != null && ear.isHeld()) {
                ear.release();
            }
        } catch (RuntimeException ignored) {
            // No proximity sensor.
        }
    }

    /** Sends meeting sound to one place. */
    static void set(Context c, int route) {
        setRoute(c, route);
        earScreen(c, chosen == EARPIECE);
    }

    private static void setRoute(Context c, int route) {
        AudioManager am = am(c);
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                AudioDeviceInfo pick = null;
                for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                    if (routeOf(d.getType()) == route) {
                        pick = d;
                        break;
                    }
                }
                if (pick != null && am.setCommunicationDevice(pick)) {
                    chosen = route;
                    return;
                }
            }
            // Older phones (and a fallback)
            if (route == BLUETOOTH) {
                am.setSpeakerphoneOn(false);
                am.startBluetoothSco();
                am.setBluetoothScoOn(true);
            } else {
                if (am.isBluetoothScoOn()) {
                    am.setBluetoothScoOn(false);
                    am.stopBluetoothSco();
                }
                am.setSpeakerphoneOn(route == SPEAKER);
            }
            chosen = route;
        } catch (RuntimeException e) {
            // Leave it where it is.
        }
    }

    /** The best place when a meeting starts: earbuds if connected, else earphones, else the loudspeaker. */
    static void start(Context c, Runnable onChange) {
        changed = onChange;
        List<Integer> av = available(c);
        set(c, av.contains(BLUETOOTH) ? BLUETOOTH : av.contains(WIRED) ? WIRED : SPEAKER);
        try {
            AudioManager am = am(c);
            watcher = new AudioDeviceCallback() {
                @Override
                public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
                    for (AudioDeviceInfo d : added) {
                        int r = routeOf(d.getType());
                        if (d.isSink() && (r == BLUETOOTH || r == WIRED)) {
                            set(c, r); // earbuds just connected: use them, like a phone call does
                            fire();
                            return;
                        }
                    }
                }

                @Override
                public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                    for (AudioDeviceInfo d : removed) {
                        if (d.isSink() && routeOf(d.getType()) == chosen) {
                            set(c, SPEAKER); // the earbuds went away: back to the loudspeaker
                            fire();
                            return;
                        }
                    }
                }
            };
            am.registerAudioDeviceCallback(watcher, new Handler(Looper.getMainLooper()));
        } catch (RuntimeException ignored) {
            // No automatic switching on this phone.
        }
    }

    private static void fire() {
        Runnable r = changed;
        if (r != null) r.run();
    }

    /** Meeting over: give the phone's sound back to normal. */
    static void stop(Context c) {
        changed = null;
        earScreen(c, false);
        try {
            AudioManager am = am(c);
            if (watcher != null) am.unregisterAudioDeviceCallback(watcher);
            watcher = null;
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice();
            if (am.isBluetoothScoOn()) {
                am.setBluetoothScoOn(false);
                am.stopBluetoothSco();
            }
            am.setSpeakerphoneOn(false);
        } catch (RuntimeException ignored) {
            // Ignore.
        }
        chosen = SPEAKER;
    }
}
