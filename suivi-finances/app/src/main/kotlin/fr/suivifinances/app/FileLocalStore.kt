package fr.suivifinances.app

import fr.suivifinances.core.LocalStore
import fr.suivifinances.core.StateCodec
import fr.suivifinances.core.StoredState
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Données conservées dans un fichier JSON du stockage privé de l'appli.
 * Écriture atomique (fichier temporaire puis renommage) et copie de la version précédente.
 * Un fichier abîmé n'est jamais supprimé : il est mis de côté.
 */
class FileLocalStore(private val dir: File) : LocalStore {
    private val file = File(dir, "etat.json")
    private val backup = File(dir, "etat.json.bak")
    private val temp = File(dir, "etat.json.tmp")

    @Synchronized
    override fun load(): StoredState? {
        for (candidate in listOf(file, backup)) {
            if (!candidate.exists()) continue
            try {
                return StateCodec.decode(candidate.readText(Charsets.UTF_8))
            } catch (e: Exception) {
                candidate.renameTo(File(dir, "${candidate.name}.corrompu-${System.currentTimeMillis()}"))
            }
        }
        return null
    }

    @Synchronized
    override fun save(state: StoredState) {
        FileOutputStream(temp).use { out ->
            out.write(StateCodec.encode(state).toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (file.exists()) file.copyTo(backup, overwrite = true)
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
