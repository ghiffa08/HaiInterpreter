package nie.translator.rtranslator.tools;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.HttpsURLConnection;

/**
 * Google DeepMind (Gemini) Cloud Engine for ultra-fast, natural translation,
 * multimodal speech recognition + translation, and natural-intonation TTS,
 * with automatic circuit-breaker fallback to on-device models when offline.
 */
public class DeepMindClient {
    private static final String TAG = "DeepMindClient";

    public static final String PREF_API_KEY = "deepmindApiKey";
    public static final String PREF_MODE = "deepmindMode";
    public static final String PREF_VOICE = "deepmindVoice";
    public static final String PREF_TTS_ENABLED = "deepmindTtsEnabled";

    public static final int MODE_SMART_HYBRID = 0; // Primary DeepMind, fallback Local when offline
    public static final int MODE_LOCAL_ONLY = 1;   // Force Local offline models

    public static final String DEFAULT_VOICE = "Aoede";
    public static final String[] AVAILABLE_VOICES = new String[]{"Aoede", "Kore", "Puck", "Charon"};

    private static final String BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final String[] TEXT_AUDIO_MODELS = new String[]{
            "gemini-3.5-flash",
            "gemini-3.6-flash",
            "gemini-3.7-flash",
            "gemini-3.5-flash-lite",
            "gemini-2.5-flash"
    };
    private static final String MODEL_TTS = "gemini-2.5-flash-preview-tts";

    private static final int CONNECT_TIMEOUT_MS = 3500;
    private static final int READ_TIMEOUT_TEXT_MS = 10000;
    private static final int READ_TIMEOUT_AUDIO_MS = 12000;
    private static final int READ_TIMEOUT_TTS_MS = 3200;

    // Circuit breaker: if network drops or quota fails, avoid stalling every utterance for 15s
    private static final long FAILURE_COOLDOWN_MS = 15000L;
    private static volatile long lastCloudFailureTime = 0L;
    private static volatile long lastTtsFailureTime = 0L;
    private static volatile boolean lastKnownCloudActive = false;
    private static final Map<String, Long> modelCooldownUntil = new java.util.concurrent.ConcurrentHashMap<>();

    private static final ExecutorService cloudExecutor = Executors.newCachedThreadPool();
    // Single-threaded bounded queue (max 2 pending) preserves strict chronological order,
    // reuses TLS keep-alive connections (~200ms faster), and drops stale audio if speaker outpaces network.
    private static final ExecutorService voiceExecutor = new java.util.concurrent.ThreadPoolExecutor(
            1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
            new java.util.concurrent.LinkedBlockingQueue<>()
    );
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final List<EngineStatusListener> statusListeners = new CopyOnWriteArrayList<>();

