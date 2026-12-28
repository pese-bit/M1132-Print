package org.m1132print;

import android.content.Context;
import android.os.Build;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Starts the native foo2xqx converter: PBM (P4) on stdin, XQX stream with PJL framing on stdout.
 *
 * The binary ships as lib/&lt;abi&gt;/libfoo2xqx.so. It is a PIE executable with a library-style name, which
 * is the one place from where an app may exec a file on Android 10+; that needs the legacy
 * (extracted) native-library packaging configured in app/build.gradle.
 *
 * Arguments, as foo2xqx-wrapper builds them for A4 at 600x600 dpi on an M1132s:
 *   -r600x600            device resolution
 *   -g4960x7016          page size in pixels (9920/2 x 7016)
 *   -p9                  paper code 9 = A4
 *   -m1                  media code 1 = standard
 *   -u88x84 -l88x84      unprintable margins (wrapper: 176x84 at 1200 dpi, X halved at 600 dpi)
 *   -nN -Tn [-t]         copies, toner density 1..5, economode (draft)
 */
final class Foo2xqx {
    static final String LIB_NAME = "libfoo2xqx.so";

    private Foo2xqx() {}

    static File binary(Context c) {
        return new File(c.getApplicationInfo().nativeLibraryDir, LIB_NAME);
    }

    static List<String> command(File bin, int copies, int density, boolean econo) {
        List<String> cmd = new ArrayList<>(Arrays.asList(
                bin.getPath(),
                "-r" + Rasterizer.DPI + "x" + Rasterizer.DPI,
                "-g" + Rasterizer.PAGE_W + "x" + Rasterizer.PAGE_H,
                "-p9",
                "-m1",
                "-u" + Rasterizer.CLIP_X + "x" + Rasterizer.CLIP_Y,
                "-l" + Rasterizer.CLIP_X + "x" + Rasterizer.CLIP_Y,
                "-n" + copies,
                "-T" + density));
        if (econo) cmd.add("-t");
        return cmd;
    }

    static Process start(Context c, int copies, int density, boolean econo) throws IOException {
        File bin = binary(c);
        if (!bin.isFile()) {
            throw new IOException(AppText.t(
                    LIB_NAME + " не найден в " + bin.getParent()
                            + " (ABI устройства: " + Arrays.toString(Build.SUPPORTED_ABIS)
                            + "). Соберите APK с нативной частью — см. README.",
                    LIB_NAME + " was not found in " + bin.getParent()
                            + " (device ABI: " + Arrays.toString(Build.SUPPORTED_ABIS)
                            + "). Build the APK with the native part — see README."));
        }
        if (!bin.canExecute()) {
            throw new IOException(AppText.t(
                    LIB_NAME + " не исполняемый: нативные библиотеки должны быть извлечены "
                            + "при установке (useLegacyPackaging = true).",
                    LIB_NAME + " is not executable: native libraries must be extracted at install time "
                            + "(useLegacyPackaging = true)."));
        }
        return new ProcessBuilder(command(bin, copies, density, econo)).start();
    }
}
