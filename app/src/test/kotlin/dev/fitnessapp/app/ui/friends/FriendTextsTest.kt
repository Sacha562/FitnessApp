package dev.fitnessapp.app.ui.friends

import dev.fitnessapp.data.together.FriendCode
import dev.fitnessapp.data.together.OpenCode
import dev.fitnessapp.data.together.TogetherFailure
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** UX 28.2: the sentences of the friends pages, the code's own keyboard and the squares of its QR code. */
class FriendTextsTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private fun at(day: Int, hour: Int, minute: Int) = LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `the end of a code is today or tomorrow`() {
        FriendTexts.validity(at(31, 20, 10), at(30, 20, 10), zone) shouldBe "It works once, until tomorrow 20:10."
        FriendTexts.validity(at(31, 20, 10), at(31, 0, 5), zone) shouldBe "It works once, until 20:10."
    }

    @Test
    fun `pasting the shared message gives the code`() {
        val text = FriendTexts.share(OpenCode("K7QM2XRD", "Robin", at(31, 9, 5)), zone)
        text shouldBe "Add me as a friend in FitnessApp with this code: K7QM 2XRD. In the app, go to Settings, Friends, Add a friend, Type a code. " +
            "It works once, until 31 December 09:05."
        FriendCode.find(text) shouldBe "K7QM2XRD"
    }

    @Test
    fun `the keyboard has every character of a code once, and room for delete`() {
        CODE_KEYS.joinToString("").toList().sorted() shouldBe FriendCode.ALPHABET.toList().sorted()
        CODE_KEYS.map { it.length } shouldBe listOf(8, 8, 8, 7)
    }

    @Test
    fun `every failure has its own sentence`() {
        FriendTexts.failure(TogetherFailure.Refused("too_many_codes")) shouldBe "Too many wrong codes. Try again in an hour."
        FriendTexts.failure(TogetherFailure.Refused("too_many_friends")) shouldBe "One of you already has 50 friends, and that is the limit."
        val known = listOf(TogetherFailure.Offline, TogetherFailure.SignedOut, TogetherFailure.OldServer, TogetherFailure.Other("42501"))
        known.map(FriendTexts::failure).toSet().size shouldBe 4
    }

    @Test
    fun `the code fits the smallest QR code`() {
        QrSquares.of(FriendCode.toQr("K7QM2XRD")).size shouldBe 21
    }
}
