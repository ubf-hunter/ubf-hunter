package fr.suivifinances.app

import android.app.Application
import fr.suivifinances.core.FinanceRepository

class FinanceApp : Application() {
    lateinit var settings: SecureSettings
        private set
    lateinit var repository: FinanceRepository
        private set
    lateinit var scheduler: SyncScheduler
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SecureSettings(this)
        repository = FinanceRepository(FileLocalStore(filesDir))
        scheduler = SyncScheduler(this)
        scheduler.ensurePeriodic()
    }
}
