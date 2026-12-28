package dev.fitnessapp.app.ui.today

import dev.fitnessapp.algo.core.registry.ModuleRegistry
import dev.fitnessapp.algo.planning.today.TodayOptions
import dev.fitnessapp.algo.planning.weekplan.WeekPlan
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.planning.WeekPlans
import dev.fitnessapp.app.uidet.TimeChip
import dev.fitnessapp.app.uidet.TodayCard
import dev.fitnessapp.app.uidet.UiTodayCard
import dev.fitnessapp.app.uidet.UiTrim
import dev.fitnessapp.data.telemetry.EventDraft
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * What Today shows from the planner (D70): this week's and next week's plans, today's options, the card and its chips.
 * [next] is null until [TodayPlans.next] has run, so the card does not wait for next week's plan.
 */
class TodayPlan(
    val week: WeekPlans.Run,
    val next: WeekPlan?,
    val options: TodayOptions,
    val card: TodayCard,
    val chips: List<TimeChip>,
    val chip: TimeChip?,
) {
    fun withNext(next: WeekPlan?) = TodayPlan(week, next, options, card, chips, chip)
}

object TodayPlans {
    /** Runs the planner and `today` for [chipMin] (null: the calendar budget or the default length) and maps the card. */
    suspend fun load(c: AppContainer, chipMin: Int?, activeSession: Boolean, finishedToday: Boolean, setupNeeded: Boolean): TodayPlan {
        val now = c.clock.now()
        val week = WeekPlans.thisWeek(c, now)
        val options = WeekPlans.today(c, week, chipMin?.toDouble())
        val params = c.params.fork()
        val card = UiTodayCard.card(options, activeSession, finishedToday, false, setupNeeded, now, PlanningFacts.ZONE, params, groupLabels(c))
        val calendarMin = options.budgetMin.toInt().takeIf { options.budgetSource == "calendar" && options.planned?.kind == "general" }
        val chips = UiTrim.chips(calendarMin, listOf(45, 60, 75), params.int("today.max_budget_min"))
        val chip = chips.firstOrNull { it.minutes == chipMin } ?: chips.firstOrNull { it.source == "calendar" } ?: chips.firstOrNull { it.minutes == options.budgetMin.toInt() }
        runCatching { c.planSnapshots.week(week.plan) }
        runCatching { c.planSnapshots.today(options) }
        return TodayPlan(week, null, options, card, chips, chip)
    }

    /** The taxonomy's English group names ("Upper back"). */
    fun groupLabels(c: AppContainer): (String) -> String {
        val labels = c.catalogModel.taxonomy.activeGroups.associate { it.id to (it.labelEn ?: it.id) }
        return { g -> labels[g] ?: g.replace('_', ' ').replaceFirstChar(Char::uppercase) }
    }

    /** Next week's provisional plan (8.8) for the week strip, run after the card is shown; null when it fails. */
    suspend fun next(c: AppContainer, p: TodayPlan): WeekPlan? = runCatching { WeekPlans.nextWeek(c, p.week, p.week.input.now).plan }.getOrNull()

    /** `today_card_shown` (UX 20.4) with the registry payload. */
    suspend fun shown(c: AppContainer, p: TodayPlan) {
        c.sessionRepository.event(
            EventDraft(
                type = "today_card_shown", entityType = "none", screen = "today", moduleId = "ui.todaycard", moduleVersion = ModuleRegistry.ref("ui.todaycard").version.toString(),
                payload = mapOf(
                    "state" to JsonPrimitive(p.card.state.name), "verdict" to JsonPrimitive(p.options.verdict),
                    "variant" to (p.card.variant?.let { JsonPrimitive(it) } ?: JsonPrimitive("")),
                    "options" to JsonArray(p.options.options.map { JsonPrimitive(it.optionId) }),
                    "chips" to JsonArray(p.card.chips.map { JsonPrimitive(it.code) }),
                    "primary_option_id" to JsonPrimitive(p.options.primaryOptionId ?: ""),
                    "unknown_codes" to JsonArray(p.card.unknownCodes.map { JsonPrimitive(it) }),
                    "inputs_hash" to JsonPrimitive(p.options.weekPlanId),
                ),
            ),
        )
    }

    /** `today_action {action, rank}` (UX 20.4); [sessionId] for `start_custom`, which the live session reads (D166). */
    suspend fun action(c: AppContainer, action: String, rank: Int, sessionId: String? = null) {
        c.sessionRepository.event(
            EventDraft(
                type = "today_action", sessionId = sessionId, entityType = "none", screen = "today",
                payload = mapOf("action" to JsonPrimitive(action), "rank" to JsonPrimitive(rank), "latency_ms" to JsonPrimitive(0)),
            ),
        )
    }
}
