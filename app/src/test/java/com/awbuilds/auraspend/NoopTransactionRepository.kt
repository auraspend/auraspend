package com.awbuilds.auraspend

import com.awbuilds.auraspend.domain.model.Budget
import com.awbuilds.auraspend.domain.model.Category
import com.awbuilds.auraspend.domain.model.SavingsGoal
import com.awbuilds.auraspend.domain.model.Subscription
import com.awbuilds.auraspend.domain.model.Transaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * A repository that answers every list query with an empty list and accepts
 * every write without doing anything.
 *
 * It exists for ViewModel tests that care about state transitions, not about
 * persistence: the aggregates come from [TestTransactionRepositoryDefaults],
 * and the remaining methods are inert. Tests that need to observe a write
 * extend this class and override just the method they assert on.
 */
open class NoopTransactionRepository : TestTransactionRepositoryDefaults {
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
