package com.triger.poc;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class ReferralManagerTest {

    @Test
    public void bonusLevelsMatchEconomyConfig() {
        assertEquals(2.5, ReferralManager.calculateBonus(25.0, 1), 1e-9);
        assertEquals(0.75, ReferralManager.calculateBonus(25.0, 2), 1e-9);
        assertEquals(0.25, ReferralManager.calculateBonus(25.0, 3), 1e-9);
        assertEquals(0.0, ReferralManager.calculateBonus(25.0, 0), 1e-9);
        assertEquals(0.0, ReferralManager.calculateBonus(25.0, 4), 1e-9);
    }

    @Test
    public void noRewardMeansNoBonus() {
        assertEquals(0.0, ReferralManager.calculateBonus(0.0, 1), 1e-9);
    }

    @Test
    public void shortCodeIsStableAndDifferent() {
        String a = ReferralManager.shortCode("peer-a");
        String b = ReferralManager.shortCode("peer-b");

        assertEquals(10, a.length());
        assertEquals(a, ReferralManager.shortCode("peer-a"));
        assertNotEquals(a, b);
        assertTrue(a.matches("[0-9A-F]{10}"));
    }
}
