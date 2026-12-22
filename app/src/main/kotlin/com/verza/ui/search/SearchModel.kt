package com.verza.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.verza.Graph
import com.verza.data.Section
import com.verza.data.youtube.Filter
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

data class SearchState(
    val query: String = "",
    val filter: Filter = Filter.TOP,
    /** What the results are for; [query] may have changed since. */
    val searched: String = "",
    val results: List<Section>? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

class SearchModel(private val graph: Graph) : ViewModel() {
    private val _state = MutableStateFlow(SearchState())
    val state: StateFlow<SearchState> = _state.asStateFlow()
    val history = graph.settings.searchHistory.flow
    private var running: Job? = null

    fun type(query: String) = _state.update { if (query.isEmpty()) SearchState(filter = it.filter) else it.copy(query = query) }

    fun filter(filter: Filter) {
        _state.update { it.copy(filter = filter) }
        if (_state.value.query.isNotBlank()) search()
    }

    fun search() {
        val q = _state.value.query.trim().ifEmpty { return }
        val filter = _state.value.filter
        running?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        running = viewModelScope.launch {
            remember(q)
            val result = runCatching { graph.youtube.find(q, filter) }
            _state.update {
                it.copy(
                    loading = false,
                    searched = q,
                    results = result.getOrNull(),
                    error = result.exceptionOrNull()?.let { e -> if (e is com.verza.data.youtube.YouTube.Busy) "YouTube is busy. Try again in a few minutes." else if (e is IOException) "You're offline. Downloaded songs still play." else "Search didn't work. Try again." },
                )
            }
        }
    }

    private suspend fun remember(q: String) {
        if (!graph.settings.saveSearchHistory.get()) return
        graph.settings.searchHistory.set((listOf(q) + graph.settings.searchHistory.get().filterNot { it.equals(q, true) }).take(20))
    }
}
