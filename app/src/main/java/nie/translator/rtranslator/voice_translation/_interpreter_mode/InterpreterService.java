package nie.translator.rtranslator.voice_translation._interpreter_mode;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.bluetooth.Message;
import nie.translator.rtranslator.tools.AudioRoutingManager;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.tools.DeepMindClient;
import nie.translator.rtranslator.tools.SpeechTextFilter;
import nie.translator.rtranslator.tools.Tools;
import nie.translator.rtranslator.tools.gui.messages.GuiMessage;
import nie.translator.rtranslator.voice_translation.VoiceTranslationService;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.Translator;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.Recognizer;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.RecognizerListener;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.Recorder;

public class InterpreterService extends VoiceTranslationService {
    private static final String TAG = "InterpreterService";
    private static final int TIME_BEFORE_REACTIVATING_TTS_AFTER_VOICE_END = 200;
    private static final int INTERPRETER_MAX_UTTERANCE_MILLIS = 3800;
    private static final int INTERPRETER_SPEECH_TIMEOUT_MILLIS = 550;
    private static final long MICRO_PAUSE_FLUSH_MS = 520L;
    private static final long CONTEXT_EXPIRY_MS = 9000L;
    private static final String CJK_SPLIT_PARTICLES = "的了嗎呢吧在是有和與但而或把被讓給對從到";

    public static final int SPEECH_BEAM_SIZE = 1;
    public static final int TRANSLATOR_BEAM_SIZE = 1;

    // Commands
    public static final int CHANGE_SOURCE_LANGUAGE = 60;
    public static final int CHANGE_TARGET_LANGUAGE = 61;
    public static final int SWAP_LANGUAGES = 62;
    public static final int GET_SOURCE_LANGUAGE = 63;
    public static final int GET_TARGET_LANGUAGE = 64;
    public static final int UPDATE_AUDIO_ROUTING = 65;
    public static final int CLEAR_TRANSCRIPT = 66;

    // Callbacks
    public static final int ON_SOURCE_LANGUAGE = 60;
    public static final int ON_TARGET_LANGUAGE = 61;
    public static final int ON_INTERPRETER_STATUS = 62;

    // Statuses
    public static final int STATUS_IDLE = 0;
    public static final int STATUS_LISTENING = 1;
    public static final int STATUS_TRANSLATING = 2;

    private Translator translator;
    private Recognizer speechRecognizer;
    private CustomLocale sourceLanguage;
    private CustomLocale targetLanguage;
    private volatile long lastUtteranceMillis = -1;
    private ExecutorService clauseExecutor;
    private ExecutorService localWhisperExecutor;

    // Real-time streaming SpeechRecognizer state (Main thread only)
    @Nullable
    private SpeechRecognizer platformRecognizer;
    private boolean useWhisperFallback = false;
    private boolean preferOfflineRecognizer = false;
    private boolean streamingActive = false;
    private boolean streamingListening = false;
    private int consecutiveHardErrors = 0;
    // Set to true when we intentionally cancel() the recognizer (e.g. TTS deactivates mic).
    // onError should not try to reschedule a restart in this case — startVoiceRecorder() will.
    private boolean intentionalCancel = false;
    // committedAlphaNum tracks how many alphanumeric chars from the current partial we have
    // already dispatched to translation. This is recalculated on every partial to handle ASR
    // revisions: if the new partial text is shorter than what we committed, we clamp down.
    private int committedAlphaNum = 0;
    // Exact committed prefix text — used to detect ASR backward revisions and re-align the cursor.
    @NonNull private String committedText = "";
    private String latestPartialText = "";

    // Rolling 1-clause context for natural human-like interpretation (clauseExecutor thread)
    @Nullable
    private String previousSourceClause = null;
    private long previousClauseTimestamp = 0L;

    private RecognizerListener speechRecognizerCallback;
    private Translator.TranslateListener translateListener;

    private final Runnable microPauseFlushRunnable = new Runnable() {
        @Override
        public void run() {
            // Flush even if streamingActive is temporarily false (e.g. TTS deactivated mic):
            // the partial text was captured before the mic was stopped and must not be lost.
            if (latestPartialText.isEmpty()) return;
            drainReadyClauses(latestPartialText, true, false);
        }
    };

