package fr.suivifinances.core

import java.time.Instant

enum class ErrorKind { NETWORK, AUTH, NOT_FOUND, INVALID_REMOTE, CONFLICT, OTHER }

sealed interface SyncResult {
    /** [pushed] : le fichier distant a été réécrit. */
    data class Success(val pushed: Boolean) : SyncResult
    data class Failure(val kind: ErrorKind, val message: String) : SyncResult {
        /** Panne passagère : une nouvelle tentative a des chances de réussir toute seule. */
        val retryable: Boolean get() = kind == ErrorKind.NETWORK || kind == ErrorKind.CONFLICT
    }
}

/**
 * Lit le fichier distant, fusionne avec les données locales, puis réécrit le fichier si nécessaire.
 * Un fichier distant illisible ou d'une version inconnue n'est jamais modifié.
 */
class SyncEngine(
    private val repo: FinanceRepository,
    private val remote: RemoteStore,
    private val maxAttempts: Int = 3,
    private val clock: () -> Instant = { Instant.now() },
) {
    fun sync(): SyncResult = synchronized(GLOBAL_LOCK) {
        try {
            repeat(maxAttempts) {
                val file = remote.read()
                val remoteDoc = file?.let { DocumentCodec.decode(it.content) }
                val merged = repo.mergeRemote(remoteDoc ?: Document())
                val needsPush = remoteDoc == null || merged != remoteDoc
                try {
                    if (needsPush) remote.write(DocumentCodec.encode(merged), file?.sha)
                } catch (e: RemoteConflictException) {
                    return@repeat // quelqu'un a écrit entre-temps : on relit et on refusionne
                }
                repo.markSynced(merged, clock())
                return SyncResult.Success(needsPush)
            }
            SyncResult.Failure(ErrorKind.CONFLICT, "Le fichier change trop souvent, nouvel essai plus tard")
        } catch (e: RemoteNetworkException) {
            SyncResult.Failure(ErrorKind.NETWORK, e.message ?: "Réseau indisponible")
        } catch (e: RemoteAuthException) {
            fail(ErrorKind.AUTH, e.message ?: "Accès refusé")
        } catch (e: RemoteNotFoundException) {
            fail(ErrorKind.NOT_FOUND, e.message ?: "Dépôt introuvable")
        } catch (e: UnsupportedVersionException) {
            fail(ErrorKind.INVALID_REMOTE, "${e.message}. Le fichier distant n'a pas été modifié : mets l'application à jour.")
        } catch (e: InvalidDocumentException) {
            fail(ErrorKind.INVALID_REMOTE, "Le fichier distant est invalide (${e.message}). Il n'a pas été modifié.")
        } catch (e: Exception) {
            fail(ErrorKind.OTHER, "Erreur inattendue : ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun fail(kind: ErrorKind, message: String): SyncResult.Failure {
        repo.recordError(message)
        return SyncResult.Failure(kind, message)
    }

    private companion object {
        /** Une seule synchro à la fois dans le processus. */
        val GLOBAL_LOCK = Any()
    }
}
