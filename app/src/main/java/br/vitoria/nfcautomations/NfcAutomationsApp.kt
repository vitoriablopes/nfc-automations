package br.vitoria.nfcautomations

import android.app.Application
import br.vitoria.nfcautomations.integration.android.Channels

class NfcAutomationsApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        registerActivityLifecycleCallbacks(container.tracker)
        Channels.create(this)
        container.start()
    }
}

val android.content.Context.appContainer: AppContainer
    get() = (applicationContext as NfcAutomationsApp).container
