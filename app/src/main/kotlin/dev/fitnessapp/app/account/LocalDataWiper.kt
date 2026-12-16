package dev.fitnessapp.app.account

import dev.fitnessapp.app.AppContainer

/**
 * D155: erases the phone's fitness data after a sign-out (every Room table and the per-account preferences; device
 * preferences such as the device id stay), and stops what would write again (rest timer, reminders, alarms).
 */
class LocalDataWiper(private val c: AppContainer) {
    suspend fun wipe(): Unit = TODO("D155: account worker")
}
