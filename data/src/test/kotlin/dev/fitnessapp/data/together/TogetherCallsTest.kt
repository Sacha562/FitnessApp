package dev.fitnessapp.data.together

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** DATA_MODEL 9.10.2: what an answer of the server means for the app. */
class TogetherCallsTest {
    @Test
    fun `a refused step carries the server's word`() {
        TogetherCalls.failure(429, "PT429", "too_many_codes") shouldBe TogetherFailure.Refused("too_many_codes")
        TogetherCalls.failure(409, "PT409", "terms_changed") shouldBe TogetherFailure.Refused("terms_changed")
        TogetherCalls.failure(404, "PT404", "no_visit") shouldBe TogetherFailure.Refused("no_visit")
    }

    @Test
    fun `a server without the tables is an old server`() {
        for (code in listOf("PGRST205", "42P01", "PGRST106")) TogetherCalls.failure(404, code, "x") shouldBe TogetherFailure.OldServer
    }

    @Test
    fun `a 401 means signed out and everything else keeps its code`() {
        TogetherCalls.failure(401, "PGRST301", "JWT expired") shouldBe TogetherFailure.SignedOut
        TogetherCalls.failure(401, null, null) shouldBe TogetherFailure.SignedOut
        TogetherCalls.failure(403, "42501", "permission denied") shouldBe TogetherFailure.Other("42501")
        TogetherCalls.failure(503, null, "upstream") shouldBe TogetherFailure.Other("http_503")
    }
}
