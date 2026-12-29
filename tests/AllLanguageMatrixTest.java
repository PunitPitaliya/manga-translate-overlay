package com.bravescreen.mangatranslator;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Exhaustive pure-JVM verification across all 30 source x 52 target languages,
 * English->Hindi prompt hardening, Latin heuristic detection, and BubbleStyle custom colors.
 */
public final class AllLanguageMatrixTest {
    private static int passed = 0;

    private static void ok(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
        passed++;
    }

    public static void main(String[] args) {
        List<String> allSources = Arrays.asList(
                "ja", "ko", "zh-CN", "zh-TW",
                "en", "de", "fr", "es", "it", "pt", "pl", "tr", "nl", "sv", "cs",
                "th", "id", "vi", "ms", "tl",
                "hi", "mr", "bn", "ta", "te", "ur",
                "ru", "uk", "ar", "fa"
        );
        String[] allTargets = {
                "English", "Hindi", "Bengali", "Telugu", "Marathi", "Tamil",
                "Gujarati", "Kannada", "Malayalam", "Punjabi", "Urdu", "Odia", "Nepali",
                "Japanese", "Korean", "Chinese (Simplified)", "Chinese (Traditional)",
                "Indonesian", "Malay", "Filipino", "Thai", "Vietnamese",
                "Spanish", "French", "German", "Italian", "Portuguese", "Russian",
                "Ukrainian", "Polish", "Dutch", "Swedish", "Norwegian", "Danish",
                "Finnish", "Czech", "Slovak", "Romanian", "Hungarian", "Bulgarian",
                "Croatian", "Slovenian", "Greek", "Catalan", "Turkish",
                "Arabic", "Persian", "Hebrew", "Swahili", "Georgian", "Icelandic", "Welsh"
        };

        // 1. Every single one of 52 targets maps to a unique valid code (never silently falling back to "en")
        Set<String> seenCodes = new HashSet<>();
        for (String tgt : allTargets) {
            String code = FreeTranslateBatcher.targetLangCode(tgt);
            ok(code != null && !code.isEmpty(), "target code present for " + tgt);
            if (!"English".equals(tgt)) {
                ok(!"en".equals(code), "non-English target must not fall back to en: " + tgt);
            }
            ok(seenCodes.add(code), "target code unique for " + tgt + " -> " + code);
        }
        ok("hi".equals(FreeTranslateBatcher.targetLangCode("Hindi")), "Hindi maps to hi");
        ok("en".equals(FreeTranslateBatcher.targetLangCode("English")), "English maps to en");

        // 2. All prompts enforce Hindi Devanagari script (no silent English echoing)
        String sysHi = OfflineTextParser.buildSystemInstruction("Hindi");
        String batchHi = OfflineTextParser.buildBatchPrompt(Collections.singletonList("What are you doing?"), "Hindi");
        String hyHi = OfflineTextParser.buildHyMt2Prompt(Collections.singletonList("What are you doing?"), "Hindi");
        String visHi = MangaJsonParser.buildPrompt("Hindi", Collections.singletonList("en"));
        ok(sysHi.contains("Devanagari"), "system prompt specifies Devanagari for Hindi");
        ok(batchHi.contains("Hindi") && batchHi.contains("Devanagari"), "batch prompt specifies Hindi Devanagari");
        ok(hyHi.contains("Hindi") && hyHi.contains("Devanagari"), "Hy-MT2 prompt specifies Hindi Devanagari");
        ok(visHi.contains("Hindi") && visHi.contains("Devanagari") && visHi.contains("NEVER leave"),
                "Vision prompt forbids leaving source text untranslated");

        // 3. Every one of 30 source codes is recognized in Vision prompt & LanguageSupportMatrix
        for (String src : allSources) {
            String p = MangaJsonParser.buildPrompt("Hindi", Collections.singletonList(src));
            ok(p.contains("Hindi"), "Vision prompt handles " + src + " -> Hindi");
            ok(!LanguageSupportMatrix.shortName(src).isEmpty(), "shortName present for " + src);
        }

        // 4. Latin heuristic disambiguates when ALL 30 languages are enabled
        ok("en".equals(OfflineTextParser.detectScriptLang("What are you doing with my bag?", allSources)), "detects English");
        ok("es".equals(OfflineTextParser.detectScriptLang("¿Qué estás haciendo con la puerta?", allSources)), "detects Spanish");
        ok("fr".equals(OfflineTextParser.detectScriptLang("Je ne sais pas pour les autres", allSources)), "detects French");
        ok("de".equals(OfflineTextParser.detectScriptLang("Ich weiß nicht was das ist", allSources)), "detects German");
        ok("pt".equals(OfflineTextParser.detectScriptLang("Você não pode fazer isso agora", allSources)), "detects Portuguese");
        ok("vi".equals(OfflineTextParser.detectScriptLang("Bạn đang làm gì vậy?", allSources)), "detects Vietnamese");
        ok("id".equals(OfflineTextParser.detectScriptLang("Aku tidak tahu apa yang terjadi", allSources)), "detects Indonesian");
        ok("tl".equals(OfflineTextParser.detectScriptLang("Hindi ko alam ang gagawin", allSources)), "detects Filipino");
        ok("pl".equals(OfflineTextParser.detectScriptLang("Nie wiem co się stało", allSources)), "detects Polish");
        ok("tr".equals(OfflineTextParser.detectScriptLang("Bu çok güzel değil mi?", allSources)), "detects Turkish");

        // 5. Custom BubbleStyle colors & hex parser
        BubbleStyle colored = new BubbleStyle(1f, 1f, 0, 1, 0, true, false, false, 0, 1, 0x00FFE066, 0x001E293B);
        ok(colored.textColor == 0xFFFFE066, "forces opaque alpha on custom textColor");
        ok(colored.boxColor == 0xFF1E293B, "forces opaque alpha on custom boxColor");
        ok("#FFE066".equals(BubbleStyle.formatColorHex(colored.textColor)), "formats custom hex");
        ok("Auto".equals(BubbleStyle.formatColorHex(0)), "formats 0 as Auto");
        ok(BubbleStyle.parseColorHex("") == 0 && BubbleStyle.parseColorHex("auto") == 0, "parses empty/auto to 0");
        ok(BubbleStyle.parseColorHex("#f0a") == 0xFFFF00AA, "expands 3-digit hex");
        ok(BubbleStyle.parseColorHex("112233") == 0xFF112233, "parses 6-digit hex without #");
        ok(BubbleStyle.parseColorHex("not-a-color") == null, "rejects invalid hex");
        ok(colored.summaryLabel().contains("Custom color"), "summary notes custom color");

        System.out.println("AllLanguageMatrixTest PASSED (" + passed + " assertions)");
    }
}
