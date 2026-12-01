package fr.suivifinances.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.suivifinances.core.Category
import fr.suivifinances.core.DocumentCodec
import fr.suivifinances.core.GitHubRemoteStore
import fr.suivifinances.core.MonthSummary
import fr.suivifinances.core.OpType
import fr.suivifinances.core.Operation
import fr.suivifinances.core.RemoteException
import fr.suivifinances.core.StoredState
import fr.suivifinances.core.SyncStatus
import fr.suivifinances.core.summarize
import fr.suivifinances.core.syncStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

data class UiState(
    val month: YearMonth,
    val summary: MonthSummary,
    /** Catégories actives, triées par nom. */
    val categories: List<Category>,
    /** Toutes les catégories, y compris supprimées (pour afficher d'anciennes opérations). */
    val allCategories: List<Category>,
    val status: SyncStatus,
    val syncConfigured: Boolean,
    val lastSyncAt: Instant?,
    val lastError: String?,
)

data class SettingsSnapshot(val repo: String, val path: String, val hasToken: Boolean)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as FinanceApp
    private val repo = app.repository

    private val repoState = MutableStateFlow(repo.state())
    private val month = MutableStateFlow(YearMonth.now())
    private val configured = MutableStateFlow(app.settings.isConfigured())
    private val listener: () -> Unit = { repoState.value = repo.state() }

    /** Dernière opération supprimée, pour proposer « Annuler ». */
    val deletedOperation = MutableStateFlow<Operation?>(null)

    val ui: StateFlow<UiState> = combine(repoState, month, configured) { state, m, isConfigured ->
        build(state, m, isConfigured)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, build(repo.state(), month.value, configured.value))

    init {
        repo.addListener(listener)
        listener()
    }

    override fun onCleared() {
        repo.removeListener(listener)
    }

    private fun build(state: StoredState, m: YearMonth, isConfigured: Boolean) = UiState(
        month = m,
        summary = summarize(state.document, m),
        categories = state.document.categories.filter { !it.deleted }.sortedBy { it.name.lowercase() },
        allCategories = state.document.categories,
        status = state.syncStatus(),
        syncConfigured = isConfigured,
        lastSyncAt = state.lastSyncAt,
        lastError = state.lastError,
    )

    // --- Mois ---------------------------------------------------------------------------------

    fun previousMonth() { month.value = month.value.minusMonths(1) }
    fun nextMonth() { month.value = month.value.plusMonths(1) }

    // --- Opérations ---------------------------------------------------------------------------

    fun findOperation(id: String?): Operation? =
        id?.let { wanted -> repo.state().document.operations.firstOrNull { it.id == wanted && !it.deleted } }

    fun saveOperation(
        existing: Operation?, type: OpType, cents: Long, date: LocalDate,
        label: String, categoryId: String?, note: String,
    ) {
        val categoryName = ui.value.allCategories.firstOrNull { it.id == categoryId }?.name
        val finalLabel = label.ifBlank { categoryName ?: if (type == OpType.INCOME) "Revenu" else "Dépense" }
        if (existing == null) {
            repo.addOperation(type, cents, date, finalLabel, categoryId, note)
        } else {
            repo.updateOperation(
                existing.copy(type = type, amountCents = cents, date = date, label = finalLabel, categoryId = categoryId, note = note),
            )
        }
        month.value = YearMonth.from(date) // on affiche le mois de l'opération pour la retrouver tout de suite
        requestSync()
    }

    fun deleteOperation(op: Operation) {
        repo.deleteOperation(op.id)
        deletedOperation.value = op
        requestSync()
    }

    fun undoDelete() {
        deletedOperation.value?.let {
            repo.updateOperation(it)
            requestSync()
        }
        deletedOperation.value = null
    }

    fun clearDeleted() { deletedOperation.value = null }

    // --- Catégories ---------------------------------------------------------------------------

    fun addCategory(name: String) { repo.addCategory(name); requestSync() }
    fun renameCategory(id: String, name: String) { repo.renameCategory(id, name); requestSync() }
    fun deleteCategory(id: String) { repo.deleteCategory(id); requestSync() }

    // --- Synchro et réglages ------------------------------------------------------------------

    fun requestSync() {
        if (app.settings.isConfigured()) app.scheduler.requestSync()
    }

    fun onAppOpened() {
        if (app.settings.isConfigured()) app.scheduler.requestSync(delaySeconds = 0)
    }

    fun syncNow() = onAppOpened()

    fun settingsSnapshot() = SettingsSnapshot(app.settings.repo(), app.settings.path(), app.settings.hasToken())

    /** Renvoie un message d'erreur de validation, ou `null` si les réglages sont enregistrés. */
    fun saveSettings(repoName: String, path: String, token: String): String? {
        if (!Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(repoName.trim())) return "Le dépôt doit être de la forme proprietaire/nom"
        if (path.isBlank()) return "Le nom du fichier est vide"
        if (token.isBlank() && !app.settings.hasToken()) return "Saisis un jeton d'accès"
        app.settings.save(repoName, path, token)
        configured.value = app.settings.isConfigured()
        repo.recordError(null)
        requestSync()
        return null
    }

    suspend fun testConnection(repoName: String, path: String, tokenInput: String): String = withContext(Dispatchers.IO) {
        val token = tokenInput.trim().ifBlank { app.settings.token() }
            ?: return@withContext "Saisis d'abord un jeton d'accès."
        try {
            val file = GitHubRemoteStore(GITHUB_API, repoName.trim(), path.trim(), token).read()
            when {
                file == null -> "Connexion réussie. Le fichier n'existe pas encore : il sera créé à la première synchro."
                else -> try {
                    DocumentCodec.decode(file.content)
                    "Connexion réussie : fichier trouvé et valide."
                } catch (e: Exception) {
                    "Connexion réussie, mais le fichier existant n'est pas valide : ${e.message}"
                }
            }
        } catch (e: RemoteException) {
            e.message ?: "Échec de la connexion."
        } catch (e: IllegalArgumentException) {
            e.message ?: "Réglages invalides."
        }
    }
}
