package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fast local (0 ms) rule-based Russian/English text corrector & post-filter for Reiko (0925-29).
 * - Instant phantom filter (drops standalone "Oh.", "Okay.", "Mm-hmm.", "Yeah.", etc.)
 * - Personal replacement dictionary ("чё = что", "Эпикей = APK", "локи = логи", ...)
 * - Serves as the instant offline engine in the И✦ slot.
 */
public final class ReikoTextCorrector {
    public static final int MODE_FIX = 0;    // Исправить ошибки
    public static final int MODE_STYLE = 1;  // Текущий стиль диктовки
    public static final int MODE_SMOOTH = 2; // Связно
    public static final int MODE_LIGHT = 3;  // Лёгкая правка
    public static final int MODE_SHORTER = 4; // Короче

    public static final String DEFAULT_CUSTOM_DICT =
            "чё = что\n"
            + "Эпикей = APK\n"
            + "апк = APK\n"
            + "эйпикей = APK\n"
            + "стар фордж = StarForge\n"
            + "старфордж = StarForge\n"
            + "рейко = Рэйко\n"
            + "реико = Рэйко\n"
            + "фичер реквест = фичер-реквест\n"
            + "фича реквест = фичер-реквест\n"
            + "гига ам = GigaAM\n"
            + "гигаам = GigaAM\n"
            + "гига амб четыре = GigaAM-v4\n"
            + "гига амб 4 = GigaAM-v4\n"
            + "giga amv 4 = GigaAM-v4\n"
            + "gigaamv4 = GigaAM-v4\n"
            + "говарун = Говорун\n"
            + "говорум = Говорун\n"
            + "комару = Говорун\n"
            + "камару = Говорун\n"
            + "говору = Говорун\n"
            + "горору = Говорун\n"
            + "говоруна = Говоруна\n"
            + "говоруне = Говоруне\n"
            + "говоруну = Говоруну\n"
            + "говоруном = Говоруном\n"
            + "в нашу горку = в нашу сборку\n"
            + "промта = промпта\n"
            + "промту = промпту\n"
            + "промты = промпты\n"
            + "линова = Lenovo\n"
            + "легиона гол = Legion Go\n"
            + "леновый легион гоу = Lenovo Legion Go\n"
            + "display of download = Display off download\n"
            + "дисплей офф даунлоад = Display off download\n"
            + "гигачат = GigaChat\n"
            + "gigachat = GigaChat\n"
            + "крайний asr = TinyASR\n"
            + "тайный asr = TinyASR\n"
            + "тайни asr = TinyASR\n"
            + "тайни аср = TinyASR\n"
            + "тини аср = TinyASR\n"
            + "рупакт = RuPunct\n"
            + "рупункт = RuPunct\n"
            + "силеро вад = Silero VAD\n"
            + "силеро vad = Silero VAD\n"
            + "ray pixelboard = ReiPixelBoard\n"
            + "рей пиксельборд = ReiPixelBoard\n"
            + "пиксельборд = PixelBoard\n"
            + "пиксель борд = PixelBoard\n"
            + "джиборд = Gboard\n"
            + "гборд = Gboard\n"
            + "ванплас = OnePlus\n"
            + "ван плас = OnePlus\n"
            + "легион го = Legion Go\n"
            + "стим ос = SteamOS\n"
            + "стимос = SteamOS\n"
            + "стимдарк = SteamDark Go\n"
            + "локипейс = LoKeePace\n"
            + "hotwards = hotwords\n"
            + "hot wards = hotwords\n"
            + "hot words = hotwords\n"
            + "хотвордс = hotwords\n"
            + "экспорт ваф = экспорт WAV\n"
            + "экспорт vaf = экспорт WAV\n"
            + "экспорт waf = экспорт WAV\n"
            + "сбоя уфера = сбоя буфера\n"
            + "избоя буфера = сбоя буфера\n"
            + "цифровой айди = цифровой ID\n"
            + "четошоп = фотошоп\n"
            + "джимимини = Gemini\n"
            + "джиминай = Gemini\n"
            + "доминай = Gemini\n"
            + "джимимина = Gemini\n"
            + "гемини = Gemini\n"
            + "джемини = Gemini\n"
            + "чат гпт = ChatGPT\n"
            + "чатгпт = ChatGPT\n"
            + "чат джипити = ChatGPT\n"
            + "опенаи = OpenAI\n"
            + "опен аи = OpenAI\n"
            + "антропик = Anthropic\n"
            + "клод = Claude\n"
            + "дипсик = DeepSeek\n"
            + "квен = Qwen\n"
            + "квена = Qwen\n"
            + "гемма = Gemma\n"
            + "геммы = Gemma\n"
            + "гемме = Gemma\n"
            + "грок = Grok\n"
            + "грока = Grok\n"
            + "вихрь = Вихрь\n"
            + "int 8 = INT8\n"
            + "инт 8 = INT8\n"
            + "инт 4 = INT4\n"
            + "фп 16 = FP16\n"
            + "фп 32 = FP32\n"
            + "оннкс = ONNX\n"
            + "оникс рантайм = ONNX Runtime\n"
            + "ггуф = GGUF\n"
            + "лайт рт = LiteRT\n"
            + "гитхаб = GitHub\n"
            + "гит хаб = GitHub\n"
            + "хаггингфейс = HuggingFace\n"
            + "хагинг фейс = HuggingFace\n"
            + "хаггинг фейс = HuggingFace\n"
            + "андройд = Android\n"
            + "андроид = Android\n"
            + "айфон = iPhone\n"
            + "макбук = MacBook\n"
            + "виндовс = Windows\n"
            + "линукс = Linux\n"
            + "Winners = Windows\n"
            + "докер = Docker\n"
            + "питон = Python\n"
            + "пайтон = Python\n"
            + "котлин = Kotlin\n"
            + "джава = Java\n"
            + "джаваскрипт = JavaScript\n"
            + "тайпскрипт = TypeScript\n"
            + "грэдл = Gradle\n"
            + "грейдл = Gradle\n"
            + "json манифесте = JSON-манифесте\n"
            + "джейсон = JSON\n"
            + "ямл = YAML\n"
            + "хтмл = HTML\n"
            + "эскюэль = SQL\n"
            + "апишка = API\n"
            + "сдк = SDK\n"
            + "ндк = NDK\n"
            + "вайфай = Wi-Fi\n"
            + "вай фай = Wi-Fi\n"
            + "блютуз = Bluetooth\n"
            + "блютус = Bluetooth\n"
            + "юсб ц = USB-C\n"
            + "тайп си = Type-C\n"
            + "впн = VPN\n"
            + "днс = DNS\n"
            + "сшах = SSH\n"
            + "нфс = NFC\n"
            + "джипиэс = GPS\n"
            + "амолед = AMOLED\n"
            + "олед = OLED\n"
            + "пдф = PDF\n"
            + "зип = ZIP\n"
            + "цсв = CSV\n"
            + "пнг = PNG\n"
            + "мп3 = MP3\n"
            + "промт = промпт\n"
            + "баг фикс = багфикс\n"
            + "шорсы = шортсы\n"
            + "хозяишки = хозяюшки\n"
            + "амафонов = омофонов\n"
            + "с нилс = СНИЛС\n"
            + "с neils = СНИЛС\n"
            + "снилс = СНИЛС\n"
            + "инн = ИНН\n"
            + "police oms = полис ОМС\n"
            + "омс = ОМС\n"
            + "дмс = ДМС\n"
            + "осаго = ОСАГО\n"
            + "каско = КАСКО\n"
            + "жкх = ЖКХ\n"
            + "мфц = МФЦ\n"
            + "егрн = ЕГРН\n"
            + "сбп = СБП\n"
            + "гос услуги = Госуслуги\n"
            + "кешбэк = кэшбэк\n"
            + "кешбек = кэшбэк\n"
            + "кэшбек = кэшбэк\n"
            + "хуавей = Huawei\n"
            + "хуавэй = Huawei\n"
            + "сяоми = Xiaomi\n"
            + "самсунг = Samsung\n"
            + "телега = Telegram\n"
            + "телеграм = Telegram\n"
            + "ватсап = WhatsApp\n"
            + "вотсап = WhatsApp\n"
            + "ютуб = YouTube\n"
            + "гугл = Google\n"
            + "хром = Chrome\n"
            + "озон = Ozon\n"
            + "вайлдбериз = Wildberries\n"
            + "вайлдберриз = Wildberries\n"
            + "вайлдберрис = Wildberries\n"
            + "т банк = Т-Банк\n"
            + "альфа банк = Альфа-Банк\n"
            + "кьюар = QR\n"
            + "кюар = QR\n"
            + "кью ар = QR\n"
            + "есим = eSIM\n"
            + "е сим = eSIM\n"
            + "дед лайн = дедлайн\n"
            + "фид бэк = фидбэк\n"
            + "фидбек = фидбэк\n"
            + "скрин шот = скриншот\n"
            + "бэк ап = бэкап\n"
            + "чек лист = чеклист\n"
            + "суб агент = субагент\n"
            + "суб агенты = субагенты\n"
            + "бенч марк = бенчмарк\n"
            + "овер лей = оверлей";

