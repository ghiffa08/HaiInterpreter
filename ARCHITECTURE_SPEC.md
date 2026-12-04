
# ARCHITECTURE_SPEC.md — Technical Implementation Specs

## Feature 1: Split Audio Routing (Built-in Mic + Bluetooth Earbuds Output)

- **Target Component:** Locate the `AudioRecord` initialization inside the recorder/audio-capture class (typically `Recorder.java` or within the `voice` / `bluetooth` package).
- **Implementation Logic:**
  1. Create an `AudioRoutingManager` utility class (or helper methods) using `android.media.AudioManager` and `android.media.AudioDeviceInfo`.
  2. Query input devices via `audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)`.
  3. Find the primary built-in mic (`device.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC`).
  4. When "Force Phone Mic" preference is enabled (`SharedPreferences` key: `pref_force_builtin_mic`, default: `true`), call `audioRecord.setPreferredDevice(builtInMicDevice)` before `audioRecord.startRecording()`.
  5. Ensure `AudioManager.isBluetoothScoOn()` is NOT forced on when `pref_force_builtin_mic == true`, allowing TTS `AudioTrack` / `TextToSpeech` to stream cleanly over `TYPE_BLUETOOTH_A2DP` to Galaxy Buds Core.
  6. Register an `AudioDeviceCallback` to re-apply `setPreferredDevice` if Bluetooth peripherals connect/disconnect mid-session.

## Feature 2: Walkie-Talkie UI Quick Toggle & Screen Wake Lock

- **Target Component:** Walkie-Talkie Fragment/Activity (`WalkieTalkieFragment.java` and its XML layout).
- **UI Addition:**
  - Add a compact toggle button/chip in the top toolbar or control bar indicating active mic source:
    - Icon/Label A: `Phone Mic` (Default — optimal for table/stage use)
    - Icon/Label B: `BT Mic` (Uses connected Bluetooth headset mic)
  - Toggling updates `pref_force_builtin_mic` and restarts/rebinds `AudioRecord` preferred device smoothly.
- **Wake Lock:**
  - Add `getActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);` in `onResume()` of Walkie-Talkie view, and clear it in `onPause()`.

## Feature 3: Seminar Transcript Export (`.md` / `.txt`)

- **Target Component:** Walkie-Talkie message list adapter / toolbar menu.
- **Implementation Logic:**
  - Add an "Export Transcript" action button.
  - Format current session messages into clean Markdown:
    ```markdown
    # HaiTranslator Session - YYYY-MM-DD HH:mm
    - **[Source]:** <Original Mandarin Text>
      **[Translated]:** <Indonesian Translation>
    ```
  - Trigger Android `Intent.ACTION_SEND` (`text/plain`) or `ACTION_CREATE_DOCUMENT` so the user can save directly to local storage or share to notes.

## Feature 4: App Rebranding & Namespace Isolation

- Update `applicationId` in `app/build.gradle` to `"dev.ghiffa.haitranslator"`.
- Update `app_name` in `app/src/main/res/values/strings.xml` to `"HaiTranslator"`.
- Keep existing package structure (`nie.translator.rtranslator`) intact in Java/C++ JNI signatures so native JNI method bindings (`Java_nie_translator_rtranslator_...`) do NOT break!
