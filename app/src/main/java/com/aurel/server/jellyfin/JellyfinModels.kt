package com.aurel.server.jellyfin

/** Public information a Jellyfin server returns without authentication. */
data class JellyfinServerInfo(
    val id: String,
    val name: String,
    val version: String,
)

/** A library (virtual folder) as Jellyfin reports it. */
data class JellyfinLibrary(
    val id: String,
    val name: String,
    /** movies, tvshows, music, ... or null for mixed libraries. */
    val type: String?,
    val locations: List<String>,
)

sealed class JellyfinResult<out T> {
    data class Ok<T>(val value: T) : JellyfinResult<T>()
    data class Failure(val reason: JellyfinError, val message: String) : JellyfinResult<Nothing>()
}

enum class JellyfinError { INVALID_URL, UNREACHABLE, UNAUTHORIZED, NOT_FOUND, SERVER_ERROR, BAD_RESPONSE }
