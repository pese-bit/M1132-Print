package org.m1132print;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Locale;

/**
 * Remembers the print setup between launches: page layout, dither mode, threshold, toner economy and tone
 * adjustments. Only preferences are stored — never document names, paths or contents.
 *
 * Values read back from disk are validated: a renamed enum or an out-of-range number falls back to the
 * default instead of crashing the screen or starting a job with broken parameters.
 */
final class PrintPreferences {
    private static final String FILE = "print-settings";

    private static final String KEY_FIT = "fit";
    private static final String KEY_ORIENTATION = "orientation";
    private static final String KEY_MARGIN_MM = "marginMm";
    private static final String KEY_MODE = "mode";
    private static final String KEY_THRESHOLD = "threshold";
    private static final String KEY_DENSITY = "density";
    private static final String KEY_ECONO = "econo";
    private static final String KEY_BRIGHTNESS = "brightness";
    private static final String KEY_CONTRAST = "contrast";
    private static final String KEY_GAMMA = "gamma";
    private static final String KEY_INVERT = "invert";
    private static final String KEY_LANGUAGE = "language";

    public enum LanguageMode { SYSTEM, RU, EN }

    private final SharedPreferences prefs;

    PrintPreferences(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    PageLayout layout() {
        PageLayout.Fit fit = enumValue(PageLayout.Fit.class, prefs.getString(KEY_FIT, null),
                PageLayout.DEFAULT.fit());
        PageLayout.Orientation orientation = enumValue(PageLayout.Orientation.class,
                prefs.getString(KEY_ORIENTATION, null), PageLayout.DEFAULT.orientation());
        int margin = clamp(prefs.getInt(KEY_MARGIN_MM, PageLayout.DEFAULT.marginMm()),
                PageLayout.MIN_MARGIN_MM, PageLayout.MAX_MARGIN_MM);
        return new PageLayout(fit, orientation, margin);
    }

    Rasterizer.Mode mode() {
        return enumValue(Rasterizer.Mode.class, prefs.getString(KEY_MODE, null),
                Rasterizer.Mode.THRESHOLD);
    }

    int threshold() {
        return clamp(prefs.getInt(KEY_THRESHOLD, 128), PrintSettings.MIN_THRESHOLD,
                PrintSettings.MAX_THRESHOLD);
    }

    /** Toner density 1..5; 3 is the driver default and the value the old UI always used. */
    int density() {
        return clamp(prefs.getInt(KEY_DENSITY, 3), PrintSettings.MIN_DENSITY,
                PrintSettings.MAX_DENSITY);
    }

    boolean econo() {
        return prefs.getBoolean(KEY_ECONO, false);
    }

    Tone tone() {
        int brightness = clamp(prefs.getInt(KEY_BRIGHTNESS, 0), Tone.MIN_BRIGHTNESS, Tone.MAX_BRIGHTNESS);
        int contrast = clamp(prefs.getInt(KEY_CONTRAST, 0), Tone.MIN_CONTRAST, Tone.MAX_CONTRAST);
        int gamma = clamp(prefs.getInt(KEY_GAMMA, 100), Tone.MIN_GAMMA_PERCENT, Tone.MAX_GAMMA_PERCENT);
        return new Tone(brightness, contrast, gamma, prefs.getBoolean(KEY_INVERT, false));
    }

    /** Writes the whole setup in one transaction; values are already validated by their constructors. */
    void save(PageLayout layout, Rasterizer.Mode mode, int threshold, boolean econo, Tone tone) {
        save(layout, mode, threshold, density(), econo, tone);
    }

    /** Same as above with an explicit toner density (1..5), used by the Compose settings prototype. */
    void save(PageLayout layout, Rasterizer.Mode mode, int threshold, int density, boolean econo, Tone tone) {
        prefs.edit()
                .putString(KEY_FIT, layout.fit().name())
                .putString(KEY_ORIENTATION, layout.orientation().name())
                .putInt(KEY_MARGIN_MM, layout.marginMm())
                .putString(KEY_MODE, mode.name())
                .putInt(KEY_THRESHOLD, threshold)
                .putInt(KEY_DENSITY, density)
                .putBoolean(KEY_ECONO, econo)
                .putInt(KEY_BRIGHTNESS, tone.brightness())
                .putInt(KEY_CONTRAST, tone.contrast())
                .putInt(KEY_GAMMA, tone.gammaPercent())
                .putBoolean(KEY_INVERT, tone.invert())
                .apply();
    }

    public LanguageMode languageMode() {
        return enumValue(LanguageMode.class, prefs.getString(KEY_LANGUAGE, null), LanguageMode.SYSTEM);
    }

    public void saveLanguageMode(LanguageMode mode) {
        prefs.edit().putString(KEY_LANGUAGE, (mode == null ? LanguageMode.SYSTEM : mode).name()).apply();
    }

    /** Russian for Russian system locale, English for every other system language. */
    public static AppText.Language resolve(LanguageMode mode, Locale system) {
        LanguageMode chosen = mode == null ? LanguageMode.SYSTEM : mode;
        if (chosen == LanguageMode.RU) return AppText.Language.RU;
        if (chosen == LanguageMode.EN) return AppText.Language.EN;
        String code = system == null ? "" : system.getLanguage();
        return "ru".equalsIgnoreCase(code) ? AppText.Language.RU : AppText.Language.EN;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Enum by name, falling back to {@code fallback} for a missing or renamed value. */
    private static <E extends Enum<E>> E enumValue(Class<E> type, String name, E fallback) {
        if (name == null) return fallback;
        try {
            return Enum.valueOf(type, name);
        } catch (IllegalArgumentException unknown) {
            return fallback;
        }
    }
}
