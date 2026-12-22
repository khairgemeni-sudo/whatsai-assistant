package com.whatsai.assistant.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Live runtime status bus displayed on the main control dashboard.
 */
object AnswerHistoryRepository {
    private val _statusMessage = MutableStateFlow("جاهز للعمل عند التفعيل")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    fun setStatus(message: String) {
        _statusMessage.value = message
    }
}
