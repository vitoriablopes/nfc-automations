package br.vitoria.nfcautomations.integration.android

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import br.vitoria.nfcautomations.MainActivity
import br.vitoria.nfcautomations.R
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger

/** Sabe qual Activity do app está visível (necessário para abrir outros apps sem bloqueio). */
class ForegroundTracker : Application.ActivityLifecycleCallbacks {
    private var resumed: WeakReference<Activity>? = null
    @Volatile var startedCount = 0
        private set

    val currentActivity: Activity? get() = resumed?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
    val isAppVisible: Boolean get() = startedCount > 0

    override fun onActivityResumed(activity: Activity) { resumed = WeakReference(activity) }
    override fun onActivityPaused(activity: Activity) { if (resumed?.get() === activity) resumed = null }
    override fun onActivityStarted(activity: Activity) { startedCount++ }
    override fun onActivityStopped(activity: Activity) { startedCount = (startedCount - 1).coerceAtLeast(0) }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}

object Channels {
    const val RUNNING = "execucao"
    const val ALERTS = "alertas"
    const val TIMERS = "temporizadores"
    const val TIMER_DONE = "temporizador_concluido"
    const val INTERACTION = "interacao"
    const val FAILURES = "falhas"
    const val USER = "automacoes"

    fun create(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val list = listOf(
            NotificationChannel(RUNNING, "Automações em execução", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(ALERTS, "Avisos do app", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(TIMERS, "Cronômetros e temporizadores ativos", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(TIMER_DONE, "Temporizador concluído", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(INTERACTION, "Confirmações e perguntas", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(FAILURES, "Falhas de execução", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(USER, "Notificações das automações", NotificationManager.IMPORTANCE_DEFAULT),
        )
        list.forEach { nm.createNotificationChannel(it) }
    }
}

object Notifier {
    private val ids = AtomicInteger(5000)
    fun nextId() = ids.incrementAndGet()

    fun canPost(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    @android.annotation.SuppressLint("MissingPermission")
    fun post(context: Context, id: Int, builder: NotificationCompat.Builder): Boolean {
        if (!canPost(context)) return false
        return try { NotificationManagerCompat.from(context).notify(id, builder.build()); true } catch (_: SecurityException) { false }
    }

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

    fun openAppIntent(context: Context, route: String? = null): PendingIntent {
        val i = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        route?.let { i.putExtra(MainActivity.EXTRA_ROUTE, it) }
        return PendingIntent.getActivity(context, route?.hashCode() ?: 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun failure(context: Context, title: String, text: String, executionId: String) {
        val b = NotificationCompat.Builder(context, Channels.FAILURES)
            .setSmallIcon(R.drawable.ic_stat_auto)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, "history/$executionId"))
        post(context, executionId.hashCode(), b)
    }
}

/**
 * Abre Activities de outros apps respeitando as restrições de abertura em segundo plano:
 * - se uma tela do app está visível, abre diretamente a partir dela;
 * - se o app tem a permissão "sobrepor a outros apps", o Android permite abrir em segundo plano;
 * - caso contrário, publica uma notificação "Toque para abrir" (o usuário conclui a ação).
 */
class ActivityLauncher(private val context: Context, private val tracker: ForegroundTracker) {

    sealed class LaunchResult {
        data class Started(val via: String) : LaunchResult()
        data class NotificationPosted(val reason: String) : LaunchResult()
        data class Failed(val reason: String) : LaunchResult()
    }

    fun canLaunchNow(): Boolean = tracker.currentActivity != null || Settings.canDrawOverlays(context)

    fun launch(intent: Intent, title: String): LaunchResult {
        val activity = tracker.currentActivity
        return try {
            when {
                activity != null -> {
                    activity.startActivity(intent)
                    LaunchResult.Started("a partir da tela do app")
                }
                Settings.canDrawOverlays(context) -> {
                    context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    LaunchResult.Started("em segundo plano (permissão de sobreposição)")
                }
                else -> postTapToOpen(intent, title)
            }
        } catch (e: ActivityNotFoundException) {
            LaunchResult.Failed("Nenhum app disponível para abrir este conteúdo")
        } catch (e: SecurityException) {
            LaunchResult.Failed("O Android bloqueou a abertura: ${e.message ?: "permissão negada"}")
        }
    }

    private fun postTapToOpen(intent: Intent, title: String): LaunchResult {
        val id = Notifier.nextId()
        val pi = PendingIntent.getActivity(
            context, id, Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(context, Channels.INTERACTION)
            .setSmallIcon(R.drawable.ic_stat_auto)
            .setContentTitle("Toque para abrir")
            .setContentText(title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
        return if (Notifier.post(context, id, b)) {
            LaunchResult.NotificationPosted("O Android não permite abrir apps em segundo plano; notificação \"Toque para abrir\" publicada")
        } else LaunchResult.Failed("O Android não permite abrir apps em segundo plano e as notificações estão desativadas")
    }
}
