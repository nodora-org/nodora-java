package org.nodora;

import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import java.nio.charset.StandardCharsets;

/**
 * JNA declarations for the Nodora native engine (the cgo bridge).
 *
 * <p>The native library is built from the core module's
 * {@code nodora.org/nodora/bridge} package with
 * {@code go build -buildmode=c-shared} and shipped per platform as
 * {@code nodora.dll} (Windows), {@code libnodora.so} (Linux) and
 * {@code libnodora.dylib} (macOS). JNA maps the bare name {@code "nodora"} to
 * those file names and resolves them from {@code jna.library.path}, the system
 * library path, or the {@code <os>-<arch>/} folder at the root of the jar.
 */
final class NativeMethods {
    static {
        Native.register(NativeMethods.class, NativeLibrary.getInstance("nodora"));
    }

    private NativeMethods() {
    }

    // Input strings are passed as null-terminated UTF-8 byte buffers so the
    // encoding never depends on the platform's default charset. Returned strings
    // are owned by the caller and must be released with NodoraFree, so they are
    // mapped as raw pointers rather than String.

    static native Pointer NodoraCompile(byte[] src);

    static native Pointer NodoraNewEvaluator(byte[] rulesetJson);

    // `long long` in C: always 64 bits, hence long rather than NativeLong.
    static native Pointer NodoraEvaluate(long id, byte[] ruleName, byte[] inputJson);

    static native void NodoraDestroyEvaluator(long id);

    static native void NodoraFree(Pointer p);

    /** Encodes a string as a null-terminated UTF-8 buffer. */
    static byte[] toCString(String value) {
        if (value.indexOf('\0') >= 0) {
            // The engine would silently see a truncated string.
            throw new NodoraException("invalid argument: contains interior NUL character");
        }
        byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
        byte[] buffer = new byte[utf8.length + 1]; // trailing byte is the NUL terminator
        System.arraycopy(utf8, 0, buffer, 0, utf8.length);
        return buffer;
    }
}
