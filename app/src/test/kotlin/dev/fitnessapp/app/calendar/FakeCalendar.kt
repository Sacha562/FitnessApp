package dev.fitnessapp.app.calendar

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteQueryBuilder
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import java.time.Instant

/** An event as it stands in [FakeCalendar]. */
data class FakeEvent(val id: Long, val calendarId: Long, val start: Instant, val end: Instant, val title: String, val description: String?)

/**
 * The phone's calendar provider on a database in memory, as far as [CalendarProviderGateway] and [CalendarWriteExecutor] use it.
 * Their selections run as real SQL, so the guards on the app's marker are tested and not repeated. Set it up with
 * `Robolectric.setupContentProvider(FakeCalendar::class.java, CalendarContract.AUTHORITY)`.
 */
class FakeCalendar : ContentProvider() {
    private val db = SQLiteDatabase.create(null)

    /** While set nothing can be deleted, as when the phone's calendar storage has a problem. */
    var locked = false

    override fun onCreate(): Boolean {
        db.execSQL(
            "CREATE TABLE calendars (_id INTEGER PRIMARY KEY, account_name TEXT, account_type TEXT, ownerAccount TEXT, isPrimary INTEGER, name TEXT, " +
                "calendar_displayName TEXT, calendar_color INTEGER, visible INTEGER, sync_events INTEGER, calendar_access_level INTEGER, calendar_timezone TEXT, _sync_id TEXT)",
        )
        db.execSQL(
            "CREATE TABLE events (_id INTEGER PRIMARY KEY, calendar_id INTEGER, dtstart INTEGER, dtend INTEGER, eventTimezone TEXT, eventEndTimezone TEXT, title TEXT, " +
                "description TEXT, eventLocation TEXT, availability INTEGER, eventStatus INTEGER, hasAlarm INTEGER, allDay INTEGER DEFAULT 0, selfAttendeeStatus INTEGER DEFAULT 0, _sync_id TEXT)",
        )
        return true
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor {
        if (uri.pathSegments.first() != "instances") return db.query(table(uri), projection, selection, selectionArgs, null, null, sortOrder)
        val (from, to) = uri.pathSegments.takeLast(2).map { it.toLong() }
        val q = SQLiteQueryBuilder()
        q.tables = "events"
        q.projectionMap = mapOf(
            Instances.EVENT_ID to "_id AS event_id", Instances.CALENDAR_ID to "calendar_id", Instances.BEGIN to "dtstart AS begin", Instances.END to "dtend AS \"end\"",
        ) + listOf(Instances.TITLE, Instances.DESCRIPTION, Instances.EVENT_LOCATION, Instances.ALL_DAY, Instances.STATUS, Instances.SELF_ATTENDEE_STATUS, Instances.AVAILABILITY).associateWith { it }
        q.appendWhere("dtstart < $to AND dtend > $from")
        return q.query(db, projection, selection, selectionArgs, null, null, sortOrder)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri = ContentUris.withAppendedId(uri, db.insertOrThrow(table(uri), null, values))

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = db.update(table(uri), values, selection, selectionArgs)

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int =
        if (locked) throw IllegalStateException("the calendar storage is locked") else db.delete(table(uri), selection, selectionArgs)

    override fun getType(uri: Uri): String? = null

    private fun table(uri: Uri) = uri.pathSegments.first().also { require(uri.authority == CalendarContract.AUTHORITY && it in setOf("calendars", "events")) { "unexpected $uri" } }

    // ---- What the user does in their calendar app ----

    /** Every event, by start time. */
    fun events(): List<FakeEvent> = db.query("events", arrayOf("_id", "calendar_id", "dtstart", "dtend", "title", "description"), null, null, null, null, "dtstart, _id").use { c ->
        buildList { while (c.moveToNext()) add(FakeEvent(c.getLong(0), c.getLong(1), Instant.ofEpochMilli(c.getLong(2)), Instant.ofEpochMilli(c.getLong(3)), c.getString(4), c.getString(5))) }
    }

    fun write(calendarId: Long, start: Instant, end: Instant, title: String): Long = db.insertOrThrow(
        "events", null,
        ContentValues().apply {
            put(Events.CALENDAR_ID, calendarId)
            put(Events.DTSTART, start.toEpochMilli())
            put(Events.DTEND, end.toEpochMilli())
            put(Events.TITLE, title)
        },
    )

    fun change(id: Long, start: Instant? = null, end: Instant? = null, title: String? = null) {
        val v = ContentValues()
        start?.let { v.put(Events.DTSTART, it.toEpochMilli()) }
        end?.let { v.put(Events.DTEND, it.toEpochMilli()) }
        title?.let { v.put(Events.TITLE, it) }
        check(db.update("events", v, "_id = $id", null) == 1)
    }

    fun remove(id: Long) = check(db.delete("events", "_id = $id", null) == 1)

    /** The calendar the app writes to in a test (`CalendarSync.createTestCalendar`). */
    fun testCalendar(): Long = db.query("calendars", arrayOf("_id"), "${Calendars.ACCOUNT_NAME} = ?", arrayOf(CalendarProviderGateway.TEST_ACCOUNT), null, null, null).use {
        check(it.moveToFirst()) { "no test calendar" }
        it.getLong(0)
    }
}
