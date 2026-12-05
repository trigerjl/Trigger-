package com.triger.poc.shared;

/**
 * Абстракция логирования.
 * Android: android.util.Log. iOS: os.Logger.
 */
public interface Logger {

    void d(String tag, String message);

    void i(String tag, String message);

    void w(String tag, String message);

    void w(String tag, String message, Throwable error);

    void e(String tag, String message);

    void e(String tag, String message, Throwable error);
}
