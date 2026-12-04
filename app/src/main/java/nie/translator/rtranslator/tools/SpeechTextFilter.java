package nie.translator.rtranslator.tools;

import java.util.Locale;

/**
 * Lightweight post-filter for Whisper transcriptions.
 * <p>
 * Whisper is known to "hallucinate" on silence, music, applause or background noise, typically
 * producing YouTube-style outro phrases or long loops of the same word. Translating and speaking
 * those wastes CPU/battery and confuses the listener, so we drop them before translation.
 */
public final class SpeechTextFilter {
    /** Utterances shorter than this are almost always clicks/coughs; skip Whisper entirely. */
    public static final int MIN_UTTERANCE_MILLIS = 450;

    // Lower-cased, punctuation-free fragments. Matched only when they make up (almost) the whole text,
    // so legitimate sentences that merely contain these words are not dropped.
    private static final String[] HALLUCINATION_PHRASES = {
            // English
            "thank you for watching", "thanks for watching", "please subscribe", "subscribe to my channel",
            "like and subscribe", "see you in the next video", "subtitles by", "subtitles by the amara org community",
            "transcribed by", "captions by", "amara org", "thank you", "thank you very much", "bye",
            // Indonesian / Malay
            "terima kasih telah menonton", "terima kasih sudah menonton", "terima kasih", "jangan lupa subscribe",
            "sampai jumpa di video berikutnya",
            // Chinese
            "谢谢观看", "感谢观看", "请不吝点赞 订阅 转发 打赏支持明镜与点点栏目", "字幕由amara org社区提供", "谢谢", "订阅",
            // Japanese / Korean
            "ご視聴ありがとうございました", "시청해주셔서 감사합니다",
            // Spanish / Portuguese / French / German / Italian
            "gracias por ver", "subtítulos realizados por la comunidad de amara org", "obrigado por assistir",
            "merci d avoir regardé", "sous titres réalisés par la communauté d amara org",
            "vielen dank fürs zuschauen", "untertitel im auftrag des zdf", "grazie per la visione",
    };

    // Short phrases that are only hallucinations if the audio was long (a real "thank you" is short).
    private static final String[] SHORT_ONLY_IF_LONG_AUDIO = {"thank you", "thank you very much", "terima kasih", "谢谢", "bye", "订阅"};

    private SpeechTextFilter() {
    }

    public static boolean isTooShort(int samples, int sampleRate) {
        if (sampleRate <= 0) return false;
        return (samples * 1000L) / sampleRate < MIN_UTTERANCE_MILLIS;
    }

    /**
     * @param text          transcription
     * @param audioMillis   duration of the audio that produced it (or -1 if unknown)
     * @return true if the text should be discarded
     */
    public static boolean isHallucination(String text, long audioMillis) {
        if (text == null) return true;
        String normalized = normalize(text);
        if (normalized.isEmpty()) return true;   // only punctuation / symbols

        for (String phrase : HALLUCINATION_PHRASES) {
            if (normalized.equals(phrase)) {
                if (isShortOnlyIfLongAudio(phrase)) {
                    // "Thank you" said quickly is legit; the same text from a long segment is a hallucination
                    return audioMillis > 4000;
                }
                return true;
            }
        }
        return hasRepetitionLoop(normalized);
    }

    private static boolean isShortOnlyIfLongAudio(String phrase) {
        for (String p : SHORT_ONLY_IF_LONG_AUDIO) {
            if (p.equals(phrase)) return true;
        }
        return false;
    }

    /**
     * Detects decoder loops such as "the the the the the" or "ok ok ok ok ok ok".
     */
    private static boolean hasRepetitionLoop(String normalized) {
        String[] words = normalized.split(" ");
        if (words.length >= 6) {
            int maxRun = 1, run = 1;
            for (int i = 1; i < words.length; i++) {
                if (words[i].equals(words[i - 1])) {
                    run++;
                    if (run > maxRun) maxRun = run;
                } else {
                    run = 1;
                }
            }
            if (maxRun >= 5) return true;
            // very low lexical variety on a long text = loop
            java.util.HashSet<String> unique = new java.util.HashSet<>(java.util.Arrays.asList(words));
            if (words.length >= 12 && unique.size() * 5 < words.length) return true;
        } else if (words.length == 1 && normalized.length() >= 12) {
            // CJK (no spaces): same character repeated many times, e.g. "啊啊啊啊啊啊啊啊啊啊啊啊"
            int distinct = (int) normalized.codePoints().distinct().count();
            if (distinct <= 2) return true;
        }
        return false;
    }

    private static String normalize(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        // replace any punctuation/symbol with a space, keep letters (all scripts), digits and spaces
        t = t.replaceAll("[\\p{P}\\p{S}]+", " ");
        t = t.replaceAll("\\s+", " ").trim();
        return t;
    }
}
