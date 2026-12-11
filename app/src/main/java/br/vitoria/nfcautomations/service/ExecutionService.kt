package br.vitoria.nfcautomations.service

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import br.vitoria.nfcautomations.R
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.integration.android.Channels
import br.vitoria.nfcautomations.integration.android.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Serviço em primeiro plano enquanto houver automações em execução: evita que o
 * Android encerre o processo no meio de uma automação (esperas, temporizadores, HTTP).
 * A notificação tem o botão "Parar tudo".
 */
class ExecutionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALL) {
            appContainer.engine.cancelAll()
        }
        startAsForeground("Preparando automação…")
        if (watcher == null) {
            watcher = scope.launch {
                appContainer.engine.running.collect { list ->
                    if (list.isEmpty()) {
                        delay(1500)
                        if (appContainer.engine.running.value.isEmpty()) {
                            ServiceCompat.stopForeground(this@ExecutionService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    } else {
                        startAsForeground(
                            if (list.size == 1) "Executando: ${list[0].automationName}"
                            else "Executando ${list.size} automações",
                        )
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground(text: String) {
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ExecutionService::class.java).setAction(ACTION_STOP_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(this, Channels.RUNNING)
            .setSmallIcon(R.drawable.ic_stat_auto)
            .setContentTitle("NFC Automations")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(Notifier.openAppIntent(this, "history"))
            .addAction(0, "Parar tudo", stop)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, n, type)
        } catch (_: Exception) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 4242
        const val ACTION_STOP_ALL = "br.vitoria.nfcautomations.STOP_ALL"
    }
}
