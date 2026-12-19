package com.shroudlabs.shroud.engine.git

import com.shroudlabs.shroud.core.domain.RemoteFailure
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.eclipse.jgit.errors.NoRemoteRepositoryException
import org.eclipse.jgit.errors.TransportException

/** Maps a JGit transport error to an expected remote outcome, or null when it is a real failure. */
internal fun Throwable.remoteFailure(): RemoteFailure? {
    val chain = generateSequence(this) { it.cause }.toList()
    if (chain.any { it is UnknownHostException || it is ConnectException || it is NoRouteToHostException || it is SocketTimeoutException }) {
        return RemoteFailure.Offline
    }
    if (chain.any { it is NoRemoteRepositoryException }) return RemoteFailure.NotFound
    if (chain.none { it is TransportException || it is org.eclipse.jgit.api.errors.TransportException }) return null
    val text = chain.mapNotNull { it.message }.joinToString(" ").lowercase()
    return when {
        AUTH_HINTS.any { it in text } -> RemoteFailure.Unauthorized
        "not found" in text -> RemoteFailure.NotFound
        else -> null
    }
}

// GitHub answers 401 for a missing repo without credentials and 403 when a token lacks Contents: write.
private val AUTH_HINTS = listOf("not authorized", "authentication is required", "not permitted", "403", "401")
