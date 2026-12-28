package android.content;

import android.database.Cursor;
import android.net.Uri;
import java.io.*;

/** Unknown-size provider; each URI supplies its own test stream. */
public class Context {
    public static final String STORAGE_SERVICE = "storage";
    private final File cache;
    public Context(File cache) { this.cache = cache; }
    public Object getSystemService(String name) { return null; }
    public File getCacheDir() { return cache; }
    public Context getContentResolver() { return this; }
    public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) { return null; }
    public String getType(Uri uri) { return "text/plain"; }
    public InputStream openInputStream(Uri uri) throws FileNotFoundException { return uri.stream; }
}
