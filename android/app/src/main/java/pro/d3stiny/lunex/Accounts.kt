package pro.d3stiny.lunex

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

enum class AccountType(val label: String) {
    Microsoft("Microsoft"),
    Local("Local (offline)"),
}

data class Account(
    val id: String,
    val displayName: String,
    val type: AccountType,
    val authenticated: Boolean,
    val uuid: String = "",
)

data class AccountState(
    val accounts: List<Account> = emptyList(),
    val activeId: String? = null,
) {
    val active: Account? get() = accounts.firstOrNull { it.id == activeId }
}

object AccountManager {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AccountState> = _state.asStateFlow()

    private fun storeFile(): File? =
        runCatching { File(AppPaths.files, "accounts.json") }.getOrNull()

    private fun load(): AccountState {
        val file = storeFile() ?: return AccountState()
        return runCatching {
            if (!file.isFile) {
                AccountState()
            } else {
                val root = JSONObject(file.readText())
                val array = root.getJSONArray("accounts")
                val accounts = (0 until array.length()).mapNotNull { i ->
                    val o = array.getJSONObject(i)
                    if (o.optString("type") != "local") {
                        null
                    } else {
                        Account(
                            id = o.getString("id"),
                            displayName = o.getString("name"),
                            type = AccountType.Local,
                            authenticated = false,
                            uuid = o.getString("uuid"),
                        )
                    }
                }
                val saved = root.optString("active")
                val active = if (accounts.any { it.id == saved }) saved else accounts.firstOrNull()?.id
                AccountState(accounts, active)
            }
        }.getOrDefault(AccountState())
    }

    private fun save(state: AccountState) {
        val file = storeFile() ?: return
        runCatching {
            val array = JSONArray()
            state.accounts.filter { it.type == AccountType.Local }.forEach { a ->
                array.put(
                    JSONObject()
                        .put("id", a.id)
                        .put("name", a.displayName)
                        .put("uuid", a.uuid)
                        .put("type", "local"),
                )
            }
            val body = JSONObject().put("active", state.activeId ?: "").put("accounts", array)
            val tmp = File(file.path + ".tmp")
            tmp.writeText(body.toString())
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }

    private fun change(transform: (AccountState) -> AccountState) {
        _state.update(transform)
        save(_state.value)
    }

    fun addLocal(name: String): String? {
        val out = JSONObject(NativeBridge.localAccount(name))
        if (out.has("error")) return out.getString("error")
        val uuid = out.getString("uuid")
        val account = Account(
            id = "local-$uuid",
            displayName = out.getString("name"),
            type = AccountType.Local,
            authenticated = false,
            uuid = uuid,
        )
        change { s -> AccountState(s.accounts.filter { it.id != account.id } + account, account.id) }
        return null
    }

    fun setActive(id: String) {
        change { s -> if (s.accounts.any { it.id == id }) s.copy(activeId = id) else s }
    }

    fun remove(id: String) {
        change { s ->
            val rest = s.accounts.filter { it.id != id }
            val active = if (s.activeId == id) rest.firstOrNull()?.id else s.activeId
            AccountState(rest, active)
        }
    }

    internal fun addAuthenticated(account: Account) {
        require(account.authenticated) { "Only authenticated accounts can be added" }
        change { s ->
            val rest = s.accounts.filter { it.id != account.id }
            AccountState(rest + account, s.activeId ?: account.id)
        }
    }
}
