package br.vitoria.nfcautomations.integration.android

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import br.vitoria.nfcautomations.NfcAutomationsApp
import br.vitoria.nfcautomations.R
import br.vitoria.nfcautomations.automation.engine.ConditionEvaluator
import br.vitoria.nfcautomations.automation.engine.ExecutionRunner
import br.vitoria.nfcautomations.automation.engine.TriggerInfo
import br.vitoria.nfcautomations.core.database.AppDatabase
import br.vitoria.nfcautomations.core.database.TimerEntity
import br.vitoria.nfcautomations.core.database.TimerKind
import br.vitoria.nfcautomations.core.database.TimerState
import br.vitoria.nfcautomations.core.database.TriggerType
import br.vitoria.nfcautomations.core.model.newId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** Agendamento com AlarmManager: exato quando permitido, aproximado caso contrário. */
class AlarmScheduler(private val context: Context) {
    private val am = context.getSystemService(AlarmManager::class.java)

    fun canExact(): Boolean = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()

    private fun pi(action: String, id: String, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT): PendingIntent? {
        val i = Intent(context, AlarmReceiver::class.java).setAction(action).putExtra(AlarmReceiver.EXTRA_ID, id)
        return PendingIntent.getBroadcast(context, (action + id).hashCode(), i, flags or PendingIntent.FLAG_IMMUTABLE)
    }

    /** @return true se o alarme é exato. */
    fun schedule(action: String, id: String, atMillis: Long): Boolean {
        val p = pi(action, id)!!
        return if (canExact()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, p); true
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, p); false
        }
    }

    fun cancel(action: String, id: String) {
        pi(action, id, PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
    }
}

/**
 * Temporizadores, cronômetros, Pomodoro e lembretes do próprio app.
 * O estado fica no banco; notificações usam o cronômetro nativo do Android
 * (contagem visível sem manter o app rodando).
 */
