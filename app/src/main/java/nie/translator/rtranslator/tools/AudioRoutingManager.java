package nie.translator.rtranslator.tools;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.util.Log;

import androidx.annotation.Nullable;

public class AudioRoutingManager {
    public static final String PREF_FORCE_BUILTIN_MIC = "pref_force_builtin_mic";
    private static final String TAG = "AudioRoutingManager";

    public static boolean isForceBuiltInMic(Context context) {
        if (context == null) return true;
        SharedPreferences sp = context.getSharedPreferences("default", Context.MODE_PRIVATE);
        return sp.getBoolean(PREF_FORCE_BUILTIN_MIC, true);
    }

    public static void setForceBuiltInMic(Context context, boolean forceBuiltIn) {
        if (context == null) return;
        SharedPreferences sp = context.getSharedPreferences("default", Context.MODE_PRIVATE);
        sp.edit().putBoolean(PREF_FORCE_BUILTIN_MIC, forceBuiltIn).apply();
    }

    @Nullable
    public static AudioDeviceInfo getBuiltInMicDevice(AudioManager audioManager) {
        if (audioManager == null) return null;
        try {
            AudioDeviceInfo[] devices = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS);
            for (AudioDeviceInfo device : devices) {
                if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                    return device;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error getting built-in mic device", e);
        }
        return null;
    }

    @Nullable
    public static AudioDeviceInfo getBluetoothMicDevice(AudioManager audioManager) {
        if (audioManager == null) return null;
        try {
            AudioDeviceInfo[] devices = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS);
            for (AudioDeviceInfo device : devices) {
                int type = device.getType();
                // TYPE_BLUETOOTH_A2DP is an OUTPUT-only profile (no mic); exclude it here.
                if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        type == AudioDeviceInfo.TYPE_BLE_HEADSET) {
                    return device;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error getting Bluetooth mic device", e);
        }
        return null;
    }

    public static boolean hasBluetoothInputDevice(AudioManager audioManager) {
        return getBluetoothMicDevice(audioManager) != null;
    }

    public static boolean isHeadsetOrBluetoothConnected(AudioManager audioManager) {
        if (audioManager == null) return false;
        try {
            AudioDeviceInfo[] devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            for (AudioDeviceInfo device : devices) {
                int type = device.getType();
                if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        type == AudioDeviceInfo.TYPE_USB_HEADSET) {
                    return true;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error checking audio output devices", e);
        }
        return false;
    }

    public static boolean applyAudioRouting(Context context, AudioManager audioManager, AudioRecord audioRecord) {
        if (audioManager == null || audioRecord == null) {
            return false;
        }
        boolean forceBuiltIn = isForceBuiltInMic(context);
        Log.d(TAG, "applyAudioRouting: forceBuiltIn=" + forceBuiltIn);

        try {
            if (forceBuiltIn) {
                // Ensure SCO is turned off so media output (TTS) streams over high-fidelity A2DP
                try {
                    if (audioManager.isBluetoothScoOn()) {
                        audioManager.stopBluetoothSco();
                        audioManager.setBluetoothScoOn(false);
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Error stopping Bluetooth SCO", e);
                }

                AudioDeviceInfo builtInMic = getBuiltInMicDevice(audioManager);
                if (builtInMic != null) {
                    boolean success = audioRecord.setPreferredDevice(builtInMic);
                    Log.d(TAG, "setPreferredDevice(BUILTIN_MIC): " + success);
                    return success;
                } else {
                    Log.w(TAG, "Built-in mic not found in devices list; clearing preferred device");
                    audioRecord.setPreferredDevice(null);
                }
            } else {
                // User prefers Bluetooth Mic
                AudioDeviceInfo btMic = getBluetoothMicDevice(audioManager);
                if (btMic != null) {
                    if (btMic.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                        try {
                            audioManager.startBluetoothSco();
                            audioManager.setBluetoothScoOn(true);
                        } catch (Exception e) {
                            Log.w(TAG, "Error starting Bluetooth SCO", e);
                        }
                    }
                    boolean success = audioRecord.setPreferredDevice(btMic);
                    Log.d(TAG, "setPreferredDevice(BT_MIC): " + success);
                    return success;
                } else {
                    Log.d(TAG, "No Bluetooth mic found; clearing preferred device");
                    audioRecord.setPreferredDevice(null);
                }
            }
        } catch (SecurityException se) {
            Log.e(TAG, "SecurityException while applying audio routing (missing Bluetooth permissions?)", se);
        } catch (Exception e) {
            Log.e(TAG, "Unexpected error in applyAudioRouting", e);
        }
        return false;
    }
}
