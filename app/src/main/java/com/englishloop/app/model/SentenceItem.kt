package com.englishloop.app.model

import java.util.UUID

/**
 * Represents a single English sentence saved by the user for repeat-listening practice.
 */
data class SentenceItem(
    val id: String = UUID.randomUUID().toString(),
    val englishText: String,
    val meaningText: String = "",
    val practicedCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)
