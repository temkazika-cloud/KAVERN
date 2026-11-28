package com.pocketbrain.ai

data class MemoryCandidateRecord(
    val id: Long,
    val fact: String,
    val category: String,
    val sourceQuestion: String,
    val confidence: Double,
    val createdAt: Long
)
