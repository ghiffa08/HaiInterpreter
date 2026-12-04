package nie.translator.rtranslator.voice_translation._interpreter_mode;

import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Toolbar;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.AppCompatImageButton;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.R;
import nie.translator.rtranslator.bluetooth.Message;
import nie.translator.rtranslator.settings.SettingsActivity;
import nie.translator.rtranslator.tools.AudioRoutingManager;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.tools.ErrorCodes;
import nie.translator.rtranslator.tools.Tools;
import nie.translator.rtranslator.tools.gui.ButtonMic;
import nie.translator.rtranslator.tools.gui.ButtonSound;
import nie.translator.rtranslator.tools.gui.DeactivableButton;
import nie.translator.rtranslator.tools.gui.GuiTools;
import nie.translator.rtranslator.tools.gui.messages.GuiMessage;
import nie.translator.rtranslator.tools.gui.messages.MessagesAdapter;
import nie.translator.rtranslator.tools.services_communication.ServiceCommunicator;
import nie.translator.rtranslator.tools.services_communication.ServiceCommunicatorListener;
import nie.translator.rtranslator.voice_translation.FullScreenTextActivity;
import nie.translator.rtranslator.voice_translation.VoiceTranslationActivity;
import nie.translator.rtranslator.voice_translation.VoiceTranslationFragment;
import nie.translator.rtranslator.voice_translation.VoiceTranslationService;

public class InterpreterFragment extends VoiceTranslationFragment {
    private static final String TAG = "InterpreterFragment";

    private ConstraintLayout constraintLayout;
    private AppCompatImageButton exitButton;
    private MaterialButton firstLanguageSelector;
    private MaterialButton secondLanguageSelector;
    private AppCompatImageButton swapButton;
    private MaterialButton micSourceToggle;
    private ButtonSound sound;
    private AppCompatImageButton exportButton;
    private AppCompatImageButton clearButton;
    private AppCompatImageButton settingsButton;
    private AppCompatImageButton fullscreenButton;

    private ButtonMic microphone;
    private TextView micLabel;
    private ImageView statusIcon;
    private TextView statusText;

    private Handler mHandler = new Handler();
    private InterpreterService.InterpreterServiceCommunicator interpreterServiceCommunicator;
    private VoiceTranslationService.VoiceTranslationServiceCallback interpreterServiceCallback;

