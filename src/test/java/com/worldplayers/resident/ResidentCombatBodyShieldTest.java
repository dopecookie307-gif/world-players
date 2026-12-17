package com.worldplayers.resident;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 0.3.4alpha15 回归：盾牌只挡面前 180°（不再是正面 270°）。 */
class ResidentCombatBodyShieldTest {
    @Test
    void frontArcBlocks() {
        assertTrue(ResidentCombatBody.blocksFromFront(-1.0D), "正前方要挡");
        assertTrue(ResidentCombatBody.blocksFromFront(-0.5D), "正面 60° 内要挡");
    }

    @Test
    void sidesOutsideFrontHalfDoNotBlock() {
        assertFalse(ResidentCombatBody.blocksFromFront(0.0D), "正侧面（90°）不挡");
        assertFalse(ResidentCombatBody.blocksFromFront(0.5D), "侧面 60° 处旧的 270° 会挡，现在 180° 不挡");
    }

    @Test
    void backDoesNotBlock() {
        assertFalse(ResidentCombatBody.blocksFromFront(1.0D), "背后不挡");
    }
}
