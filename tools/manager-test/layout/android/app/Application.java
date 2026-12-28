package android.app;

public class Application extends android.content.Context {
    public void onCreate() {}
    public void onConfigurationChanged(android.content.res.Configuration config) {}
    public android.content.res.Resources getResources() { return null; }
    public java.io.File getFilesDir() { return new java.io.File("."); }
    public java.io.File getCacheDir() { return null; }
}
