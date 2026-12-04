package com.aurel.server.media

import java.util.UUID

enum class MediaType(val wireValue: String) {
    MOVIE("movie"),
    SERIES("series");

    companion object {
        fun fromWireValue(value: String): MediaType? =
            entries.firstOrNull { it.wireValue == value.lowercase() }
    }
}

enum class MediaRequestStatus(val wireValue: String) {
    REQUESTED("requested")
}

data class MediaRequest(
    val id: String,
    val title: String,
    val type: MediaType,
    val status: MediaRequestStatus,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
) {
    companion object {
        const val MAX_TITLE_LENGTH = 200

        fun create(title: String, type: MediaType, nowEpochMs: Long = System.currentTimeMillis()): MediaRequest {
            val normalizedTitle = title.trim()
            require(normalizedTitle.isNotEmpty()) { "title must not be blank" }
            require(normalizedTitle.length <= MAX_TITLE_LENGTH) { "title must be at most $MAX_TITLE_LENGTH characters" }
            return MediaRequest(
                id = UUID.randomUUID().toString(),
                title = normalizedTitle,
                type = type,
                status = MediaRequestStatus.REQUESTED,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            )
        }
    }
}
