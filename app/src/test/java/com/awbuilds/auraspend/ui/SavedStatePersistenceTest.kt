package com.awbuilds.auraspend.ui

import androidx.lifecycle.SavedStateHandle
import com.awbuilds.auraspend.TestApplication
import com.awbuilds.auraspend.TestTransactionRepositoryDefaults
import com.awbuilds.auraspend.domain.model.Budget
import com.awbuilds.auraspend.domain.model.BudgetPeriod
import com.awbuilds.auraspend.domain.model.Category
import com.awbuilds.auraspend.domain.model.SavingsGoal
import com.awbuilds.auraspend.domain.model.Subscription
import com.awbuilds.auraspend.domain.model.Transaction
import com.awbuilds.auraspend.domain.model.TransactionType
import com.awbuilds.auraspend.domain.usecase.ClassifyMessageUseCase
import com.awbuilds.auraspend.domain.usecase.SaveTransactionUseCase
import com.awbuilds.auraspend.ui.budget.BudgetViewIntent
import com.awbuilds.auraspend.ui.budget.BudgetViewModel
import com.awbuilds.auraspend.ui.classification.ClassificationViewIntent
import com.awbuilds.auraspend.ui.classification.ClassificationViewModel
import com.awbuilds.auraspend.ui.classification.MainDispatcherRule
import com.awbuilds.auraspend.ui.transaction.TransactionListViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Process-death round trips for the state this branch persists in a
 * [SavedStateHandle]: the Activity list filter, the classification
 * manual-entry draft, and the budget add form.
 *
 * "Process death" is simulated the way the framework does it: a brand-new
 * ViewModel instance is constructed over the same handle the previous instance
 * wrote to. The unconfined main dispatcher makes each persist collector run
 * synchronously, so the writes are visible before the next assertion.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    // SDK 34 explicitly, matching the other Robolectric tests: compileSdk is 37,
    // which this Robolectric cannot provision.
    sdk = [34],
    application = TestApplication::class
)
class SavedStatePersistenceTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = NoopRepository()

    @Test
    fun `activity list filter survives process death`() {
        val handle = SavedStateHandle()
        val first = TransactionListViewModel(repository, null, "", handle)
        first.onQueryChange("chai")
        first.onTypeSelected(TransactionType.EXPENSE)
        first.onCategorySelected("cat_food")
        first.onNextMonth()
        first.onToggleSort()

        // A new instance over the same handle is what the framework builds
        // after process death. The nav arguments deliberately disagree: the
        // saved filter must win over them.
        val restored = TransactionListViewModel(repository, "cat_other", "stale query", handle)

        assertEquals("chai", restored.filter.value.query)
        assertEquals(TransactionType.EXPENSE, restored.filter.value.type)
        assertEquals("cat_food", restored.filter.value.categoryId)
        assertEquals(first.filter.value.month, restored.filter.value.month)
        assertTrue(restored.filter.value.sortAscending)
    }

    @Test
    fun `a fresh list starts from the navigation arguments`() {
        val restored = TransactionListViewModel(repository, "cat_food", "groceries", SavedStateHandle())

        assertEquals("groceries", restored.filter.value.query)
        assertEquals("cat_food", restored.filter.value.categoryId)
        assertNull(restored.filter.value.type)
        assertFalse(restored.filter.value.sortAscending)
    }

    @Test
    fun `clearing the category stays cleared after process death`() {
        val handle = SavedStateHandle()
        val first = TransactionListViewModel(repository, "cat_food", "", handle)
        first.onCategorySelected(null)

        // The nav argument comes back with the entry; the handle's "" means
        // the user cleared the chip and must not be overridden by it.
        val restored = TransactionListViewModel(repository, "cat_food", "", handle)

        assertNull(restored.filter.value.categoryId)
    }

    @Test
    fun `manual entry draft survives process death`() {
        val handle = SavedStateHandle()
        val first = classification(handle)
        first.handleIntent(ClassificationViewIntent.SelectCategory("cat_food"))
        first.handleIntent(ClassificationViewIntent.AmountChanged("250"))
        first.handleIntent(ClassificationViewIntent.NoteChanged("team lunch"))
        first.handleIntent(ClassificationViewIntent.MerchantChanged("SWIGGY"))
        first.handleIntent(ClassificationViewIntent.TypeChanged(TransactionType.INCOME))
        first.handleIntent(ClassificationViewIntent.ToggleManualEntry)

        val draft = classification(handle).state.value

        assertEquals("cat_food", draft.selectedCategoryId)
        assertEquals("250", draft.manualAmount)
        assertEquals("team lunch", draft.manualNote)
        assertEquals("SWIGGY", draft.manualMerchant)
        assertEquals(TransactionType.INCOME, draft.manualType)
        assertTrue(draft.useManualEntry)
    }

    @Test
    fun `budget add form survives process death`() {
        val handle = SavedStateHandle()
        val first = BudgetViewModel(repository, handle)
        first.handleIntent(BudgetViewIntent.StartAdd)
        first.handleIntent(BudgetViewIntent.SelectCategory("cat_food"))
        first.handleIntent(BudgetViewIntent.AmountChanged("1500"))
        first.handleIntent(BudgetViewIntent.PeriodChanged(BudgetPeriod.WEEKLY))

        val restored = BudgetViewModel(repository, handle)

        assertTrue(restored.state.value.isAdding)
        assertEquals("cat_food", restored.state.value.selectedCategoryId)
        assertEquals("1500", restored.state.value.limitAmount)
        assertEquals(BudgetPeriod.WEEKLY, restored.state.value.selectedPeriod)
    }

    private fun classification(handle: SavedStateHandle) = ClassificationViewModel(
        classifyMessageUseCase = ClassifyMessageUseCase(),
        saveTransactionUseCase = SaveTransactionUseCase(repository),
        context = androidx.test.core.app.ApplicationProvider.getApplicationContext(),
        savedStateHandle = handle,
    )

    /**
     * Implements the list-returning and write methods the ViewModels could
     * touch; the aggregates come from [TestTransactionRepositoryDefaults]. No
     * test here collects a stream that reads from it — the persistence
     * collectors only ever touch the handle.
     */
    private class NoopRepository : TestTransactionRepositoryDefaults {
        override fun getAllTransactions(): Flow<List<Transaction>> = flowOf(emptyList())
        override suspend fun getTransactionById(id: String): Transaction? = null
        override fun getTransactionsInRange(start: Long, end: Long): Flow<List<Transaction>> =
            flowOf(emptyList())

        override fun getTransactionsByCategory(categoryId: String): Flow<List<Transaction>> =
            flowOf(emptyList())

        override fun getRecurringTransactions(): Flow<List<Transaction>> = flowOf(emptyList())
        override suspend fun saveTransaction(transaction: Transaction) = Unit
        override suspend fun saveTransactions(transactions: List<Transaction>) = Unit
        override suspend fun deleteTransaction(id: String) = Unit
        override fun getAllCategories(): Flow<List<Category>> = flowOf(emptyList())
        override suspend fun getCategoryById(id: String): Category? = null
        override suspend fun saveCategory(category: Category) = Unit
        override suspend fun saveCategories(categories: List<Category>) = Unit
        override suspend fun deleteCategory(id: String) = Unit
        override fun getAllBudgets(): Flow<List<Budget>> = flowOf(emptyList())
        override suspend fun getBudgetByCategory(categoryId: String): Budget? = null
        override suspend fun saveBudget(budget: Budget) = Unit
        override suspend fun updateBudgetSpent(categoryId: String, spent: Double) = Unit
        override suspend fun deleteBudget(budgetId: String) = Unit
        override fun getAllSavingsGoals(): Flow<List<SavingsGoal>> = flowOf(emptyList())
        override suspend fun saveSavingsGoal(goal: SavingsGoal) = Unit
        override suspend fun deleteSavingsGoal(goalId: String) = Unit
        override suspend fun updateSavingsGoal(goal: SavingsGoal) = Unit
        override fun getActiveSubscriptions(): Flow<List<Subscription>> = flowOf(emptyList())
        override suspend fun saveSubscription(subscription: Subscription) = Unit
        override suspend fun deleteSubscription(id: String, active: Boolean) = Unit
    }
}
