package dev.fitnessapp.app.ui.live

import dev.fitnessapp.app.timer.RestTimerReducer
import dev.fitnessapp.app.timer.TimerConfig
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

/** D140: the rest the next set is refitted for follows the rest timer's end while it runs. */
class RestFitRestTest {
    private val cfg = TimerConfig()
    private val done = 1_791_482_280_000L

    private fun start(at: Long = done, d: Int = 180, purpose: String = "rest") = RestTimerReducer.start(
        RestTimerReducer.Start("t1", "s", "set1", "e", "both", at, 1_000_000L, 7, d, 900, purpose, "rest_module", "alarm_clock"), cfg,
    ).timer!!

    @Test
    fun `a running timer gives the rest at its end, right after the set and mid-rest`() {
        val t = start()
        RestFitRest.seconds(done, t, done + 1_000) shouldBe 180
        RestFitRest.seconds(done, t, done + 95_000) shouldBe 180
    }

    @Test
    fun `an adjustment moves the rest and changes the key`() {
        val t = start()
        val plus = RestTimerReducer.adjust(t, 60, "long_press", done + 20_000, cfg).timer!!
        RestFitRest.seconds(done, plus, done + 21_000) shouldBe 240
        val minus = RestTimerReducer.adjust(t, -15, "button", done + 20_000, cfg).timer!!
        RestFitRest.seconds(done, minus, done + 21_000) shouldBe 165
        RestFitRest.key(plus) shouldNotBe RestFitRest.key(t)
    }

    @Test
    fun `a skip keeps the rest at the skip`() {
        val skipped = RestTimerReducer.skip(start(), done + 70_000, "button").timer!!
        RestFitRest.seconds(done, skipped, done + 70_000) shouldBe 70
        RestFitRest.seconds(done, skipped, done + 130_000) shouldBe 70
        RestFitRest.key(skipped) shouldNotBe RestFitRest.key(start())
    }

    @Test
    fun `overtime follows the rest so far`() {
        val t = start()
        val over = RestTimerReducer.onEndAlarm(t, t.id, t.end_wall_ms + 200, cfg).timer!!
        over.state shouldBe RestTimerReducer.OVERTIME
        RestFitRest.seconds(done, over, done + 210_000) shouldBe 210
        // the display reached 0 before the alarm was delivered: the rest so far, never less than the end
        RestFitRest.seconds(done, t, done + 185_000) shouldBe 185
    }

    @Test
    fun `no timer, an older timer or an interval give the rest so far`() {
        RestFitRest.seconds(done, null, done + 45_000) shouldBe 45
        RestFitRest.seconds(done, start(at = done - 300_000), done + 45_000) shouldBe 45
        RestFitRest.seconds(done, start(purpose = "interval"), done + 45_000) shouldBe 45
    }

    @Test
    fun `the between-sides timer after the other side counts for this side`() {
        // L set at done, R set 40 s later starts a 120 s timer: L's next set comes at its end, 160 s after L's set.
        val t = start(at = done + 40_000, d = 120)
        RestFitRest.seconds(done, t, done + 50_000) shouldBe 160
    }
}
