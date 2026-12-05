package com.triger.poc.shared;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** In-memory реализация {@link KeyValueStore} для тестов и превью. */
public final class InMemoryKeyValueStore implements KeyValueStore {

    private final Map<String, String> strings = new HashMap<>();
    private final Map<String, Integer> integers = new HashMap<>();

    @Override
    public String get(String key, String fallback) {
        String value = strings.get(key);
        return value == null ? fallback : value;
    }

    @Override
    public int getInt(String key, int fallback) {
        Integer value = integers.get(key);
        return value == null ? fallback : value;
    }

    @Override
    public void put(String key, String value) {
        integers.remove(key);
        strings.put(key, value);
    }

    @Override
    public void putInt(String key, int value) {
        strings.remove(key);
        integers.put(key, value);
    }

    @Override
    public void remove(String key) {
        strings.remove(key);
        integers.remove(key);
    }

    @Override
    public boolean contains(String key) {
        return strings.containsKey(key) || integers.containsKey(key);
    }

    @Override
    public Set<String> keys() {
        Set<String> result = new HashSet<>(strings.keySet());
        result.addAll(integers.keySet());
        return result;
    }

    @Override
    public void clear() {
        strings.clear();
        integers.clear();
    }
}
