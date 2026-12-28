package org.m1132print;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.regex.Pattern;

public final class DocumentCacheTest {
    private static final Pattern OWNED = Pattern.compile("doc[0-9]{1,20}\\.bin");

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void write(File file, String text) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes("UTF-8"));
        }
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), "UTF-8");
    }

    public static void main(String[] args) throws Exception {
        File root = new File(args[0]);
        if (!root.isDirectory() && !root.mkdirs()) throw new AssertionError("temp root");

        File oldRoot1 = new File(root, "doc100.bin");
        File oldRoot2 = new File(root, "doc200.bin");
        write(oldRoot1, "old-root-1");
        write(oldRoot2, "old-root-2");

        File dir = new File(root, DocumentCache.DIRECTORY);
        check(dir.isDirectory() || dir.mkdirs(), "cache subdirectory");

        File stale = new File(dir, "doc123456.bin");
        write(stale, "stale");
        File keepShort = new File(dir, "doc.bin");
        File keepSuffix = new File(dir, "doc12.tmp");
        File keepCase = new File(dir, "Doc123.bin");
        write(keepShort, "keep-short");
        write(keepSuffix, "keep-suffix");
        write(keepCase, "keep-case");

        File nested = new File(dir, "doc777.bin");
        check(nested.mkdirs(), "nested directory");
        File nestedOwned = new File(nested, "doc888.bin");
        write(nestedOwned, "nested-owned");

        File link = new File(dir, "doc999.bin");
        Files.createSymbolicLink(link.toPath(), oldRoot1.toPath().toAbsolutePath());
        check(Files.isSymbolicLink(link.toPath()), "symlink created");

        File first = DocumentCache.create(root);
        check(first != null && first.isFile() && first.length() == 0, "new empty file");
        check(first.getParentFile().getCanonicalFile().equals(dir.getCanonicalFile()), "in subdirectory");
        check(OWNED.matcher(first.getName()).matches(), "strict temp name: " + first.getName());
        check(first.getCanonicalFile().equals(new File(dir.getCanonicalFile(), first.getName())),
                "regular temp file");
        check(!stale.exists(), "stale owned file removed");
        check(keepShort.exists() && keepSuffix.exists() && keepCase.exists(), "non-owned names kept");
        check(nested.isDirectory() && nestedOwned.isFile(), "nested entries not traversed");
        check(Files.isSymbolicLink(link.toPath()), "symlink not followed or removed");
        check(oldRoot1.isFile() && "old-root-1".equals(read(oldRoot1)), "root doc preserved");
        check(oldRoot2.isFile() && "old-root-2".equals(read(oldRoot2)), "root doc2 preserved");
        try {
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(first.toPath());
            check(!perms.contains(PosixFilePermission.GROUP_READ)
                    && !perms.contains(PosixFilePermission.GROUP_WRITE)
                    && !perms.contains(PosixFilePermission.OTHERS_READ)
                    && !perms.contains(PosixFilePermission.OTHERS_WRITE), "private permissions");
        } catch (UnsupportedOperationException ignored) {
            // non-POSIX filesystem
        }

        final int threads = 8;
        final CountDownLatch ready = new CountDownLatch(threads);
        final CountDownLatch go = new CountDownLatch(1);
        final List<File> made = new ArrayList<>();
        final List<Throwable> errors = new ArrayList<>();
        List<Thread> workers = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Thread t = new Thread(() -> {
                ready.countDown();
                try {
                    go.await();
                    File f = DocumentCache.create(root);
                    synchronized (made) {
                        made.add(f);
                    }
                } catch (Throwable e) {
                    synchronized (errors) {
                        errors.add(e);
                    }
                }
            });
            t.start();
            workers.add(t);
        }
        ready.await();
        go.countDown();
        for (Thread t : workers) t.join();
        check(errors.isEmpty(), "parallel errors: " + errors);
        check(made.size() == threads, "parallel count");
        Set<String> names = new HashSet<>();
        names.add(first.getName());
        for (File f : made) {
            check(f.isFile(), "parallel file exists");
            check(names.add(f.getName()), "unique name");
            check(f.getParentFile().getCanonicalFile().equals(dir.getCanonicalFile()), "parallel in subdir");
        }
        check(first.isFile(), "first file survives parallel imports");

        File lateActive = new File(dir, "doc424242.bin");
        write(lateActive, "active-copy");
        File after = DocumentCache.create(root);
        check(after.isFile(), "after file exists");
        for (File f : made) check(f.isFile(), "previous copy remains: " + f);
        check(first.isFile() && lateActive.isFile() && "active-copy".equals(read(lateActive)),
                "cleanup only before first creation in process");

        File lateStale = new File(dir, "doc555555.bin");
        write(lateStale, "late-stale");
        DocumentCache.prepare(root);
        check(lateStale.isFile(), "late prepare must not clean again");
        check(first.isFile() && after.isFile() && lateActive.isFile(),
                "late prepare keeps active copies");
        for (File f : made) check(f.isFile(), "late prepare keeps parallel copies: " + f);

        File root3 = new File(root, "prepare-root");
        File prepareDir = new File(root3, DocumentCache.DIRECTORY);
        check(prepareDir.mkdirs(), "prepare root setup");
        File preparedStale = new File(prepareDir, "doc333333.bin");
        write(preparedStale, "prepared-stale");
        DocumentCache.prepare(root3);
        check(!preparedStale.exists(), "prepare removes stale owned file");
        File activeAfterPrepare = new File(prepareDir, "doc444444.bin");
        write(activeAfterPrepare, "active-after-prepare");
        File createdAfterPrepare = DocumentCache.create(root3);
        check(createdAfterPrepare.isFile() && activeAfterPrepare.isFile(),
                "create after prepare does not re-clean");

        File root2 = new File(root, "second-root");
        File target2 = new File(root, "second-target");
        check(root2.mkdirs() && target2.mkdirs(), "second root setup");
        File linkDir = new File(root2, DocumentCache.DIRECTORY);
        Files.createSymbolicLink(linkDir.toPath(), target2.toPath().toAbsolutePath());
        boolean refused = false;
        try {
            DocumentCache.create(root2);
        } catch (IOException expected) {
            refused = true;
        }
        check(refused, "symlinked cache subdirectory rejected");
        check(target2.list().length == 0, "symlink target untouched");

        File purged = new File(root, "purged");
        DocumentCache.prepare(purged);
        check(new File(purged, DocumentCache.DIRECTORY).delete(), "simulate cache eviction");
        check(DocumentCache.create(purged).isFile(), "recreate evicted directory in same process");

        System.out.println("PASS DocumentCache: cleanup, names, links, parallel, once-per-process");
    }
}
