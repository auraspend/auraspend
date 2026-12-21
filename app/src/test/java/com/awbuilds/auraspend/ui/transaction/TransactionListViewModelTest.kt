package com.awbuilds.auraspend.ui.transaction

import androidx.lifecycle.SavedStateHandle
import com.awbuilds.auraspend.NoopTransactionRepository
import com.awbuilds.auraspend.domain.model.TransactionType
import com.awbuilds.auraspend.ui.classification.MainDispatcherRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Filter semantics for the Activity list: the chip mutations, the month
 * stepper's asymmetry (history unbounded, future clamped) and the sort flip.
 *
 * The restore half of this state lives in SavedStatePersistenceTest; these
 * tests pin what each gesture does to the filter the chips read.
 */
class TransactionListViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = NoopTransactionRepository()

    @Test
    fun `query changes land on the filter immediately`() {
        val vm = TransactionListViewModel(repository, null, "", SavedStateHandle())

        vm.onQueryChange("chai")

        assertEquals("chai", vm.filter.value.query)
    }

    @Test
    fun `the type chip can be set and cleared`() {
        val vm = TransactionListViewModel(repository, null, "", SavedStateHandle())

        vm.onTypeSelected(TransactionType.EXPENSE)
        assertEquals(TransactionType.EXPENSE, vm.filter.value.type)

        vm.onTypeSelected(null)
        assertNull(vm.filter.value.type)
    }

    @Test
    fun `the month steps back without a lower bound and forward only to the current month`() {
        val vm = TransactionListViewModel(repository, null, "", SavedStateHandle())
        val now = vm.filter.value.month

        // No browsing the future: a forward step at the current month stays.
        vm.onNextMonth()
        assertEquals(now, vm.filter.value.month)

        vm.onPreviousMonth()
        assertEquals(now.minusMonths(1), vm.filter.value.month)

        vm.onNextMonth()
        assertEquals(now, vm.filter.value.month)

        // No lower bound either: history is the point.
        vm.onPreviousMonth()
        vm.onPreviousMonth()
        assertEquals(now.minusMonths(2), vm.filter.value.month)
    }

    @Test
    fun `the sort toggle flips and flips back`() {
        val vm = TransactionListViewModel(repository, null, "", SavedStateHandle())
        assertFalse(vm.filter.value.sortAscending)

        vm.onToggleSort()
        assertTrue(vm.filter.value.sortAscending)

        vm.onToggleSort()
        assertFalse(vm.filter.value.sortAscending)
    }
}
