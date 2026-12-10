package com.example

import android.app.Application
import com.example.actions.AndroidActionExecutor
import com.example.actions.DeviceLookupHelper
import com.example.data.local.GrammarRepository
import com.example.data.local.PreferencesRepository
import com.example.data.local.VoicePilotDatabase
import com.example.engine.PilotController
import com.example.voice.TtsManager
import com.example.voice.VoiceRecognitionCoordinator
import com.example.voice.VoskAsrEngine

class VoicePilotApp : Application() {

    lateinit var database: VoicePilotDatabase
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var grammarRepository: GrammarRepository
        private set
    lateinit var ttsManager: TtsManager
        private set
    lateinit var voskEngine: VoskAsrEngine
        private set
    lateinit var voiceCoordinator: VoiceRecognitionCoordinator
        private set
    lateinit var lookupHelper: DeviceLookupHelper
        private set
    lateinit var actionExecutor: AndroidActionExecutor
        private set
    lateinit var pilotController: PilotController
        private set

    override fun onCreate() {
        super.onCreate()
        database = VoicePilotDatabase.getInstance(this)
        preferencesRepository = PreferencesRepository(this)
        grammarRepository = GrammarRepository(
            context = this,
            aliasDao = database.aliasDao(),
            historyDao = database.commandHistoryDao()
        )
        ttsManager = TtsManager(this)
        voskEngine = VoskAsrEngine(this)
        voiceCoordinator = VoiceRecognitionCoordinator(this, voskEngine)
        lookupHelper = DeviceLookupHelper(this)
        actionExecutor = AndroidActionExecutor(this, lookupHelper)
        pilotController = PilotController(
            context = this,
            grammarRepository = grammarRepository,
            preferencesRepository = preferencesRepository,
            ttsManager = ttsManager,
            voskEngine = voskEngine,
            voiceCoordinator = voiceCoordinator,
            lookupHelper = lookupHelper,
            actionExecutor = actionExecutor
        )
    }

    override fun onTerminate() {
        voiceCoordinator.shutdown()
        voskEngine.release()
        ttsManager.shutdown()
        super.onTerminate()
    }
}
