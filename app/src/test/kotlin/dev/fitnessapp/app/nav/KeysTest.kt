package dev.fitnessapp.app.nav

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** The saved back stack survives recreation: every key encodes and decodes to itself (ANDROID.md 7.4). */
class KeysTest {
    @Test
    fun `every key round-trips`() {
        val keys = listOf(
            AppKey.Main, AppKey.LiveSession("s1"), AppKey.Summary("s2"), AppKey.DataSync, AppKey.Equipment, AppKey.Reliability,
            AppKey.History, AppKey.SessionDetail("0192f0a0-0000-7000-8000-000000000001"),
            AppKey.ExerciseDetail("0192f0a0-0000-7000-8000-000000000002", "list"), AppKey.Progress, AppKey.Friends, AppKey.AddFriend,
            AppKey.Visit(), AppKey.Visit("0192f0a0-0000-7000-8000-000000000003"), AppKey.Visit(date = "2026-12-03"),
        )
        keys.forEach { AppKey.decode(AppKey.encode(it)) shouldBe it }
    }

    @Test
    fun `notification routes`() {
        Routes.parse("fitapp://you/data/export") shouldBe Routes.Target.DataSync // D128
        Routes.parse("fitapp://you/data") shouldBe Routes.Target.DataSync
        Routes.parse("fitapp://update") shouldBe Routes.Target.Update
        Routes.parse("fitapp://session/current") shouldBe Routes.Target.CurrentSession
        Routes.parse("https://example.org") shouldBe Routes.Target.Today
        // D145: N-PROGRAM-UPDATE opens the challenge's dashboard; anything but an enrollment id falls back to Today.
        Routes.parse("fitapp://challenge/01a1644f-082d-7558-9faa-e8ad8f69ce30") shouldBe Routes.Target.Challenge("01a1644f-082d-7558-9faa-e8ad8f69ce30")
        Routes.parse("fitapp://challenge/../you") shouldBe Routes.Target.Today
        // D173: the news of a visit opens its page.
        Routes.parse("fitapp://visit/01a1644f-082d-4558-9faa-e8ad8f69ce30") shouldBe Routes.Target.Visit("01a1644f-082d-4558-9faa-e8ad8f69ce30")
        Routes.parse("fitapp://visit/") shouldBe Routes.Target.Today
        Routes.parse("fitapp://visit/../you") shouldBe Routes.Target.Today
    }
}
