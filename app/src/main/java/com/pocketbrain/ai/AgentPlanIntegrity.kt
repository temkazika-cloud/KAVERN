package com.pocketbrain.ai

/** Validates agent DAGs and provides a small, explicit task-state machine. */
internal object AgentPlanIntegrity {
    enum class State { PENDING, READY, RUNNING, SUCCEEDED, FAILED, BLOCKED, CANCELLED }

    data class TaskNode(val id: String, val dependencies: List<String>)
    data class Validation(val valid: Boolean, val errors: List<String>, val normalized: List<TaskNode>)

    fun validate(nodes: List<TaskNode>): Validation {
        val errors = mutableListOf<String>()
        if (nodes.isEmpty()) errors.add("Plan is empty.")
        if (nodes.size > AgentPipelineContract.MAX_TASKS) errors.add("Plan exceeds task limit.")
        val ids = nodes.map { it.id }
        if (ids.any { !it.matches(Regex("[A-Za-z0-9_-]{1,40}")) }) errors.add("Invalid task identifier.")
        if (ids.distinct().size != ids.size) errors.add("Duplicate task identifiers.")
        val idSet = ids.toSet()
        nodes.forEach { node ->
            if (node.dependencies.distinct().size != node.dependencies.size) errors.add("Duplicate dependencies: ${node.id}")
            if (node.id in node.dependencies) errors.add("Self dependency: ${node.id}")
            node.dependencies.filter { it !in idSet }.forEach { errors.add("Unknown dependency: ${node.id} -> $it") }
        }
        if (errors.isEmpty() && hasCycle(nodes)) errors.add("Dependency cycle detected.")
        return Validation(errors.isEmpty(), errors.distinct(), nodes)
    }

    fun readyNodes(nodes: List<TaskNode>, states: Map<String, State>): List<String> {
        val validIds = nodes.map { it.id }.toSet()
        return nodes.filter { node ->
            states[node.id] == State.PENDING &&
                node.dependencies.all { it in validIds && states[it] == State.SUCCEEDED }
        }.map { it.id }
    }

    fun transition(current: State, next: State): Boolean {
        val allowed = when (current) {
            State.PENDING -> setOf(State.READY, State.BLOCKED, State.CANCELLED)
            State.READY -> setOf(State.RUNNING, State.CANCELLED, State.BLOCKED)
            State.RUNNING -> setOf(State.SUCCEEDED, State.FAILED, State.CANCELLED)
            State.FAILED -> setOf(State.READY, State.CANCELLED)
            State.BLOCKED -> setOf(State.CANCELLED)
            State.SUCCEEDED, State.CANCELLED -> emptySet()
        }
        return next in allowed
    }

    private fun hasCycle(nodes: List<TaskNode>): Boolean {
        val map = nodes.associate { it.id to it.dependencies }
        val visited = mutableSetOf<String>()
        val active = mutableSetOf<String>()
        fun dfs(id: String): Boolean {
            if (id in active) return true
            if (id in visited) return false
            active.add(id)
            for (dep in map[id].orEmpty()) if (dfs(dep)) return true
            active.remove(id)
            visited.add(id)
            return false
        }
        return nodes.any { dfs(it.id) }
    }
}
