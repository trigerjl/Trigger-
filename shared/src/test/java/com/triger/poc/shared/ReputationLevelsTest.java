package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ReputationLevelsTest {

    @Test
    public void levelBoundaries() {
        assertEquals(ReputationLevels.NEWBIE, ReputationLevels.levelFor(0));
        assertEquals(ReputationLevels.NEWBIE, ReputationLevels.levelFor(99));
        assertEquals(ReputationLevels.RELIABLE, ReputationLevels.levelFor(100));
        assertEquals(ReputationLevels.RELIABLE, ReputationLevels.levelFor(499));
        assertEquals(ReputationLevels.EXPERT, ReputationLevels.levelFor(500));
        assertEquals(ReputationLevels.EXPERT, ReputationLevels.levelFor(10_000));
    }

    @Test
    public void negativePointsStayNewbie() {
        assertEquals(ReputationLevels.NEWBIE, ReputationLevels.levelFor(-10));
    }
}
