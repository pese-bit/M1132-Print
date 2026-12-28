package org.m1132print;

import java.util.Locale;

/**
 * Small bilingual string table shared by the Compose UI and the pure-Java print/report core.
 *
 * The selected language is resolved once from the saved preference and the system locale, then used by
 * all screens and background messages. Manual selection recreates the activities.
 */
public final class AppText {
    public enum Language { RU, EN }

    private static volatile Language current = Language.RU;

    private AppText() {}

    public static void setLanguage(Language language) {
        current = language == null ? Language.RU : language;
    }

    public static Language language() {
        return current;
    }

    public static boolean isEnglish() {
        return current == Language.EN;
    }

    public static String t(String ru, String en) {
        return isEnglish() ? en : ru;
    }

    public static String fmt(String ru, String en, Object... args) {
        return String.format(Locale.ROOT, t(ru, en), args);
    }

    /** Count agreement for Russian (1/2/5) and English (1/other). */
    public static String count(int n, String ruOne, String ruFew, String ruMany, String enOne, String enMany) {
        if (isEnglish()) return n + " " + (n == 1 ? enOne : enMany);
        String word;
        if (n % 100 >= 11 && n % 100 <= 14) word = ruMany;
        else if (n % 10 == 1) word = ruOne;
        else if (n % 10 >= 2 && n % 10 <= 4) word = ruFew;
        else word = ruMany;
        return n + " " + word;
    }
}
