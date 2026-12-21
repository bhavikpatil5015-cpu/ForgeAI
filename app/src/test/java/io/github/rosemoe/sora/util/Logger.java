package io.github.rosemoe.sora.util;

// Route Sora's grammar diagnostics to the JVM test report without android.util.Log.
public final class Logger {
    public static Logger instance(String name) { return new Logger(); }
    public void w(String message, Object... args) {
        System.err.println(java.text.MessageFormat.format(message, args));
    }
    public void i(String message, Object... args) { System.err.println(message); }
    public void i(String message) { System.err.println(message); }
    public void w(String message) { System.err.println(message); }
}
