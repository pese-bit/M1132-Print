package org.m1132print;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Builds the diagnostics report shown on screen and offered for export.
 *
 * The input carries only evidence the app already has: USB descriptors, IEEE 1284 Device ID, the last PJL
 * status, page setup and job history metadata. Document names, paths and contents are not part of the model,
 * so they cannot leak into the report by construction.
 *
 * Pure Java on purpose: the field decoding and formatting are covered by host tests.
 */
final class DiagnosticsReport {
    private final String appVersion;
    private final String android;
    private final String profile;
    private final boolean attached;
    private final boolean permitted;
    private final String devicePath;
    private final int vendorId;
    private final int productId;
    private final List<String> interfaces;
    private final String deviceId;
    private final int portStatus;
    private final String pageSetup;
    private final PrinterStatus lastStatus;
    private final List<JobRecord> history;
    private final boolean jobActive;

    DiagnosticsReport(String appVersion, String android, String profile, boolean attached, boolean permitted,
            String devicePath, int vendorId, int productId, List<String> interfaces, String deviceId,
            int portStatus, String pageSetup, PrinterStatus lastStatus, List<JobRecord> history,
            boolean jobActive) {
        this.appVersion = safe(appVersion);
        this.android = safe(android);
        this.profile = safe(profile);
        this.attached = attached;
        this.permitted = permitted;
        this.devicePath = devicePath;
        this.vendorId = vendorId;
        this.productId = productId;
        this.interfaces = interfaces;
        this.deviceId = deviceId;
        this.portStatus = portStatus;
        this.pageSetup = safe(pageSetup);
        this.lastStatus = lastStatus == null ? PrinterStatus.NONE : lastStatus;
        this.history = history;
        this.jobActive = jobActive;
    }

    String render() {
        StringBuilder sb = new StringBuilder();
        sb.append(AppText.t("Диагностический отчёт M1132 OTG Print\n",
                "M1132 OTG Print diagnostics report\n"));
        sb.append(AppText.t("Версия приложения: ", "App version: "))
                .append(oneLine(appVersion, 80)).append('\n');
        sb.append(AppText.t("Телефон: ", "Phone: ")).append(oneLine(android, 120)).append('\n');
        sb.append(AppText.t("Принтер: ", "Printer: ")).append(oneLine(profile, 120)).append('\n');
        sb.append(AppText.t("Настройки листа: ", "Page setup: "))
                .append(oneLine(pageSetup, 200)).append('\n');
        sb.append(AppText.t("Печать сейчас: ", "Printing now: "))
                .append(jobActive ? AppText.t("идёт задание", "job in progress")
                        : AppText.t("задание не выполняется", "no job running")).append('\n');

        sb.append('\n').append(AppText.t("— Подключение принтера —", "— Printer connection —")).append('\n');
        if (!attached) {
            sb.append(AppText.t("Принтер не найден.\n", "Printer not found.\n"));
        } else {
            sb.append(AppText.t("Принтер найден, устройство USB ", "Printer found, USB device "))
                    .append(String.format(Locale.ROOT, "%04x:%04x", vendorId, productId))
                    .append(devicePath == null || devicePath.isEmpty() ? ""
                            : ", " + oneLine(devicePath, 80)).append('\n');
            sb.append(AppText.t("Доступ к принтеру: ", "Printer access: "))
                    .append(permitted ? AppText.t("разрешён", "granted")
                            : AppText.t("нет", "not granted")).append('\n');
            if (interfaces != null && !interfaces.isEmpty()) {
                sb.append(AppText.t("Интерфейсы USB:\n", "USB interfaces:\n"));
                for (String line : interfaces) sb.append("  ").append(oneLine(line, 200)).append('\n');
            }
            sb.append(AppText.t("Идентификатор принтера (IEEE 1284): ", "Printer ID (IEEE 1284): "))
                    .append(deviceId == null || deviceId.isEmpty()
                            ? AppText.t("не прочитан", "not read")
                            : sanitizeDeviceId(deviceId)).append('\n');
        }
        sb.append(AppText.t("Состояние лотка: ", "Tray status: "))
                .append(describePortStatus(portStatus)).append('\n');
        if (portStatus >= 0 && (portStatus & 0x20) == 0) {
            sb.append(AppText.t(
                    "Примечание: на M1132 код 0x18 возможен и при пустом лотке до подачи листа.\n",
                    "Note: on the M1132, code 0x18 can also appear with an empty tray before paper is fed.\n"));
        }

        sb.append('\n').append(AppText.t("— Последнее сообщение принтера —",
                "— Last printer message —")).append('\n');
        if (!lastStatus.hasData()) {
            sb.append(AppText.t("Принтер ещё не присылал сообщений.\n",
                    "The printer has not sent any messages yet.\n"));
        } else {
            sb.append(AppText.t("Получено: ", "Received: "))
                    .append(describeTime(lastStatus.atMillis())).append('\n');
            sb.append(AppText.t("На экране принтера: ", "On the printer display: "))
                    .append(PrinterCodes.displayWithMeaning(
                            lastStatus.display() == null ? null : oneLine(lastStatus.display(), 200)))
                    .append('\n');
            sb.append(AppText.t("Код состояния: ", "Status code: "))
                    .append(PrinterCodes.codeWithMeaning(
                            lastStatus.code() == null ? null : oneLine(lastStatus.code(), 40)))
                    .append('\n');
            sb.append(AppText.t("Задание завершено (JOB END): ", "Job finished (JOB END): "))
                    .append(lastStatus.jobEnded() ? AppText.t("да", "yes") : AppText.t("нет", "no"))
                    .append('\n');
        }

        sb.append('\n').append(AppText.t("— История печати (", "— Print history (")).append(history == null ? 0 : history.size())
                .append(AppText.t(") —", ") —")).append('\n');
        if (history == null || history.isEmpty()) {
            sb.append(AppText.t("Записей пока нет.\n", "No records yet.\n"));
        } else {
            for (JobRecord r : history) sb.append(r.describe()).append('\n');
        }
        return sb.toString();
    }

