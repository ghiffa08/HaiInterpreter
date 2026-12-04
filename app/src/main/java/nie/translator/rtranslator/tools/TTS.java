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

package nie.translator.rtranslator.tools;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.PlaybackParams;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.util.Log;

import androidx.annotation.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class TTS {
    private static final String TAG = "TTS";
    private static final int CLOUD_TTS_SAMPLE_RATE = 24000;

    private final Context appContext;
    private TextToSpeech tts;
    @Nullable
    private UtteranceProgressListener utteranceListener;
    @Nullable
    private volatile CustomLocale currentLocale;
    private volatile float currentSpeechRate = 1.0f;
    private volatile boolean forceLocalTts = false;

    // Cloud AudioTrack state
    private final ExecutorService cloudTtsExecutor = Executors.newSingleThreadExecutor();
    private final AtomicInteger cloudGeneration = new AtomicInteger(0);
    private final Object audioTrackLock = new Object();
    @Nullable
    private AudioTrack activeAudioTrack = null;
    private volatile boolean cloudPlaying = false;

    // Attributes used for getting the supported languages
    private static Thread getSupportedLanguageThread;
    private static final ArrayDeque<SupportedLanguagesListener> supportedLanguagesListeners = new ArrayDeque<>();
    private static final Object lock = new Object();
    private static final ArrayList<CustomLocale> ttsLanguages = new ArrayList<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public TTS(Context context, final InitListener listener) {
        this.appContext = context.getApplicationContext();
        tts = new TextToSpeech(context, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    if (utteranceListener != null) {
                        tts.setOnUtteranceProgressListener(utteranceListener);
                    }
                    listener.onInit();
                    return;
                }
                tts = null;
                if (DeepMindClient.hasApiKey(appContext)) {
                    // Even if system TTS is missing, Cloud TTS can still work
                    listener.onInit();
                } else {
                    listener.onError(ErrorCodes.GOOGLE_TTS_ERROR);
                }
            }
        }, null);
    }

    public void setForceLocalTts(boolean forceLocal) {
        this.forceLocalTts = forceLocal;
    }

    public boolean isActive() {
        return tts != null || (!forceLocalTts && DeepMindClient.hasApiKey(appContext));
    }

    public int speak(final CharSequence text, final int queueMode, final Bundle params, final String utteranceId) {
        if (text == null || text.toString().trim().isEmpty()) {
            return TextToSpeech.ERROR;
        }

        if (!forceLocalTts && DeepMindClient.shouldTryCloudTts(appContext)) {
            if (queueMode == TextToSpeech.QUEUE_FLUSH) {
                stopCloudAudioInternal(false, null);
                if (tts != null) {
                    tts.stop();
                }
            }
            final int gen = cloudGeneration.get();
            final CustomLocale targetLocale = resolveCurrentLocale();
            final float rateSnapshot = currentSpeechRate;

            cloudTtsExecutor.execute(() -> {
                if (gen != cloudGeneration.get()) return;

                byte[] pcmBytes = DeepMindClient.synthesizeSpeechPcm24k(appContext, text.toString(), targetLocale);
                if (gen != cloudGeneration.get()) return;

                if (pcmBytes != null && pcmBytes.length > 0) {
                    playPcm24k(pcmBytes, rateSnapshot, utteranceId, gen);
                } else {
                    // Seamless fallback to local Android TTS
                    Log.i(TAG, "Cloud TTS unavailable, falling back to local TTS");
                    speakLocalFallback(text, queueMode, params, utteranceId, targetLocale);
                }
            });
            return TextToSpeech.SUCCESS;
        }

        return speakLocalFallback(text, queueMode, params, utteranceId, resolveCurrentLocale());
    }

    private int speakLocalFallback(CharSequence text, int queueMode, Bundle params, String utteranceId, @Nullable CustomLocale locale) {
        if (tts != null) {
            if (locale != null) {
                applyLocaleToSystemTts(locale);
            }
            return tts.speak(text, queueMode, params, utteranceId);
        }
        return TextToSpeech.ERROR;
    }

    @Nullable
    private CustomLocale resolveCurrentLocale() {
        if (currentLocale != null) return currentLocale;
        if (tts != null) {
            try {
                Voice v = tts.getVoice();
                if (v != null && v.getLocale() != null) {
                    return new CustomLocale(v.getLocale());
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private void playPcm24k(byte[] pcmBytes, float rate, String utteranceId, int expectedGen) {
        AudioTrack track = null;
        boolean completedNaturally = false;
        try {
            int minBuf = AudioTrack.getMinBufferSize(
                    CLOUD_TTS_SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
            );
            int bufferSize = Math.max(minBuf * 2, 8192);

            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
            AudioFormat format = new AudioFormat.Builder()
                    .setSampleRate(CLOUD_TTS_SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();

            track = new AudioTrack(attrs, format, bufferSize, AudioTrack.MODE_STREAM, android.media.AudioManager.AUDIO_SESSION_ID_GENERATE);
            synchronized (audioTrackLock) {
                if (expectedGen != cloudGeneration.get()) {
                    track.release();
                    return;
                }
                activeAudioTrack = track;
                cloudPlaying = true;
            }

            final UtteranceProgressListener startListener = utteranceListener;
            if (startListener != null) {
                mainHandler.post(() -> startListener.onStart(utteranceId));
            }

            track.play();
            if (Math.abs(rate - 1.0f) > 0.02f) {
                try {
                    PlaybackParams pb = new PlaybackParams().setSpeed(rate).setPitch(1.0f);
                    track.setPlaybackParams(pb);
                } catch (Exception ignored) {
                }
            }

            int offset = 0;
            int chunkSize = 4096;
            while (offset < pcmBytes.length && expectedGen == cloudGeneration.get()) {
                int toWrite = Math.min(chunkSize, pcmBytes.length - offset);
                int written = track.write(pcmBytes, offset, toWrite);
                if (written <= 0) {
                    // AudioTrack buffer error — treat as complete so onDone still fires and
                    // the mic restarts; don't leave the service in a stuck state.
                    Log.w(TAG, "AudioTrack.write returned " + written + ", forcing completion");
                    break;
                }
                offset += written;
            }

            if (expectedGen == cloudGeneration.get()) {
                int totalFrames = pcmBytes.length / 2;
                long maxWaitMs = (long) ((totalFrames * 1000.0f / CLOUD_TTS_SAMPLE_RATE) / Math.max(0.5f, rate)) + 250L;
                long waitStart = System.currentTimeMillis();
                while (expectedGen == cloudGeneration.get() && (System.currentTimeMillis() - waitStart) < maxWaitMs) {
                    int pos = track.getPlaybackHeadPosition();
                    if (pos >= totalFrames - 240) {
                        break;
                    }
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                completedNaturally = (expectedGen == cloudGeneration.get());
            }
        } catch (Exception e) {
            Log.w(TAG, "Error playing DeepMind PCM audio: " + e.getMessage());
            final UtteranceProgressListener errListener = utteranceListener;
            if (errListener != null) {
                mainHandler.post(() -> errListener.onError(utteranceId));
            }
        } finally {
            synchronized (audioTrackLock) {
                if (activeAudioTrack == track) {
                    activeAudioTrack = null;
                }
                cloudPlaying = false;
            }
            if (track != null) {
                try {
                    track.stop();
                } catch (Exception ignored) {
                }
                try {
                    track.release();
                } catch (Exception ignored) {
                }
            }
        }

        final UtteranceProgressListener doneListener = utteranceListener;
        if (completedNaturally && doneListener != null) {
            mainHandler.post(() -> doneListener.onDone(utteranceId));
        }
    }

    private void stopCloudAudioInternal(boolean notifyStopped, @Nullable String utteranceId) {
        cloudGeneration.incrementAndGet();
        boolean wasPlaying;
        AudioTrack trackToStop;
        synchronized (audioTrackLock) {
            wasPlaying = cloudPlaying;
            trackToStop = activeAudioTrack;
            activeAudioTrack = null;
            cloudPlaying = false;
        }
        if (trackToStop != null) {
            try {
                trackToStop.pause();
                trackToStop.flush();
            } catch (Exception ignored) {
            }
        }
        final UtteranceProgressListener stopListener = utteranceListener;
        if (notifyStopped && wasPlaying && stopListener != null) {
            final String uid = utteranceId != null ? utteranceId : "";
            mainHandler.post(() -> stopListener.onStop(uid, false));
        }
    }

    @Nullable
    public Voice getVoice() {
        if (tts != null) {
            try {
                return tts.getVoice();
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    @Nullable
    public Set<Voice> getVoices() {
        if (tts != null) {
            try {
                return tts.getVoices();
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    public int setOnUtteranceProgressListener(UtteranceProgressListener listener) {
        this.utteranceListener = listener;
        if (tts != null) {
            return tts.setOnUtteranceProgressListener(listener);
        }
        return TextToSpeech.SUCCESS;
    }

    @Nullable
    private CustomLocale lastAppliedSystemLocale = null;

    public int setLanguage(CustomLocale loc, Context context) {
        this.currentLocale = loc;
        return applyLocaleToSystemTts(loc);
    }

    private int applyLocaleToSystemTts(@Nullable CustomLocale loc) {
        if (tts != null && loc != null) {
            if (loc.equals(lastAppliedSystemLocale)) {
                return TextToSpeech.LANG_AVAILABLE;
            }
            lastAppliedSystemLocale = loc;
            String country = loc.getCountry();
            if (country != null && !country.isEmpty()) {
                int res = tts.setLanguage(new Locale(loc.getLanguage(), country));
                if (res >= TextToSpeech.LANG_AVAILABLE) {
                    return res;
                }
            }
            return tts.setLanguage(new Locale(loc.getLanguage()));
        }
        return isActive() ? TextToSpeech.SUCCESS : TextToSpeech.ERROR;
    }

    public int stop() {
        stopCloudAudioInternal(true, "");
        if (tts != null) {
            return tts.stop();
        }
        return TextToSpeech.SUCCESS;
    }

    public int setSpeechRate(float rate) {
        this.currentSpeechRate = rate;
        if (tts != null) {
            return tts.setSpeechRate(rate);
        }
        return TextToSpeech.SUCCESS;
    }

    public void shutdown() {
        stopCloudAudioInternal(false, null);
        cloudTtsExecutor.shutdownNow();
        if (tts != null) {
            tts.shutdown();
        }
    }

    public static void getSupportedLanguages(Context context, SupportedLanguagesListener responseListener) {
        synchronized (lock) {
            if (!ttsLanguages.isEmpty()) {
                if (responseListener != null) {
                    responseListener.onLanguagesListAvailable(new ArrayList<>(ttsLanguages));
                }
                return;
            }
            if (responseListener != null) {
                supportedLanguagesListeners.addLast(responseListener);
            }
            if (getSupportedLanguageThread == null) {
                getSupportedLanguageThread = new Thread(new GetSupportedLanguageRunnable(context, new SupportedLanguagesListener() {
                    @Override
                    public void onLanguagesListAvailable(ArrayList<CustomLocale> languages) {
                        notifyGetSupportedLanguagesSuccess(languages);
                    }

                    @Override
                    public void onError(int reason) {
                        notifyGetSupportedLanguagesFailure(reason);
                    }
                }), "getSupportedLanguagePerformer");
                getSupportedLanguageThread.start();
            }
        }
    }

    private static void notifyGetSupportedLanguagesSuccess(ArrayList<CustomLocale> languages) {
        synchronized (lock) {
            while (supportedLanguagesListeners.peekFirst() != null) {
                supportedLanguagesListeners.pollFirst().onLanguagesListAvailable(languages);
            }
            getSupportedLanguageThread = null;
        }
    }

    private static void notifyGetSupportedLanguagesFailure(final int reasons) {
        synchronized (lock) {
            while (supportedLanguagesListeners.peekFirst() != null) {
                supportedLanguagesListeners.pollFirst().onError(reasons);
            }
            getSupportedLanguageThread = null;
        }
    }

    private static class GetSupportedLanguageRunnable implements Runnable {
        private final SupportedLanguagesListener responseListener;
        private final Context context;
        private static TTS tempTts;
        private static Handler mainHandler;

        private GetSupportedLanguageRunnable(Context context, final SupportedLanguagesListener responseListener) {
            this.responseListener = responseListener;
            this.context = context.getApplicationContext();
            mainHandler = new Handler(Looper.getMainLooper());
        }

        @Override
        public void run() {
            tempTts = new TTS(context, new TTS.InitListener() {
                @Override
                public void onInit() {
                    Set<Voice> set = tempTts.getVoices();
                    SharedPreferences sharedPreferences = context.getSharedPreferences("default", Context.MODE_PRIVATE);
                    boolean qualityLow = sharedPreferences.getBoolean("languagesQualityLow", false);
                    int quality = qualityLow ? Voice.QUALITY_VERY_LOW : Voice.QUALITY_NORMAL;
                    boolean foundLanguage = false;
                    synchronized (lock) {
                        ttsLanguages.clear();
                        if (set != null) {
                            for (Voice aSet : set) {
                                if (aSet.getQuality() >= quality && (qualityLow || !aSet.getFeatures().contains("legacySetLanguageVoice"))) {
                                    CustomLocale language;
                                    if (aSet.getLocale() != null) {
                                        language = new CustomLocale(aSet.getLocale());
                                        foundLanguage = true;
                                    } else {
                                        language = CustomLocale.getInstance(aSet.getName());
                                        foundLanguage = true;
                                    }
                                    ttsLanguages.add(language);
                                }
                            }
                        }
                        // Ensure core languages (including Taiwan & Mainland Mandarin + Indonesian) are always speakable via Cloud TTS
                        String[] coreCloudCodes = new String[]{"id", "en", "zh-TW", "zh-CN", "zh", "ja", "ko", "ar", "es", "fr", "de", "ru", "th", "vi", "ms"};
                        for (String code : coreCloudCodes) {
                            CustomLocale cl = CustomLocale.getInstance(code);
                            if (!CustomLocale.containsLanguage(ttsLanguages, cl)) {
                                ttsLanguages.add(cl);
                            }
                        }
                        if (!ttsLanguages.isEmpty()) {
                            foundLanguage = true;
                        }
                    }
                    if (foundLanguage) {
                        mainHandler.post(() -> responseListener.onLanguagesListAvailable(new ArrayList<>(ttsLanguages)));
                    } else {
                        onError(ErrorCodes.GOOGLE_TTS_ERROR);
                    }
                    tempTts.stop();
                    tempTts.shutdown();
                }

                @Override
                public void onError(final int reason) {
                    mainHandler.post(() -> responseListener.onError(reason));
                }
            });
        }
    }

    public interface InitListener {
        void onInit();

        void onError(int reason);
    }

    public interface SupportedLanguagesListener {
        void onLanguagesListAvailable(ArrayList<CustomLocale> languages);

        void onError(int reason);
    }
}
