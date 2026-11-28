package com.pocketbrain.ai

/** Allowlisted dispatcher. Selection and execution share one parsed result. */
internal object ToolRouter {
    enum class Tool { CALCULATOR, UNIT_CONVERTER, JSON_VALIDATOR, CODE_STRUCTURE, TEXT_UTILS, FILE_DOCUMENT, NONE }
    data class ToolResult(val tool: Tool, val output: String)

    fun select(input: String): Tool {
        if (!isBoundedInput(input)) return Tool.NONE
        if (DocumentTools.supports(input)) return Tool.FILE_DOCUMENT
        if (LocalTextTools.supports(input)) return Tool.TEXT_UTILS
        return mapEngine(BrainCore.tryHandle(input)?.engine)
    }

    /** Executes only a registered tool and avoids parsing the same input twice. */
    fun execute(input: String, requestedTool: Tool? = null, documentName: String? = null, documentText: String? = null): ToolResult? {
        if (!isBoundedInput(input)) return null

        if (DocumentTools.supports(input)) {
            if (requestedTool != null && requestedTool != Tool.FILE_DOCUMENT) return null
            val output = DocumentTools.execute(input, documentName, documentText) ?: return null
            return ToolResult(Tool.FILE_DOCUMENT, SecurityKernel.boundModelOutput(output, 7000))
        }

        if (LocalTextTools.supports(input)) {
            if (requestedTool != null && requestedTool != Tool.TEXT_UTILS) return null
            val result = LocalTextTools.execute(input) ?: return null
            return ToolResult(Tool.TEXT_UTILS, SecurityKernel.boundModelOutput(result.output, 2000))
        }

        val initialResult = BrainCore.tryHandle(input)
        val detected = mapEngine(initialResult?.engine)
        val tool = requestedTool ?: detected
        if (tool == Tool.NONE || tool == Tool.TEXT_UTILS) return null
        if (detected != Tool.NONE && detected != tool) return null

        val result = if (initialResult != null) {
            initialResult
        } else {
            val routedInput = when (tool) {
                Tool.JSON_VALIDATOR -> "проверь JSON: $input"
                Tool.CODE_STRUCTURE -> "проверь код: $input"
                else -> return null
            }
            BrainCore.tryHandle(routedInput) ?: return null
        }
        if (mapEngine(result.engine) != tool) return null
        return ToolResult(tool, SecurityKernel.boundModelOutput(result.answer, 2000))
    }

    /** Parses a model proposal into the strict local-tool allowlist. */
    fun parseModelChoice(raw: String): Tool {
        val first = raw.indexOf('{')
        val last = raw.lastIndexOf('}')
        if (first < 0 || last <= first) return Tool.NONE
        return try {
            when (org.json.JSONObject(raw.substring(first, last + 1)).optString("tool").uppercase()) {
                "CALCULATOR" -> Tool.CALCULATOR
                "UNIT_CONVERTER" -> Tool.UNIT_CONVERTER
                "JSON_VALIDATOR" -> Tool.JSON_VALIDATOR
                "CODE_STRUCTURE" -> Tool.CODE_STRUCTURE
                "TEXT_UTILS" -> Tool.TEXT_UTILS
                "FILE_DOCUMENT" -> Tool.FILE_DOCUMENT
                else -> Tool.NONE
            }
        } catch (_: Exception) { Tool.NONE }
    }

    private fun isBoundedInput(input: String): Boolean =
        input.isNotBlank() && input.length <= SecurityKernel.MAX_USER_INPUT_CHARS

    private fun mapEngine(engine: String?): Tool = when (engine) {
        "Math Engine" -> Tool.CALCULATOR
        "Unit Engine" -> Tool.UNIT_CONVERTER
        "Data Engine" -> Tool.JSON_VALIDATOR
        "Code Engine" -> Tool.CODE_STRUCTURE
        else -> Tool.NONE
    }

    fun toolName(tool: Tool): String = when (tool) {
        Tool.CALCULATOR -> "Calculator"
        Tool.UNIT_CONVERTER -> "Unit Converter"
        Tool.JSON_VALIDATOR -> "JSON Validator"
        Tool.CODE_STRUCTURE -> "Code Structure Checker"
        Tool.TEXT_UTILS -> "Text Utilities"
        Tool.FILE_DOCUMENT -> "Document Tools"
        Tool.NONE -> "No tool"
    }
}
