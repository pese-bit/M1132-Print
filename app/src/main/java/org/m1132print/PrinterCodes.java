package org.m1132print;

import java.util.Locale;

/**
 * Plain-language explanations for the small set of PJL status codes observed on the confirmed HP M1132.
 * Unknown codes are shown as raw numbers without guessing; the official HP table was not available.
 */
final class PrinterCodes {
    private PrinterCodes() {}

    static String describeCode(String code) {
        if (code == null) return null;
        switch (code.trim()) {
            case "10407":
                return AppText.t("принтер обрабатывает документ",
                        "the printer is processing the document");
            case "41004":
                return AppText.t("принтер готов к работе", "the printer is ready");
            case "10023":
                return AppText.t("задание остановлено или отменено",
                        "the job was stopped or cancelled");
            default:
                return null;
        }
    }

    static String codeWithMeaning(String code) {
        if (code == null || code.trim().isEmpty()) return "—";
        String clean = code.trim();
        String meaning = describeCode(clean);
        return meaning == null
                ? clean + AppText.t(" (пояснение не подтверждено)", " (explanation not confirmed)")
                : clean + " — " + meaning;
    }

    static String displayWithMeaning(String display) {
        if (display == null || display.trim().isEmpty()) return "—";
        String clean = display.trim();
        switch (clean.toUpperCase(Locale.ROOT)) {
            case "ДОКУМЕНТА":
                return AppText.t("«ДОКУМЕНТА» — принтер обрабатывает документ",
                        "“ДОКУМЕНТА” — the printer is processing the document");
            case "NORMAL":
                return AppText.t("«Normal» — нормальная работа",
                        "“Normal” — normal operation");
            case "READY":
                return AppText.t("«Ready» — принтер готов",
                        "“Ready” — the printer is ready");
            default:
                return AppText.t("«" + clean + "»", "“" + clean + "”");
        }
    }
}
