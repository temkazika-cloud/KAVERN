package com.pocketbrain.ai
import org.junit.Assert.*
import org.junit.Test
class AgentTaskRuntimeTest {
 private fun node(id:String,vararg deps:String)=AgentPlanIntegrity.TaskNode(id,deps.toList())
 @Test fun dependenciesAndBlocking() {
  val r=AgentTaskRuntime(listOf(node("a"),node("b","a"),node("c","b"))); assertEquals(listOf("a"),r.refresh())
  assertTrue(r.start("a")); assertTrue(r.finish("a",true)); assertEquals(AgentPlanIntegrity.State.READY,r.state("b"))
  assertTrue(r.start("b")); assertTrue(r.finish("b",false)); assertEquals(AgentPlanIntegrity.State.BLOCKED,r.state("c"))
 }
 @Test fun retryBound() {
  val r=AgentTaskRuntime(listOf(node("task"))); r.refresh(); assertTrue(r.start("task")); assertTrue(r.finish("task",false))
  assertEquals(AgentExecutionRules.Retry.RETRY,r.retry("task",false,"timeout")); assertTrue(r.start("task")); assertTrue(r.finish("task",false))
  assertEquals(AgentExecutionRules.Retry.STOP,r.retry("task",false,"timeout")); assertEquals(2,r.attemptCount("task"))
 }
 @Test fun globalBudget() {
  val r=AgentTaskRuntime((1..9).map{node("t$it")}); r.refresh()
  repeat(8){i->val id="t${i+1}";assertTrue(r.start(id));assertTrue(r.finish(id,true))}
  assertEquals(0,r.attemptsRemaining());assertFalse(r.start("t9"));assertEquals(8,r.attemptsUsed())
 }
 @Test fun invalidGraphRejected() {
  try { AgentTaskRuntime(listOf(node("x","missing")));fail("expected rejection") } catch(_:IllegalArgumentException){}
 }
}
