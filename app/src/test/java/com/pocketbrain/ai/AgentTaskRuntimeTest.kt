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
  val r=AgentTaskRuntime((1..6).map{node("t$it")}); r.refresh()
  repeat(4){i->
   val id="t${i+1}"
   assertTrue(r.start(id)); assertTrue(r.finish(id,false))
   assertEquals(AgentExecutionRules.Retry.RETRY,r.retry(id,false,"timeout"))
   assertTrue(r.start(id)); assertTrue(r.finish(id,true))
  }
  assertEquals(0,r.attemptsRemaining())
  assertFalse(r.start("t5"))
  assertEquals(8,r.attemptsUsed())
 }
 @Test fun retryReopensBlockedDependents() {
  val r=AgentTaskRuntime(listOf(node("a"),node("b","a")))
  r.refresh(); assertTrue(r.start("a")); assertTrue(r.finish("a",false))
  assertEquals(AgentPlanIntegrity.State.BLOCKED,r.state("b"))
  assertEquals(AgentExecutionRules.Retry.RETRY,r.retry("a",false,"timeout"))
  assertEquals(AgentPlanIntegrity.State.READY,r.state("a"))
  assertEquals(AgentPlanIntegrity.State.PENDING,r.state("b"))
  assertTrue(r.start("a")); assertTrue(r.finish("a",true))
  assertEquals(AgentPlanIntegrity.State.READY,r.state("b"))
 }
 @Test fun cancellationDuringRetryBackoffLeavesTaskCancelled() {
  val r=AgentTaskRuntime(listOf(node("task"))); r.refresh()
  assertTrue(r.start("task")); assertTrue(r.finish("task",false))
  assertEquals(AgentExecutionRules.Retry.RETRY,r.retry("task",false,"timeout"))
  assertTrue(r.cancel("task"))
  assertEquals(AgentPlanIntegrity.State.CANCELLED,r.state("task"))
 }
 @Test fun invalidGraphRejected() {
  try { AgentTaskRuntime(listOf(node("x","missing")));fail("expected rejection") } catch(_:IllegalArgumentException){}
 }
}
