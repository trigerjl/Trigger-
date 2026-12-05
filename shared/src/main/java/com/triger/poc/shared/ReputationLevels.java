package com.triger.poc.shared;

/** Пороговые значения и уровни доверия валидаторов. */
public final class ReputationLevels {

    public static final String NEWBIE = "newbie";
    public static final String RELIABLE = "reliable";
    public static final String EXPERT = "expert";

    public static final int RELIABLE_THRESHOLD = 100;
    public static final int EXPERT_THRESHOLD = 500;
    public static final int STRONGBOX_PENALTY = -10;

    private ReputationLevels() {
    }

    public static String levelFor(int points) {
        if (points >= EXPERT_THRESHOLD) {
            return EXPERT;
        }
        if (points >= RELIABLE_THRESHOLD) {
            return RELIABLE;
        }
        return NEWBIE;
    }
}
