package com.pocketbrain.ai

import org.json.JSONArray
import org.json.JSONObject

internal object AgentPlanRules {
    fun parse(
        raw: String,
        question: String,
        onlineSearch: Boolean,
        maxTasks: Int = AgentPipelineContract.MAX_TASKS
    ): List<AgentTask> {
        val taskLimit = maxTasks.coerceIn(1, AgentPipelineContract.MAX_TASKS)
        val first = raw.indexOf('{')
        val last = raw.lastIndexOf('}')
        val jsonText = if (first >= 0 && last > first) raw.substring(first, last + 1) else ""
        val source = runCatching { JSONObject(jsonText).optJSONArray("tasks") ?: JSONArray() }
            .getOrDefault(JSONArray())

        val tasks = mutableListOf<AgentTask>()
        val usedIds = mutableSetOf<String>()

        for (index in 0 until minOf(source.length(), taskLimit)) {
            val item = source.optJSONObject(index) ?: continue
            val proposedId = item.optString("id", "").trim().take(40)
            val id = if (proposedId.matches(Regex("[A-Za-z0-9_-]{1,40}")) && proposedId !in usedIds) {
                proposedId
            } else {
                var fallback = "task_${index + 1}"
                var suffix = 1
                while (fallback in usedIds) {
                    fallback = "task_${index + 1}_${suffix++}"
                }
                fallback
            }
            usedIds.add(id)

            val proposedType = item.optString("type", "reason").lowercase()
            val input = AgentIntelligenceRules.normalizeTaskText(item.optString("input", question), question, 1800)
            val fallbackType = proposedType
                .takeIf { it in AgentPipelineContract.ALLOWED_TYPES }
                ?.let { if (it == "wikipedia" && !onlineSearch) "reason" else it }
                ?: "reason"
            val type = AgentIntelligenceRules.classifyTaskType(input, fallbackType, onlineSearch)

            val dependencies = item.optJSONArray("depends_on")
            val validDependencies = if (dependencies == null) {
                emptyList()
            } else {
                (0 until dependencies.length())
                    .map { dependencies.optString(it).trim() }
                    .filter { it.isNotBlank() && it != id && tasks.any { task -> task.id == it } }
                    .distinct()
                    .take(AgentPipelineContract.MAX_TASKS)
            }
            tasks.add(AgentTask(id, type, input, validDependencies))
        }

        if (tasks.isEmpty()) {
            tasks.add(AgentTask("task_1", "reason", question.take(1800), emptyList()))
        }

        if (onlineSearch && taskLimit > 1 && tasks.none { it.type == "wikipedia" }) {
            val predecessor = if (tasks.size < taskLimit) {
                tasks.lastOrNull()
            } else {
                tasks.getOrNull(tasks.lastIndex - 1)
            }
            val researchTask = AgentTask(
                id = uniqueId("web_research", usedIds),
                type = "wikipedia",
                input = question.take(1800),
                dependsOn = predecessor?.let { listOf(it.id) } ?: emptyList()
            )
            if (tasks.size < taskLimit) {
                tasks.add(researchTask)
            } else {
                tasks[tasks.lastIndex] = researchTask
            }
        }

        return AgentIntelligenceRules.sanitizeDependencies(AgentIntelligenceRules.normalizeTaskIds(tasks))
    }

    private fun uniqueId(base: String, usedIds: Set<String>): String {
        if (base !in usedIds) return base
        var suffix = 1
        while ("${base}_$suffix" in usedIds) suffix++
        return "${base}_$suffix"
    }
}
