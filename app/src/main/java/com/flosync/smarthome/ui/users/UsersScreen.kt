package com.flosync.smarthome.ui.users

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun UsersScreen(
    usersViewModel: UsersViewModel = viewModel()
) {
    val uiState by usersViewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(uiState.error) {
        uiState.error?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }

    if (uiState.isAddUserDialogVisible) {
        AddUserDialog(
            onDismiss = { usersViewModel.onEvent(UsersEvent.ToggleAddUserDialog) },
            onAddUser = { fullName, email, pass ->
                usersViewModel.onEvent(UsersEvent.AddUser(fullName, email, pass))
            }
        )
    }

    Scaffold(
        floatingActionButton = {
            if (uiState.isAdmin) {
                FloatingActionButton(onClick = { usersViewModel.onEvent(UsersEvent.ToggleAddUserDialog) }) {
                    Icon(Icons.Default.Add, contentDescription = "Add User")
                }
            }
        }
    ) { paddingValues ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            color = Color.Transparent
        ) {
            if (uiState.isLoading) {
                Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (!uiState.isAdmin) {
                Box(contentAlignment = Alignment.Center) { Text("You do not have admin privileges.") }
            } else if (uiState.subUsers.isEmpty()) {
                Box(contentAlignment = Alignment.Center) { Text("No sub-users found. Tap '+' to add one.") }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(uiState.subUsers) { user ->
                        UserItem(user)
                    }
                }
            }
        }
    }
}

@Composable
fun UserItem(user: SubUser) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(user.fullName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("Email: ${user.email}", style = MaterialTheme.typography.bodyMedium)
            Text("Device: ${user.deviceSerialNumber}", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddUserDialog(
    onDismiss: () -> Unit,
    onAddUser: (String, String, String) -> Unit
) {
    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add New User") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = fullName, onValueChange = { fullName = it }, label = { Text("Full Name") })
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") })
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                // --- THIS IS THE FIX ---
                // Add validation before sending the event to the ViewModel.
                if (fullName.isNotBlank() && email.isNotBlank() && password.isNotBlank()) {
                    onAddUser(fullName, email, password)
                } else {
                    Toast.makeText(context, "Please fill all fields.", Toast.LENGTH_SHORT).show()
                }
            }) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
