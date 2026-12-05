package com.triger.poc;

import android.util.Log;

import com.triger.poc.shared.LogText;

import java.util.ArrayList;
import java.util.List;

import computer.iroh.Connection;
import computer.iroh.EndpointAddr;
import computer.iroh.PathSnapshot;

/** Форматирование диагностических сообщений и таймингов Iroh для логов. */
public final class IrohLogUtils {

    private static final String TIMING_TAG = "TIMING";

    private static volatile long startRequestedAtMs = 0L;

    private IrohLogUtils() {
    }

    /** Запоминает момент запуска для последующих {@link #timing(String)}. */
    public static void markStart() {
        startRequestedAtMs = System.currentTimeMillis();
    }

    public static String describeAlpn(byte[] alpn) {
        return LogText.alpn(alpn);
    }

    public static String describeAlpns(List<byte[]> alpns) {
        return LogText.alpns(alpns);
    }

    /** Человекочитаемое описание адреса: id + relay + direct-адреса (или null). */
    public static String describeAddr(EndpointAddr addr) {
        if (addr == null) {
            return "null";
        }
        try {
            String relay = addr.relayUrl();
            List<String> direct = addr.directAddresses();
            return addr + " [relay=" + (relay == null || relay.isEmpty() ? "none" : relay)
                    + ", direct=" + direct + "]";
        } catch (Throwable t) {
            return String.valueOf(addr);
        }
    }

    /** Маршрут живого соединения: relay, direct или оба пути. */
    public static String describeConnectionRoute(Connection conn) {
        if (conn == null) {
            return "unknown";
        }
        try {
            List<PathSnapshot> paths = conn.paths();
            if (paths == null || paths.isEmpty()) {
                return "unknown";
            }
            boolean relay = false;
            boolean direct = false;
            List<String> details = new ArrayList<>();
            for (PathSnapshot path : paths) {
                if (path == null) {
                    continue;
                }
                if (path.isRelay()) {
                    relay = true;
                }
                if (path.isIp()) {
                    direct = true;
                }
                details.add((path.isRelay() ? "relay" : path.isIp() ? "direct" : "path")
                        + "=" + path.getRemoteAddr());
            }
            String kind = relay && direct ? "relay+direct" : relay ? "relay" : direct ? "direct" : "unknown";
            return kind + " paths=" + details;
        } catch (Throwable t) {
            return "unknown";
        }
    }

    /** Не раскрывает содержимое сообщений в логах, оставляя только длину. */
    public static String logSnippet(String text) {
        return LogText.redact(text);
    }

    public static void timing(String message) {
        TimingLogger.log(message);
        long started = startRequestedAtMs;
        long elapsed = started > 0 ? System.currentTimeMillis() - started : 0L;
        Log.d(TIMING_TAG, message + " (+" + elapsed + "ms)");
    }
}
