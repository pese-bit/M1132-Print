package android.os;

import java.util.Locale;

public class LocaleList {
    private final Locale[] values = {Locale.US};
    public boolean isEmpty() { return false; }
    public Locale get(int index) { return values[index]; }
}
