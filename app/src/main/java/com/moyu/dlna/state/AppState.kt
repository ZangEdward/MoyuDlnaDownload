package com.moyu.dlna.state

import com.moyu.dlna.model.CastMedia
import com.moyu.dlna.model.DownloadTask
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object AppState {

    private val _running = MutableStateFlow(false)
    val running = _running.asStateFlow()
    fun setRunning(value: Boolean) {
        _running.value = value
    }

    private val _address = MutableStateFlow("")
    val address = _address.asStateFlow()
    fun setAddress(value: String) {
        _address.value = value
    }

    private val _cast = MutableStateFlow<CastMedia?>(null)
    val cast = _cast.asStateFlow()

    private val _history = MutableStateFlow<List<CastMedia>>(emptyList())
    val history = _history.asStateFlow()

    fun onCastReceived(media: CastMedia) {
        _cast.value = media
        _history.value = (listOf(media) + _history.value).distinctBy { it.url }.take(20)
    }

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks = _tasks.asStateFlow()

    fun addTask(task: DownloadTask) {
        _tasks.value = listOf(task) + _tasks.value
    }

    fun updateTask(id: String, block: (DownloadTask) -> DownloadTask) {
        _tasks.value = _tasks.value.map { if (it.id == id) block(it) else it }
    }

    private val _message = MutableStateFlow("")
    val message = _message.asStateFlow()
    fun postMessage(text: String) {
        _message.value = text
    }
}
