package com.novatv.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.novatv.app.data.model.CatalogResult
import com.novatv.app.data.model.MediaItem
import com.novatv.app.data.repository.CatalogRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val results: List<MediaItem> = emptyList(),
    val isLoading: Boolean = false,
    val missingCredentials: Boolean = false,
    val errorMessage: String? = null,
    val hasSearched: Boolean = false
)

class SearchViewModel(
    private val catalogRepository: CatalogRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    fun onQueryChanged(newQuery: String) {
        _uiState.value = _uiState.value.copy(
            query = newQuery,
            errorMessage = null,
            missingCredentials = false
        )

        searchJob?.cancel()
        val trimmed = newQuery.trim()
        if (trimmed.isEmpty()) {
            _uiState.value = SearchUiState(query = newQuery)
            return
        }

        searchJob = viewModelScope.launch {
            delay(350L)
            executeSearch(trimmed)
        }
    }

    fun submitSearch() {
        searchJob?.cancel()
        val trimmed = _uiState.value.query.trim()
        if (trimmed.isEmpty()) return
        searchJob = viewModelScope.launch {
            executeSearch(trimmed)
        }
    }

    fun clearQuery() {
        searchJob?.cancel()
        _uiState.value = SearchUiState()
    }

    private suspend fun executeSearch(query: String) {
        _uiState.value = _uiState.value.copy(
            isLoading = true,
            missingCredentials = false,
            errorMessage = null
        )

        when (val result = catalogRepository.searchCatalog(query)) {
            is CatalogResult.Success -> {
                _uiState.value = _uiState.value.copy(
                    results = result.data,
                    isLoading = false,
                    hasSearched = true
                )
            }
            CatalogResult.MissingCredentials -> {
                _uiState.value = _uiState.value.copy(
                    results = emptyList(),
                    isLoading = false,
                    missingCredentials = true,
                    hasSearched = true
                )
            }
            is CatalogResult.Error -> {
                _uiState.value = _uiState.value.copy(
                    results = emptyList(),
                    isLoading = false,
                    errorMessage = result.message,
                    hasSearched = true
                )
            }
        }
    }
}
