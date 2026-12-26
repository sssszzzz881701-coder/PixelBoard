package com.akshaykadam.pixelboard.extension.govorun;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fast local (0 ms) rule-based Russian/English text corrector for Reiko (0925-23).
 * Serves as the instant offline engine in the И✨ slot (ready to be swapped/augmented by local LLM).
 */
public final class ReikoTextCorrector {
    public static final int MODE_FIX = 0;    // Исправить ошибки
    public static final int MODE_STYLE = 1;  // Текущий стиль диктовки
    public static final int MODE_SMOOTH = 2; // Связно
    public static final int MODE_LIGHT = 3;  // Лёгкая правка

    private static final Locale RU = new Locale("ru", "RU");

    private static final Pattern MULTI_SPACE = Pattern.compile("[ \\t]{2,}");
    private static final Pattern SPACE_BEFORE_PUNCT = Pattern.compile("\\s+([,.;:!?])");
    private static final Pattern NO_SPACE_AFTER_PUNCT = Pattern.compile("([,.;:!?])([\\p{L}\\p{N}])");
    private static final Pattern FILLER_PHRASES = Pattern.compile(
            "(?iu)(^|[\\s,.;:!?])(ну\\s+типа|ну\\s+вот|как\\s+бы|в\\s+общем-то|так\\s+сказать|ээ+|э-э+|мм+|эм+)(?=([\\s,.;:!?]|$))");
    private static final Pattern FILLER_SINGLE_SMOOTH = Pattern.compile(
            "(?iu)(^|[\\s,.;:!?])(короче|типа|блин|ну)(?=([\\s,]+))");
    private static final Pattern DUP_WORD = Pattern.compile(
            "(?iu)\\b([\\p{L}]{1,20})\\s+\\1\\b");
    private static final Pattern MULTI_COMMA = Pattern.compile(",\\s*,+");
    private static final Pattern LEADING_PUNCT = Pattern.compile("^[,.;:\\s]+");
    private static final Pattern SENTENCE_START = Pattern.compile("([.!?]\\s+)([\\p{L}])");
    private static final Pattern CLAUSE_CONJ = Pattern.compile(
            "(?iu)([^,.;:!?\\n])\\s+(но|однако|потому\\s+что|чтобы|который|которая|которое|которые)\\b");

    private ReikoTextCorrector() {}

    public static String getModeLabel(int mode) {
        switch (mode) {
            case MODE_STYLE:
                return "🎯 Стиль диктовки";
            case MODE_SMOOTH:
                return "📝 Перефразировать связно";
            case MODE_LIGHT:
                return "🪶 Лёгкая правка";
            case MODE_FIX:
            default:
                return "✨ Исправить ошибки";
        }
    }

    public static String getShortModeLabel(int mode) {
        switch (mode) {
            case MODE_STYLE:
                return "🎯 Стиль";
            case MODE_SMOOTH:
                return "📝 Связно";
            case MODE_LIGHT:
                return "🪶 Лёгкая";
            case MODE_FIX:
            default:
                return "✨ Исправить";
        }
    }

    public static String correct(String input, int mode) {
        if (input == null) return "";
        String s = input.trim();
        if (s.isEmpty()) return "";

        if (mode == MODE_LIGHT) {
            s = normalizeWhitespaceAndPunct(s);
            s = capitalizeFirst(s);
            return s;
        }

        // Remove common dictation fillers
        s = FILLER_PHRASES.matcher(s).replaceAll("$1");
        if (mode == MODE_SMOOTH) {
            s = FILLER_SINGLE_SMOOTH.matcher(s).replaceAll("$1");
        }

        // Collapse immediate repeated words ("я я", "привет привет")
        for (int i = 0; i < 3; i++) {
            String next = DUP_WORD.matcher(s).replaceAll("$1");
            if (next.equals(s)) break;
            s = next;
        }

        // Smooth mode: add missing commas before common Russian subordinate conjunctions
        if (mode == MODE_SMOOTH) {
            s = CLAUSE_CONJ.matcher(s).replaceAll("$1, $2");
        }

        s = normalizeWhitespaceAndPunct(s);
        s = capitalizeSentences(s);

        // Ensure terminal punctuation for MODE_FIX and MODE_SMOOTH on phrases >= 3 chars
        if ((mode == MODE_FIX || mode == MODE_SMOOTH) && s.length() >= 3) {
            char last = s.charAt(s.length() - 1);
            if (last != '.' && last != '!' && last != '?' && last != '…' && last != ':' && last != ';') {
                s = s + ".";
            }
        }

        return s.trim();
    }

    private static String normalizeWhitespaceAndPunct(String s) {
        s = MULTI_SPACE.matcher(s).replaceAll(" ");
        s = SPACE_BEFORE_PUNCT.matcher(s).replaceAll("$1");
        s = MULTI_COMMA.matcher(s).replaceAll(",");
        s = NO_SPACE_AFTER_PUNCT.matcher(s).replaceAll("$1 $2");
        s = MULTI_SPACE.matcher(s).replaceAll(" ");
        s = LEADING_PUNCT.matcher(s).replaceFirst("");
        return s.trim();
    }

    private static String capitalizeFirst(String s) {
        if (s.isEmpty()) return s;
        char first = s.charAt(0);
        if (Character.isLetter(first)) {
            return String.valueOf(first).toUpperCase(RU) + s.substring(1);
        }
        return s;
    }

    private static String capitalizeSentences(String s) {
        s = capitalizeFirst(s);
        Matcher m = SENTENCE_START.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String prefix = m.group(1);
            String letter = m.group(2);
            m.appendReplacement(sb, Matcher.quoteReplacement(prefix + letter.toUpperCase(RU)));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
