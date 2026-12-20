package com.example.service

import android.content.Context
import com.example.data.remote.VercelRelayClient
import com.example.data.repository.DroidLinkRepository
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicBoolean

object MacroScheduleRunner {
    private val running = AtomicBoolean(false)

    suspend fun evaluateAndRunDue(
        context: Context,
        repository: DroidLinkRepository,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (!running.compareAndSet(false, true)) return 0
        var executedCount = 0
        try {
            val settings = repository.getSettings()
            var schedules = MacroScheduleStore.parseFromJson(settings.macroSchedulesJson)
            if (schedules.isEmpty()) return 0

            val macros = AdminMacroStore.parseFromJson(settings.adminMacrosJson)
            var dirty = false

            for (schedule in schedules) {
                if (!MacroScheduleStore.isDueNow(schedule, nowMs)) continue
                val macro = macros.firstOrNull { it.id == schedule.macroId }
                if (macro == null) {
                    schedules = MacroScheduleStore.markRunResult(schedules, schedule.id, "SKIP", nowMs)
                    ServiceStateBus.addAdminAudit("[Schedule] skipped '${schedule.macroName}' (macro removed)")
                    dirty = true
                    continue
                }
                val res = AdminCommandRunner.runSequence(
                    context = context,
                    name = macro.name,
                    commands = macro.commands,
                    origin = "Schedule",
                    onSyncNow = { runCatching { runBlocking { repository.syncAllPending() } } },
                    onRestartHost = { WebPortalService.start(context) },
                    onSirenControl = { start ->
                        if (start) AntiTheftSirenManager.startSiren(context, reason = "ScheduleMacro", durationSec = 120)
                        else AntiTheftSirenManager.stopSiren(context, reason = "ScheduleMacro")
                    }
                )
                val statusTag = if (res.ok) "OK" else "ERR"
                schedules = MacroScheduleStore.markRunResult(schedules, schedule.id, statusTag, System.currentTimeMillis())
                ServiceStateBus.setLastWebEvent("Scheduled macro '${macro.name}': $statusTag")
                dirty = true
                executedCount++
            }

            if (dirty) {
                repository.saveMacroSchedulesJson(MacroScheduleStore.toJsonString(schedules))
                VercelRelayClient.requestSchedulesPush()
            }
        } finally {
            running.set(false)
        }
        return executedCount
    }
}
