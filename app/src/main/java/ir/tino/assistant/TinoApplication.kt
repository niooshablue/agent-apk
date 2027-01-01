package ir.tino.assistant

import android.app.Application
import ir.tino.assistant.assistant.AssistantEngine
import ir.tino.assistant.data.HistoryRepository
import ir.tino.assistant.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class TinoApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

class AppContainer(application: Application) {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settingsRepository = SettingsRepository(application)
    val historyRepository = HistoryRepository(application)
    val engine = AssistantEngine(application, settingsRepository, historyRepository, applicationScope)
}