class TimerManager(
    private val context: Context,
    private val db: AppDatabase,
    private val alarms: AlarmScheduler,
    private val scope: CoroutineScope,
) {
    /** Chamado quando um temporizador termina (gatilho "Término de temporizador"). */
    var onTimerFinished: (suspend (TimerEntity) -> Unit)? = null

    val active = db.timers().observeActive()

    suspend fun startTimer(name: String, durationMs: Long, message: String, thenAutomationId: String?): Pair<TimerEntity, Boolean> {
        db.timers().activeByName(name)?.let { cancel(it) }
        val now = System.currentTimeMillis()
        val t = TimerEntity(
            id = newId(), name = name, kind = TimerKind.TIMER, startedAt = now, endsAt = now + durationMs,
            durationMs = durationMs, message = message, thenAutomationId = thenAutomationId, notificationId = Notifier.nextId(),
        )
        db.timers().upsert(t)
        val exact = alarms.schedule(AlarmReceiver.ACTION_TIMER, t.id, t.endsAt!!)
        showOngoing(t)
        return t to exact
    }

    suspend fun startReminder(text: String, atMillis: Long): Pair<TimerEntity, Boolean> {
        val t = TimerEntity(
            id = newId(), name = "Lembrete", kind = TimerKind.REMINDER, startedAt = System.currentTimeMillis(),
            endsAt = atMillis, message = text, notificationId = Notifier.nextId(),
        )
        db.timers().upsert(t)
        return t to alarms.schedule(AlarmReceiver.ACTION_TIMER, t.id, atMillis)
    }

    suspend fun startStopwatch(name: String): TimerEntity {
        db.timers().activeByName(name)?.let { if (it.kind == TimerKind.STOPWATCH) return it }
        val t = TimerEntity(id = newId(), name = name, kind = TimerKind.STOPWATCH, startedAt = System.currentTimeMillis(), notificationId = Notifier.nextId())
        db.timers().upsert(t)
        showOngoing(t)
        return t
    }

    fun elapsed(t: TimerEntity, now: Long = System.currentTimeMillis()): Long =
        t.accumulatedMs + if (t.state == TimerState.RUNNING) now - t.startedAt else 0

    suspend fun pause(name: String): TimerEntity? {
        val t = db.timers().activeByName(name) ?: return null
        if (t.state != TimerState.RUNNING) return t
        val now = System.currentTimeMillis()
        val p = when (t.kind) {
            TimerKind.STOPWATCH -> t.copy(state = TimerState.PAUSED, accumulatedMs = elapsed(t, now), pausedAt = now)
            else -> {
                alarms.cancel(AlarmReceiver.ACTION_TIMER, t.id)
                // guarda o tempo restante em accumulatedMs
                t.copy(state = TimerState.PAUSED, accumulatedMs = ((t.endsAt ?: now) - now).coerceAtLeast(0), pausedAt = now)
            }
        }
        db.timers().upsert(p)
        showOngoing(p)
        return p
    }

    suspend fun resume(name: String): TimerEntity? {
        val t = db.timers().activeByName(name) ?: return null
        if (t.state != TimerState.PAUSED) return t
        val now = System.currentTimeMillis()
        val r = when (t.kind) {
            TimerKind.STOPWATCH -> t.copy(state = TimerState.RUNNING, startedAt = now, pausedAt = null)
            else -> t.copy(state = TimerState.RUNNING, endsAt = now + t.accumulatedMs, accumulatedMs = 0, pausedAt = null)
        }
        db.timers().upsert(r)
        if (r.kind != TimerKind.STOPWATCH) alarms.schedule(AlarmReceiver.ACTION_TIMER, r.id, r.endsAt!!)
        showOngoing(r)
        return r
    }

    /** Encerra pelo nome. Retorna a duração (cronômetro) ou null se não existir. */
    suspend fun stop(name: String): Long? {
        val t = db.timers().activeByName(name) ?: return null
        val total = elapsed(t)
        cancel(t)
        return total
    }

    suspend fun cancel(t: TimerEntity) {
        alarms.cancel(AlarmReceiver.ACTION_TIMER, t.id)
        db.timers().upsert(t.copy(state = TimerState.CANCELLED))
        Notifier.cancel(context, t.notificationId)
    }

    suspend fun startPomodoro(name: String, focusMin: Int, breakMin: Int, cycles: Int, thenAutomationId: String?): Pair<TimerEntity, Boolean> {
        db.timers().activeByName(name)?.let { cancel(it) }
        val now = System.currentTimeMillis()
        val t = TimerEntity(
            id = newId(), name = name, kind = TimerKind.POMODORO, startedAt = now, endsAt = now + focusMin * 60_000L,
            durationMs = focusMin * 60_000L, thenAutomationId = thenAutomationId,
            pomodoro = "$focusMin,$breakMin,$cycles,1,focus", notificationId = Notifier.nextId(),
        )
        db.timers().upsert(t)
        val exact = alarms.schedule(AlarmReceiver.ACTION_TIMER, t.id, t.endsAt!!)
        showOngoing(t)
        return t to exact
    }

    suspend fun onAlarm(id: String) {
        val t = db.timers().get(id) ?: return
        if (t.state != TimerState.RUNNING) return
        when (t.kind) {
            TimerKind.POMODORO -> advancePomodoro(t)
            TimerKind.REMINDER -> {
                db.timers().upsert(t.copy(state = TimerState.FINISHED))
                done(t, "Lembrete", t.message.ifBlank { "Lembrete" })
            }
            else -> {
                db.timers().upsert(t.copy(state = TimerState.FINISHED))
                Notifier.cancel(context, t.notificationId)
                done(t, "Temporizador concluído: ${t.name}", t.message.ifBlank { "Tempo esgotado (${ExecutionRunner.formatDuration(t.durationMs)})" })
                onTimerFinished?.invoke(t)
            }
        }
    }

    private suspend fun advancePomodoro(t: TimerEntity) {
        val parts = t.pomodoro.split(',')
        val focus = parts.getOrNull(0)?.toIntOrNull() ?: 25
        val brk = parts.getOrNull(1)?.toIntOrNull() ?: 5
        val cycles = parts.getOrNull(2)?.toIntOrNull() ?: 4
        val cur = parts.getOrNull(3)?.toIntOrNull() ?: 1
        val phase = parts.getOrNull(4) ?: "focus"
        val now = System.currentTimeMillis()
        if (phase == "focus" && cur >= cycles) {
            db.timers().upsert(t.copy(state = TimerState.FINISHED))
            Notifier.cancel(context, t.notificationId)
            done(t, "Pomodoro concluído", "$cycles ciclos de foco concluídos")
            onTimerFinished?.invoke(t)
            return
        }
        val next = if (phase == "focus") {
            t.copy(endsAt = now + brk * 60_000L, durationMs = brk * 60_000L, pomodoro = "$focus,$brk,$cycles,$cur,break")
        } else {
            t.copy(endsAt = now + focus * 60_000L, durationMs = focus * 60_000L, pomodoro = "$focus,$brk,$cycles,${cur + 1},focus")
        }
        db.timers().upsert(next)
        alarms.schedule(AlarmReceiver.ACTION_TIMER, next.id, next.endsAt!!)
        done(t, if (phase == "focus") "Hora da pausa" else "Hora de focar", if (phase == "focus") "Pausa de $brk min" else "Ciclo ${cur + 1} de $cycles: $focus min de foco")
        showOngoing(next)
    }

    private fun done(t: TimerEntity, title: String, text: String) {
        val b = NotificationCompat.Builder(context, Channels.TIMER_DONE)
            .setSmallIcon(R.drawable.ic_stat_auto)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(Notifier.openAppIntent(context))
        Notifier.post(context, t.notificationId + 1, b)
    }

    fun showOngoing(t: TimerEntity) {
        val b = NotificationCompat.Builder(context, Channels.TIMERS)
            .setSmallIcon(R.drawable.ic_stat_auto)
            .setOngoing(t.state == TimerState.RUNNING)
            .setOnlyAlertOnce(true)
            .setContentIntent(Notifier.openAppIntent(context))
        val now = System.currentTimeMillis()
        when (t.kind) {
            TimerKind.STOPWATCH -> {
                b.setContentTitle("Cronômetro: ${t.name}")
                if (t.state == TimerState.RUNNING) b.setUsesChronometer(true).setWhen(now - elapsed(t, now)).setShowWhen(true)
                else b.setContentText("Pausado em ${ExecutionRunner.formatDuration(t.accumulatedMs)}")
            }
            TimerKind.POMODORO -> {
                val phase = if (t.pomodoro.endsWith("break")) "Pausa" else "Foco"
                b.setContentTitle("Pomodoro: ${t.name} — $phase")
                if (t.state == TimerState.RUNNING) b.setUsesChronometer(true).setChronometerCountDown(true).setWhen(t.endsAt ?: now).setShowWhen(true)
                else b.setContentText("Pausado")
            }
            else -> {
                b.setContentTitle("Temporizador: ${t.name}")
                if (t.state == TimerState.RUNNING) b.setUsesChronometer(true).setChronometerCountDown(true).setWhen(t.endsAt ?: now).setShowWhen(true)
                else b.setContentText("Pausado — restam ${ExecutionRunner.formatDuration(t.accumulatedMs)}")
            }
        }
        Notifier.post(context, t.notificationId, b)
    }

    /** Após reiniciar o aparelho, reagenda alarmes e finaliza os que já venceram. */
    suspend fun restoreAll() {
        val now = System.currentTimeMillis()
        for (t in db.timers().active()) {
            if (t.state != TimerState.RUNNING) { showOngoing(t); continue }
            val end = t.endsAt
            if (end == null) { showOngoing(t); continue }
            if (end <= now) onAlarm(t.id) else {
                alarms.schedule(AlarmReceiver.ACTION_TIMER, t.id, end)
                if (t.kind != TimerKind.REMINDER) showOngoing(t)
            }
        }
        db.timers().purge(now - 7 * 86_400_000L)
    }
}

