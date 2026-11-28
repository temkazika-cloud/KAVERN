package com.pocketbrain.ai

import org.junit.Assert.*
import org.junit.Test

class AgentPlanIntegrityTest {
    private fun node(id:String,vararg deps:String)=AgentPlanIntegrity.TaskNode(id,deps.toList())

    @Test fun rejectsCycleAndUnknownDependencies() {
        assertFalse(AgentPlanIntegrity.validate(listOf(node("a","b"),node("b","a"))).valid)
        assertFalse(AgentPlanIntegrity.validate(listOf(node("a","missing"))).valid)
    }

    @Test fun rejectsDuplicatesAndSelfDependency() {
        assertFalse(AgentPlanIntegrity.validate(listOf(node("a"),node("a"))).valid)
        assertFalse(AgentPlanIntegrity.validate(listOf(node("a","a"))).valid)
    }

    @Test fun onlyDependenciesSucceededBecomeReady() {
        val nodes=listOf(node("a"),node("b","a"),node("c","b"))
        assertEquals(listOf("a"),AgentPlanIntegrity.readyNodes(nodes,mapOf("a" to AgentPlanIntegrity.State.PENDING)))
        assertEquals(listOf("b"),AgentPlanIntegrity.readyNodes(nodes,mapOf("a" to AgentPlanIntegrity.State.SUCCEEDED,"b" to AgentPlanIntegrity.State.PENDING)))
    }

    @Test fun transitionMachineBlocksIllegalTransitions() {
        assertTrue(AgentPlanIntegrity.transition(AgentPlanIntegrity.State.PENDING,AgentPlanIntegrity.State.READY))
        assertTrue(AgentPlanIntegrity.transition(AgentPlanIntegrity.State.RUNNING,AgentPlanIntegrity.State.FAILED))
        assertFalse(AgentPlanIntegrity.transition(AgentPlanIntegrity.State.SUCCEEDED,AgentPlanIntegrity.State.RUNNING))
        assertFalse(AgentPlanIntegrity.transition(AgentPlanIntegrity.State.PENDING,AgentPlanIntegrity.State.SUCCEEDED))
    }

    @Test fun acceptsValidGraph() {
        assertTrue(AgentPlanIntegrity.validate(listOf(node("a"),node("b","a"),node("c","a"))).valid)
    }
}
