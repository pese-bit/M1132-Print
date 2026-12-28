package org.m1132print;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Bounded, persistent history of finished print jobs.
 *
 * The newest record is first. Only {@link JobRecord} metadata is stored; the file lives in the app's private
 * storage and never contains document names, paths or contents. A single outstanding job has a
 * disk-only fallback outcome until its terminal record replaces it. Reload never starts a job.
 *
 * Pure Java (java.io only) on purpose: the file round-trip is covered by host tests.
 */
final class JobHistory {
    static final int MAX_RECORDS = 50;
    /** Files larger than this are treated as corrupt: reading them on the main thread must stay bounded. */
    static final int MAX_FILE_BYTES = 64 * 1024;

    private final File file;
    private final Object diskLock = new Object();
    private JobRecord pending;
    private final List<JobRecord> records = new ArrayList<>();

    /** In-memory history, used by tests and by a context that cannot write files. */
    JobHistory() {
        this(null);
    }

    JobHistory(File file) {
        this.file = file;
        load();
    }

    /** Called on the engine thread before any USB access. */
    boolean begin(JobRecord marker) {
        if (marker.outcome() != JobOutcome.INTERRUPTED_UNKNOWN) throw new IllegalArgumentException();
        synchronized (this) {
            if (pending != null) throw new IllegalStateException("Уже есть активное задание");
            pending = marker;
        }
        return flush();
    }

    /** Commit in memory before the manager releases the single job slot. Never wait for disk here. */
    synchronized void finish(JobRecord record) {
        if (record == null) return;
        pending = null;
        records.add(0, record);
        while (records.size() > MAX_RECORDS) records.remove(records.size() - 1);
    }

    void add(JobRecord record) {
        finish(record);
        flush();
    }

    /** Newest first. */
    synchronized List<JobRecord> records() {
        return Collections.unmodifiableList(new ArrayList<>(records));
    }

    synchronized int size() {
        return records.size();
    }

    /** A delayed writer always snapshots the latest state after acquiring diskLock. */
    synchronized String toText() {
        StringBuilder sb = new StringBuilder();
        if (pending != null) sb.append(pending.encode()).append('\n');
        int limit = pending == null ? MAX_RECORDS : MAX_RECORDS - 1;
        for (int i = 0; i < Math.min(limit, records.size()); i++) {
            sb.append(records.get(i).encode()).append('\n');
        }
        return sb.toString();
    }

    /** Parses a whole file; unknown or broken lines are skipped. */
    static List<JobRecord> parse(String text) {
        List<JobRecord> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            JobRecord r = JobRecord.decode(line.trim());
            if (r != null) out.add(r);
        }
        return out;
    }

    private void load() {
        if (file == null || !file.isFile()) return;
        long length = file.length();
        if (length <= 0 || length > MAX_FILE_BYTES) return;   // corrupt or hostile: ignore, do not read it all
        byte[] bytes = new byte[(int) length];
        int read = 0;
        try (FileInputStream in = new FileInputStream(file)) {
            int n;
            while (read < bytes.length && (n = in.read(bytes, read, bytes.length - read)) > 0) read += n;
        } catch (IOException unreadable) {
            return;             // diagnostics must work without history
        }
        records.addAll(parse(new String(bytes, 0, read, StandardCharsets.UTF_8)));
        Collections.sort(records, new Comparator<JobRecord>() {
            @Override
            public int compare(JobRecord a, JobRecord b) {
                return Long.compare(b.startedAtMillis(), a.startedAtMillis());
            }
        });
        while (records.size() > MAX_RECORDS) records.remove(records.size() - 1);
    }

    boolean flush() {
        synchronized (diskLock) {
            return save(toText());
        }
    }

    private boolean save(String snapshot) {
        if (file == null) return false;
        if (snapshot.getBytes(StandardCharsets.UTF_8).length > MAX_FILE_BYTES) return false;
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
        File tmp = new File(file.getPath() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp);
                BufferedWriter out = new BufferedWriter(
                        new OutputStreamWriter(fos, StandardCharsets.UTF_8))) {
            out.write(snapshot);
            out.flush();
            fos.getFD().sync();      // survive a power loss between write and rename
        } catch (IOException notWritable) {
            if (tmp.isFile()) tmp.delete();
            return false;
        }
        // Never unlink the previous snapshot on failure; it may be the only durable marker.
        if (tmp.renameTo(file)) return true;
        tmp.delete();
        return false;
    }
}
