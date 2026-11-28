package pro.d3stiny.lunex.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import pro.d3stiny.lunex.AccountManager
import pro.d3stiny.lunex.AccountState

@Composable
fun AccountsDialog(state: AccountState, onDismiss: () -> Unit) {
    var showInfo by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Accounts") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.accounts.isEmpty()) {
                    Text(
                        text = "No accounts yet. You are not signed in.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.accounts.forEach { account ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(account.displayName)
                            val active = if (account.id == state.activeId) " · Active" else ""
                            Text(
                                text = account.type.label + active,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (account.id != state.activeId) {
                            TextButton(onClick = { AccountManager.setActive(account.id) }) {
                                Text("Switch")
                            }
                        }
                        TextButton(onClick = { AccountManager.remove(account.id) }) {
                            Text("Remove")
                        }
                    }
                }
                HorizontalDivider()
                Button(
                    onClick = { showInfo = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.accounts.isEmpty()) "Sign in with Microsoft" else "Add another account")
                    Spacer(Modifier.width(8.dp))
                    Text("COMING SOON", style = MaterialTheme.typography.labelSmall)
                }
                if (showInfo) {
                    Text(
                        text = "Microsoft sign-in is not available yet. Lunex does not create " +
                            "accounts, collect passwords or pretend to be signed in.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                OutlinedButton(
                    onClick = { runCatching { uriHandler.openUri("https://signup.live.com/") } },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Create a Microsoft account")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
