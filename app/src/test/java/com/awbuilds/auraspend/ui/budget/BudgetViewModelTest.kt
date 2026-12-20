package com.awbuilds.auraspend.ui.budget

import androidx.lifecycle.SavedStateHandle
import com.awbuilds.auraspend.NoopTransactionRepository
import com.awbuilds.auraspend.domain.model.Budget
import com.awbuilds.auraspend.domain.model.BudgetPeriod
import com.awbuilds.auraspend.ui.classification.MainDispatcherRule
import com.awbuilds.auraspend.ui.core.UiError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Intent-level tests for the budget form.
 *
 * The save button is disabled in the invalid state in the UI, so these pin the
 * ViewModel's own refusal — the surface any future caller hits — and the
 * happy path's contract: the sheet closes only after the write succeeded, and
 * the stored spend is the number the aggregate actually returned.
 */
class BudgetViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = RecordingRepository()

    @Test
    fun `a valid form saves the budget and closes the sheet`() {
        val vm = BudgetViewModel(repository, SavedStateHandle())
        vm.handleIntent(BudgetViewIntent.StartAdd)
        vm.handleIntent(BudgetViewIntent.SelectCategory("cat_food"))
        vm.handleIntent(BudgetViewIntent.AmountChanged("1500"))
        vm.handleIntent(BudgetViewIntent.PeriodChanged(BudgetPeriod.WEEKLY))
        vm.handleIntent(BudgetViewIntent.SaveBudget)

        val saved = repository.saved.single()
        assertEquals("cat_food", saved.categoryId)
        assertEquals(1500.0, saved.limitAmount, 0.0)
        assertEquals(BudgetPeriod.WEEKLY, saved.period)
        // The fake's aggregate is empty, so the stored spend is the zero that
        // aggregate reported — never a number nobody read.
        assertEquals(0.0, saved.spentAmount, 0.0)

        val state = vm.state.value
        assertFalse(state.isAdding)
        assertEquals("", state.limitAmount)
        assertEquals("", state.selectedCategoryId)
        assertNull(state.error)
    }

    @Test
    fun `an unparseable amount is refused and nothing is written`() {
        val vm = BudgetViewModel(repository, SavedStateHandle())
        vm.handleIntent(BudgetViewIntent.StartAdd)
        vm.handleIntent(BudgetViewIntent.SelectCategory("cat_food"))
        vm.handleIntent(BudgetViewIntent.AmountChanged("not a number"))
        vm.handleIntent(BudgetViewIntent.SaveBudget)

        assertTrue(repository.saved.isEmpty())
        assertEquals(UiError.SAVE_FAILED, vm.state.value.error)
        // The failed write keeps the form on screen with the banner.
        assertTrue(vm.state.value.isAdding)
    }

    @Test
    fun `a blank category is refused and nothing is written`() {
        val vm = BudgetViewModel(repository, SavedStateHandle())
        vm.handleIntent(BudgetViewIntent.StartAdd)
        vm.handleIntent(BudgetViewIntent.AmountChanged("500"))
        vm.handleIntent(BudgetViewIntent.SaveBudget)

        assertTrue(repository.saved.isEmpty())
        assertEquals(UiError.SAVE_FAILED, vm.state.value.error)
    }

    @Test
    fun `delete removes the budget and clears the error surface`() {
        val vm = BudgetViewModel(repository, SavedStateHandle())
        vm.handleIntent(BudgetViewIntent.LoadBudgets)
        assertEquals("b1", vm.state.value.budgets.single().id)

        vm.handleIntent(BudgetViewIntent.DeleteBudget("b1"))

        assertEquals(listOf("b1"), repository.deleted)
        assertTrue(vm.state.value.budgets.none { it.id == "b1" })
        assertNull(vm.state.value.error)
    }

    /**
     * Answers writes with a record and seeds one budget so the delete path's
     * "is it even in state?" guard has something to find; the aggregate lists
     * stay empty, which is what the save path's zero-spend assertion needs.
     */
    private class RecordingRepository : NoopTransactionRepository() {
        val saved = mutableListOf<Budget>()
        val deleted = mutableListOf<String>()
        private val budgets = mutableListOf(
            Budget(
                id = "b1",
                categoryId = "cat_food",
                limitAmount = 1000.0,
                spentAmount = 0.0,
                period = BudgetPeriod.MONTHLY,
            )
        )

        override fun getAllBudgets() = kotlinx.coroutines.flow.MutableStateFlow(budgets.toList())
        override suspend fun saveBudget(budget: Budget) {
            saved += budget
        }

        override suspend fun deleteBudget(budgetId: String) {
            deleted += budgetId
            budgets.removeAll { it.id == budgetId }
        }
    }
}