    private final Runnable restartStreamingRunnable = new Runnable() {
        @Override
        public void run() {
            if (!useWhisperFallback && streamingActive && !isMicMute) {
                if (shouldDeactivateMicDuringTTS() && ttsEngine != null && ttsEngine.getExecutingMessage() != null && !isAudioMute) {
                    return;
                }
                startStreamingSessionInternal();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        if (ttsEngine != null) {
            // maxQueued=4: allow up to 4 utterances buffered before oldest is dropped from TTS
            // (text always stays on screen — only audio is dropped to prevent lagging far behind).
            ttsEngine.setLiveCatchUp(true, 4);
            ttsEngine.setForceLocalTts(true);
        }
        Global global = (Global) getApplication();
        translator = global.getTranslator();
        speechRecognizer = global.getSpeechRecognizer();

        // Single-thread clause translator with unbounded queue — NEVER drop a clause.
        // Translation is fast enough (~300ms cloud, ~40ms local) that the queue drains
        // faster than a normal speaker produces clauses. Dropping would cause speech loss.
        clauseExecutor = new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>()
        );
        // Bounded offline Whisper fallback executor
        localWhisperExecutor = new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(1),
                new ThreadPoolExecutor.DiscardOldestPolicy()
        );

        // Warm up local translator (~Mozilla fast Bergamot) in background for 0ms fallback
        clauseExecutor.execute(() -> {
            try {
                if (translator != null) {
                    translator.ensureLocalInitialized();
                }
            } catch (Exception e) {
                Log.w(TAG, "Local translator warmup error: " + e.getMessage());
            }
        });

        useWhisperFallback = !SpeechRecognizer.isRecognitionAvailable(this);
        if (useWhisperFallback) {
            warmUpWhisperAsync();
        }

        sourceLanguage = global.getFirstLanguage(false);
        targetLanguage = global.getSecondLanguage(false);

        SharedPreferences sharedPreferences = getSharedPreferences("default", Context.MODE_PRIVATE);
        boolean autoTTS = sharedPreferences.getBoolean("interpreterAutoTTS", sharedPreferences.getBoolean("walkieTalkieAutoTTS", true));
        isAudioMute = !autoTTS;

        clientHandler = new Handler(new Handler.Callback() {
            @Override
            public boolean handleMessage(@NonNull android.os.Message message) {
                int command = message.getData().getInt("command", -1);
                if (command != -1) {
                    if (!InterpreterService.super.executeCommand(command, message.getData())) {
                        switch (command) {
                            case START_SOUND: {
                                isAudioMute = false;
                                SharedPreferences sp = getSharedPreferences("default", Context.MODE_PRIVATE);
                                SharedPreferences.Editor editor = sp.edit();
                                editor.putBoolean("interpreterAutoTTS", true);
                                editor.putBoolean("walkieTalkieAutoTTS", true);
                                editor.apply();
                                break;
                            }
                            case STOP_SOUND: {
                                isAudioMute = true;
                                SharedPreferences sp = getSharedPreferences("default", Context.MODE_PRIVATE);
                                SharedPreferences.Editor editor = sp.edit();
                                editor.putBoolean("interpreterAutoTTS", false);
                                editor.putBoolean("walkieTalkieAutoTTS", false);
                                editor.apply();
                                if (ttsEngine != null) {
                                    ttsEngine.stop();
                                }
                                break;
                            }
                            case CHANGE_SOURCE_LANGUAGE: {
                                CustomLocale newSrc = (CustomLocale) message.getData().getSerializable("language");
                                if (newSrc != null && !newSrc.equals(sourceLanguage)) {
                                    sourceLanguage = newSrc;
                                    resetClauseContext();
                                    loadResources();
                                    restartActiveRecognizerForLanguageChange();
                                }
                                break;
                            }
                            case CHANGE_TARGET_LANGUAGE: {
                                CustomLocale newTgt = (CustomLocale) message.getData().getSerializable("language");
                                if (newTgt != null && !newTgt.equals(targetLanguage)) {
                                    targetLanguage = newTgt;
                                    resetClauseContext();
                                    loadResources();
                                }
                                break;
                            }
                            case SWAP_LANGUAGES: {
                                CustomLocale temp = sourceLanguage;
                                sourceLanguage = targetLanguage;
                                targetLanguage = temp;
                                resetClauseContext();
                                loadResources();
                                restartActiveRecognizerForLanguageChange();

                                Bundle bundle = new Bundle();
                                bundle.putInt("callback", ON_SOURCE_LANGUAGE);
                                bundle.putSerializable("language", sourceLanguage);
                                InterpreterService.super.notifyToClient(bundle);

                                Bundle bundle2 = new Bundle();
                                bundle2.putInt("callback", ON_TARGET_LANGUAGE);
                                bundle2.putSerializable("language", targetLanguage);
                                InterpreterService.super.notifyToClient(bundle2);
                                break;
                            }
                            case GET_SOURCE_LANGUAGE: {
                                Bundle bundle = new Bundle();
                                bundle.putInt("callback", ON_SOURCE_LANGUAGE);
                                bundle.putSerializable("language", sourceLanguage);
                                InterpreterService.super.notifyToClient(bundle);
                                break;
                            }
                            case GET_TARGET_LANGUAGE: {
                                Bundle bundle = new Bundle();
                                bundle.putInt("callback", ON_TARGET_LANGUAGE);
                                bundle.putSerializable("language", targetLanguage);
                                InterpreterService.super.notifyToClient(bundle);
                                break;
                            }
                            case UPDATE_AUDIO_ROUTING: {
                                if (mVoiceRecorder != null) {
                                    mVoiceRecorder.updateAudioRouting();
                                }
                                break;
                            }
                            case CLEAR_TRANSCRIPT: {
                                clearMessages();
                                resetClauseContext();
                                break;
                            }
                        }
                    }
                }
                return false;
            }
        });

        mVoiceCallback = new Recorder.SimpleCallback() {
            @Override
            public void onVoiceStart() {
                super.onVoiceStart();
                notifyInterpreterStatus(STATUS_LISTENING);
                if (ttsEngine != null && shouldDeactivateMicDuringTTS()) {
                    mainTTSHandler.removeCallbacksAndMessages(null);
                    ttsEngine.pause();
                }
                InterpreterService.super.notifyVoiceStart();
            }

            @Override
            public void onVoice(@NonNull float[] data, int size) {
                super.onVoice(data, size);
                final int sampleRate = getVoiceRecorderSampleRate() > 0 ? getVoiceRecorderSampleRate() : Recorder.SAMPLE_RATE_CANDIDATES[0];
                final int audioLen = Math.min(size, data.length);
                if (SpeechTextFilter.isTooShort(audioLen, sampleRate) || isSilentAudio(data, audioLen)) {
                    notifyInterpreterStatus(STATUS_IDLE);
                    return;
                }
                lastUtteranceMillis = audioLen * 1000L / sampleRate;
                notifyInterpreterStatus(STATUS_TRANSLATING);

                final CustomLocale snapSrc = sourceLanguage;
                final float[] trimmedAudio = Arrays.copyOf(data, audioLen);
                if (speechRecognizer != null && localWhisperExecutor != null && !localWhisperExecutor.isShutdown()) {
                    localWhisperExecutor.execute(() -> {
                        if (speechRecognizer != null && snapSrc != null) {
                            speechRecognizer.recognize(trimmedAudio, SPEECH_BEAM_SIZE, snapSrc.getCode());
                        }
                    });
                }
            }

            @Override
            public void onVoiceEnd() {
                super.onVoiceEnd();
                InterpreterService.super.notifyVoiceEnd();
                mainTTSHandler.postDelayed(() -> {
                    if (ttsEngine != null) ttsEngine.resume();
                }, TIME_BEFORE_REACTIVATING_TTS_AFTER_VOICE_END);
            }

            @Override
            public void onVolumeLevel(float volumeLevel) {
                super.onVolumeLevel(volumeLevel);
                InterpreterService.super.notifyVolumeLevel(volumeLevel);
            }
        };

        speechRecognizerCallback = new RecognizerListener() {
            @Override
            public void onSpeechRecognizedResult(String text, String languageCode, double confidenceScore, boolean isFinal) {
                if (text == null || text.trim().isEmpty() || isMetaText(text) || SpeechTextFilter.isHallucination(text, lastUtteranceMillis)) {
                    notifyInterpreterStatus(STATUS_IDLE);
                    if (!isMicMute) {
                        startVoiceRecorder();
                        notifyMicActivated();
                    }
                    return;
                }
                enqueueClauseForTranslation(text.trim(), sourceLanguage, targetLanguage);
            }

            @Override
            public void onError(int[] reasons, long value) {
                Log.e(TAG, "Whisper fallback recognizer error");
                notifyInterpreterStatus(STATUS_IDLE);
                if (!isMicMute) {
                    startVoiceRecorder();
                    notifyMicActivated();
                }
            }
        };

        translateListener = new Translator.TranslateListener() {
            @Override
            public void onTranslatedText(String textToTranslate, String translatedText, String[] synonyms, long resultID, boolean isFinal, ResultType resultType, CustomLocale inputLanguage, CustomLocale outputLanguage) {
                ((Global) getApplication()).getTTSLanguages(true, new Global.GetLocalesListListener() {
                    @Override
                    public void onSuccess(ArrayList<CustomLocale> ttsLanguages) {
                        GuiMessage message = new GuiMessage(new Message(textToTranslate, InterpreterService.this, translatedText), inputLanguage, outputLanguage, resultID, true, isFinal);
                        if (isFinal && CustomLocale.containsLanguage(ttsLanguages, outputLanguage) && !isAudioMute) {
                            speak(message, outputLanguage);
                        }
                        InterpreterService.super.notifyMessage(message);
                        InterpreterService.super.addOrUpdateMessage(message);
                        notifyInterpreterStatus(streamingListening ? STATUS_LISTENING : STATUS_IDLE);

                        if (isFinal && (!shouldDeactivateMicDuringTTS() || ttsEngine == null || !CustomLocale.containsLanguage(ttsLanguages, outputLanguage) || ttsEngine.getExecutingMessage() == null || isAudioMute)) {
                            if (!isMicMute) {
                                startVoiceRecorder();
                                notifyMicActivated();
                            }
                        }
                    }

                    @Override
                    public void onFailure(int[] reasons, long value) {
                        GuiMessage message = new GuiMessage(new Message(textToTranslate, InterpreterService.this, translatedText), inputLanguage, outputLanguage, resultID, true, isFinal);
                        InterpreterService.super.notifyMessage(message);
                        InterpreterService.super.addOrUpdateMessage(message);
                        notifyInterpreterStatus(STATUS_IDLE);
                        if (!isMicMute) {
                            startVoiceRecorder();
                            notifyMicActivated();
                        }
                    }
                });
            }

            @Override
            public void onFailure(int[] reasons, long value) {
                InterpreterService.super.notifyError(reasons, value);
                notifyInterpreterStatus(STATUS_IDLE);
                if (!shouldDeactivateMicDuringTTS() || ttsEngine == null || ttsEngine.getExecutingMessage() == null || isAudioMute) {
                    if (!isMicMute) {
                        startVoiceRecorder();
                        notifyMicActivated();
                    }
                }
            }
        };

        if (useWhisperFallback) {
            initializeVoiceRecorder();
        }
    }

