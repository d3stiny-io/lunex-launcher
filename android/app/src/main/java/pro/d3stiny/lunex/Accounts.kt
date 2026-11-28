package pro.d3stiny.lunex

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class AccountType(val label: String) {
    Microsoft("Microsoft"),
}

data class Account(
    val id: String,
    val displayName: String,
    val type: AccountType,
    val authenticated: Boolean,
)

data class AccountState(
    val accounts: List<Account> = emptyList(),
    val activeId: String? = null,
) {
    val active: Account? get() = accounts.firstOrNull { it.id == activeId }
}

/**
 * Holds signed-in accounts. Accounts can only be added by a verified sign-in
 * flow; there are no offline, username-only or simulated accounts. Microsoft
 * sign-in is not implemented yet, so the list is empty in this build.
 */
object AccountManager {
    private val _state = MutableStateFlow(AccountState())
    val state: StateFlow<AccountState> = _state.asStateFlow()

    fun setActive(id: String) {
        _state.update { s -> if (s.accounts.any { it.id == id }) s.copy(activeId = id) else s }
    }

    fun remove(id: String) {
        _state.update { s ->
            val rest = s.accounts.filter { it.id != id }
            val active = if (s.activeId == id) rest.firstOrNull()?.id else s.activeId
            AccountState(rest, active)
        }
    }

    /** Entry point for the future Microsoft sign-in flow. */
    internal fun addAuthenticated(account: Account) {
        require(account.authenticated) { "Only authenticated accounts can be added" }
        _state.update { s ->
            val rest = s.accounts.filter { it.id != account.id }
            AccountState(rest + account, s.activeId ?: account.id)
        }
    }
}
