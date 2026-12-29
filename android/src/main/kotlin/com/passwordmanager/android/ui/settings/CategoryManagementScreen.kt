package com.passwordmanager.android.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.passwordmanager.android.R
import com.passwordmanager.android.ui.components.ScreenTopBar
import com.passwordmanager.android.ui.components.screenPadding
import com.passwordmanager.android.ui.theme.spacing

@Composable
fun CategoryManagementScreen(
    onBack: () -> Unit,
    viewModel: CategoryManagementViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.load()
    }

    var showDeleteDialog by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            ScreenTopBar(stringResource(R.string.settings_manage_categories), onBack)
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .screenPadding(padding)
                .padding(horizontal = MaterialTheme.spacing.screenEdge)
        ) {
            // Add category row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = state.newCategoryName,
                    onValueChange = { viewModel.updateNewCategoryName(it) },
                    label = { Text(stringResource(R.string.category_new)) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    isError = state.error != null,
                    supportingText = state.error?.let { { Text(stringResource(errorText(it))) } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { viewModel.addCategory() })
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(onClick = { viewModel.addCategory() }) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.category_add))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(state.categories) { category ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = category,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { showDeleteDialog = category }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = stringResource(R.string.common_delete) + ", " + category,
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    // Delete confirmation dialog
    showDeleteDialog?.let { category ->
        AlertDialog(
            onDismissRequest = { showDeleteDialog = null },
            title = { Text(stringResource(R.string.category_delete_confirm)) },
            text = { Text(category) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeCategory(category)
                    showDeleteDialog = null
                }) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

private fun errorText(error: String): Int = when (error) {
    "category_name_too_long" -> R.string.category_name_too_long
    "category_already_exists" -> R.string.category_already_exists
    else -> R.string.category_name_required
}