    public InterpreterFragment() {
        // Required empty public constructor
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        interpreterServiceCommunicator = new InterpreterService.InterpreterServiceCommunicator(0);
        interpreterServiceCallback = new InterpreterServiceCallback();
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_interpreter, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        constraintLayout = view.findViewById(R.id.container);
        exitButton = view.findViewById(R.id.exitButton);
        firstLanguageSelector = view.findViewById(R.id.first_lang_selector);
        secondLanguageSelector = view.findViewById(R.id.second_lang_selector);
        swapButton = view.findViewById(R.id.swapButton);
        micSourceToggle = view.findViewById(R.id.micSourceToggle);
        sound = view.findViewById(R.id.soundButton);
        exportButton = view.findViewById(R.id.exportButton);
        clearButton = view.findViewById(R.id.clearButton);
        settingsButton = view.findViewById(R.id.settingsButton);
        fullscreenButton = view.findViewById(R.id.fullscreenButton);

        microphone = view.findViewById(R.id.buttonMic);
        microphone.initialize(this, view.findViewById(R.id.leftLine), view.findViewById(R.id.centerLine), view.findViewById(R.id.rightLine));
        micLabel = view.findViewById(R.id.micLabel);
        statusIcon = view.findViewById(R.id.statusIcon);
        statusText = view.findViewById(R.id.statusText);

        updateMicToggleUi();

        if (micSourceToggle != null) {
            micSourceToggle.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean current = AudioRoutingManager.isForceBuiltInMic(requireContext());
                    boolean newValue = !current;
                    AudioRoutingManager.setForceBuiltInMic(requireContext(), newValue);
                    updateMicToggleUi();
                    if (interpreterServiceCommunicator != null) {
                        interpreterServiceCommunicator.updateAudioRouting();
                    }
                    int toastRes = newValue ? R.string.toast_phone_mic : R.string.toast_bt_mic;
                    Toast.makeText(requireContext(), toastRes, Toast.LENGTH_SHORT).show();
                }
            });
        }

        if (exportButton != null) {
            exportButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    exportTranscript();
                }
            });
        }

        if (clearButton != null) {
            clearButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showClearConfirmationDialog();
                }
            });
        }

        if (swapButton != null) {
            swapButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    swapLanguages();
                }
            });
        }

        if (fullscreenButton != null) {
            fullscreenButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openFullScreenReader();
                }
            });
        }

        description.setText(R.string.description_interpreter);
        deactivateInputs(DeactivableButton.DEACTIVATED);

        Global globalApp = (Global) requireActivity().getApplication();
        String accessibilityBrief = getString(R.string.title_fragment_interpreter) + ", "
                + getString(R.string.from) + " " + globalApp.getFirstLanguage(true).getDisplayNameWithoutTTS() + " "
                + getString(R.string.to) + " " + globalApp.getSecondLanguage(true).getDisplayNameWithoutTTS();
        view.setAccessibilityPaneTitle(accessibilityBrief);
    }

    @Override
    public void onActivityCreated(@Nullable Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);
        Toolbar toolbar = activity.findViewById(R.id.toolbarInterpreter);
        activity.setActionBar(toolbar);

        WindowInsets windowInsets = activity.getFragmentContainer().getRootWindowInsets();
        if (windowInsets != null) {
            constraintLayout.dispatchApplyWindowInsets(windowInsets.replaceSystemWindowInsets(
                    windowInsets.getSystemWindowInsetLeft(),
                    windowInsets.getSystemWindowInsetTop(),
                    windowInsets.getSystemWindowInsetRight(),
                    0));
        }

        setFirstLanguage(global.getFirstLanguage(true));
        setSecondLanguage(global.getSecondLanguage(true));

        firstLanguageSelector.setOnClickListener(v -> showLanguageListDialog(Global.LanguageNumber.FIRST));
        secondLanguageSelector.setOnClickListener(v -> showLanguageListDialog(Global.LanguageNumber.SECOND));

        settingsButton.setOnClickListener(v -> {
            Intent intent = new Intent(activity, SettingsActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        });

        final View.OnClickListener deactivatedClickListener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
            }
        };

        sound.setOnClickListenerForDeactivated(deactivatedClickListener);
        sound.setOnClickListenerForTTSError(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Toast.makeText(global, R.string.error_tts_toast, Toast.LENGTH_SHORT).show();
            }
        });
        sound.setOnClickListenerForActivated(view -> {
            if (sound.isMute()) {
                startSound();
            } else {
                stopSound();
            }
        });

        microphone.setOnClickListenerForActivated(view -> {
            if (microphone.getState() == ButtonMic.STATE_NORMAL) {
                if (microphone.isMute()) {
                    startMicrophone(true);
                    updateStatusUi(InterpreterService.STATUS_LISTENING);
                } else {
                    stopMicrophone(true);
                    updateStatusUi(InterpreterService.STATUS_IDLE);
                }
            }
        });

        microphone.setOnClickListenerForDeactivatedForMissingMicPermission(v -> {
            activity.showPermissionDialog(VoiceTranslationActivity.INTERPRETER_FRAGMENT);
        });

        exitButton.setOnClickListener(v -> activity.onBackPressed());
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getArguments() != null && getArguments().getBoolean("firstStart", false)) {
            getArguments().remove("firstStart");
            mHandler.postDelayed(this::connectToService, 300);
        } else {
            connectToService();
        }
    }

    @Override
    protected void connectToService() {
        activity.connectToInterpreterService(interpreterServiceCallback, new ServiceCommunicatorListener() {
            @Override
            public void onServiceCommunicator(ServiceCommunicator serviceCommunicator) {
                interpreterServiceCommunicator = (InterpreterService.InterpreterServiceCommunicator) serviceCommunicator;
                interpreterServiceCommunicator.addStatusListener(status -> activity.runOnUiThread(() -> updateStatusUi(status)));
                restoreAttributesFromService();
            }

            @Override
            public void onFailure(int[] reasons, long value) {
                InterpreterFragment.super.onFailureConnectingWithService(reasons, value);
            }
        });
    }

    @Override
    public void restoreAttributesFromService() {
        interpreterServiceCommunicator.getAttributes(new VoiceTranslationService.AttributesListener() {
            @Override
            public void onSuccess(ArrayList<GuiMessage> messages, boolean isMicMute, boolean isAudioMute, boolean isTTSError, boolean isEditTextOpen, boolean isBluetoothHeadsetConnected, boolean isMicAutomatic, boolean isMicActivated, long speakingUtteranceId, int listeningMic) {
                mAdapter = new MessagesAdapter(messages, global, speakingUtteranceId, new MessagesAdapter.Callback() {
                    @Override
                    public void onFirstItemAdded() {
                        descriptionContainer.setVisibility(View.GONE);
                        mRecyclerView.setVisibility(View.VISIBLE);
                    }

                    @Override
                    public void onTTSButtonClick(final GuiMessage message, final boolean play) {
                        if (play) {
                            final String textToSpeak = message.getMessage().getText();
                            final String utteranceId = String.valueOf(message.getMessageID());
                            String localeCode = message.getContentLanguage() != null ? message.getContentLanguage().getCode() : global.getSecondLanguage(true).getCode();
                            interpreterServiceCommunicator.speakText(textToSpeak, localeCode, utteranceId);
                        } else {
                            interpreterServiceCommunicator.stopSpeakingText();
                        }
                    }
                });
                mRecyclerView.setAdapter(mAdapter);

                if (messages != null && !messages.isEmpty()) {
                    descriptionContainer.setVisibility(View.GONE);
                    mRecyclerView.setVisibility(View.VISIBLE);
                    mRecyclerView.scrollToPosition(messages.size() - 1);
                }

                microphone.setMute(isMicMute, false);
                sound.setMute(isAudioMute);

                if (isTTSError) {
                    sound.deactivate(DeactivableButton.DEACTIVATED_FOR_TTS_ERROR);
                }

                if (!Tools.hasPermissions(activity, Global.REQUIRED_PERMISSIONS_VOICE)) {
                    deactivateInputs(DeactivableButton.DEACTIVATED_FOR_MISSING_MIC_PERMISSION);
                } else {
                    if (isMicActivated) {
                        activateInputs(!microphone.isMute());
                        updateStatusUi(microphone.isMute() ? InterpreterService.STATUS_IDLE : InterpreterService.STATUS_LISTENING);
                    } else {
                        deactivateInputs(DeactivableButton.DEACTIVATED);
                    }
                }
            }
        });
    }

    private void updateStatusUi(int status) {
        if (statusText == null || statusIcon == null) return;
        switch (status) {
            case InterpreterService.STATUS_LISTENING:
                statusText.setText(R.string.listening_speaker);
                statusIcon.setColorFilter(getResources().getColor(R.color.primary));
                if (micLabel != null) micLabel.setText(R.string.live_interpreter);
                break;
            case InterpreterService.STATUS_TRANSLATING:
                statusText.setText(R.string.translating_speech);
                statusIcon.setColorFilter(getResources().getColor(R.color.accent));
                break;
            case InterpreterService.STATUS_IDLE:
            default:
                if (microphone != null && microphone.isMute()) {
                    statusText.setText(R.string.interpreter_paused);
                    statusIcon.setColorFilter(getResources().getColor(R.color.gray));
                    if (micLabel != null) micLabel.setText(R.string.interpreter_paused);
                } else {
                    statusText.setText(R.string.listening_speaker);
                    statusIcon.setColorFilter(getResources().getColor(R.color.primary));
                    if (micLabel != null) micLabel.setText(R.string.live_interpreter);
                }
                break;
        }
    }

    @Override
    public void startMicrophone(boolean changeAspect) {
        if (changeAspect) {
            microphone.setMute(false);
        }
        interpreterServiceCommunicator.startMic();
    }

    @Override
    public void stopMicrophone(boolean changeAspect) {
        if (changeAspect) {
            microphone.setMute(true);
        }
        interpreterServiceCommunicator.stopMic(changeAspect);
    }

    protected void startSound() {
        sound.setMute(false);
        interpreterServiceCommunicator.startSound();
    }

    protected void stopSound() {
        sound.setMute(true);
        interpreterServiceCommunicator.stopSound();
    }

    @Override
    protected void deactivateInputs(int cause) {
        microphone.deactivate(cause);
        if (cause == DeactivableButton.DEACTIVATED) {
            sound.deactivate(DeactivableButton.DEACTIVATED);
        } else {
            sound.activate(false);
        }
    }

    @Override
    protected void activateInputs(boolean start) {
        microphone.activate(start);
        sound.activate(false);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getActivity() != null) {
            getActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        updateMicToggleUi();
    }

    @Override
    public void onPause() {
        super.onPause();
        if (getActivity() != null) {
            getActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    @Override
    public void onStop() {
        super.onStop();
        mHandler.removeCallbacksAndMessages(null);
        activity.disconnectFromInterpreterService(interpreterServiceCommunicator);
    }

    private void updateMicToggleUi() {
        if (micSourceToggle != null && getContext() != null) {
            boolean forceBuiltIn = AudioRoutingManager.isForceBuiltInMic(getContext());
            if (forceBuiltIn) {
                micSourceToggle.setText(R.string.phone_mic);
                micSourceToggle.setIconResource(R.drawable.mic_icon);
                micSourceToggle.setContentDescription(getString(R.string.toast_phone_mic));
            } else {
                micSourceToggle.setText(R.string.bt_mic);
                micSourceToggle.setIconResource(R.drawable.bluetooth);
                micSourceToggle.setContentDescription(getString(R.string.toast_bt_mic));
            }
        }
    }

    private void setFirstLanguage(CustomLocale language) {
        interpreterServiceCommunicator.changeSourceLanguage(language);
        global.setFirstLanguage(language, null);
        firstLanguageSelector.setText(language.getDisplayNameWithoutTTS());
    }

    private void setSecondLanguage(CustomLocale language) {
        interpreterServiceCommunicator.changeTargetLanguage(language);
        global.setSecondLanguage(language, null);
        secondLanguageSelector.setText(language.getDisplayNameWithoutTTS());
    }

    private void swapLanguages() {
        CustomLocale src = global.getFirstLanguage(true);
        CustomLocale tgt = global.getSecondLanguage(true);
        setFirstLanguage(tgt);
        setSecondLanguage(src);
        Toast.makeText(requireContext(), R.string.swap_languages, Toast.LENGTH_SHORT).show();
    }

    private void showLanguageListDialog(final Global.LanguageNumber languageNumber) {
        String title = (languageNumber == Global.LanguageNumber.FIRST)
                ? getString(R.string.dialog_select_source_language)
                : getString(R.string.dialog_select_target_language);

        final ArrayList<CustomLocale> languages = global.getLanguages(Global.RTranslatorMode.WALKIE_TALKIE_MODE, true);
        CustomLocale selectedLanguage = (languageNumber == Global.LanguageNumber.FIRST)
                ? global.getFirstLanguage(false)
                : global.getSecondLanguage(false);

        GuiTools.showLanguageListDialog(activity, title, languages, selectedLanguage, true, new GuiTools.OnLanguageClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id, CustomLocale item) {
                if (item != null && languages.contains(item)) {
                    if (languageNumber == Global.LanguageNumber.FIRST) {
                        setFirstLanguage(item);
                    } else {
                        setSecondLanguage(item);
                    }
                }
            }
        });
    }

    private void showClearConfirmationDialog() {
        new MaterialAlertDialogBuilder(requireContext(), R.style.MyThemeOverlay_MaterialComponents_MaterialAlertDialog)
                .setTitle(R.string.clear_transcript)
                .setMessage("Are you sure you want to clear all translated speech from this session?")
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    if (mAdapter != null) {
                        mAdapter.clear();
                    }
                    if (interpreterServiceCommunicator != null) {
                        interpreterServiceCommunicator.clearTranscript();
                    }
                    if (descriptionContainer != null) {
                        descriptionContainer.setVisibility(View.VISIBLE);
                    }
                    Toast.makeText(requireContext(), R.string.transcript_cleared, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void exportTranscript() {
        if (mAdapter == null || mAdapter.getItemCount() == 0) {
            Toast.makeText(requireContext(), R.string.no_messages_to_export, Toast.LENGTH_SHORT).show();
            return;
        }

        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
        String timestamp = sdf.format(new Date());

        StringBuilder sb = new StringBuilder();
        sb.append("# HaiInterpreter Event Session - ").append(timestamp).append("\n\n");
        sb.append("**Source Language:** ").append(global.getFirstLanguage(true).getDisplayNameWithoutTTS()).append("\n");
        sb.append("**Target Language:** ").append(global.getSecondLanguage(true).getDisplayNameWithoutTTS()).append("\n\n");
        sb.append("---\n\n");

        ArrayList<GuiMessage> messages = mAdapter.getMessages();
        for (GuiMessage guiMsg : messages) {
            if (guiMsg == null) continue;
            Message innerMsg = guiMsg.getMessage();
            if (innerMsg == null) continue;

            String sourceText = innerMsg.getTextToTranslate();
            String translatedText = innerMsg.getText();

            if (sourceText != null && !sourceText.trim().isEmpty()) {
                sb.append("🗣️ **[Speaker]:** ").append(sourceText.trim()).append("\n");
                sb.append("🌐 **[Translation]:** ").append(translatedText != null ? translatedText.trim() : "").append("\n\n");
            } else if (translatedText != null && !translatedText.trim().isEmpty()) {
                sb.append("🌐 **[Translation]:** ").append(translatedText.trim()).append("\n\n");
            }
        }

        Intent sendIntent = new Intent(Intent.ACTION_SEND);
        sendIntent.setType("text/plain");
        sendIntent.putExtra(Intent.EXTRA_SUBJECT, "HaiInterpreter Event Session " + timestamp);
        sendIntent.putExtra(Intent.EXTRA_TEXT, sb.toString());
        startActivity(Intent.createChooser(sendIntent, getString(R.string.export_transcript)));
    }

    private void openFullScreenReader() {
        if (mAdapter == null || mAdapter.getItemCount() == 0) {
            Toast.makeText(requireContext(), R.string.no_messages_to_export, Toast.LENGTH_SHORT).show();
            return;
        }

        StringBuilder sb = new StringBuilder();
        ArrayList<GuiMessage> messages = mAdapter.getMessages();
        for (GuiMessage guiMsg : messages) {
            if (guiMsg == null) continue;
            Message inner = guiMsg.getMessage();
            if (inner == null) continue;
            String trans = inner.getText();
            if (trans != null && !trans.trim().isEmpty()) {
                sb.append(trans.trim()).append(" ");
            }
        }

        Intent intent = new Intent(requireContext(), FullScreenTextActivity.class);
        intent.putExtra(FullScreenTextActivity.EXTRA_TEXT, sb.toString().trim());
        intent.putExtra(FullScreenTextActivity.EXTRA_LANGUAGE, global.getSecondLanguage(true));
        startActivity(intent);
    }

    public class InterpreterServiceCallback extends VoiceTranslationService.VoiceTranslationServiceCallback {
        @Override
        public void onTTSStarted(String utteranceId) {
            super.onTTSStarted(utteranceId);
            if (utteranceId != null && mAdapter != null) {
                mAdapter.setPlayingMessageID(Long.parseLong(utteranceId));
            }
        }

        @Override
        public void onTTSDone(String utteranceId) {
            super.onTTSDone(utteranceId);
            if (utteranceId != null && mAdapter != null) {
                mAdapter.setPlayingMessageID(-1);
            }
        }

        @Override
        public void onVoiceStarted(int mode) {
            super.onVoiceStarted(mode);
            if (microphone != null && !microphone.isMute()) {
                microphone.onVoiceStarted(true);
            }
            updateStatusUi(InterpreterService.STATUS_LISTENING);
        }

        @Override
        public void onVoiceEnded() {
            super.onVoiceEnded();
            if (microphone != null) {
                microphone.onVoiceEnded(true);
            }
        }

        @Override
        public void onVolumeLevel(float volumeLevel) {
            super.onVolumeLevel(volumeLevel);
            if (microphone != null && microphone.isListening()) {
                microphone.updateVolumeLevel(volumeLevel);
            }
        }

        @Override
        public void onMicActivated() {
            super.onMicActivated();
            if (microphone != null && !microphone.isActivated()) {
                microphone.activate(false);
            }
        }

        @Override
        public void onMicDeactivated() {
            super.onMicDeactivated();
            if (microphone != null && microphone.getState() == ButtonMic.STATE_NORMAL && microphone.isActivated()) {
                microphone.deactivate(DeactivableButton.DEACTIVATED);
            }
        }

        @Override
        public void onMessage(GuiMessage message) {
            super.onMessage(message);
            if (message != null && mAdapter != null) {
                int messageIndex = mAdapter.getMessageIndex(message.getMessageID());
                if (messageIndex != -1) {
                    if ((!mRecyclerView.isAnimating() && !mRecyclerView.getLayoutManager().isSmoothScrolling()) || message.isFinal()) {
                        if (message.isFinal() && mRecyclerView.getItemAnimator() != null) {
                            mRecyclerView.getItemAnimator().endAnimations();
                        }
                        mAdapter.setMessage(messageIndex, message);
                    }
                } else {
                    if (mRecyclerView.getItemAnimator() != null) {
                        mRecyclerView.getItemAnimator().endAnimations();
                    }
                    mAdapter.addMessage(message);
                    LinearLayoutManager lm = (LinearLayoutManager) mRecyclerView.getLayoutManager();
                    if (lm != null && lm.findLastVisibleItemPosition() == mAdapter.getItemCount() - 2) {
                        mRecyclerView.smoothScrollToPosition(mAdapter.getItemCount() - 1);
                    }
                }
            }
        }

        @Override
        public void onError(int[] reasons, long value) {
            super.onError(reasons, value);
            for (int aReason : reasons) {
                switch (aReason) {
                    case ErrorCodes.MISSING_GOOGLE_TTS:
                    case ErrorCodes.GOOGLE_TTS_ERROR:
                        if (sound != null) {
                            sound.deactivate(DeactivableButton.DEACTIVATED_FOR_TTS_ERROR);
                        }
                        break;
                    default:
                        activity.onError(aReason, value);
                        break;
                }
            }
        }
    }
}
