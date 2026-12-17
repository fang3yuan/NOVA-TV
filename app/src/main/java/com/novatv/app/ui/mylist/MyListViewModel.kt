package com.novatv.app.ui.mylist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.novatv.app.data.model.MediaItem
import com.novatv.app.data.repository.CatalogRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MyListUiState(
    val favorites: List<MediaItem> = emptyList(),
    val recentlyViewed: List<MediaItem> = emptyList()
)

class MyListViewModel(
    private val catalogRepository: CatalogRepository
) : ViewModel() {

    val uiState: StateFlow<MyListUiState> = combine(
        catalogRepository.observeFavorites(),
        catalogRepository.observeRecentlyViewed()
    ) { favorites, recentlyViewed ->
        MyListUiState(
            favorites = favorites,
            recentlyViewed = recentlyViewed
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MyListUiState()
    )

    fun removeFavorite(item: MediaItem) {
        viewModelScope.launch {
            catalogRepository.toggleFavorite(item)
        }
    }
}
