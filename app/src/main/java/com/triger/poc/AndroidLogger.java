package com.triger.poc;

import android.util.Log;

import com.triger.poc.shared.Logger;

/** Android-реализация {@link Logger} поверх android.util.Log. */
public final class AndroidLogger implements Logger {

    @Override
    public void d(String tag, String message) {
        Log.d(tag, message);
    }

    @Override
    public void i(String tag, String message) {
        Log.i(tag, message);
    }

    @Override
    public void w(String tag, String message) {
        Log.w(tag, message);
    }

    @Override
    public void w(String tag, String message, Throwable error) {
        Log.w(tag, message, error);
    }

    @Override
    public void e(String tag, String message) {
        Log.e(tag, message);
    }

    @Override
    public void e(String tag, String message, Throwable error) {
        Log.e(tag, message, error);
    }
}
