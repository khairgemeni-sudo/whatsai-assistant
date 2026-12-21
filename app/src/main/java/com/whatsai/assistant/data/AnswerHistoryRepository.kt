package com.whatsai.assistant.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AnswerRecord(
    val id: Long = System.currentTimeMillis(),
    val sender: String,
    val extractedText: String,
    val aiAnswer: String,
    val timestamp: String = SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date())
)

/**
 * In-memory live history & processing status so the user can review recent WhatsApp image answers
 * inside the dashboard or floating bubble.
 */
object AnswerHistoryRepository {
    private val _history = MutableStateFlow<List<AnswerRecord>>(emptyList())
    val history: StateFlow<List<AnswerRecord>> = _history.asStateFlow()

    private val _statusMessage = MutableStateFlow("جاهز للعمل عند التفعيل")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    fun setStatus(message: String) {
        _statusMessage.value = message
    }

    fun addRecord(record: AnswerRecord) {
        _history.value = (listOf(record) + _history.value).take(30)
    }

    fun clear() {
        _history.value = emptyList()
    }
}
