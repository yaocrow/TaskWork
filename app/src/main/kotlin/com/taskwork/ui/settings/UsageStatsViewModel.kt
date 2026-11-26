package com.taskwork.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskwork.data.repository.UsageRepository
import com.taskwork.usage.UsageStats
import com.taskwork.usage.UsageStatsCalculator
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class UsageStatsViewModel(
    private val repository: UsageRepository
) : ViewModel() {

    val stats: StateFlow<UsageStats> =
        repository.observeAll()
            .map { UsageStatsCalculator.build(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UsageStats())

    fun clear() {
        viewModelScope.launch { runCatching { repository.clear() } }
    }
}