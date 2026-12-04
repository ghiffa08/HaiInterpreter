/*
 * Copyright 2016 Luca Martino.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copyFile of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package nie.translator.rtranslator.settings;

import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.text.InputType;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroupAdapter;
import androidx.preference.SwitchPreferenceCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.R;
import nie.translator.rtranslator.tools.DeepMindClient;
import nie.translator.rtranslator.tools.ErrorCodes;
import nie.translator.rtranslator.tools.GalleryImageSelector;


public class SettingsFragment extends PreferenceFragmentCompat {
    public static final String DEFAULT_NAME = "user";
    //self callbacks
    public static final int ON_INTERNET_LACK = 0;
    //internet Lack types
    public static final int DOWNLOAD_LANGUAGES = 0;
    public static final int ON_MISSING_GOOGLE_TTS = 2;
    //variables
    private int downloads = 0;
    private boolean isDownloading = false;
    //objects
    private GalleryImageSelector userImageContainer;
    private ProgressBar progressBar;
    private Global global;
    private SettingsActivity activity;
    private UserNamePreference userNamePreference;
    private SupportLanguagesQuality supportLanguagesQualityPreference;

    private ShowOriginalTranscriptionMsgPreference showOriginalTranscriptionMsgPreference;
    private SupportTtsQualityPreference supportTtsQualityPreference;
    private LanguagePreference languagePreference;

    private Handler selfHandler = new Handler(new Handler.Callback() {
        @Override
        public boolean handleMessage(Message message) {
            final Bundle data = message.getData();
            removeDownload();
            switch (data.getInt("type")) {
                case ON_INTERNET_LACK: {
                    //creation of the dialog.
                    AlertDialog.Builder builder = new AlertDialog.Builder(activity);
                    builder.setCancelable(false);

                    switch (data.getInt("action")) {
                        case DOWNLOAD_LANGUAGES: {
                            builder.setMessage(R.string.error_internet_lack_loading_languages);
                            builder.setPositiveButton(R.string.retry, new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialogInterface, int i) {
                                    supportTtsQualityPreference.downloadLanguages();
                                }
                            });
                            builder.setNegativeButton(android.R.string.cancel, null);
                            break;
                        }
                    }
                    AlertDialog dialog = builder.create();
                    dialog.setCanceledOnTouchOutside(false);
                    dialog.show();
                    break;
                }
                case ON_MISSING_GOOGLE_TTS:
                    activity.showMissingGoogleTTSDialog(null);
                    break;

            }
            return true;
        }
    });


    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Load the preferences from an XML resource
        addPreferencesFromResource(R.xml.preferences);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        // Inflate the layout for this fragment
        return inflater.inflate(R.layout.fragment_settings, container, false);
    }

    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
        PreferenceGroupAdapter adapter = (PreferenceGroupAdapter) super.onCreateAdapter(super.getPreferenceScreen());
        RecyclerView recyclerView = view.findViewById(R.id.preference_recyclerview);
        recyclerView.setAdapter(adapter);
        recyclerView.setLayoutManager(new LinearLayoutManager(requireActivity()));


        // to scroll the scrollview up
        /*recyclerView.setFocusable(false);
        image.requestFocus();*/
    }

    @Override
    public void onActivityCreated(Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);
        activity = (SettingsActivity) requireActivity();
        global = (Global) activity.getApplication();
        progressBar = activity.findViewById(R.id.progressBarSettings);

        // user image initialization
        final UserImagePreference userImagePreference = (UserImagePreference) findPreference("userImage");
        userImagePreference.setLifecycleListener(new UserImagePreference.LifecycleListener() {
            @Override
            public void onBindViewHolder() {
                userImageContainer = new GalleryImageSelector(userImagePreference.getImage(), activity, SettingsFragment.this, R.drawable.user_icon, nie.translator.rtranslator.BuildConfig.APPLICATION_ID + ".provider");
            }
        });

        // user name initialization
        userNamePreference = (UserNamePreference) findPreference("changeName");
        userNamePreference.setActivity(activity);

        // change microphone sensibility initialization
        SeekBarPreference micSensibilityPreference = (SeekBarPreference) findPreference("micSensibilitySetting");
        micSensibilityPreference.initialize(activity, SeekBarPreference.MIC_SENSIBILITY_MODE);

        // language support option with low quality initialization
        supportLanguagesQualityPreference = (SupportLanguagesQuality) findPreference("languagesNNQualityLow");
        supportLanguagesQualityPreference.setFragment(this);

        // show transcription option initialization
        showOriginalTranscriptionMsgPreference = (ShowOriginalTranscriptionMsgPreference) findPreference("ShowOriginalTranscriptionMsgPreference");
        showOriginalTranscriptionMsgPreference.setFragment(this);

        // language support option with low quality tts initialization
        supportTtsQualityPreference = (SupportTtsQualityPreference) findPreference("languagesQualityLow");
        supportTtsQualityPreference.setFragment(this);

        // languages list initialization
        languagePreference = (LanguagePreference) findPreference("language");
        languagePreference.setFragment(this);
        languagePreference.initializeLanguagesList();

        // link tts settings initialization
        Preference ttsPreference = findPreference("tts");
        ttsPreference.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
            @Override
            public boolean onPreferenceClick(Preference preference) {
                Intent intent = new Intent();
                intent.setAction("com.android.settings.TTS_SETTINGS");
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(intent);
                return true;
            }
        });

        // link models manager initialization
        Preference modelsManagerPreference = findPreference("modelsManager");
        modelsManagerPreference.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
            @Override
            public boolean onPreferenceClick(Preference preference) {
                activity.startFragment(SettingsActivity.MODEL_MANAGER, null);
                return true;
            }
        });

        // change microphone sensibility initialization
        SeekBarPreference beamSizePreference = (SeekBarPreference) findPreference("BeamSizeSetting");
        beamSizePreference.initialize(activity, SeekBarPreference.BEAM_SIZE_MODE);

        // change microphone sensibility initialization
        SeekBarPreference speechTimeoutPreference = (SeekBarPreference) findPreference("SpeechTimeoutSetting");
        speechTimeoutPreference.initialize(activity, SeekBarPreference.SPEECH_TIMEOUT_MODE);

        // change microphone sensibility initialization
        SeekBarPreference prevVoiceDurationPreference = (SeekBarPreference) findPreference("PrevVoiceDurationSetting");
        prevVoiceDurationPreference.initialize(activity, SeekBarPreference.PREV_VOICE_DURATION_MODE);

        setupDeepMindPreferences();
    }

    private void setupDeepMindPreferences() {
        Preference modePref = findPreference("deepmindModePref");
        Preference apiKeyPref = findPreference("deepmindApiKeyPref");
        SwitchPreferenceCompat ttsSwitch = findPreference("deepmindTtsEnabledPref");
        Preference voicePref = findPreference("deepmindVoicePref");

        updateDeepMindSummaries(modePref, apiKeyPref, voicePref);

        if (modePref != null) {
            modePref.setOnPreferenceClickListener(p -> {
                String[] options = new String[]{
                        "Smart Hybrid (Utama Google DeepMind, Darurat Lokal)",
                        "Offline Local Only (Paksa Model Lokal)"
                };
                int current = DeepMindClient.getMode(activity);
                new MaterialAlertDialogBuilder(activity, R.style.MyThemeOverlay_MaterialComponents_MaterialAlertDialog)
                        .setTitle(R.string.preference_title_deepmind_mode)
                        .setSingleChoiceItems(options, current, (dialog, which) -> {
                            DeepMindClient.setMode(activity, which);
                            updateDeepMindSummaries(modePref, apiKeyPref, voicePref);
                            dialog.dismiss();
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return true;
            });
        }

        if (apiKeyPref != null) {
            apiKeyPref.setOnPreferenceClickListener(p -> {
                showDeepMindApiKeyDialog(modePref, apiKeyPref, voicePref);
                return true;
            });
        }

        if (ttsSwitch != null) {
            ttsSwitch.setChecked(DeepMindClient.isCloudTtsEnabled(activity));
            ttsSwitch.setOnPreferenceChangeListener((p, newVal) -> {
                DeepMindClient.setCloudTtsEnabled(activity, Boolean.TRUE.equals(newVal));
                return true;
            });
        }

        if (voicePref != null) {
            voicePref.setOnPreferenceClickListener(p -> {
                final String[] voices = DeepMindClient.AVAILABLE_VOICES;
                String[] labels = new String[]{
                        "Aoede (Natural & Warm Female)",
                        "Kore (Clear & Crisp Female)",
                        "Puck (Natural & Energetic Male)",
                        "Charon (Deep & Calm Male)"
                };
                String currentVoice = DeepMindClient.getVoice(activity);
                int checkedIdx = 0;
                for (int i = 0; i < voices.length; i++) {
                    if (voices[i].equals(currentVoice)) {
                        checkedIdx = i;
                        break;
                    }
                }
                new MaterialAlertDialogBuilder(activity, R.style.MyThemeOverlay_MaterialComponents_MaterialAlertDialog)
                        .setTitle(R.string.preference_title_deepmind_voice)
                        .setSingleChoiceItems(labels, checkedIdx, (dialog, which) -> {
                            DeepMindClient.setVoice(activity, voices[which]);
                            updateDeepMindSummaries(modePref, apiKeyPref, voicePref);
                            dialog.dismiss();
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return true;
            });
        }
    }

    private void updateDeepMindSummaries(@Nullable Preference modePref, @Nullable Preference apiKeyPref, @Nullable Preference voicePref) {
        if (modePref != null) {
            int mode = DeepMindClient.getMode(activity);
            modePref.setSummary(mode == DeepMindClient.MODE_SMART_HYBRID
                    ? "Smart Hybrid (Utama Google DeepMind, Darurat Lokal)"
                    : "Offline Local Only (Model Lokal)");
        }
        if (apiKeyPref != null) {
            String key = DeepMindClient.getApiKey(activity);
            if (key.isEmpty()) {
                apiKeyPref.setSummary("Belum diatur — ketuk untuk memasukkan Gemini API Key");
            } else {
                String tail = key.length() > 4 ? key.substring(key.length() - 4) : key;
                apiKeyPref.setSummary("Aktif (••••••••" + tail + ")");
            }
        }
        if (voicePref != null) {
            voicePref.setSummary("Suara aktif: " + DeepMindClient.getVoice(activity));
        }
    }

    private void showDeepMindApiKeyDialog(@Nullable Preference modePref, @Nullable Preference apiKeyPref, @Nullable Preference voicePref) {
        int pad = (int) (18 * getResources().getDisplayMetrics().density);
        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad / 2, pad, 0);

        TextView hint = new TextView(activity);
        hint.setText("Masukkan Gemini API Key dari Google AI Studio (aistudio.google.com). Key disimpan aman di perangkat ini.");
        hint.setTextSize(13f);
        hint.setPadding(0, 0, 0, pad / 2);
        container.addView(hint);

        final EditText input = new EditText(activity);
        input.setHint("AIzaSy...");
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setText(DeepMindClient.getApiKey(activity));
        container.addView(input);

        CheckBox showKeyCheck = new CheckBox(activity);
        showKeyCheck.setText("Tampilkan API Key");
        showKeyCheck.setOnCheckedChangeListener((btn, checked) -> {
            int sel = input.getSelectionEnd();
            input.setInputType(checked
                    ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                    : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
            if (sel >= 0) input.setSelection(Math.min(sel, input.getText().length()));
        });
        container.addView(showKeyCheck);

        final TextView testStatus = new TextView(activity);
        testStatus.setTextSize(12.5f);
        testStatus.setPadding(0, pad / 3, 0, 0);
        testStatus.setVisibility(View.GONE);
        container.addView(testStatus);

        AlertDialog dialog = new MaterialAlertDialogBuilder(activity, R.style.MyThemeOverlay_MaterialComponents_MaterialAlertDialog)
                .setTitle(R.string.preference_title_deepmind_api_key)
                .setView(container)
                .setPositiveButton("Simpan", (d, w) -> {
                    DeepMindClient.setApiKey(activity, input.getText().toString());
                    updateDeepMindSummaries(modePref, apiKeyPref, voicePref);
                    Toast.makeText(activity, "API Key DeepMind disimpan", Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("Test Koneksi", null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();

        dialog.setOnShowListener(d -> {
            Button testBtn = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            testBtn.setOnClickListener(v -> {
                String candidate = input.getText().toString().trim();
                testStatus.setVisibility(View.VISIBLE);
                testStatus.setTextColor(getResources().getColor(R.color.very_dark_gray));
                testStatus.setText("Menguji koneksi ke Google DeepMind...");
                testBtn.setEnabled(false);
                DeepMindClient.testApiKey(candidate, (success, latencyMs, message) -> {
                    testBtn.setEnabled(true);
                    testStatus.setTextColor(getResources().getColor(success ? R.color.accent : R.color.red));
                    testStatus.setText((success ? "✓ " : "✕ ") + message);
                });
            });
        });
        dialog.show();
    }

    @Override
    public void onResume() {
        super.onResume();
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        //call onActivityResult
        userImageContainer.onActivityResult(requestCode, resultCode, data, true);
    }

    public boolean isDownloading() {
        return isDownloading;
    }

    public void addDownload() {
        if (downloads == 0) {
            isDownloading = true;
            progressBar.setVisibility(View.VISIBLE);
        }
        downloads++;
    }

    public void removeDownload() {
        if (downloads > 0) {
            if (downloads == 1) {
                progressBar.setVisibility(View.GONE);
                isDownloading = false;
            }
            downloads--;
        }
    }

    public LanguagePreference getLanguagePreference() {
        return languagePreference;
    }

    private void notifyInternetLack(int action, String data) {
        Messenger selfMessenger = new Messenger(selfHandler);
        Message message = Message.obtain();
        Bundle bundle = new Bundle();
        bundle.putInt("type", ON_INTERNET_LACK);
        bundle.putInt("action", action);
        bundle.putString("newPassword", data);
        message.setData(bundle);
        try {
            selfMessenger.send(message);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    private void notifyMissingGoogleTTSDialog() {
        Messenger selfMessenger = new Messenger(selfHandler);
        Message message = Message.obtain();
        Bundle bundle = new Bundle();
        bundle.putInt("command", ON_MISSING_GOOGLE_TTS);
        message.setData(bundle);
        try {
            selfMessenger.send(message);
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }


    public void onFailure(int[] reasons, long value, int action, @Nullable String data) {
        for (int aReason : reasons) {
            switch (aReason) {
                case ErrorCodes.SAFETY_NET_EXCEPTION:
                case ErrorCodes.MISSED_CONNECTION:
                    notifyInternetLack(action, data);
                    break;
                case ErrorCodes.MISSING_GOOGLE_TTS:
                    notifyMissingGoogleTTSDialog();
                default:
                    activity.onError(aReason, value);
                    break;
            }
        }
    }
}
