package fr.suivifinances.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import fr.suivifinances.core.GitHubRemoteStore
import fr.suivifinances.core.SyncEngine
import fr.suivifinances.core.SyncResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val GITHUB_API = "https://api.github.com"

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as FinanceApp
        val config = app.settings.load() ?: return@withContext Result.success() // synchro non configurée
        val remote = try {
            GitHubRemoteStore(GITHUB_API, config.repo, config.path, config.token)
        } catch (e: IllegalArgumentException) {
            app.repository.recordError(e.message ?: "Réglages de synchro invalides")
            return@withContext Result.failure()
        }
        when (val result = SyncEngine(app.repository, remote).sync()) {
            is SyncResult.Success -> Result.success()
            is SyncResult.Failure ->
                if (result.retryable && runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 8
    }
}
