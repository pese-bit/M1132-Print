package org.m1132print;

import android.app.Application;
import android.content.res.Configuration;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.util.Locale;

/**
 * Creates the process-wide collaborators once: printer discovery, the open document and the print job
 * manager. Activities come and go; these objects and a running job stay.
 */
public final class PrintApp extends Application {
    private PrinterManager printers;
    private DocumentHolder documents;
    private PrintJobManager jobs;
    private JobHistory history;
    private PrinterStatusStore statuses;

    @Override
    public void onCreate() {
        super.onCreate();
        applyLanguagePreference();
        new Thread(this::prepareDocumentCache, "document-cache").start();
        documents = new DocumentHolder();
        // An incoming VIEW intent can import the first document before any settings UI opens.
        documents.setLayout(new PrintPreferences(this).layout());
        printers = new PrinterManager(this);
        history = new JobHistory(new java.io.File(getFilesDir(), "job-history.tsv"));
        statuses = new PrinterStatusStore();
        jobs = new PrintJobManager(this, printers, documents, history, statuses);
    }

    void applyLanguagePreference() {
        PrintPreferences prefs = new PrintPreferences(this);
        Locale system = Locale.getDefault();
        if (getResources() != null && getResources().getConfiguration() != null) {
            Configuration config = getResources().getConfiguration();
            if (config.getLocales() != null && !config.getLocales().isEmpty()) {
                system = config.getLocales().get(0);
            }
        }
        AppText.setLanguage(PrintPreferences.resolve(prefs.languageMode(), system));
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyLanguagePreference();
    }

    private void prepareDocumentCache() {
        try {
            File cache = getCacheDir();
            if (cache == null) return;
            DocumentCache.prepare(cache);
            LegacyDocumentCache.clean(cache);
        } catch (IOException | SecurityException e) {
            // Avoid exposing filenames from filesystem exceptions in the diagnostic log.
            Log.w("M1132Print", "Не удалось очистить кэш документов", null);
        }
    }

    PrinterManager printers() {
        return printers;
    }

    DocumentHolder documents() {
        return documents;
    }

    PrintJobManager jobs() {
        return jobs;
    }

    JobHistory history() {
        return history;
    }

    PrinterStatusStore statuses() {
        return statuses;
    }
}
