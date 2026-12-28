package android.os.storage;

import java.io.File;
import java.io.IOException;
import java.util.UUID;

/** Host stub: reports no service in tests, exercising the getUsableSpace fallback. */
public class StorageManager {
    public UUID getUuidForPath(File path) throws IOException { throw new IOException("no storage service"); }
    public long getAllocatableBytes(UUID uuid) throws IOException { throw new IOException("no storage service"); }
}
