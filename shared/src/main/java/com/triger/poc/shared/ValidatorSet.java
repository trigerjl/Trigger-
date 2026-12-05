package com.triger.poc.shared;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Чистые операции над отсортированным набором валидаторов. */
public final class ValidatorSet {

    private ValidatorSet() {
    }

    /** Убирает пустые/дублирующиеся элементы, обрезает пробелы и сортирует. */
    public static List<String> normalize(List<String> validators) {
        Set<String> unique = new LinkedHashSet<>();
        if (validators != null) {
            for (String validator : validators) {
                if (validator != null && !validator.trim().isEmpty()) {
                    unique.add(validator.trim());
                }
            }
        }
        List<String> result = new ArrayList<>(unique);
        Collections.sort(result);
        return result;
    }

    /** Каноническое представление для сравнения списков валидаторов. */
    public static String canonical(List<String> validators) {
        StringBuilder sb = new StringBuilder();
        if (validators != null) {
            for (String validator : validators) {
                sb.append(validator).append('\n');
            }
        }
        return sb.toString();
    }

    /** Индекс ожидаемого валидатора для блока или -1 для невалидных входов. */
    public static int expectedIndex(int blockIndex, int validatorCount) {
        if (blockIndex < 0 || validatorCount <= 0) {
            return -1;
        }
        return blockIndex % validatorCount;
    }

    /** Пора ли валидатору с индексом {@code myIndex} создавать блок. */
    public static boolean isTurn(int blockIndex, int validatorCount, int myIndex) {
        return myIndex >= 0 && validatorCount > 0 && blockIndex >= 0
                && blockIndex % validatorCount == myIndex;
    }
}
