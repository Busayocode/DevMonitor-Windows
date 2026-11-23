package com.aziitech.simregmonitor

import android.content.Context

/** Gateway Edition has no Android SMS inbox receiver or reader. */
object SmsInbox {
    data class ReceivedSms(val sender: String, val body: String, val receivedAt: Long, val id: Long)
    fun add(context: Context, sender: String, body: String, receivedAt: Long): ReceivedSms =
        ReceivedSms(sender, body, receivedAt, 0L)
    fun after(context: Context, id: Long): List<ReceivedSms> = emptyList()
    fun all(context: Context): List<ReceivedSms> = emptyList()
    fun latestId(context: Context): Long = 0L
    fun systemInbox(context: Context, since: Long = 0L): List<ReceivedSms> = emptyList()
}
