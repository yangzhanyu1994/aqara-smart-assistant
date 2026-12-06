package com.aqaraassistant.app.calendar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat

class DeviceCalendarReader(private val context: Context) {

    fun hasReadPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun permissionDeniedMessage(): String =
        "尚未授予「日历」读取权限。请在本 App「我的」→「模型配置」下方「权限与授权」中开启日历读取权限。"

    fun listCalendars(): List<CalendarListItem> {
        if (!hasReadPermission()) return emptyList()
        val resolver = context.contentResolver
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.VISIBLE,
        )
        val selection = "${CalendarContract.Calendars.VISIBLE} = 1"
        val out = mutableListOf<CalendarListItem>()
        resolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            selection,
            null,
            "${CalendarContract.Calendars.ACCOUNT_NAME} ASC",
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(CalendarContract.Calendars._ID)
            val nameIdx = cursor.getColumnIndex(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
            val accountIdx = cursor.getColumnIndex(CalendarContract.Calendars.ACCOUNT_NAME)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                val name = cursor.getString(nameIdx).orEmpty().ifBlank { "未命名日历" }
                val account = cursor.getString(accountIdx).orEmpty()
                out += CalendarListItem(id, name, account)
            }
        }
        return out
    }

    fun queryEvents(query: CalendarEventsQuery): List<CalendarEventItem> {
        if (!hasReadPermission()) return emptyList()
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, query.beginEpochMs)
        ContentUris.appendId(builder, query.endEpochMs)
        val uri = builder.build()
        val projection = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.CALENDAR_ID,
        )
        val selection = buildString {
            if (query.calendarIds.isNotEmpty()) {
                append("${CalendarContract.Instances.CALENDAR_ID} IN (")
                append(query.calendarIds.joinToString(","))
                append(")")
            }
        }.takeIf { it.isNotBlank() }
        val out = mutableListOf<CalendarEventItem>()
        context.contentResolver.query(uri, projection, selection, null, "${CalendarContract.Instances.BEGIN} ASC")
            ?.use { cursor ->
                val titleIdx = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
                val beginIdx = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndex(CalendarContract.Instances.END)
                val allDayIdx = cursor.getColumnIndex(CalendarContract.Instances.ALL_DAY)
                val locIdx = cursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)
                val descIdx = cursor.getColumnIndex(CalendarContract.Instances.DESCRIPTION)
                val calNameIdx = cursor.getColumnIndex(CalendarContract.Instances.CALENDAR_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val title = cursor.getString(titleIdx).orEmpty().ifBlank { "(无标题)" }
                    val begin = cursor.getLong(beginIdx)
                    val end = cursor.getLong(endIdx)
                    val allDay = cursor.getInt(allDayIdx) != 0
                    val loc = cursor.getString(locIdx).orEmpty()
                    val desc = cursor.getString(descIdx).orEmpty().take(400)
                    val calName = cursor.getString(calNameIdx).orEmpty()
                    out += CalendarEventItem(title, begin, end, allDay, loc, desc, calName)
                }
            }
        return CalendarLlmTools.filterEvents(out, query)
    }
}