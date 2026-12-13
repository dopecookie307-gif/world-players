package com.worldplayers.resident;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** E5：岗位映射（类型 → 工作状态）的回归测试。 */
class ResidentJobsTest {
    @Test
    void workJobForEveryType() {
        assertEquals(ResidentJobs.FARMING, ResidentJobs.workJobFor("farm"));
        assertEquals(ResidentJobs.ROADWORK, ResidentJobs.workJobFor("road"));
        assertEquals(ResidentJobs.LUMBER, ResidentJobs.workJobFor("tree_farm"));
        assertEquals(ResidentJobs.RANCHING, ResidentJobs.workJobFor("ranch"));
        assertEquals(ResidentJobs.FISHING, ResidentJobs.workJobFor("fishery"));
        assertEquals(ResidentJobs.MINER, ResidentJobs.workJobFor("mine"));
        assertEquals(ResidentJobs.FILLER, ResidentJobs.workJobFor("fill"));
        assertEquals(ResidentJobs.CUSTOM, ResidentJobs.workJobFor("custom"));
    }

    /** 没有固定工作内容的类型（娱乐 / 禁行）与未知类型都兜底 FARMING（与改造前一致）。 */
    @Test
    void noFixedJobTypesFallBackToFarming() {
        assertEquals(ResidentJobs.FARMING, ResidentJobs.workJobFor("entertainment"));
        assertEquals(ResidentJobs.FARMING, ResidentJobs.workJobFor("forbidden"));
        assertEquals(ResidentJobs.FARMING, ResidentJobs.workJobFor(""));
        assertEquals(ResidentJobs.FARMING, ResidentJobs.workJobFor("unknown_type"));
    }

    @Test
    void literalRoundTrip() {
        String id = ResidentJobs.literal("推车");
        assertTrue(ResidentJobs.isLiteral(id));
        assertFalse(ResidentJobs.isLiteral("farming"));
        assertFalse(ResidentJobs.isLiteral(null));
        assertEquals("text:推车", id);
    }
}
