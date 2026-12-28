package org.m1132print;

import java.io.File;
import java.nio.file.Files;

/** Only the old importer's long numeric filenames in the private cache root are eligible. */
public final class LegacyCacheTest {
    public static void main(String[] args) throws Exception {
        File root = new File(args[0]);
        File old = new File(root, "doc1234567890123456789.bin");
        File other = new File(root, "doc12.bin");
        File fixture = new File(root, "example.pdf");
        File directory = new File(root, "doc123456789012345678.bin");
        File nested = new File(directory, old.getName());
        File link = new File(root, "doc2234567890123456789.bin");
        if (!directory.mkdir() || !old.createNewFile() || !other.createNewFile()
                || !fixture.createNewFile() || !nested.createNewFile()) throw new AssertionError();
        Files.createSymbolicLink(link.toPath(), fixture.toPath());
        LegacyDocumentCache.clean(root);
        LegacyDocumentCache.clean(root);
        if (old.exists() || !fixture.exists() || !other.exists() || !nested.exists()
                || !Files.isSymbolicLink(link.toPath())) throw new AssertionError("unsafe migration");
        System.out.println("PASS legacy cleanup preserves unrelated files, links and directories");
    }
}