    private static final Locale RU = new Locale("ru", "RU");

    private static final Pattern MULTI_SPACE = Pattern.compile("[ \\t]{2,}");
    private static final Pattern SPACE_BEFORE_PUNCT = Pattern.compile("\\s+([,.;:!?])");
    private static final Pattern NO_SPACE_AFTER_PUNCT = Pattern.compile("([,.;:!?])([\\p{L}])");
    private static final Pattern OPEN_QUOTE = Pattern.compile("([\\p{L}\\p{N}:;,])([«„“])");
    private static final Pattern CLOSE_QUOTE = Pattern.compile("([»”])([\\p{L}\\p{N}])");
    private static final Pattern INNER_QUOTE_SPACE = Pattern.compile("([«„“])[ \\t]+|[ \\t]+([»”])");
    private static final Pattern QUOTED = Pattern.compile("\"([^\\r\\n\"]+)\"");
    private static final Pattern BEFORE_END = Pattern.compile("[ \\t]+([,.;:!?…])");

    // Only matched straight quotes are paired. Unclosed partials and inch marks survive.
    static String formatBoundaries(String s) {
        s = OPEN_QUOTE.matcher(s).replaceAll("$1 $2");
        s = CLOSE_QUOTE.matcher(s).replaceAll("$1 $2");
        s = INNER_QUOTE_SPACE.matcher(s).replaceAll("$1$2");
        Matcher m = QUOTED.matcher(s);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            boolean left = m.start() > 0 && Character.isLetterOrDigit(s.charAt(m.start() - 1));
            boolean right = m.end() < s.length() && Character.isLetterOrDigit(s.charAt(m.end()));
            String quote = (left ? " \"" : "\"") + m.group(1).trim() + (right ? "\" " : "\"");
            m.appendReplacement(out, Matcher.quoteReplacement(quote));
        }
        m.appendTail(out);
        return MULTI_SPACE.matcher(BEFORE_END.matcher(out).replaceAll("$1")).replaceAll(" ").trim();
    }
    private static final Pattern FILLER_PHRASES = Pattern.compile(
            "(?iu)(^|[\\s,.;:!?])(ну\\s+типа|ну\\s+вот|как\\s+бы|в\\s+общем-то|так\\s+сказать|ээ+|э-э+|мм+|эм+)(?=([\\s,.;:!?]|$))");
    private static final Pattern FILLER_SINGLE_SMOOTH = Pattern.compile(
            "(?iu)(^|[\\s,.;:!?])(короче|типа|блин|ну)(?=([\\s,]+))");
    private static final Pattern DUP_WORD = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}-])([\\p{L}]{1,20})\\s+\\1(?![\\p{L}\\p{N}-])");
    // 29.2: Instant 0ms stutter removal for comma-separated repeated function words ("что, что", "там, там", "она, она")
    private static final Pattern DUP_FUNC_WORD_COMMA = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}-])(что|как|где|когда|чтобы|потому|если|или|но|ну|вот|это|там|тут|уже|просто|я|ты|он|она|мы|вы|они|в|на|по|за|из|к|с|у|и|а|не),\\s+\\1(?![\\p{L}\\p{N}-])");
    // 29.2: Instant 0ms stutter removal for repeated 2-word phrases ("чтобы она, чтобы она", "я не я не")
    private static final Pattern DUP_TWO_WORDS = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}-])([\\p{L}]{1,20}\\s+[\\p{L}]{1,20})(?:,\\s+|\\s+)\\1(?![\\p{L}\\p{N}-])");
    private static final Pattern MULTI_COMMA = Pattern.compile(",\\s*,+");
    private static final Pattern LEADING_PUNCT = Pattern.compile("^[,.;:\\s]+");
    private static final Pattern SENTENCE_START = Pattern.compile("([.!?]\\s+)([\\p{L}])");
    private static final Pattern CLAUSE_CONJ = Pattern.compile(
            "(?iu)([^,.;:!?\\n])\\s+(но|однако|потому\\s+что|чтобы|который|которая|которое|которые)(?![\\p{L}\\p{N}])");
        // 29.38: Fix mid-sentence random capitalization artifacts on common Russian words after chunk joins
    private static final Pattern MID_SENTENCE_RANDOM_CAP = Pattern.compile(
            "(?u)(?<=[\\p{L}\\p{N},;:\\-—]\\s)(Звучит|Утекает|Прям|Думаю|Посмотрим|Значит|Просто|Очень|Только|Короче|Вообще|Конечно|Наверное|Получается|То|Это|Вот|Там|Тут|Здесь|Теперь|Потом|Когда|Потому|Чтобы|Если|Или|Хотя|Даже|Уже|Ещё|Тоже|Также)(?![\\p{L}\\p{N}])");

    // 29.50: Light surgical punctuation cleanup for TinyASR / streaming ASR defects
    private static final Pattern PUNCT_DUP_MARKS = Pattern.compile("([?!])\\1+");
    private static final Pattern PUNCT_MIXED_COMMA_END = Pattern.compile(",\\s*([.!?])");
    private static final Pattern PUNCT_END_COMMA = Pattern.compile("([.!?])\\s*,+");
    private static final Pattern PUNCT_TRAILING_PARTICLE = Pattern.compile(
            "(?iu)([?!])\\s+(вот|тоже|да|нет|ну|же|ведь|короче|типа|блин|вроде|наверное|видимо|получается)\\1");
    private static final Pattern PUNCT_AFTER_PREP = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}])(что\\s+ещ[её]\\s+за|что\\s+за|про\\s+то|за|про|об|о|на|в|с|к|по|из|от|для|при|без|под|над|перед|после|через|между)[?!]\\s+([\\p{L}])");
    private static final Pattern PUNCT_COMMA_COMMON_CAP = Pattern.compile(
            "(?u)(,\\s+)(Да|Но|А|И|Или|Я|Ты|Он|Она|Мы|Вы|Они|Смотри|Слушай|Подожди|Короче|Вроде|Видимо|Наверное|Просто|Тоже|Ещ[её]|Там|Тут|Вот|Это|Ну|Так|Как|Что|Где|Когда|Если|Чтобы|Потому|Значит|Кстати|Вообще|Конечно|Можешь|Надо|Можно|Нужно|Давай|Давайте|Скажи|Посмотри)(?![\\p{L}\\p{N}])");

    private static final Pattern PHANTOM_ONLY = Pattern.compile(
            "(?iu)^[\\s.,!?;:\"'\\-—]*(oh+|ooh+|okay|ok|mm[\\s-]*hmm+|mmm+|uh+|um+|yeah|yup|yep|hm+|hmm+|ага|угу|эм+|ээ+|хм+)[\\s.,!?;:\"'\\-—]*$");

    // Simple cache for compiled custom dictionary patterns
    private static volatile String cachedDictRaw = null;
    private static volatile LinkedHashMap<Pattern, String> cachedDictMap = null;

    private ReikoTextCorrector() {}

    public static String getModeLabel(int mode) {
        switch (mode) {
            case MODE_STYLE:
                return "🎯 Стиль диктовки";
            case MODE_SMOOTH:
                return "📝 Перефразировать связно";
            case MODE_LIGHT:
                return "🪶 Лёгкая правка";
            case MODE_SHORTER:
                return "✂️ Короче";
            case MODE_FIX:
            default:
                return "✨ Исправить ошибки";
        }
    }

    public static String getModeDescription(int mode) {
        switch (mode) {
            case MODE_STYLE:
                return "Аккуратный стиль и знаки препинания";
            case MODE_SMOOTH:
                return "Уберёт слова-паразиты и свяжет фразы";
            case MODE_LIGHT:
                return "Только явные опечатки без переписывания";
            case MODE_SHORTER:
                return "Уберёт воду и сожмёт мысль до сути";
            case MODE_FIX:
            default:
                return "Исправит оговорки, орфографию и знаки";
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
            case MODE_SHORTER:
                return "✂️ Короче";
            case MODE_FIX:
            default:
                return "✨ Исправить";
        }
    }

    /**
     * 29.17: Optional "no periods" punctuation mode — keeps commas, question marks,
     * exclamation marks, and decimals (e.g. 29.17), while removing sentence periods.
     */
    public static String applyPunctuationMode(Context ctx, String input) {
        if (input == null || input.isEmpty()) return input == null ? "" : input;
        if (ctx == null || !GboardVoiceSelectorSettings.isNoPeriodsPunctMode(ctx)) {
            return input;
        }
        String s = input.replaceAll("(?<!\\d)\\.(?!\\d)", "");
        s = s.replace("…", "");
        s = MULTI_SPACE.matcher(s).replaceAll(" ").trim();
        return s;
    }

    /**
     * Returns true if text is strictly an isolated phantom hallucination (e.g. "Oh.", "Okay.", "Mm-hmm.", "Yeah.").
     */
    public static boolean isPhantomArtifact(String text) {
        if (text == null) return true;
        String t = text.trim();
        if (t.isEmpty()) return true;
        return PHANTOM_ONLY.matcher(t).matches();
    }

    /**
     * Instant (0 ms) post-filter applied to every recognized chunk/final text:
     * 1. Drops standalone phantom hallucinations.
     * 2. Applies user's personal replacement dictionary (if enabled).
     * 3. Normalizes whitespace.
     */
    public static String applyPostFilter(Context ctx, String input) {
        return applyPostFilter(ctx, input, false);
    }

    public static String applyPostFilter(Context ctx, String input, boolean forceEnable) {
        if (input == null) return "";
        String s = input.trim();
        if (s.isEmpty() || isPhantomArtifact(s)) return "";
        if (!forceEnable && ctx != null && !GboardVoiceSelectorSettings.isPostFilterEnabled(ctx)) {
            return s;
        }
        String dictRaw = ctx != null ? GboardVoiceSelectorSettings.getCustomDict(ctx) : DEFAULT_CUSTOM_DICT;
        LinkedHashMap<Pattern, String> map = getOrCompileDict(dictRaw);
        if (map != null && !map.isEmpty()) {
            for (Map.Entry<Pattern, String> e : map.entrySet()) {
                s = e.getKey().matcher(s).replaceAll(Matcher.quoteReplacement(e.getValue()));
            }
        }
        s = collapseStutters(s);
        s = cleanPunctuationArtifacts(s);
        s = fixMidSentenceRandomCaps(s);
        s = formatBoundaries(s);
        boolean autoLists = forceEnable || ctx == null || GboardVoiceSelectorSettings.isAutoListsEnabled(ctx);
        boolean capSentences = forceEnable || ctx == null || GboardVoiceSelectorSettings.isCapitalizeSentencesEnabled(ctx);
        if (autoLists) {
            s = formatOrdinalDictatedList(s);
            s = formatDictatedList(s);
        }
        if (capSentences) {
            s = capitalizeAfterSentenceEnd(s);
        }
        if (isPhantomArtifact(s)) return "";
        s = applyPunctuationMode(ctx, s);
        return s;
    }

    /**
     * Instant (0 ms) stutter / double-word cleaner ("что, что" -> "что", "я я" -> "я",
     * "чтобы она, чтобы она" -> "чтобы она"), preserving intentional greetings like "Привет, привет".
     */
    /**
     * 29.38: Lowercases common Russian words accidentally capitalized mid-sentence on ASR chunk boundaries.
     */

    // 29.61 (QA-fixed): Matches word ordinals ("первое", "во-первых") and numeric ordinals
    // ("1-е", "1-я", "2-е", "3-й", "1)", "2)") with explicit non-overlapping delimiter groups
    // (dash/colon/"это" required for words and N-е/N-я; plain space allowed only for "1)", "2)").
    private static final Pattern ORDINAL_ITEM_MARKER = Pattern.compile(
            "(?iu)(?:^|[.!?;:\\n]\\s*|\\s+)(?:(?:пункт\\s+)?"
            + "(первое|второе|третье|четв[её]ртое|пятое|шестое|седьмое|восьмое|девятое|десятое|"
            + "во-первых|во-вторых|в-третьих|в-четв[её]ртых|в-пятых|"
            + "(?:[1-9]|10)-(?:[еёяй]|[ое]е)|(?:[1-9]|10)\\)))"
            + "((?:[.,;:]?\\s*+(?:[—–-]|[:]|это\\s+)\\s*+)|(?:\\s+))");

    private static final Pattern SENTENCE_END_LOWER = Pattern.compile(
            "([.!?…])([ \\t]+)([\\p{Ll}])");

    private static int ordinalToNumber(String word) {
        if (word == null) return 0;
        String w = word.toLowerCase(RU).replace('ё', 'е');
        if (w.equals("первое") || w.equals("во-первых")) return 1;
        if (w.equals("второе") || w.equals("во-вторых")) return 2;
        if (w.equals("третье") || w.equals("в-третьих")) return 3;
        if (w.equals("четвертое") || w.equals("в-четвертых")) return 4;
        if (w.equals("пятое") || w.equals("в-пятых")) return 5;
        if (w.equals("шестое")) return 6;
        if (w.equals("седьмое")) return 7;
        if (w.equals("восьмое")) return 8;
        if (w.equals("девятое")) return 9;
        if (w.equals("десятое")) return 10;
        if (w.length() >= 2 && Character.isDigit(w.charAt(0))) {
            int idx = 0;
            while (idx < w.length() && Character.isDigit(w.charAt(idx))) idx++;
            char tail = idx < w.length() ? w.charAt(idx) : '\0';
            if (tail == '-' || tail == ')') {
                try {
                    int n = Integer.parseInt(w.substring(0, idx));
                    if (n >= 1 && n <= 10) return n;
                } catch (NumberFormatException ignored) {}
            }
        }
        return 0;
    }

    /**
     * 29.40: Formats dictated ordinal lists like:
     * "Первое. — это ламинат. Второе. — это комкват. пятое — это шмалат."
     * into clean numbered lines ("1. Это ламинат.\n2. Это комкват.\n5. Это шмалат.").
     * Requires >= 2 distinct ordinal markers to avoid false positives on casual sentences.
     */
    public static String formatOrdinalDictatedList(String input) {
        if (input == null || input.length() < 12) return input == null ? "" : input;
        Matcher m = ORDINAL_ITEM_MARKER.matcher(input);
        java.util.ArrayList<int[]> spans = new java.util.ArrayList<int[]>();
        java.util.ArrayList<Integer> nums = new java.util.ArrayList<Integer>();
        while (m.find()) {
            int num = ordinalToNumber(m.group(1));
            if (num <= 0) continue;
            // Start of the word itself (preserve any preceding punctuation in intro/previous item)
            int markerStart = m.start();
            // Advance past leading punctuation/whitespace so previous item keeps its period
            while (markerStart < m.start(1) && (input.charAt(markerStart) == '.'
                    || input.charAt(markerStart) == '!'
                    || input.charAt(markerStart) == '?'
                    || input.charAt(markerStart) == ';'
                    || input.charAt(markerStart) == ':'
                    || Character.isWhitespace(input.charAt(markerStart)))) {
                markerStart++;
            }
            int bodyStart = m.end();
            // If matched "это " as delimiter, keep "это " inside item body
            String fullMatch = input.substring(m.start(), m.end());
            String delim = m.group(2) == null ? "" : m.group(2);
            String lowerDelim = delim.toLowerCase(RU);
            int estoIdx = lowerDelim.indexOf("это ");
            if (estoIdx >= 0) {
                bodyStart = m.start(2) + estoIdx;
            } else {
                String token = m.group(1) == null ? "" : m.group(1);
                boolean isNumericParen = token.endsWith(")");
                boolean hasPunctDelim = delim.indexOf('—') >= 0 || delim.indexOf('–') >= 0
                        || delim.indexOf(':') >= 0 || delim.indexOf('-') >= 0;
                if (!isNumericParen && !hasPunctDelim) continue;
            }
            spans.add(new int[]{markerStart, bodyStart});
            nums.add(num);
        }
        if (spans.size() < 2) return input;

        // Ensure at least two different ordinal numbers appear in ascending order
        int prev = 0;
        int distinctAsc = 0;
        for (int n : nums) {
            if (n > prev) {
                distinctAsc++;
                prev = n;
            }
        }
        if (distinctAsc < 2) return input;

        StringBuilder out = new StringBuilder(input.length() + 24);
        String prefix = input.substring(0, spans.get(0)[0]).trim();
        if (!prefix.isEmpty()) {
            out.append(prefix);
        }
        for (int i = 0; i < spans.size(); i++) {
            int bodyStart = spans.get(i)[1];
            int bodyEnd = (i + 1 < spans.size()) ? spans.get(i + 1)[0] : input.length();
            String body = input.substring(bodyStart, bodyEnd).trim();
            // Strip any stray leading dash or punctuation left over
            body = body.replaceAll("^[—–\\-.,;:]+\\s*", "").trim();
            if (body.isEmpty()) continue;
            // 29.61: Normalize trailing semicolon/comma at the end of list items to a clean period
            if (body.endsWith(";") || body.endsWith(",")) {
                body = body.substring(0, body.length() - 1).trim() + ".";
            }
            if (Character.isLowerCase(body.charAt(0))) {
                body = body.substring(0, 1).toUpperCase(RU) + body.substring(1);
            }
            if (out.length() > 0) out.append('\n');
            out.append(nums.get(i)).append(". ").append(body);
        }
        return out.toString().trim();
    }

    /**
     * 29.40: Capitalizes lowercase letters immediately following sentence-ending punctuation
     * (". ", "! ", "? "), skipping common Russian abbreviations ("т. д.", "т. е.", "т. п.").
     */
    public static String capitalizeAfterSentenceEnd(String input) {
        if (input == null || input.length() < 4) return input == null ? "" : input;
        Matcher m = SENTENCE_END_LOWER.matcher(input);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String punct = m.group(1);
            String space = m.group(2);
            String ch = m.group(3);
            boolean skipAbbr = false;
            if (".".equals(punct) && m.start() >= 1) {
                int before = m.start() - 1;
                char prevChar = Character.toLowerCase(input.charAt(before));
                boolean isSingleLetter = (before == 0 || !Character.isLetter(input.charAt(before - 1)));
                if (isSingleLetter && (prevChar == 'т' || prevChar == 'г' || prevChar == 'с' || prevChar == 'п')) {
                    skipAbbr = true;
                }
            }
            String rep = skipAbbr ? (punct + space + ch) : (punct + space + ch.toUpperCase(RU));
            m.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static final Pattern LIST_INTRO_COLON = Pattern.compile(
            "(?iu)(?:^|[.!?\\n]\\s*)[^:\\n]{0,80}\\b(список|пункты|план|задачи|шаги|варианты|итоги|плюсы|минусы|перечень|особенности|перечисляю|причины|критерии|преимущества|недостатки|параметры|требования|этапы|моменты|ингредиенты|ингредиентов|состав|следующее|следующие|следующих|следующим|следующими|покупки|покупок|вещи|товары|дела|примеры|факты|детали|советы|рекомендации|правила|условия|выводы|цели|идеи|признаки|принципы|инструменты|настройки|опции|функции|ошибки|вопросы|ответы|инструкция)\\s*:\\s*([^\\n]+)$");

    /**
     * 29.38: Instant (0 ms) deterministic bullet-list formatter.
     * Formats dictated lists like "список: пункт а, пункт б, пункт в" into clean lines with "- ".
     * Conservative: requires >= 3 concise comma/semicolon-separated items after a list-cue colon.
     */
    public static String formatDictatedList(String input) {
        if (input == null || input.indexOf(':') < 0) return input == null ? "" : input;
        Matcher m = LIST_INTRO_COLON.matcher(input);
        if (!m.find()) return input;
        String fullTail = m.group(2).trim();
        if (fullTail.length() < 8 || fullTail.length() > 260) return input;
        // 29.64: Stop at first sentence terminator so prose after the list never becomes bogus bullets.
        int endSentence = -1;
        for (int i = 0; i < fullTail.length(); i++) {
            char c = fullTail.charAt(i);
            if (c == '.' || c == '!' || c == '?') {
                endSentence = i;
                break;
            }
        }
        String listPart = (endSentence >= 0 ? fullTail.substring(0, endSentence) : fullTail).trim();
        String restAfter = (endSentence >= 0 && endSentence + 1 < fullTail.length())
                ? fullTail.substring(endSentence + 1).trim() : "";
        if (listPart.length() < 8 || listPart.length() > 160) return input;
        String[] rawItems = listPart.split("\\s*(?:,|;|\\s+и\\s+)\\s*");
        if (rawItems.length < 3) return input;
        StringBuilder formatted = new StringBuilder();
        formatted.append(input.substring(0, m.start(2)).replaceAll("[ \\t]+$", ""));
        for (String raw : rawItems) {
            String item = raw.trim();
            if (item.isEmpty() || item.length() > 40) return input;
            if (item.indexOf('.') >= 0 || item.indexOf('!') >= 0 || item.indexOf('?') >= 0) return input;
            int words = item.split("\\s+").length;
            if (words > 5) return input;
            formatted.append("\n- ").append(item);
        }
        if (!restAfter.isEmpty()) {
            formatted.append("\n").append(restAfter);
        }
        return formatted.toString().trim();
    }

    /**
     * 29.50: Surgical, low-risk punctuation cleanup for streaming ASR (TinyASR) artifacts:
     * - Strips leading stray punctuation and collapses duplicate marks (,, / ?? / ,? / ?,).
     * - Merges broken trailing particle splits ("...с этим? Вот?" -> "...с этим, вот?").
     * - Removes impossible mid-clause ?/! right after Russian prepositions ("Что ещё за? АБ..." -> "Что ещё за АБ...").
     * - Lowercases common conversational/function words accidentally capitalized after a comma (", Да" -> ", да").
     */
    public static String cleanPunctuationArtifacts(String input) {
        if (input == null || input.length() < 3) return input == null ? "" : input;
        String s = input;
        s = LEADING_PUNCT.matcher(s).replaceFirst("");
        s = SPACE_BEFORE_PUNCT.matcher(s).replaceAll("$1");
        s = MULTI_COMMA.matcher(s).replaceAll(",");
        s = PUNCT_MIXED_COMMA_END.matcher(s).replaceAll("$1");
        s = PUNCT_END_COMMA.matcher(s).replaceAll("$1");
        s = PUNCT_DUP_MARKS.matcher(s).replaceAll("$1");
        // Merge "...с этим? Вот?" -> "...с этим, вот?"
        Matcher mPart = PUNCT_TRAILING_PARTICLE.matcher(s);
        if (mPart.find()) {
            StringBuffer sb = new StringBuffer();
            mPart.reset();
            while (mPart.find()) {
                String mark = mPart.group(1);
                String word = mPart.group(2).toLowerCase(RU);
                mPart.appendReplacement(sb, Matcher.quoteReplacement(", " + word + mark));
            }
            mPart.appendTail(sb);
            s = sb.toString();
        }
        // Remove ?/! right after a preposition ("Что ещё за? АБ-эксперимент" -> "Что ещё за АБ-эксперимент")
        s = PUNCT_AFTER_PREP.matcher(s).replaceAll("$1 $2");
        // Lowercase common words accidentally capitalized right after a comma (", Да" -> ", да", ", Смотри." -> ", смотри.")
        Matcher mCap = PUNCT_COMMA_COMMON_CAP.matcher(s);
        if (mCap.find()) {
            StringBuffer sb = new StringBuffer();
            mCap.reset();
            while (mCap.find()) {
                mCap.appendReplacement(sb, Matcher.quoteReplacement(mCap.group(1) + mCap.group(2).toLowerCase(RU)));
            }
            mCap.appendTail(sb);
            s = sb.toString();
        }
        s = MULTI_SPACE.matcher(s).replaceAll(" ").trim();
        return s;
    }

    public static String fixMidSentenceRandomCaps(String input) {
        if (input == null || input.length() < 4) return input == null ? "" : input;
        Matcher m = MID_SENTENCE_RANDOM_CAP.matcher(input);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1).toLowerCase(RU)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    public static String collapseStutters(String input) {
        if (input == null || input.length() < 3) return input == null ? "" : input;
        String s = input;
        for (int pass = 0; pass < 3; pass++) {
            String next = DUP_TWO_WORDS.matcher(s).replaceAll("$1");
            next = DUP_FUNC_WORD_COMMA.matcher(next).replaceAll("$1");
            next = DUP_WORD.matcher(next).replaceAll("$1");
            if (next.equals(s)) break;
            s = next;
        }
        return s;
    }

    /**
     * 29.3: Persists a learned user correction ("рейка = Рэйко") into the personal replacement dictionary.
     */
    public static void learnCorrection(Context ctx, String wrongWord, String rightWord) {
        if (ctx == null || wrongWord == null || rightWord == null) return;
        String w = wrongWord.trim();
        String r = rightWord.trim();
        if (w.length() < 2 || r.length() < 2 || w.equalsIgnoreCase(r)) return;
        String cur = GboardVoiceSelectorSettings.getCustomDict(ctx);
        if (cur == null) cur = DEFAULT_CUSTOM_DICT;
        String needle = w.toLowerCase(RU) + " =";
        for (String line : cur.split("\n")) {
            if (line.trim().toLowerCase(RU).startsWith(needle)) return;
        }
        String updated = cur.trim() + "\n" + w + " = " + r;
        GboardVoiceSelectorSettings.setCustomDict(ctx, updated);
        cachedDictRaw = null;
        cachedDictMap = null;
    }

    private static synchronized LinkedHashMap<Pattern, String> getOrCompileDict(String raw) {
        String key = raw == null ? "" : raw;
        LinkedHashMap<Pattern, String> cur = cachedDictMap;
        if (cur != null && key.equals(cachedDictRaw)) {
            return cur;
        }
        LinkedHashMap<Pattern, String> built = new LinkedHashMap<Pattern, String>();
        String[] lines = key.replace("\r", "\n").replace(";", "\n").split("\n");
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            int eq = t.indexOf('=');
            if (eq <= 0) eq = t.indexOf("->");
            if (eq <= 0) eq = t.indexOf('\u2192'); // →
            if (eq <= 0) continue;
            int sepLen = (t.charAt(eq) == '-' && eq + 1 < t.length() && t.charAt(eq + 1) == '>') ? 2 : 1;
            String from = t.substring(0, eq).trim();
            String to = t.substring(eq + sepLen).trim();
            if (from.isEmpty()) continue;
            try {
                // Unicode-safe word-boundary match (works for Cyrillic & Latin & multi-word keys)
                Pattern p = Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(from) + "(?![\\p{L}\\p{N}])");
                built.put(p, to);
            } catch (Throwable ignored) {}
        }
        cachedDictRaw = key;
        cachedDictMap = built;
        return built;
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

        if (mode == MODE_SHORTER) {
            s = FILLER_SINGLE_SMOOTH.matcher(s).replaceAll("$1");
        }

        // Ensure terminal punctuation for MODE_FIX, MODE_SMOOTH and MODE_SHORTER on phrases >= 3 chars
        if ((mode == MODE_FIX || mode == MODE_SMOOTH || mode == MODE_SHORTER) && s.length() >= 3) {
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
        return formatBoundaries(s);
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
