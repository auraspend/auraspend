package com.awbuilds.auraspend.ui.transaction

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.awbuilds.auraspend.core.AuraLog
import com.awbuilds.auraspend.core.boundary
import com.awbuilds.auraspend.domain.model.Transaction
import com.awbuilds.auraspend.domain.model.TransactionFilter
import com.awbuilds.auraspend.domain.model.nextMonthOrCurrent
import com.awbuilds.auraspend.domain.model.toEpochRange
import com.awbuilds.auraspend.domain.model.TransactionSummary
import com.awbuilds.auraspend.domain.model.TransactionType
import com.awbuilds.auraspend.domain.repository.TransactionRepository
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * State holder for the Activity list.
 *
 * The list itself is a Room-backed Paging 3 stream: filters are pushed down to
 * SQL and only one page (50 rows) is in memory at a time. Query keystrokes are
 * debounced, and the month strip comes from the existing SQL aggregate so it
 * stays correct while rows are still paging in.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class TransactionListViewModel(
    private val repository: TransactionRepository,
    initialCategoryId: String? = null,
    initialQuery: String = "",
    // Round-tripped through the NavBackStackEntry so the filter the user built
    // (query, chips, month, sort) is still there after process death. The
    // default keeps direct construction (tests) working without a handle.
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val _filter = MutableStateFlow(
        TransactionFilter(
            query = savedStateHandle.get<String>(KEY_QUERY) ?: initialQuery,
            type = savedStateHandle.get<String>(KEY_TYPE)
                ?.takeIf { it.isNotEmpty() }
                ?.let { name -> TransactionType.entries.firstOrNull { it.name == name } },
            // The handle stores "" for "the user cleared the category"; an absent
            // key means "never touched", which falls back to the navigation
            // argument. `contains` is what tells those two apart.
            categoryId = if (savedStateHandle.contains(KEY_CATEGORY)) {
                savedStateHandle.get<String>(KEY_CATEGORY)?.takeIf { it.isNotEmpty() }
            } else {
                initialCategoryId
            },
            month = savedStateHandle.get<String>(KEY_MONTH)
                ?.let { raw -> runCatching { YearMonth.parse(raw) }.getOrNull() }
                ?: YearMonth.now(),
            sortAscending = savedStateHandle.get<Boolean>(KEY_SORT) ?: false,
        )
    )

    init {
        // Every filter change lands in the handle, so the next process-death
        // restore reads back exactly what the chips show. Under the unconfined
        // test dispatcher this collector runs synchronously, which the
        // round-trip test relies on.
        viewModelScope.launch {
            _filter.collect { filter ->
                savedStateHandle[KEY_QUERY] = filter.query
                savedStateHandle[KEY_TYPE] = filter.type?.name.orEmpty()
                savedStateHandle[KEY_CATEGORY] = filter.categoryId.orEmpty()
                savedStateHandle[KEY_MONTH] = filter.month.toString()
                savedStateHandle[KEY_SORT] = filter.sortAscending
            }
        }
    }

    /** Current filter for the chips/segmented control (updates immediately). */
    val filter: StateFlow<TransactionFilter> = _filter.asStateFlow()

    /**
     * Query changes settle for [QUERY_DEBOUNCE_MS]. The first (blank) emission
     * has no delay so the initial page is not held back.
     */
    private val debouncedQuery: Flow<String> = _filter
        .map { it.query }
        .distinctUntilChanged()
        .debounce { query -> if (query.isBlank()) 0L else QUERY_DEBOUNCE_MS }

    /**
     * Paged rows for the current filter. A new filter cancels the previous
     * Pager, and [PagingData] is cached so config changes do not reload pages.
     */
    val transactions: Flow<PagingData<Transaction>> = combine(
        debouncedQuery,
        _filter.map { it.type }.distinctUntilChanged(),
        _filter.map { it.categoryId }.distinctUntilChanged(),
        _filter.map { it.month }.distinctUntilChanged(),
        _filter.map { it.sortAscending }.distinctUntilChanged()
    ) { query, type, categoryId, month, sortAscending ->
        TransactionFilter(query, type, categoryId, month, sortAscending)
    }
        .flatMapLatest { repository.pagedTransactions(it) }
        .catch { error ->
            AuraLog.e(TAG, "Paged transactions failed", error)
            emit(PagingData.empty())
        }
        .cachedIn(viewModelScope)

    /**
     * SQL aggregate for the header, over **exactly the rows the list shows**.
     *
     * It used to be the month's unfiltered total, so a list filtered to one
     * category or one direction sat under a number describing a different set
     * of rows — and an empty filtered list sat under a large one, which reads
     * as a bug rather than as a filter. The query is debounced with the list's
     * own, so the two never disagree about what is being searched.
     */
    val monthSummary: StateFlow<TransactionSummary> = _filter
        .map { it.copy(query = it.query) }
        .distinctUntilChanged()
        .flatMapLatest { createMonthSummary(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(SUMMARY_STOP_TIMEOUT_MS),
            initialValue = TransactionSummary(income = 0.0, expense = 0.0, incomeCount = 0, expenseCount = 0)
        )

    fun onQueryChange(query: String) {
        _filter.update { it.copy(query = query) }
    }

    fun onTypeSelected(type: TransactionType?) {
        _filter.update { it.copy(type = type) }
    }

    fun onCategorySelected(categoryId: String?) {
        _filter.update { it.copy(categoryId = categoryId) }
    }

    /** Steps the browsed month back; there is no lower bound — history is the point. */
    fun onPreviousMonth() {
        _filter.update { it.copy(month = it.month.minusMonths(1)) }
    }

    /** Steps forward, clamped at the current month: no browsing the future. */
    fun onNextMonth() {
        _filter.update { it.copy(month = nextMonthOrCurrent(it.month)) }
    }

    /** Flips newest-first / oldest-first for the list. */
    fun onToggleSort() {
        _filter.update { it.copy(sortAscending = !it.sortAscending) }
    }

    /** Swipe-to-delete; failures are logged and leave the row restored. */
    fun deleteTransaction(id: String) {
        viewModelScope.launch {
            boundary(TAG, Unit) { repository.deleteTransaction(id) }
        }
    }

    /** UNDO action from the snackbar. */
    fun restoreTransaction(transaction: Transaction) {
        viewModelScope.launch {
            boundary(TAG, Unit) { repository.saveTransaction(transaction) }
        }
    }

    private fun createMonthSummary(filter: TransactionFilter): Flow<TransactionSummary> =
        repository.observeSummary(filter)
            .catch { error ->
                AuraLog.e(TAG, "Month summary failed", error)
                emit(TransactionSummary(income = 0.0, expense = 0.0, incomeCount = 0, expenseCount = 0))
            }

    private companion object {
        const val TAG = "TransactionList"
        const val QUERY_DEBOUNCE_MS = 250L
        const val SUMMARY_STOP_TIMEOUT_MS = 5_000L

        // SavedStateHandle keys. Prefixed so they can never collide with the
        // navigation arguments (categoryId, query) that arrive in DEFAULT_ARGS.
        const val KEY_QUERY = "transaction_list.filter.query"
        const val KEY_TYPE = "transaction_list.filter.type"
        const val KEY_CATEGORY = "transaction_list.filter.category"
        const val KEY_MONTH = "transaction_list.filter.month"
        const val KEY_SORT = "transaction_list.filter.sort"
    }
}