    // ---- Real-Time Simultaneous Streaming ASR + Wait-K Clause Slicer ----

    private void warmUpWhisperAsync() {
        if (localWhisperExecutor != null && !localWhisperExecutor.isShutdown()) {
            localWhisperExecutor.execute(() -> {
                try {
                    if (speechRecognizer != null) {
                        speechRecognizer.ensureSessionsInitialized();
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Whisper warmup error: " + e.getMessage());
                }
            });
        }
    }

    private void resetClauseContext() {
        committedAlphaNum = 0;
        committedText = "";
        latestPartialText = "";
        previousSourceClause = null;
        previousClauseTimestamp = 0L;
    }

    private void restartActiveRecognizerForLanguageChange() {
        mainHandler.post(() -> {
            if (isMicMute) return;
            if (!useWhisperFallback) {
                stopStreamingSessionInternal(true);
                scheduleStreamingRestart(80L);
            }
        });
    }

    @Override
    public void startVoiceRecorder() {
        if (!Tools.hasPermissions(this, Global.REQUIRED_PERMISSIONS_VOICE)) {
            notifyError(new int[]{MISSING_MIC_PERMISSION}, -1);
            return;
        }
        if (useWhisperFallback) {
            super.startVoiceRecorder();
            return;
        }
        mainHandler.post(() -> {
            if (isMicMute) return;
            streamingActive = true;
            notifyMicActivated();
            if (!streamingListening) {
                startStreamingSessionInternal();
            }
        });
    }

    @Override
    public void stopVoiceRecorder() {
        if (useWhisperFallback) {
            super.stopVoiceRecorder();
            return;
        }
        mainHandler.post(() -> {
            streamingActive = false;
            stopStreamingSessionInternal(true);
        });
    }

    @Override
    public void endVoice() {
        if (useWhisperFallback) {
            super.endVoice();
            return;
        }
        mainHandler.post(() -> {
            if (!latestPartialText.isEmpty()) {
                drainReadyClauses(latestPartialText, true, true);
            }
            stopStreamingSessionInternal(false);
        });
    }

    private void ensurePlatformRecognizerOnMain() {
        if (platformRecognizer != null) return;
        platformRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
        platformRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
                streamingListening = true;
                consecutiveHardErrors = 0;
                notifyMicActivated();
            }

            @Override
            public void onBeginningOfSpeech() {
                notifyInterpreterStatus(STATUS_LISTENING);
                InterpreterService.super.notifyVoiceStart();
            }

            @Override
            public void onRmsChanged(float rmsdB) {
                float normalized = Math.max(0f, Math.min(1f, (rmsdB + 2f) / 12f));
                InterpreterService.super.notifyVolumeLevel(normalized);
            }

            @Override
            public void onBufferReceived(byte[] buffer) {
            }

            @Override
            public void onEndOfSpeech() {
                InterpreterService.super.notifyVoiceEnd();
            }

            @Override
            public void onError(int error) {
                streamingListening = false;
                mainHandler.removeCallbacks(microPauseFlushRunnable);

                // If we caused this error by calling cancel() ourselves (e.g. TTS deactivated
                // the mic), don't attempt a restart here — startVoiceRecorder() will be called
                // by onUtteranceFinished when TTS is done.
                if (intentionalCancel) {
                    intentionalCancel = false;
                    committedAlphaNum = 0;
                    committedText = "";
                    latestPartialText = "";
                    return;
                }

                if (!latestPartialText.isEmpty()) {
                    drainReadyClauses(latestPartialText, true, true);
                }
                committedAlphaNum = 0;
                committedText = "";
                latestPartialText = "";

                // Quiet silence / no-match in conference room: immediately keep listening
                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    notifyInterpreterStatus(STATUS_IDLE);
                    scheduleStreamingRestart(50L);
                    return;
                }

                if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                    if (platformRecognizer != null) {
                        try {
                            intentionalCancel = true;
                            platformRecognizer.cancel();
                        } catch (Exception ignored) {
                        }
                    }
                    scheduleStreamingRestart(240L);
                    return;
                }