/** Gatilhos de horário programado (dias da semana + HH:mm). */
class ScheduleManager(private val db: AppDatabase, private val alarms: AlarmScheduler) {

    fun nextOccurrence(time: String, days: Set<Int>, from: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault())): ZonedDateTime? {
        val t = ConditionEvaluator.parseTime(time) ?: return null
        val validDays = days.filter { it in 1..7 }.toSet().ifEmpty { (1..7).toSet() }
        for (i in 0..7) {
            val date: LocalDate = from.toLocalDate().plusDays(i.toLong())
            if (date.dayOfWeek.value !in validDays) continue
            val candidate = date.atTime(t).atZone(from.zone)
            if (candidate.isAfter(from)) return candidate
        }
        return null
    }

    suspend fun rescheduleAll() {
        val automations = db.automations().all().associateBy { it.id }
        for (trig in db.triggers().ofType(TriggerType.SCHEDULE)) {
            val a = automations[trig.automationId]
            alarms.cancel(AlarmReceiver.ACTION_SCHEDULE, trig.id)
            if (a == null || !a.enabled || a.archived || !trig.enabled) continue
            reschedule(trig.id, trig.config)
        }
    }

    fun reschedule(triggerId: String, config: Map<String, String>): ZonedDateTime? {
        val days = (config["days"] ?: "").split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
        val next = nextOccurrence(config["time"] ?: return null, days) ?: return null
        alarms.schedule(AlarmReceiver.ACTION_SCHEDULE, triggerId, next.toInstant().toEpochMilli())
        return next
    }

    fun cancel(triggerId: String) = alarms.cancel(AlarmReceiver.ACTION_SCHEDULE, triggerId)
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val app = context.applicationContext as NfcAutomationsApp
        val pending = goAsync()
        app.container.scope.launch {
            try {
                when (intent.action) {
                    ACTION_TIMER -> app.container.timers.onAlarm(id)
                    ACTION_SCHEDULE -> app.container.coordinator.onScheduleAlarm(id)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_TIMER = "br.vitoria.nfcautomations.ALARM_TIMER"
        const val ACTION_SCHEDULE = "br.vitoria.nfcautomations.ALARM_SCHEDULE"
        const val EXTRA_ID = "id"
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        ) return
        val app = context.applicationContext as NfcAutomationsApp
        val pending = goAsync()
        app.container.scope.launch {
            try {
                app.container.timers.restoreAll()
                app.container.schedules.rescheduleAll()
            } finally {
                pending.finish()
            }
        }
    }
}