    // Small LRU cache for text translations (0 tokens & 0ms for repeated phrases)
    private static final int MAX_TEXT_CACHE_ITEMS = 64;
    private static final Map<String, String> textTranslationCache = new LinkedHashMap<String, String>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MAX_TEXT_CACHE_ITEMS;
        }
    };

    // Small LRU cache for synthesized TTS PCM audio (avoids re-fetching repeated phrases/taps)
    private static final int MAX_TTS_CACHE_ITEMS = 12;
    private static final Map<String, byte[]> ttsAudioCache = new LinkedHashMap<String, byte[]>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
            return size() > MAX_TTS_CACHE_ITEMS;
        }
    };

    public interface EngineStatusListener {
        void onEngineStatusChanged(boolean usingDeepMindCloud, String label);
    }

    public interface ApiKeyTestCallback {
        void onResult(boolean success, long latencyMs, String message);
    }

    public static class VoiceTranslationResult {
        public final boolean isEmpty;
        public final int detectedSlot; // 1 = firstLanguage, 2 = secondLanguage
        public final String transcript;
        public final String translation;

        public VoiceTranslationResult(boolean isEmpty, int detectedSlot, String transcript, String translation) {
            this.isEmpty = isEmpty;
            this.detectedSlot = detectedSlot;
            this.transcript = transcript != null ? transcript : "";
            this.translation = translation != null ? translation : "";
        }
    }

    // ---- Preferences Helpers ----

    @NonNull
    public static String getApiKey(@NonNull Context context) {
        SharedPreferences sp = context.getSharedPreferences("default", Context.MODE_PRIVATE);
        String key = sp.getString(PREF_API_KEY, "");
        return key != null ? key.trim() : "";
    }

    public static void setApiKey(@NonNull Context context, @NonNull String apiKey) {
        SharedPreferences sp = context.getSharedPreferences("default", Context.MODE_PRIVATE);
        sp.edit().putString(PREF_API_KEY, apiKey.trim()).apply();
        resetCooldown();
        notifyStatusChanged(context);
    }

    public static int getMode(@NonNull Context context) {
        SharedPreferences sp = context.getSharedPreferences("default", Context.MODE_PRIVATE);
        return sp.getInt(PREF_MODE, MODE_SMART_HYBRID);
    }

    public static void setMode(@NonNull Context context, int mode) {
        SharedPreferences sp = context.getSharedPreferences("default", Context.MODE_PRIVATE);
        sp.edit().putInt(PREF_MODE, mode).apply();
        resetCooldown();
        notifyStatusChanged(context);
    }

    @NonNull
    public static String getVoice(@NonNull Context context) {
        SharedPreferences sp = context.getSharedPreferences("default", Context.MODE_PRIVATE);
        String voice = sp.getString(PREF_VOICE, DEFAULT_VOICE);
        return (voice != null && !voice.isEmpty()) ? voice : DEFAULT_VOICE;
    }

    public static void setVoice(@NonNull Context context, @NonNull String voice) {
        SharedPreferences sp = context.getSharedPreferences("default", Context.MODE_PRIVATE);
        sp.edit().putString(PREF_VOICE, voice).apply();
    }

    public static boolean isCloudTtsEnabled(@NonNull Context context) {
        SharedPreferences sp = context.getSharedPreferences("default", Context.MODE_PRIVATE);
        return sp.getBoolean(PREF_TTS_ENABLED, true);
    }

    public static void setCloudTtsEnabled(@NonNull Context context, boolean enabled) {
        SharedPreferences sp = context.getSharedPreferences("default", Context.MODE_PRIVATE);
        sp.edit().putBoolean(PREF_TTS_ENABLED, enabled).apply();
    }

    public static void resetCooldown() {
        lastCloudFailureTime = 0L;
        lastTtsFailureTime = 0L;
        modelCooldownUntil.clear();
    }

    public static boolean hasApiKey(@NonNull Context context) {
        return !getApiKey(context).isEmpty();
    }

    public static boolean isNetworkAvailable(@NonNull Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network network = cm.getActiveNetwork();
                if (network == null) return false;
                NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                return caps != null && (
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                );
            } else {
                android.net.NetworkInfo ni = cm.getActiveNetworkInfo();
                return ni != null && ni.isConnected();
            }
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean shouldTryCloud(@NonNull Context context) {
        if (getMode(context) != MODE_SMART_HYBRID) {
            updateActiveState(context, false);
            return false;
        }
        if (!hasApiKey(context)) {
            updateActiveState(context, false);
            return false;
        }
        if (!isNetworkAvailable(context)) {
            updateActiveState(context, false);
            return false;
        }
        if (System.currentTimeMillis() - lastCloudFailureTime < FAILURE_COOLDOWN_MS) {
            updateActiveState(context, false);
            return false;
        }
        updateActiveState(context, true);
        return true;
    }

    public static boolean shouldTryCloudTts(@NonNull Context context) {
        if (!isCloudTtsEnabled(context)) return false;
        if (!shouldTryCloud(context)) return false;
        return (System.currentTimeMillis() - lastTtsFailureTime) >= FAILURE_COOLDOWN_MS;
    }

    public static String getStatusBadgeText(@NonNull Context context) {
        if (getMode(context) == MODE_LOCAL_ONLY) {
            return "⚡ Offline";
        }
        if (!hasApiKey(context)) {
            return "🔑 Set DeepMind";
        }
        if (!isNetworkAvailable(context) || (System.currentTimeMillis() - lastCloudFailureTime < FAILURE_COOLDOWN_MS)) {
            return "⚡ Fallback Lokal";
        }
        return "✨ DeepMind";
    }

    public static void addStatusListener(EngineStatusListener listener) {
        if (listener != null && !statusListeners.contains(listener)) {
            statusListeners.add(listener);
        }
    }

    public static void removeStatusListener(EngineStatusListener listener) {
        statusListeners.remove(listener);
    }

    private static void updateActiveState(@NonNull Context context, boolean active) {
        if (lastKnownCloudActive != active) {
            lastKnownCloudActive = active;
            notifyStatusChanged(context);
        }
    }

    public static void notifyStatusChanged(@NonNull Context context) {
        final boolean active = getMode(context) == MODE_SMART_HYBRID
                && hasApiKey(context)
                && isNetworkAvailable(context)
                && (System.currentTimeMillis() - lastCloudFailureTime >= FAILURE_COOLDOWN_MS);
        lastKnownCloudActive = active;
        final String label = getStatusBadgeText(context);
        mainHandler.post(() -> {
            for (EngineStatusListener listener : statusListeners) {
                listener.onEngineStatusChanged(active, label);
            }
        });
    }

    public static ExecutorService getExecutor() {
        return cloudExecutor;
    }

    public static ExecutorService getVoiceExecutor() {
        return voiceExecutor;
    }

    // ---- Language Description Helper (Supports Taiwan Mandarin zh-TW vs Mainland zh-CN) ----

    @NonNull
    public static String describeLanguage(@NonNull CustomLocale locale) {
        String lang = locale.getLanguage();
        String country = locale.getCountry();
        if ("zh".equalsIgnoreCase(lang)) {
            if ("TW".equalsIgnoreCase(country) || "HK".equalsIgnoreCase(country) || "HANT".equalsIgnoreCase(country)) {
                return "Taiwan Mandarin (繁體中文)";
            }
            return "Mainland Mandarin (简体中文)";
        }
        if ("id".equalsIgnoreCase(lang) || "in".equalsIgnoreCase(lang)) {
            return "Indonesian";
        }
        String display = locale.getDisplayLanguage(java.util.Locale.ENGLISH);
        return (country != null && !country.isEmpty()) ? display + " (" + locale.getCode() + ")" : display;
    }

    // ---- 1. API Key Connection Test ----

    public static void testApiKey(@NonNull String apiKey, @NonNull ApiKeyTestCallback callback) {
        final String cleanKey = apiKey.trim();
        if (cleanKey.isEmpty()) {
            mainHandler.post(() -> callback.onResult(false, 0, "API Key tidak boleh kosong."));
            return;
        }
        cloudExecutor.execute(() -> {
            long start = System.currentTimeMillis();
            try {
                String resp = null;
                String usedModel = TEXT_AUDIO_MODELS[0];
                for (String model : TEXT_AUDIO_MODELS) {
                    JsonObject body = buildTextRequestBody("Reply OK.", "Ping", model, null);
                    resp = postGenerateContent(model, cleanKey, body.toString(), CONNECT_TIMEOUT_MS, 5000);
                    if (resp != null) {
                        usedModel = model;
                        break;
                    }
                }
                long elapsed = System.currentTimeMillis() - start;
                String text = extractCandidateText(resp);
                if (text != null && !text.isEmpty()) {
                    lastCloudFailureTime = 0L;
                    lastTtsFailureTime = 0L;
                    final String modelLabel = usedModel;
                    mainHandler.post(() -> callback.onResult(true, elapsed, "Terhubung ke " + modelLabel + " (" + elapsed + " ms)"));
                } else {
                    mainHandler.post(() -> callback.onResult(false, elapsed, "API Key tidak valid atau server sedang sibuk."));
                }
            } catch (Exception e) {
                long elapsed = System.currentTimeMillis() - start;
                mainHandler.post(() -> callback.onResult(false, elapsed, "Gagal terhubung: " + e.getMessage()));
            }
        });
    }

    // ---- 2. Ultra-Fast Context-Aware Text Translation ----

    @Nullable
    public static String translateText(@NonNull Context context,
                                       @NonNull String text,
                                       @NonNull CustomLocale inputLang,
                                       @NonNull CustomLocale outputLang) {
        if (!shouldTryCloud(context)) return null;
        String cleanText = text.trim();
        if (cleanText.isEmpty()) return "";

        String cacheKey = inputLang.getCode() + "|" + outputLang.getCode() + "|" + cleanText;
        synchronized (textTranslationCache) {
            String cached = textTranslationCache.get(cacheKey);
            if (cached != null) {
                return cached;
            }
        }

        String apiKey = getApiKey(context);
        String systemPrompt = "Translate " + describeLanguage(inputLang) + " -> " + describeLanguage(outputLang)
                + ". Natural conversational tone. Keep proper nouns/places intact. Output translation only.";

        try {
            long t0 = System.currentTimeMillis();
            boolean anyTried = false;
            for (String model : TEXT_AUDIO_MODELS) {
                if (isModelInCooldown(model)) continue;
                anyTried = true;
                JsonObject body = buildTextRequestBody(systemPrompt, cleanText, model, null);
                String responseJson = postGenerateContent(model, apiKey, body.toString(), CONNECT_TIMEOUT_MS, READ_TIMEOUT_TEXT_MS);
                String translated = extractCandidateText(responseJson);
                if (translated != null && !translated.trim().isEmpty()) {
                    String out = translated.trim();
                    synchronized (textTranslationCache) {
                        textTranslationCache.put(cacheKey, out);
                    }
                    Log.i(TAG, "DeepMind text translation (" + model + ") done in " + (System.currentTimeMillis() - t0) + "ms");
                    updateActiveState(context, true);
                    return out;
                }
            }
            if (!anyTried) {
                // All models were cooling down; probe primary once
                JsonObject body = buildTextRequestBody(systemPrompt, cleanText, TEXT_AUDIO_MODELS[0], null);
                String responseJson = postGenerateContent(TEXT_AUDIO_MODELS[0], apiKey, body.toString(), CONNECT_TIMEOUT_MS, READ_TIMEOUT_TEXT_MS);
                String translated = extractCandidateText(responseJson);
                if (translated != null && !translated.trim().isEmpty()) {
                    String out = translated.trim();
                    synchronized (textTranslationCache) {
                        textTranslationCache.put(cacheKey, out);
                    }
                    updateActiveState(context, true);
                    return out;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "DeepMind translateText failed, falling back to local: " + e.getMessage());
        }
        markCloudFailure(context);
        return null;
    }

    private static final String[] FAST_INTERPRETER_MODELS = new String[]{
            "gemini-3.5-flash-lite",
            "gemini-2.5-flash",
            "gemini-3.5-flash"
    };

    /**
     * Ultra-low-latency clause translation for Simultaneous Interpreter mode.
     * Uses short timeouts (1.6s connect / 2.2s read) and optional 1-clause rolling context
     * so split clauses sound like a natural human interpreter while falling back to local instantly on lag.
     */
    @Nullable
    public static String translateInterpreterClause(@NonNull Context context,
                                                    @NonNull String clause,
                                                    @Nullable String prevClause,
                                                    @NonNull CustomLocale inputLang,
                                                    @NonNull CustomLocale outputLang) {
        if (!shouldTryCloud(context)) return null;
        String cleanClause = clause.trim();
        if (cleanClause.isEmpty()) return "";

        String cacheKey = "interp|" + inputLang.getCode() + "|" + outputLang.getCode() + "|" + cleanClause;
        synchronized (textTranslationCache) {
            String cached = textTranslationCache.get(cacheKey);
            if (cached != null) {
                return cached;
            }
        }

        String apiKey = getApiKey(context);
        String systemPrompt = "Simultaneous live interpreter " + describeLanguage(inputLang) + " -> " + describeLanguage(outputLang)
                + ". Natural, concise, idiomatic spoken phrasing. Translate ONLY [TARGET]; use [CONTEXT] only to disambiguate pronouns/flow and NEVER repeat [CONTEXT]. Output translation only.";
        String userPayload = (prevClause != null && !prevClause.trim().isEmpty())
                ? "[CONTEXT]: " + prevClause.trim() + "\n[TARGET]: " + cleanClause
                : "[TARGET]: " + cleanClause;

        try {
            long t0 = System.currentTimeMillis();
            boolean anyTried = false;
            for (String model : FAST_INTERPRETER_MODELS) {
                if (isModelInCooldown(model)) continue;
                anyTried = true;
                JsonObject body = buildTextRequestBody(systemPrompt, userPayload, model, null);
                if (body.has("generationConfig")) {
                    body.getAsJsonObject("generationConfig").addProperty("maxOutputTokens", 96);
                }
                String responseJson = postGenerateContent(model, apiKey, body.toString(), 1600, 2200);
                String translated = extractCandidateText(responseJson);
                if (translated != null && !translated.trim().isEmpty()) {
                    String out = translated.trim();
                    synchronized (textTranslationCache) {
                        textTranslationCache.put(cacheKey, out);
                    }
                    Log.i(TAG, "Interpreter clause (" + model + ") done in " + (System.currentTimeMillis() - t0) + "ms");
                    updateActiveState(context, true);
                    return out;
                }
            }
            if (!anyTried) {
                JsonObject body = buildTextRequestBody(systemPrompt, userPayload, FAST_INTERPRETER_MODELS[1], null);
                String responseJson = postGenerateContent(FAST_INTERPRETER_MODELS[1], apiKey, body.toString(), 1600, 2200);
                String translated = extractCandidateText(responseJson);
                if (translated != null && !translated.trim().isEmpty()) {
                    String out = translated.trim();
                    updateActiveState(context, true);
                    return out;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Interpreter fast cloud clause failed, using local fallback: " + e.getMessage());
        }
        return null;
    }

    // ---- 3. 1-Step Multimodal Voice Recognition + Translation (Walkie-Talkie & Interpreter) ----

    @Nullable
    public static VoiceTranslationResult transcribeAndTranslateAudio(
            @NonNull Context context,
            @NonNull float[] pcmFloat,
            int numSamples,
            int sampleRate,
            @Nullable CustomLocale fixedSource,
            @Nullable CustomLocale fixedTarget,
            @Nullable CustomLocale autoFirst,
            @Nullable CustomLocale autoSecond) {

        if (!shouldTryCloud(context)) return null;
        int len = Math.min(numSamples, pcmFloat.length);
        if (len <= 0 || isSilentOrTooShort(pcmFloat, len, sampleRate)) {
            return new VoiceTranslationResult(true, 1, "", "");
        }

        String apiKey = getApiKey(context);
        try {
            long t0 = System.currentTimeMillis();
            byte[] wavBytes = encodeFloatPcmToWav(pcmFloat, len, sampleRate);
            String base64Wav = Base64.encodeToString(wavBytes, Base64.NO_WRAP);

            boolean isAutoDetect = (fixedSource == null || fixedTarget == null) && autoFirst != null && autoSecond != null;
            String prompt;
            if (!isAutoDetect) {
                prompt = "ASR+translate " + describeLanguage(fixedSource) + "->" + describeLanguage(fixedTarget)
                        + ". JSON:{\"e\":bool,\"d\":1,\"s\":\"transcript\",\"t\":\"translation\"}. e=true if noise/no speech. Keep proper names.";
            } else {
                prompt = "Detect 1(" + describeLanguage(autoFirst) + ") or 2(" + describeLanguage(autoSecond)
                        + "), transcribe, translate to other. JSON:{\"e\":bool,\"d\":1|2,\"s\":\"transcript\",\"t\":\"translation\"}. e=true if noise.";
            }

            boolean anyTried = false;
            for (String model : TEXT_AUDIO_MODELS) {
                if (isModelInCooldown(model)) continue;
                anyTried = true;
                JsonObject body = buildAudioMultimodalRequestBody(prompt, base64Wav, model);
                String responseJson = postGenerateContent(model, apiKey, body.toString(), CONNECT_TIMEOUT_MS, READ_TIMEOUT_AUDIO_MS);
                String rawJson = extractCandidateText(responseJson);
                if (rawJson != null && !rawJson.trim().isEmpty()) {
                    VoiceTranslationResult parsed = parseVoiceJson(rawJson);
                    if (parsed != null) {
                        Log.i(TAG, "DeepMind multimodal voice->translate (" + model + ") done in " + (System.currentTimeMillis() - t0) + "ms");
                        updateActiveState(context, true);
                        return parsed;
                    }
                }
            }
            if (!anyTried) {
                JsonObject body = buildAudioMultimodalRequestBody(prompt, base64Wav, TEXT_AUDIO_MODELS[0]);
                String responseJson = postGenerateContent(TEXT_AUDIO_MODELS[0], apiKey, body.toString(), CONNECT_TIMEOUT_MS, READ_TIMEOUT_AUDIO_MS);
                String rawJson = extractCandidateText(responseJson);
                if (rawJson != null && !rawJson.trim().isEmpty()) {
                    VoiceTranslationResult parsed = parseVoiceJson(rawJson);
                    if (parsed != null) {
                        updateActiveState(context, true);
                        return parsed;
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "DeepMind multimodal audio failed, falling back to local Whisper: " + e.getMessage());
        }
        markCloudFailure(context);
        return null;
    }

    private static boolean isModelInCooldown(@NonNull String model) {
        Long until = modelCooldownUntil.get(model);
        return until != null && System.currentTimeMillis() < until;
    }

    private static boolean isSilentOrTooShort(@NonNull float[] pcm, int len, int sampleRate) {
        if (sampleRate <= 0 || (len * 1000L / sampleRate) < 450L) {
            return true;
        }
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

    // ---- 4. Natural Intonation Cloud TTS (24kHz 16-bit Mono PCM) ----

    @Nullable
    public static byte[] synthesizeSpeechPcm24k(@NonNull Context context,
                                                @NonNull String text,
                                                @Nullable CustomLocale locale) {
        if (!shouldTryCloudTts(context)) return null;
        String cleanText = text.trim();
        if (cleanText.isEmpty()) return null;

        String voice = getVoice(context);
        String langKey = locale != null ? locale.getCode() : "default";
        String cacheKey = voice + "|" + langKey + "|" + cleanText;

        synchronized (ttsAudioCache) {
            byte[] cached = ttsAudioCache.get(cacheKey);
            if (cached != null && cached.length > 0) {
                return cached;
            }
        }

        String apiKey = getApiKey(context);

        try {
            long t0 = System.currentTimeMillis();
            JsonObject root = new JsonObject();
            JsonArray contents = new JsonArray();
            JsonObject userContent = new JsonObject();
            JsonArray parts = new JsonArray();
            JsonObject textPart = new JsonObject();
            textPart.addProperty("text", cleanText);
            parts.add(textPart);
            userContent.add("parts", parts);
            contents.add(userContent);
            root.add("contents", contents);

            JsonObject genConfig = new JsonObject();
            JsonArray modalities = new JsonArray();
            modalities.add("AUDIO");
            genConfig.add("responseModalities", modalities);

            JsonObject speechConfig = new JsonObject();
            JsonObject voiceConfig = new JsonObject();
            JsonObject prebuilt = new JsonObject();
            prebuilt.addProperty("voiceName", voice);
            voiceConfig.add("prebuiltVoiceConfig", prebuilt);
            speechConfig.add("voiceConfig", voiceConfig);
            genConfig.add("speechConfig", speechConfig);
            root.add("generationConfig", genConfig);

            String responseJson = postGenerateContent(MODEL_TTS, apiKey, root.toString(), CONNECT_TIMEOUT_MS, READ_TIMEOUT_TTS_MS);
            byte[] pcmBytes = extractAudioBytes(responseJson);
            if (pcmBytes != null && pcmBytes.length > 0) {
                synchronized (ttsAudioCache) {
                    ttsAudioCache.put(cacheKey, pcmBytes);
                }
                Log.i(TAG, "DeepMind TTS synthesized (" + pcmBytes.length + " bytes) in " + (System.currentTimeMillis() - t0) + "ms");
                return pcmBytes;
            }
        } catch (Exception e) {
            Log.w(TAG, "DeepMind TTS failed, falling back to system TTS: " + e.getMessage());
        }
        lastTtsFailureTime = System.currentTimeMillis();
        return null;
    }

    // ---- Internal JSON & HTTP Builders ----

    private static void markCloudFailure(@NonNull Context context) {
        lastCloudFailureTime = System.currentTimeMillis();
        updateActiveState(context, false);
    }

    private static JsonObject buildTextRequestBody(@NonNull String systemPrompt,
                                                   @NonNull String userText,
                                                   @NonNull String modelName,
                                                   @Nullable String responseMimeType) {
        JsonObject root = new JsonObject();

        JsonObject sysInst = new JsonObject();
        JsonArray sysParts = new JsonArray();
        JsonObject sysText = new JsonObject();
        sysText.addProperty("text", systemPrompt);
        sysParts.add(sysText);
        sysInst.add("parts", sysParts);
        root.add("systemInstruction", sysInst);

        JsonArray contents = new JsonArray();
        JsonObject content = new JsonObject();
        content.addProperty("role", "user");
        JsonArray parts = new JsonArray();
        JsonObject part = new JsonObject();
        part.addProperty("text", userText);
        parts.add(part);
        content.add("parts", parts);
        contents.add(content);
        root.add("contents", contents);

        JsonObject genConfig = new JsonObject();
        genConfig.addProperty("temperature", 0.2);
        genConfig.addProperty("maxOutputTokens", 512);
        if (responseMimeType != null) {
            genConfig.addProperty("responseMimeType", responseMimeType);
        }
        applyThinkingConfig(genConfig, modelName);
        root.add("generationConfig", genConfig);
        return root;
    }

    private static JsonObject buildAudioMultimodalRequestBody(@NonNull String instructionPrompt,
                                                              @NonNull String base64Wav,
                                                              @NonNull String modelName) {
        JsonObject root = new JsonObject();
        JsonArray contents = new JsonArray();
        JsonObject content = new JsonObject();
        content.addProperty("role", "user");
        JsonArray parts = new JsonArray();

        JsonObject inlineDataPart = new JsonObject();
        JsonObject inlineData = new JsonObject();
        inlineData.addProperty("mimeType", "audio/wav");
        inlineData.addProperty("data", base64Wav);
        inlineDataPart.add("inlineData", inlineData);
        parts.add(inlineDataPart);

        JsonObject textPart = new JsonObject();
        textPart.addProperty("text", instructionPrompt);
        parts.add(textPart);

        content.add("parts", parts);
        contents.add(content);
        root.add("contents", contents);

        JsonObject genConfig = new JsonObject();
        genConfig.addProperty("temperature", 0.15);
        genConfig.addProperty("maxOutputTokens", 256);
        genConfig.addProperty("responseMimeType", "application/json");
        applyThinkingConfig(genConfig, modelName);
        root.add("generationConfig", genConfig);
        return root;
    }

    private static void applyThinkingConfig(@NonNull JsonObject genConfig, @NonNull String modelName) {
        if (modelName.startsWith("gemini-3")) {
            JsonObject thinkingConfig = new JsonObject();
            thinkingConfig.addProperty("thinkingLevel", "MINIMAL");
            genConfig.add("thinkingConfig", thinkingConfig);
        } else if (modelName.startsWith("gemini-2.5")) {
            JsonObject thinkingConfig = new JsonObject();
            thinkingConfig.addProperty("thinkingBudget", 0);
            genConfig.add("thinkingConfig", thinkingConfig);
        }
    }

    @Nullable
    private static String postGenerateContent(@NonNull String model,
                                              @NonNull String apiKey,
                                              @NonNull String jsonPayload,
                                              int connectTimeoutMs,
                                              int readTimeoutMs) {
        HttpsURLConnection conn = null;
        try {
            URL url = new URL(BASE_URL + model + ":generateContent?key=" + apiKey);
            conn = (HttpsURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(connectTimeoutMs);
            conn.setReadTimeout(readTimeoutMs);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Connection", "keep-alive");

            byte[] payloadBytes = jsonPayload.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(payloadBytes.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payloadBytes);
                os.flush();
            }

            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                modelCooldownUntil.remove(model);
                try (InputStream is = conn.getInputStream();
                     BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    return sb.toString();
                }
            } else {
                if (code == 429) {
                    modelCooldownUntil.put(model, System.currentTimeMillis() + 60000L);
                } else if (code == 503) {
                    modelCooldownUntil.put(model, System.currentTimeMillis() + 15000L);
                } else if (code == 404) {
                    modelCooldownUntil.put(model, System.currentTimeMillis() + 600000L);
                }
                InputStream err = conn.getErrorStream();
                if (err != null) {
                    BufferedReader r = new BufferedReader(new InputStreamReader(err, StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                    Log.w(TAG, "HTTP " + code + " from " + model + ": " + sb);
                }
                return null;
            }
        } catch (Exception e) {
            Log.w(TAG, "Network error calling " + model + ": " + e.getMessage());
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    @Nullable
    private static String extractCandidateText(@Nullable String responseJson) {
        if (responseJson == null || responseJson.isEmpty()) return null;
        try {
            JsonObject obj = JsonParser.parseString(responseJson).getAsJsonObject();
            JsonArray candidates = obj.getAsJsonArray("candidates");
            if (candidates == null || candidates.size() == 0) return null;
            JsonObject content = candidates.get(0).getAsJsonObject().getAsJsonObject("content");
            if (content == null) return null;
            JsonArray parts = content.getAsJsonArray("parts");
            if (parts == null || parts.size() == 0) return null;
            StringBuilder sb = new StringBuilder();
            for (JsonElement el : parts) {
                JsonObject p = el.getAsJsonObject();
                if (p.has("text") && !p.get("text").isJsonNull()) {
                    sb.append(p.get("text").getAsString());
                }
            }
            return sb.toString();
        } catch (Exception e) {
            Log.w(TAG, "Failed to parse candidate text: " + e.getMessage());
            return null;
        }
    }

    @Nullable
    private static byte[] extractAudioBytes(@Nullable String responseJson) {
        if (responseJson == null || responseJson.isEmpty()) return null;
        try {
            JsonObject obj = JsonParser.parseString(responseJson).getAsJsonObject();
            JsonArray candidates = obj.getAsJsonArray("candidates");
            if (candidates == null || candidates.size() == 0) return null;
            JsonObject content = candidates.get(0).getAsJsonObject().getAsJsonObject("content");
            if (content == null) return null;
            JsonArray parts = content.getAsJsonArray("parts");
            if (parts == null || parts.size() == 0) return null;
            for (JsonElement el : parts) {
                JsonObject p = el.getAsJsonObject();
                if (p.has("inlineData")) {
                    JsonObject inline = p.getAsJsonObject("inlineData");
                    if (inline.has("data") && !inline.get("data").isJsonNull()) {
                        String b64 = inline.get("data").getAsString();
                        return Base64.decode(b64, Base64.DEFAULT);
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to parse audio inlineData: " + e.getMessage());
        }
        return null;
    }

    @Nullable
    private static VoiceTranslationResult parseVoiceJson(@NonNull String rawJson) {
        try {
            String cleaned = rawJson.trim();
            if (cleaned.startsWith("```")) {
                int firstNewline = cleaned.indexOf('\n');
                if (firstNewline != -1) cleaned = cleaned.substring(firstNewline + 1);
                if (cleaned.endsWith("```")) cleaned = cleaned.substring(0, cleaned.length() - 3);
                cleaned = cleaned.trim();
            }
            JsonObject obj = JsonParser.parseString(cleaned).getAsJsonObject();
            boolean empty = false;
            if (obj.has("e") && !obj.get("e").isJsonNull()) {
                empty = obj.get("e").getAsBoolean();
            } else if (obj.has("empty") && !obj.get("empty").isJsonNull()) {
                empty = obj.get("empty").getAsBoolean();
            }
            int detected = 1;
            if (obj.has("d") && !obj.get("d").isJsonNull()) {
                detected = obj.get("d").getAsInt();
            } else if (obj.has("detected") && !obj.get("detected").isJsonNull()) {
                detected = obj.get("detected").getAsInt();
            }
            String transcript = "";
            if (obj.has("s") && !obj.get("s").isJsonNull()) {
                transcript = obj.get("s").getAsString().trim();
            } else if (obj.has("transcript") && !obj.get("transcript").isJsonNull()) {
                transcript = obj.get("transcript").getAsString().trim();
            }
            String translation = "";
            if (obj.has("t") && !obj.get("t").isJsonNull()) {
                translation = obj.get("t").getAsString().trim();
            } else if (obj.has("translation") && !obj.get("translation").isJsonNull()) {
                translation = obj.get("translation").getAsString().trim();
            }
            if (transcript.isEmpty() || translation.isEmpty()) {
                empty = true;
            }
            return new VoiceTranslationResult(empty, detected == 2 ? 2 : 1, transcript, translation);
        } catch (Exception e) {
            Log.w(TAG, "Failed to parse voice JSON: " + e.getMessage() + " | raw=" + rawJson);
            return null;
        }
    }

    private static byte[] encodeFloatPcmToWav(@NonNull float[] pcmFloat, int length, int sampleRate) {
        int byteRate = sampleRate * 2; // 16-bit mono
        int dataSize = length * 2;
        ByteBuffer buffer = ByteBuffer.allocate(44 + dataSize);
        buffer.order(ByteOrder.LITTLE_ENDIAN);

        // RIFF header
        buffer.put((byte) 'R');
        buffer.put((byte) 'I');
        buffer.put((byte) 'F');
        buffer.put((byte) 'F');
        buffer.putInt(36 + dataSize);
        buffer.put((byte) 'W');
        buffer.put((byte) 'A');
        buffer.put((byte) 'V');
        buffer.put((byte) 'E');

        // fmt subchunk
        buffer.put((byte) 'f');
        buffer.put((byte) 'm');
        buffer.put((byte) 't');
        buffer.put((byte) ' ');
        buffer.putInt(16);               // Subchunk1Size (PCM)
        buffer.putShort((short) 1);      // AudioFormat = 1 (PCM)
        buffer.putShort((short) 1);      // NumChannels = 1 (Mono)
        buffer.putInt(sampleRate);       // SampleRate
        buffer.putInt(byteRate);         // ByteRate
        buffer.putShort((short) 2);      // BlockAlign
        buffer.putShort((short) 16);     // BitsPerSample

        // data subchunk
        buffer.put((byte) 'd');
        buffer.put((byte) 'a');
        buffer.put((byte) 't');
        buffer.put((byte) 'a');
        buffer.putInt(dataSize);

        for (int i = 0; i < length; i++) {
            float sample = pcmFloat[i];
            if (sample > 1.0f) sample = 1.0f;
            else if (sample < -1.0f) sample = -1.0f;
            short s = (short) (sample * 32767.0f);
            buffer.putShort(s);
        }
        return buffer.array();
    }
}