                if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT || error == SpeechRecognizer.ERROR_SERVER) {
                    if (!preferOfflineRecognizer) {
                        Log.w(TAG, "SpeechRecognizer network error (" + error + "), trying on-device offline recognizer");
                        preferOfflineRecognizer = true;
                        scheduleStreamingRestart(120L);
                        return;
                    }
                }

                consecutiveHardErrors++;
                Log.w(TAG, "SpeechRecognizer error=" + error + " (count=" + consecutiveHardErrors + ")");
                if (consecutiveHardErrors >= 3 || error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    Log.w(TAG, "Switching Interpreter to local Whisper ONNX fallback");
                    destroyPlatformRecognizerOnMain();
                    useWhisperFallback = true;
                    warmUpWhisperAsync();
                    initializeVoiceRecorder();
                    if (!isMicMute) {
                        InterpreterService.super.startVoiceRecorder();
                    }
                    return;
                }

                scheduleStreamingRestart(200L);
            }

            @Override
            public void onResults(Bundle results) {
                streamingListening = false;
                mainHandler.removeCallbacks(microPauseFlushRunnable);
                String text = extractBestTranscript(results);
                if (text != null && !text.isEmpty()) {
                    drainReadyClauses(text, true, true);
                } else if (!latestPartialText.isEmpty()) {
                    drainReadyClauses(latestPartialText, true, true);
                }
                committedAlphaNum = 0;
                committedText = "";
                latestPartialText = "";
                // Restart immediately — any delay here creates a gap where the speaker's words
                // are not captured. Android SpeechRecognizer teardown is async so posting via
                // mainHandler with 0ms delay is safe and minimizes the gap to ~1 event loop tick.
                scheduleStreamingRestart(0L);
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                String partial = extractBestTranscript(partialResults);
                if (partial == null || partial.trim().isEmpty()) return;

                latestPartialText = partial;
                notifyInterpreterStatus(STATUS_LISTENING);

                // Slice any ready clause immediately while speaker keeps talking!
                drainReadyClauses(partial, false, false);

                // Reset micro-pause timer: if speaker pauses 520ms mid-thought, flush right away
                mainHandler.removeCallbacks(microPauseFlushRunnable);
                mainHandler.postDelayed(microPauseFlushRunnable, MICRO_PAUSE_FLUSH_MS);
            }

            @Override
            public void onEvent(int eventType, Bundle params) {
            }
        });
    }

    private void startStreamingSessionInternal() {
        if (useWhisperFallback || !streamingActive || isMicMute) return;
        try {
            ensurePlatformRecognizerOnMain();
            // Reset partial state for the new ASR session. These were already drained and
            // reset in onResults/onError before scheduleStreamingRestart was called.
            committedAlphaNum = 0;
            committedText = "";
            latestPartialText = "";

            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            String bcp47 = resolveSpeechRecognizerLanguageTag(sourceLanguage);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, bcp47);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, bcp47);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2400L);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L);
            if (preferOfflineRecognizer) {
                intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            }

            streamingListening = true;
            platformRecognizer.startListening(intent);
        } catch (Exception e) {
            Log.e(TAG, "Failed to start streaming SpeechRecognizer, falling back to Whisper: " + e.getMessage());
            destroyPlatformRecognizerOnMain();
            useWhisperFallback = true;
            warmUpWhisperAsync();
            initializeVoiceRecorder();
            InterpreterService.super.startVoiceRecorder();
        }
    }

    private void scheduleStreamingRestart(long delayMs) {
        mainHandler.removeCallbacks(restartStreamingRunnable);
        if (streamingActive && !isMicMute && !useWhisperFallback) {
            mainHandler.postDelayed(restartStreamingRunnable, delayMs);
        }
    }

    private void stopStreamingSessionInternal(boolean flushPending) {
        mainHandler.removeCallbacks(restartStreamingRunnable);
        mainHandler.removeCallbacks(microPauseFlushRunnable);
        if (flushPending && !latestPartialText.isEmpty()) {
            drainReadyClauses(latestPartialText, true, true);
        }
        committedAlphaNum = 0;
        committedText = "";
        latestPartialText = "";
        if (streamingListening) {
            streamingListening = false;
            InterpreterService.super.notifyVoiceEnd();
        }
        if (isMicMute) {
            notifyInterpreterStatus(STATUS_IDLE);
        }
        if (platformRecognizer != null) {
            try {
                intentionalCancel = true;
                platformRecognizer.cancel();
            } catch (Exception ignored) {
            }
        }
    }

    private void destroyPlatformRecognizerOnMain() {
        stopStreamingSessionInternal(false);
        if (platformRecognizer != null) {
            try {
                platformRecognizer.destroy();
            } catch (Exception ignored) {
            }
            platformRecognizer = null;
        }
    }

    @Nullable
    private static String extractBestTranscript(@Nullable Bundle bundle) {
        if (bundle == null) return null;
        ArrayList<String> matches = bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (matches == null || matches.isEmpty()) return null;
        String first = matches.get(0);
        return first != null ? first.trim() : null;
    }

    @NonNull
    private static String resolveSpeechRecognizerLanguageTag(@Nullable CustomLocale locale) {
        if (locale == null) return "en-US";
        String lang = locale.getLanguage();
        String country = locale.getCountry();
        if ("id".equalsIgnoreCase(lang) || "in".equalsIgnoreCase(lang)) {
            return "id-ID";
        }
        if ("zh".equalsIgnoreCase(lang)) {
            if ("TW".equalsIgnoreCase(country) || "HK".equalsIgnoreCase(country) || "MO".equalsIgnoreCase(country)) {
                return "cmn-Hant-TW";
            }
            return "cmn-Hans-CN";
        }
        if ("en".equalsIgnoreCase(lang) && (country == null || country.isEmpty())) {
            return "en-US";
        }
        String tag = locale.toLanguageTag();
        return (tag != null && !tag.isEmpty()) ? tag : "en-US";
    }

    /**
     * SimulMT Wait-K Clause Slicer:
     * Slices stable clauses out of streaming partial transcripts so translation + TTS run
     * concurrently with the speaker's next sentence — zero 1-paragraph wait.
     *
     * Revision-safe: ASR engines frequently revise earlier words mid-stream. We track
     * committedText (the string prefix already enqueued) and re-align committedAlphaNum
     * whenever the new fullText no longer starts with that prefix, preventing double-dispatch
     * of old clauses or skipping of newly revised words.
     */
    private void drainReadyClauses(@NonNull String fullText, boolean flushPause, boolean isTurnEnd) {
        final CustomLocale snapSrc = sourceLanguage;
        final CustomLocale snapTgt = targetLanguage;
        if (snapSrc == null || snapTgt == null) return;

        // --- Revision-safe cursor re-alignment ---
        // If the ASR has revised the transcript so our committed prefix no longer matches,
        // recount committedAlphaNum from the longest common prefix we can still identify.
        if (!committedText.isEmpty() && !fullText.startsWith(committedText)) {
            // Find the longest common prefix between committedText and fullText.
            int commonLen = 0;
            int minLen = Math.min(committedText.length(), fullText.length());
            while (commonLen < minLen && committedText.charAt(commonLen) == fullText.charAt(commonLen)) {
                commonLen++;
            }
            // Recount alphanums in the matched prefix only — don't go backwards past what we sent.
            String matchedPrefix = fullText.substring(0, commonLen);
            int recoveredAlpha = countAlphaNum(matchedPrefix);
            // Clamp: never increase committedAlphaNum from revision (avoid re-commit of old text),
            // only decrease to match what's still verifiably in the revised text.
            committedAlphaNum = Math.min(committedAlphaNum, recoveredAlpha);
            committedText = matchedPrefix;
            Log.d(TAG, "ASR revision detected: cursor re-aligned to alphaNum=" + committedAlphaNum);
        }

        while (true) {
            int startIdx = indexAfterAlphaNumCount(fullText, committedAlphaNum);
            if (startIdx >= fullText.length()) {
                return;
            }
            String uncommitted = fullText.substring(startIdx).trim();
            if (uncommitted.isEmpty()) {
                return;
            }

            if (isTurnEnd) {
                int alpha = countAlphaNum(uncommitted);
                if (alpha >= 1) {
                    committedAlphaNum += alpha;
                    committedText = fullText.substring(0, indexAfterAlphaNumCount(fullText, committedAlphaNum));
                    enqueueClauseForTranslation(uncommitted, snapSrc, snapTgt);
                }
                return;
            }

            if (flushPause) {
                int cjk = countCjk(uncommitted);
                int words = countLatinWords(uncommitted);
                if (cjk >= 3 || words >= 3) {
                    committedAlphaNum += countAlphaNum(uncommitted);
                    committedText = fullText.substring(0, indexAfterAlphaNumCount(fullText, committedAlphaNum));
                    enqueueClauseForTranslation(uncommitted, snapSrc, snapTgt);
                }
                return;
            }

            // 1. Check stable punctuation split (requires >= 2 alphaNum chars after punctuation to confirm stability)
            int punctSplitEnd = findStablePunctuationSplit(uncommitted);
            if (punctSplitEnd > 0) {
                String clause = uncommitted.substring(0, punctSplitEnd).trim();
                int alpha = countAlphaNum(clause);
                if (alpha > 0) {
                    committedAlphaNum += alpha;
                    committedText = fullText.substring(0, indexAfterAlphaNumCount(fullText, committedAlphaNum));
                    enqueueClauseForTranslation(clause, snapSrc, snapTgt);
                    continue;
                }
            }

            // 2. Check Wait-K length split for fast unpunctuated continuous speech
            int waitKSplitEnd = findWaitKClauseSplit(uncommitted);
            if (waitKSplitEnd > 0) {
                String clause = uncommitted.substring(0, waitKSplitEnd).trim();
                int alpha = countAlphaNum(clause);
                if (alpha > 0) {
                    committedAlphaNum += alpha;
                    committedText = fullText.substring(0, indexAfterAlphaNumCount(fullText, committedAlphaNum));
                    enqueueClauseForTranslation(clause, snapSrc, snapTgt);
                    continue;
                }
            }

            return;
        }
    }

    private static int findStablePunctuationSplit(@NonNull String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '，' || c == '。' || c == '？' || c == '！' || c == '；' || c == '、'
                    || c == ',' || c == '.' || c == '?' || c == '!' || c == ';') {
                // Avoid splitting decimal numbers like "3.5"
                if ((c == '.' || c == ',') && i > 0 && i + 1 < text.length()
                        && Character.isDigit(text.charAt(i - 1)) && Character.isDigit(text.charAt(i + 1))) {
                    continue;
                }
                String prefix = text.substring(0, i + 1);
                String tail = text.substring(i + 1);
                boolean longEnough = countCjk(prefix) >= 3 || countLatinWords(prefix) >= 3;
                if (longEnough && countAlphaNum(tail) >= 2) {
                    return i + 1;
                }
            }
        }
        return -1;
    }

    private static int findWaitKClauseSplit(@NonNull String text) {
        int totalCjk = countCjk(text);
        if (totalCjk >= 13) {
            // Prefer splitting right after a natural Mandarin particle between CJK index 6..10 (leaving >=3 CJK tail)
            int cjkSeen = 0;
            int fallbackIdx = -1;
            int particleIdx = -1;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (isCjkChar(c)) {
                    cjkSeen++;
                    if (cjkSeen == 9) {
                        fallbackIdx = i + 1;
                    }
                    if (cjkSeen >= 6 && cjkSeen <= 10 && CJK_SPLIT_PARTICLES.indexOf(c) >= 0) {
                        particleIdx = i + 1;
                    }
                    if (cjkSeen >= 10) {
                        break;
                    }
                }
            }
            return particleIdx > 0 ? particleIdx : fallbackIdx;
        }

        // Latin script: if >= 10 words accumulated without punctuation, commit first 7 words (keep 3-word live tail)
        int words = 0;
        boolean inWord = false;
        int seventhWordEnd = -1;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isWhitespace(c)) {
                if (!inWord) {
                    inWord = true;
                    words++;
                }
                if (words == 7) {
                    seventhWordEnd = i + 1;
                }
            } else {
                inWord = false;
            }
        }
        if (words >= 10 && seventhWordEnd > 0) {
            return seventhWordEnd;
        }
        return -1;
    }

    private static int indexAfterAlphaNumCount(@NonNull String text, int targetAlphaNum) {
        if (targetAlphaNum <= 0) return 0;
        int seen = 0;
        int i = 0;
        while (i < text.length() && seen < targetAlphaNum) {
            if (Character.isLetterOrDigit(text.charAt(i))) {
                seen++;
            }
            i++;
        }
        // Skip trailing punctuation/spaces immediately belonging to the already-committed clause
        while (i < text.length() && !Character.isLetterOrDigit(text.charAt(i))) {
            i++;
        }
        return i;
    }

    private static int countAlphaNum(@NonNull String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (Character.isLetterOrDigit(text.charAt(i))) {
                count++;
            }
        }
        return count;
    }

    private static int countCjk(@NonNull String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (isCjkChar(text.charAt(i))) {
                count++;
            }
        }
        return count;
    }

    private static boolean isCjkChar(char c) {
        Character.UnicodeBlock block = Character.UnicodeBlock.of(c);
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                || block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS;
    }

    private static int countLatinWords(@NonNull String text) {
        int words = 0;
        boolean inWord = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c) && !isCjkChar(c)) {
                if (!inWord) {
                    inWord = true;
                    words++;
                }
            } else if (Character.isWhitespace(c)) {
                inWord = false;
            }
        }
        return words;
    }

    private void enqueueClauseForTranslation(@NonNull String clause, @NonNull CustomLocale src, @NonNull CustomLocale tgt) {
        if (clause.isEmpty() || isMetaText(clause)) return;
        notifyInterpreterStatus(STATUS_TRANSLATING);

        if (clauseExecutor == null || clauseExecutor.isShutdown()) return;
        clauseExecutor.execute(() -> {
            long now = System.currentTimeMillis();
            String contextClause = (now - previousClauseTimestamp <= CONTEXT_EXPIRY_MS) ? previousSourceClause : null;
            previousSourceClause = clause;
            previousClauseTimestamp = now;

            // 1. Fast natural text-only cloud clause (~300ms, idiomatic human-interpreter phrasing)
            String cloudTranslated = DeepMindClient.translateInterpreterClause(
                    InterpreterService.this, clause, contextClause, src, tgt
            );
            if (cloudTranslated != null && !cloudTranslated.isEmpty()) {
                long resultId = translator != null ? translator.incrementCurrentResultID() : System.currentTimeMillis();
                mainHandler.post(() -> translateListener.onTranslatedText(
                        clause,
                        cloudTranslated,
                        null,
                        resultId,
                        true,
                        Translator.TranslateListener.ResultType.NORMAL,
                        src,
                        tgt
                ));
                return;
            }

            // 2. Instant local Mozilla/ONNX fallback (~40ms, 0 network dependency)
            if (translator != null) {
                translator.translateLocal(
                        clause, src, tgt, TRANSLATOR_BEAM_SIZE, false,
                        Global.RTranslatorMode.WALKIE_TALKIE_MODE, translateListener
                );
            }
        });
    }

    private void loadResources() {
        Global global = (Global) getApplication();
        global.setFirstLanguage(sourceLanguage, null);
        global.setSecondLanguage(targetLanguage, null);
    }

    @Override
    public void initializeVoiceRecorder() {
        if (Tools.hasPermissions(this, Global.REQUIRED_PERMISSIONS_VOICE)) {
            Global global = (Global) getApplication();
            super.mVoiceRecorder = new Recorder(global, false, mVoiceCallback, null, global.getVad());
            super.mVoiceRecorder.setMaxUtteranceMillis(INTERPRETER_MAX_UTTERANCE_MILLIS);
            super.mVoiceRecorder.setSpeechTimeoutMillis(INTERPRETER_SPEECH_TIMEOUT_MILLIS);
        }
    }

    private static boolean isSilentAudio(@NonNull float[] pcm, int len) {
        if (len <= 0) return true;
        double sumSq = 0.0;
        float peak = 0.0f;
        int step = Math.max(1, len / 400);
        int count = 0;
        for (int i = 0; i < len; i += step) {
            float v = pcm[i];
            float abs = Math.abs(v);
            if (abs > peak) peak = abs;
            sumSq += v * v;
            count++;
        }
        double rms = Math.sqrt(sumSq / Math.max(1, count));
        return rms < 0.008 || peak < 0.025f;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        int startType = super.onStartCommand(intent, flags, startId);
        CustomLocale newSrc = (CustomLocale) (intent != null ? intent.getSerializableExtra("sourceLanguage") : null);
        CustomLocale newTgt = (CustomLocale) (intent != null ? intent.getSerializableExtra("targetLanguage") : null);
        if (newSrc != null) sourceLanguage = newSrc;
        if (newTgt != null) targetLanguage = newTgt;

        if (speechRecognizer != null) {
            speechRecognizer.removeCallback(speechRecognizerCallback);
            speechRecognizer.addCallback(speechRecognizerCallback);
        }

        startVoiceRecorder();
        return startType;
    }

    @Override
    protected boolean shouldDeactivateMicDuringTTS() {
        AudioManager audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (AudioRoutingManager.isHeadsetOrBluetoothConnected(audioManager)) {
            return false;
        }
        return true;
    }

    private void notifyInterpreterStatus(int status) {
        Bundle bundle = new Bundle();
        bundle.putInt("callback", ON_INTERPRETER_STATUS);
        bundle.putInt("status", status);
        super.notifyToClient(bundle);
    }

    @Override
    public synchronized void onDestroy() {
        Log.i(TAG, "Interpreter service destroyed");
        streamingActive = false;
        mainHandler.removeCallbacksAndMessages(null);
        destroyPlatformRecognizerOnMain();
        if (clauseExecutor != null) {
            clauseExecutor.shutdownNow();
        }
        if (localWhisperExecutor != null) {
            localWhisperExecutor.shutdownNow();
        }
        if (speechRecognizer != null) {
            speechRecognizer.removeCallback(speechRecognizerCallback);
            speechRecognizer.stop();
        }
        super.onDestroy();
    }

    public static class InterpreterServiceCommunicator extends VoiceTranslationServiceCommunicator {
        private ArrayList<LanguageListener> sourceLanguageListeners = new ArrayList<>();
        private ArrayList<LanguageListener> targetLanguageListeners = new ArrayList<>();
        private ArrayList<StatusListener> statusListeners = new ArrayList<>();

        public InterpreterServiceCommunicator(int id) {
            super(id);
            super.serviceHandler = new Handler(new Handler.Callback() {
                @Override
                public boolean handleMessage(@NonNull android.os.Message msg) {
                    int callbackMessage = msg.getData().getInt("callback", -1);
                    Bundle data = msg.getData();
                    if (!executeCallback(callbackMessage, data)) {
                        switch (callbackMessage) {
                            case ON_SOURCE_LANGUAGE: {
                                CustomLocale language = (CustomLocale) data.getSerializable("language");
                                while (!sourceLanguageListeners.isEmpty()) {
                                    sourceLanguageListeners.remove(0).onLanguage(language);
                                }
                                break;
                            }
                            case ON_TARGET_LANGUAGE: {
                                CustomLocale language = (CustomLocale) data.getSerializable("language");
                                while (!targetLanguageListeners.isEmpty()) {
                                    targetLanguageListeners.remove(0).onLanguage(language);
                                }
                                break;
                            }
                            case ON_INTERPRETER_STATUS: {
                                int status = data.getInt("status", STATUS_IDLE);
                                for (StatusListener listener : statusListeners) {
                                    listener.onStatusChanged(status);
                                }
                                break;
                            }
                        }
                    }
                    return true;
                }
            });
        }

        public void getSourceLanguage(LanguageListener responseListener) {
            sourceLanguageListeners.add(responseListener);
            if (sourceLanguageListeners.size() == 1) {
                Bundle bundle = new Bundle();
                bundle.putInt("command", GET_SOURCE_LANGUAGE);
                super.sendToService(bundle);
            }
        }

        public void getTargetLanguage(LanguageListener responseListener) {
            targetLanguageListeners.add(responseListener);
            if (targetLanguageListeners.size() == 1) {
                Bundle bundle = new Bundle();
                bundle.putInt("command", GET_TARGET_LANGUAGE);
                super.sendToService(bundle);
            }
        }

        public void changeSourceLanguage(CustomLocale language) {
            Bundle bundle = new Bundle();
            bundle.putInt("command", CHANGE_SOURCE_LANGUAGE);
            bundle.putSerializable("language", language);
            super.sendToService(bundle);
        }

        public void changeTargetLanguage(CustomLocale language) {
            Bundle bundle = new Bundle();
            bundle.putInt("command", CHANGE_TARGET_LANGUAGE);
            bundle.putSerializable("language", language);
            super.sendToService(bundle);
        }

        public void swapLanguages() {
            Bundle bundle = new Bundle();
            bundle.putInt("command", SWAP_LANGUAGES);
            super.sendToService(bundle);
        }

        public void updateAudioRouting() {
            Bundle bundle = new Bundle();
            bundle.putInt("command", UPDATE_AUDIO_ROUTING);
            super.sendToService(bundle);
        }

        public void clearTranscript() {
            Bundle bundle = new Bundle();
            bundle.putInt("command", CLEAR_TRANSCRIPT);
            super.sendToService(bundle);
        }

        public void addStatusListener(StatusListener listener) {
            if (!statusListeners.contains(listener)) {
                statusListeners.add(listener);
            }
        }

        public void removeStatusListener(StatusListener listener) {
            statusListeners.remove(listener);
        }
    }

    public interface LanguageListener {
        void onLanguage(CustomLocale language);
    }

    public interface StatusListener {
        void onStatusChanged(int status);
    }
}
