package com.aurel.server.stremio

data class AddonResource(val name: String, val types: List<String>, val idPrefixes: List<String>)

data class AddonCatalog(val type: String, val id: String, val name: String)

data class AddonManifest(
    val id: String,
    val name: String,
    val version: String,
    val types: List<String>,
    val resources: List<AddonResource>,
    val catalogs: List<AddonCatalog>,
) {
    fun supports(resource: String, type: String, id: String): Boolean =
        resources.any { r ->
            r.name == resource &&
                (r.types.isEmpty() && types.contains(type) || type in r.types) &&
                (r.idPrefixes.isEmpty() || r.idPrefixes.any { id.startsWith(it) })
        }
}

data class MetaPreview(val id: String, val type: String, val name: String, val year: String?, val poster: String?)

data class Meta(val id: String, val type: String, val name: String, val description: String?, val releaseInfo: String?)

/**
 * What a stream can be used for. Only DIRECT_HTTP is downloadable for now; TORRENT is kept
 * classified (infoHash/fileIdx) but must not enter the queue until a torrent-capable backend exists.
 */
enum class StreamKind { DIRECT_HTTP, TORRENT, EXTERNAL_ONLY, UNSUPPORTED }

data class StreamCandidate(
    val title: String,
    val kind: StreamKind,
    val url: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val sizeBytes: Long? = null,
    val headers: Map<String, String> = emptyMap(),
) {
    val downloadable: Boolean get() = kind == StreamKind.DIRECT_HTTP
}

sealed class StremioResult<out T> {
    data class Ok<T>(val value: T) : StremioResult<T>()
    data class Failure(val reason: StremioError, val message: String) : StremioResult<Nothing>()
}

enum class StremioError { INVALID_URL, UNREACHABLE, NOT_FOUND, SERVER_ERROR, BAD_RESPONSE, UNSUPPORTED_RESOURCE }
