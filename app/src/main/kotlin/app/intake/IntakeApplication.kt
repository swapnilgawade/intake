package app.intake

import android.app.Application
import app.intake.data.ApiKeyStore
import app.intake.data.IntakeDatabase
import app.intake.data.IntakeRepository
import app.intake.data.SeedLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Hand-wired dependencies; small enough not to need a DI framework yet. */
class IntakeApplication : Application() {
    lateinit var repository: IntakeRepository
        private set
    lateinit var apiKeys: ApiKeyStore
        private set

    private val _seeded = MutableStateFlow(false)
    /** False until the food catalogue and routine are in the database. */
    val seeded: StateFlow<Boolean> = _seeded

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        val db = IntakeDatabase.build(this)
        repository = IntakeRepository(db)
        apiKeys = ApiKeyStore(this)
        appScope.launch {
            SeedLoader(this@IntakeApplication, db).seedIfNeeded()
            _seeded.value = true
        }
    }
}
