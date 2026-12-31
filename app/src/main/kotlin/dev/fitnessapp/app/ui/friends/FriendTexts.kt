package dev.fitnessapp.app.ui.friends

import dev.fitnessapp.data.together.FriendCode
import dev.fitnessapp.data.together.OpenCode
import dev.fitnessapp.data.together.TogetherFailure
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The sentences of the friends pages that depend on something (UX 28.2). */
object FriendTexts {
    const val WRONG = "This code does not work. Check it, or ask for a new one."
    const val OWN = "This is your own code. Enter the one on your friend's phone."
    const val NOT_OURS = "This QR code is not a friend code. Scan the one on your friend's phone, under Add a friend."
    const val NO_SCANNER = "The scanner is not ready yet. Try again in a minute, or type the code."
    const val NOTHING_TO_PASTE = "There is no friend code to paste."
    const val NO_NAME = "Enter a name."

    private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
    private val DATE_TIME = DateTimeFormatter.ofPattern("d MMMM HH:mm", Locale.ENGLISH)

    fun failure(f: TogetherFailure): String = when (f) {
        is TogetherFailure.Refused -> when (f.code) {
            "too_many_codes" -> "Too many wrong codes. Try again in an hour."
            "too_many_friends" -> "One of you already has 50 friends, and that is the limit."
            else -> "That did not work. Try again later."
        }
        TogetherFailure.Offline -> "No connection. Check your internet and try again."
        TogetherFailure.SignedOut -> "Your sign-in has expired. Sign in again under Settings."
        TogetherFailure.OldServer -> "The server needs an update first. Try again later."
        is TogetherFailure.Other -> "That did not work. Try again later."
    }

    /** "It works once, until tomorrow 20:10." */
    fun validity(expiresAtMs: Long, nowMs: Long, zone: ZoneId): String {
        val end = Instant.ofEpochMilli(expiresAtMs).atZone(zone)
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return "It works once, until ${if (end.toLocalDate() == today) "" else "tomorrow "}${TIME.format(end)}."
    }

    /** What the share sheet sends; read later or by somebody else, so with the way in the app and the date. */
    fun share(code: OpenCode, zone: ZoneId): String =
        "Add me as a friend in FitnessApp with this code: ${FriendCode.grouped(code.code)}. In the app, go to Settings, Friends, " +
            "Add a friend, Type a code. It works once, until ${DATE_TIME.format(Instant.ofEpochMilli(code.expiresAtMs).atZone(zone))}."

    fun removeTitle(name: String): String = "Remove $name?"

    const val REMOVE_TEXT = "Visits you planned together are cancelled and leave your calendar. Sessions you already did stay."

    fun added(name: String): String = "$name is now your friend"
}
