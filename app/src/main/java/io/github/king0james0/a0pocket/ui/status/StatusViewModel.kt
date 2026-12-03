package io.github.king0james0.a0pocket.ui.status

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.king0james0.a0pocket.api.MobileApiClient
import io.github.king0james0.a0pocket.api.models.HealthResponse
import io.github.king0james0.a0pocket.util.ConnectionState
import io.github.king0james0.a0pocket.util.ServiceState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class StatusViewModel(app: Application) : AndroidViewModel(app) {

    val connectionState: StateFlow<ConnectionState> = ServiceState.connectionState
    val lastContactAtMs: StateFlow<Long> = ServiceState.lastContactAtMs
    val reconnectCount: StateFlow<Int> = ServiceState.reconnectCount

    private val _health = MutableStateFlow<HealthResponse?>(null)
    val health: StateFlow<HealthResponse?> = _health.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            MobileApiClient.health().onSuccess { _health.value = it }
        }
    }
}