    /**
     * Removes IEEE 1284 fields that can carry a serial number or free-form description from a report the user
     * may send to another app. Model, manufacturer, commands and firmware stay.
     */
    static String sanitizeDeviceId(String deviceId) {
        if (deviceId == null) return "";
        String out = deviceId.replaceAll("(?i)(SERIALNO|SERIAL|DES)=[^;]*;?", "");
        return oneLine(out, 512);
    }

    /** Every value that comes from outside (device, printer panel, history file) is flattened to one line. */
    private static String oneLine(String value, int max) {
        if (value == null) return "—";
        String v = value.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ').trim();
        if (v.length() > max) v = v.substring(0, max) + "…";
        return v.isEmpty() ? "—" : v;
    }

    /** USB Printer Class GET_PORT_STATUS bits: 5 paper empty, 4 selected, 3 not error. */
    static String describePortStatus(int value) {
        if (value < 0) {
            return AppText.t("не проверено — принтер не ответил",
                    "not checked — the printer did not respond");
        }
        boolean paperEmpty = (value & 0x20) != 0;
        boolean selected = (value & 0x10) != 0;
        boolean error = (value & 0x08) == 0;
        StringBuilder details = new StringBuilder();
        details.append(paperEmpty ? AppText.t("принтер сообщает, что нет бумаги",
                        "the printer reports no paper")
                : AppText.t("принтер не сообщает об отсутствии бумаги",
                        "the printer does not report paper out"));
        details.append(selected ? AppText.t("; лоток выбран", "; tray selected")
                : AppText.t("; лоток не выбран", "; tray not selected"));
        details.append(error ? AppText.t("; принтер сообщает об ошибке",
                        "; the printer reports an error")
                : AppText.t("; ошибок нет", "; no errors"));
        return String.format(Locale.ROOT, "0x%02x — %s", value, details);
    }

    static String describeDuration(long millis) {
        if (millis < 0) millis = 0;
        long seconds = millis / 1000;
        if (seconds < 60) {
            String text = String.format(Locale.ROOT, "%.1f %s", millis / 1000.0,
                    AppText.t("с", "s"));
            return AppText.isEnglish() ? text : text.replace('.', ',');
        }
        return AppText.fmt("%d мин %d с", "%d min %d s", seconds / 60, seconds % 60);
    }

    static String describeTime(long epochMillis) {
        return describeTime(epochMillis, TimeZone.getDefault());
    }

    static String describeTime(long epochMillis, TimeZone tz) {
        if (epochMillis <= 0) return "—";
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT);
        fmt.setTimeZone(tz == null ? TimeZone.getDefault() : tz);
        return fmt.format(new Date(epochMillis));
    }

    private static String safe(String value) {
        if (value == null || value.trim().isEmpty()) return "—";
        return value.replace('\n', ' ').replace('\r', ' ').trim();
    }
}
