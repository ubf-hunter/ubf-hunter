package fr.suivifinances.core

/** Contenu du fichier distant et son identifiant de version (`sha` GitHub). */
data class RemoteFile(val content: String, val sha: String)

/** Accès au fichier de sauvegarde distant. Les implémentations lèvent des [RemoteException]. */
interface RemoteStore {
    /** `null` si le fichier n'existe pas encore. */
    fun read(): RemoteFile?

    /** Écrit [content] ; [sha] est la version lue (ou `null` pour créer). Renvoie le nouveau sha. */
    fun write(content: String, sha: String?): String
}

open class RemoteException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Réseau absent, délai dépassé, serveur en panne ou limite de débit : on réessaiera plus tard. */
class RemoteNetworkException(message: String, cause: Throwable? = null) : RemoteException(message, cause)

/** Jeton refusé, expiré ou sans la permission nécessaire. */
class RemoteAuthException(message: String) : RemoteException(message)

/** Dépôt introuvable (ou inaccessible avec ce jeton). */
class RemoteNotFoundException(message: String) : RemoteException(message)

/** Le fichier a changé depuis la lecture (sha périmé). */
class RemoteConflictException(message: String) : RemoteException(message)

/** Réponse que l'on ne sait pas interpréter. */
class RemoteProtocolException(message: String) : RemoteException(message)
