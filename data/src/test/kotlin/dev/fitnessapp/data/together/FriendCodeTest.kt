package dev.fitnessapp.data.together

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** D170: how a friend code is read from a message, a QR code or the keyboard, and which names may be sent. */
class FriendCodeTest {
    @Test
    fun `the characters are those of the server's codes`() {
        FriendCode.ALPHABET.length shouldBe 31
        FriendCode.ALPHABET.toSet().size shouldBe 31
        FriendCode.ALPHABET.none { it in "01ILO" } shouldBe true
        FriendCode.isCode("K7QM2XRD") shouldBe true
        for (bad in listOf("K7QM2XR", "K7QM2XRDA", "k7qm2xrd", "K7QM 2XRD", "K7QM2XR0", "K7QM2XRI", "")) FriendCode.isCode(bad) shouldBe false
    }

    @Test
    fun `a code is shown in two groups and found again in them`() {
        FriendCode.grouped("K7QM2XRD") shouldBe "K7QM 2XRD"
        FriendCode.find(FriendCode.grouped("K7QM2XRD")) shouldBe "K7QM2XRD"
    }

    @Test
    fun `the QR code of the app is read, any other is not`() {
        FriendCode.toQr("K7QM2XRD") shouldBe "FITNESSAPP:K7QM2XRD"
        // The characters of the compact QR alphabet, so that the smallest code holds it.
        FriendCode.toQr(FriendCode.ALPHABET).all { it in "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:" } shouldBe true
        FriendCode.fromQr("FITNESSAPP:K7QM2XRD") shouldBe "K7QM2XRD"
        for (other in listOf("K7QM2XRD", "https://example.org/K7QM2XRD", "FITNESSAPP:K7QM2XR", "FITNESSAPP:K7QM2XR0", "fitnessapp:K7QM2XRD", "")) FriendCode.fromQr(other) shouldBe null
    }

    @Test
    fun `a code is found in a pasted message`() {
        for (text in listOf("K7QM2XRD", " K7QM 2XRD\n", "K7QM-2XRD", "k7qm2xrd", "k7qm 2xrd ", "My code: K7QM 2XRD. It works once.", "(K7QM2XRD)")) {
            FriendCode.find(text) shouldBe "K7QM2XRD"
        }
        // Words and longer numbers are no codes, also when all their letters could be in one.
        for (text in listOf("", "K7QM2XR", "K7QM2XRDA", "AK7QM2XRD", "meet them at seven", "Train with me", "K7QM  2XRD", "12345678901234", "K7QM2XR0")) {
            FriendCode.find(text) shouldBe null
        }
    }

    @Test
    fun `a name is trimmed, cut at thirty characters and never empty`() {
        FriendName.clean("  Sanne ") shouldBe "Sanne"
        FriendName.clean("Sanne\nde\tVries") shouldBe "SannedeVries"
        FriendName.clean(" \n ") shouldBe null
        FriendName.clean("") shouldBe null
        FriendName.clean("x".repeat(31)) shouldBe "x".repeat(30)
        FriendName.clean("x".repeat(29) + " y") shouldBe "x".repeat(29)
        val flexed = String(Character.toChars(0x1F4AA))
        FriendName.clean(flexed.repeat(31)) shouldBe flexed.repeat(30)
    }
}
