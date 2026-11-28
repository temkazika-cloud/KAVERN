package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPlanRulesTest {
    @Test
    fun taskCountIsBoundedForMobileMemory() {
        assertEquals(6, AgentPipelineContract.MAX_TASKS)
    }

    @Test
    fun effortSpecificTaskLimitIsApplied() {
        val raw = """{"tasks":[
            {"id":"a","type":"reason"},
            {"id":"b","type":"logic"},
            {"id":"c","type":"code"},
            {"id":"d","type":"translate"}
        ]}"""
        assertEquals(2, AgentPlanRules.parse(raw, "Question", false, 2).size)
        assertEquals(4, AgentPlanRules.parse(raw, "Question", false, 4).size)
    }

    @Test
    fun onlyKnownWorkerProfilesAreAccepted() {
        assertTrue(AgentPipelineContract.ALLOWED_TYPES.containsAll(
            setOf("wikipedia", "code", "translate", "logic", "reason")
        ))
        assertEquals(5, AgentPipelineContract.ALLOWED_TYPES.size)
    }

    @Test
    fun onlineSearchAddsResearchWithoutDiscardingSingleTask() {
        val tasks = AgentPlanRules.parse(
            """{"tasks":[{"id":"solve","type":"logic","input":"Solve it"}]}""",
            "Original question",
            true
        )

        assertEquals(2, tasks.size)
        assertEquals("logic", tasks[0].type)
        assertEquals("wikipedia", tasks[1].type)
        assertEquals("Original question", tasks[1].input)
        assertEquals(listOf("solve"), tasks[1].dependsOn)
    }

    @Test
    fun onlineSearchKeepsTaskLimitAndUsesValidPredecessor() {
        val raw = """{"tasks":[
            {"id":"a","type":"reason"},
            {"id":"b","type":"logic","depends_on":["a"]},
            {"id":"c","type":"code","depends_on":["b"]},
            {"id":"d","type":"translate","depends_on":["c"]},
            {"id":"e","type":"reason","depends_on":["d"]},
            {"id":"f","type":"reason","depends_on":["e"]}
        ]}"""
        val tasks = AgentPlanRules.parse(raw, "Question", true)

        assertEquals(AgentPipelineContract.MAX_TASKS, tasks.size)
        assertEquals("wikipedia", tasks.last().type)
        assertEquals(listOf("e"), tasks.last().dependsOn)
        assertTrue(tasks.none { it.id == "f" })
    }

    @Test
    fun offlinePlanNeverCallsWikipediaWorker() {
        val tasks = AgentPlanRules.parse(
            """{"tasks":[{"id":"research","type":"wikipedia","input":"Search"}]}""",
            "Question",
            false
        )

        assertEquals(1, tasks.size)
        assertEquals("reason", tasks.single().type)
    }

    @Test
    fun duplicateIdsAreReplacedAndOnlyEarlierDependenciesRemain() {
        val raw = """{"tasks":[
            {"id":"same","type":"reason"},
            {"id":"same","type":"logic","depends_on":["same","later","missing"]},
            {"id":"later","type":"code","depends_on":["same"]}
        ]}"""
        val tasks = AgentPlanRules.parse(raw, "Question", false)

        assertEquals(3, tasks.size)
        assertEquals(3, tasks.map { it.id }.distinct().size)
        assertEquals(listOf(tasks[0].id), tasks[1].dependsOn)
        assertEquals(listOf(tasks[0].id), tasks[2].dependsOn)
    }

    @Test
    fun deterministicClassifierCorrectsManagerTypeWhenIntentIsClear() {
        val translated = AgentPlanRules.parse(
            """{"tasks":[{"id":"t","type":"reason","input":"Переведи этот текст на английский"}]}""",
            "Question", false
        )
        assertEquals("translate", translated.single().type)

        val code = AgentPlanRules.parse(
            """{"tasks":[{"id":"t","type":"reason","input":"Напиши код на Kotlin"}]}""",
            "Question", false
        )
        assertEquals("code", code.single().type)

        val logic = AgentPlanRules.parse(
            """{"tasks":[{"id":"t","type":"reason","input":"Докажи это утверждение"}]}""",
            "Question", false
        )
        assertEquals("logic", logic.single().type)
    }

    @Test
    fun malformedManagerOutputFallsBackToSafeSingleTask() {
        val tasks = AgentPlanRules.parse("not json", "Question", false)

        assertEquals(1, tasks.size)
        assertEquals("reason", tasks.single().type)
        assertEquals("Question", tasks.single().input)
    }
}
