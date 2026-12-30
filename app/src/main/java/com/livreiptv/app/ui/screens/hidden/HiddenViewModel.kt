package com.livreiptv.app.ui.screens.hidden

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.livreiptv.app.data.local.ChannelEntity
import com.livreiptv.app.data.local.GroupEntity
import com.livreiptv.app.data.repository.ChannelRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HiddenViewModel(
    private val repository: ChannelRepository
) : ViewModel() {

    val hiddenGroups: StateFlow<List<GroupEntity>> = repository.hiddenGroupsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val hiddenChannels: StateFlow<List<ChannelEntity>> = repository.hiddenChannelsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun unhideGroup(originalName: String) {
        viewModelScope.launch {
            repository.setGroupHidden(originalName, false)
        }
    }

    fun unhideChannel(channelId: Long) {
        viewModelScope.launch {
            repository.setChannelHidden(channelId, false)
        }
    }

    class Factory(private val repository: ChannelRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HiddenViewModel(repository) as T
        }
    }
}
