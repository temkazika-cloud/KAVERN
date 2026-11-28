package com.pocketbrain.ai

/** Centralizes validated DAG state and bounded task-attempt accounting. */
internal class AgentTaskRuntime(nodes: List<AgentPlanIntegrity.TaskNode>) {
    private val graph = nodes.toList()
    private val states = graph.associate { it.id to AgentPlanIntegrity.State.PENDING }.toMutableMap()
    private val attempts = graph.associate { it.id to 0 }.toMutableMap()
    private var taskAttempts = 0
    init { require(AgentPlanIntegrity.validate(graph).valid) { AgentPlanIntegrity.validate(graph).errors.joinToString("; ") } }
    fun state(id:String)=states[id]
    fun attemptCount(id:String)=attempts[id] ?: 0
    fun attemptsUsed()=taskAttempts
    fun attemptsRemaining()=(AgentExecutionRules.MAX_TOTAL_TASK_ATTEMPTS-taskAttempts).coerceAtLeast(0)
    fun refresh():List<String> {
        val done=states.filterValues { it==AgentPlanIntegrity.State.SUCCEEDED }.keys
        val failed=states.filterValues { it==AgentPlanIntegrity.State.FAILED || it==AgentPlanIntegrity.State.BLOCKED || it==AgentPlanIntegrity.State.CANCELLED }.keys
        graph.forEach { n -> if(states[n.id]==AgentPlanIntegrity.State.PENDING) {
            if(n.dependencies.any { it in failed }) states[n.id]=AgentPlanIntegrity.State.BLOCKED
            else if(n.dependencies.all { it in done }) states[n.id]=AgentPlanIntegrity.State.READY
        }}
        return states.filterValues { it==AgentPlanIntegrity.State.READY }.keys.toList()
    }
    fun start(id:String):Boolean {
        if(attemptsRemaining()<=0 || states[id]!=AgentPlanIntegrity.State.READY || (attempts[id] ?: 0)>=AgentExecutionRules.MAX_ATTEMPTS_PER_TASK) return false
        if(!AgentPlanIntegrity.transition(AgentPlanIntegrity.State.READY,AgentPlanIntegrity.State.RUNNING)) return false
        attempts[id]=(attempts[id] ?: 0)+1; taskAttempts++; states[id]=AgentPlanIntegrity.State.RUNNING; return true
    }
    fun finish(id:String,success:Boolean):Boolean {
        val current=states[id] ?: return false
        val target=if(success) AgentPlanIntegrity.State.SUCCEEDED else AgentPlanIntegrity.State.FAILED
        if(!AgentPlanIntegrity.transition(current,target)) return false
        states[id]=target; refresh(); return true
    }
    fun retry(id:String,alternativeAvailable:Boolean,failureMessage:String):AgentExecutionRules.Retry {
        if(states[id]!=AgentPlanIntegrity.State.FAILED || attemptsRemaining()<=0) return AgentExecutionRules.Retry.STOP
        val decision=AgentExecutionRules.decision(AgentExecutionRules.classifyFailure(failureMessage),attempts[id] ?: 0,alternativeAvailable)
        if(decision.retry==AgentExecutionRules.Retry.RETRY && (attempts[id] ?: 0)<AgentExecutionRules.MAX_ATTEMPTS_PER_TASK) {
            states[id]=AgentPlanIntegrity.State.READY
            reopenBlockedDependents(id)
            refresh()
        }
        return decision.retry
    }
    private fun reopenBlockedDependents(id:String) {
        val reopened=mutableSetOf(id)
        var changed=true
        while(changed) {
            changed=false
            graph.forEach { node ->
                if(states[node.id]==AgentPlanIntegrity.State.BLOCKED && node.dependencies.any { it in reopened }) {
                    states[node.id]=AgentPlanIntegrity.State.PENDING
                    reopened.add(node.id)
                    changed=true
                }
            }
        }
    }
    fun cancel(id:String):Boolean {
        val current=states[id] ?: return false
        if(!AgentPlanIntegrity.transition(current,AgentPlanIntegrity.State.CANCELLED)) return false
        states[id]=AgentPlanIntegrity.State.CANCELLED; refresh(); return true
    }
    fun snapshot()=states.toMap()
}
