package com.flosync.smarthome.ui.auth

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WifiPassword
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flosync.smarthome.R
import com.flosync.smarthome.ui.common.AppBackground
import com.flosync.smarthome.ui.common.FloSyncLogoMark
import com.flosync.smarthome.ui.common.FloSyncWordmark
import com.flosync.smarthome.ui.theme.FloSyncTheme

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit,
    onStartHubOnboarding: () -> Unit = {},
    onStartQrWifiChange: () -> Unit = {},
    authViewModel: AuthViewModel = viewModel()
) {
    val uiState by authViewModel.uiState.collectAsState()
    val context = LocalContext.current
    var showForgotPasswordDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.isAuthenticated) {
        if (uiState.isAuthenticated) {
            onAuthSuccess()
        }
    }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            authViewModel.onEvent(AuthEvent.ClearFeedback)
        }
    }

    LaunchedEffect(uiState.infoMessage) {
        uiState.infoMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            authViewModel.onEvent(AuthEvent.ClearFeedback)
        }
    }

    if (showForgotPasswordDialog) {
        ForgotPasswordDialog(
            initialEmail = uiState.emailOrPhone,
            isSending = uiState.isSendingReset,
            onDismiss = { showForgotPasswordDialog = false },
            onSendReset = { email ->
                authViewModel.onEvent(AuthEvent.SendPasswordReset(email))
                showForgotPasswordDialog = false
            }
        )
    }

    AppBackground {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                FloSyncLogoMark(size = 72.dp)

                Spacer(modifier = Modifier.height(14.dp))

                FloSyncWordmark(fontSize = 40.sp)

                Spacer(modifier = Modifier.height(4.dp))

                AnimatedContent(
                    targetState = uiState.isLoginScreen,
                    transitionSpec = {
                        fadeIn(tween(220, 80)) togetherWith fadeOut(tween(140))
                    },
                    label = "auth_subtitle_animation"
                ) { isLogin ->
                    Text(
                        text = if (isLogin) "Welcome back to your smart water hub" else "Register your FloSync Hub",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(28.dp))

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    tonalElevation = 1.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        AnimatedVisibility(
                            visible = !uiState.isLoginScreen,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                AuthTextField(
                                    value = uiState.fullName,
                                    onValueChange = { authViewModel.onEvent(AuthEvent.FullNameChanged(it)) },
                                    label = "Full Name",
                                    leadingIcon = Icons.Filled.Person,
                                    testTag = "auth_fullname_input"
                                )
                                AuthTextField(
                                    value = uiState.phoneNumber,
                                    onValueChange = { authViewModel.onEvent(AuthEvent.PhoneNumberChanged(it)) },
                                    label = "Phone Number",
                                    leadingIcon = Icons.Filled.Phone,
                                    keyboardType = KeyboardType.Phone,
                                    testTag = "auth_phone_input"
                                )
                                AuthTextField(
                                    value = uiState.deviceSerialNumber,
                                    onValueChange = { authViewModel.onEvent(AuthEvent.DeviceSerialChanged(it)) },
                                    label = "Hub Serial Number",
                                    leadingIcon = Icons.Filled.Router,
                                    supportingText = "Power on your Hub and connect it to Wi-Fi first so it registers as ready to claim.",
                                    testTag = "auth_hub_serial_input"
                                )
                            }
                        }

                        AuthTextField(
                            value = uiState.emailOrPhone,
                            onValueChange = { authViewModel.onEvent(AuthEvent.EmailOrPhoneChanged(it)) },
                            label = "Email Address",
                            leadingIcon = Icons.Filled.Email,
                            keyboardType = KeyboardType.Email,
                            testTag = "auth_email_input"
                        )

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            AuthTextField(
                                value = uiState.password,
                                onValueChange = { authViewModel.onEvent(AuthEvent.PasswordChanged(it)) },
                                label = "Password",
                                leadingIcon = Icons.Filled.Lock,
                                isPassword = true,
                                testTag = "auth_password_input"
                            )

                            if (uiState.isLoginScreen) {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Text(
                                        text = "Forgot Password?",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { showForgotPasswordDialog = true }
                                            .padding(horizontal = 6.dp, vertical = 6.dp)
                                            .testTag("auth_forgot_password_button")
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = { authViewModel.onEvent(AuthEvent.Submit) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("auth_submit_button"),
                            enabled = !uiState.isLoading,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            if (uiState.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.5.dp
                                )
                            } else {
                                AnimatedContent(
                                    targetState = uiState.isLoginScreen,
                                    transitionSpec = {
                                        fadeIn(tween(220, 80)) togetherWith fadeOut(tween(140))
                                    },
                                    label = "auth_button_text"
                                ) { isLogin ->
                                    Text(
                                        text = if (isLogin) "Sign In" else "Create Account",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                OutlinedButton(
                    onClick = onStartHubOnboarding,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("auth_qr_signup_button"),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "New Hub? Scan QR to Sign Up",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                FilledTonalButton(
                    onClick = onStartQrWifiChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("auth_qr_wifi_change_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.WifiPassword,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Change Hub Wi-Fi via QR",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                AuthScreenToggler(isLoginScreen = uiState.isLoginScreen) {
                    if (uiState.isLoginScreen) {
                        onStartHubOnboarding()
                    } else {
                        authViewModel.onEvent(AuthEvent.ToggleScreen)
                    }
                }
            }
        }
    }
}

@Composable
fun AuthScreenToggler(isLoginScreen: Boolean, onClick: () -> Unit) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val text = if (isLoginScreen) {
        buildAnnotatedString {
            append("Don't have an account? ")
            withStyle(style = SpanStyle(color = primaryColor, fontWeight = FontWeight.Bold)) {
                append("Sign Up")
            }
        }
    } else {
        buildAnnotatedString {
            append("Already have an account? ")
            withStyle(style = SpanStyle(color = primaryColor, fontWeight = FontWeight.Bold)) {
                append("Sign In")
            }
        }
    }

    TextButton(
        onClick = onClick,
        modifier = Modifier.testTag("auth_mode_toggle_button")
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun AuthTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    leadingIcon: ImageVector,
    isPassword: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    supportingText: String? = null,
    testTag: String
) {
    var passwordVisible by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        label = { Text(label) },
        supportingText = supportingText?.let { text ->
            { Text(text = text, style = MaterialTheme.typography.bodySmall) }
        },
        leadingIcon = {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null
            )
        },
        trailingIcon = if (isPassword) {
            {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = stringResource(R.string.cd_toggle_password_visibility)
                    )
                }
            }
        } else {
            null
        },
        shape = RoundedCornerShape(16.dp),
        singleLine = true,
        visualTransformation = if (isPassword && !passwordVisible) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isPassword) KeyboardType.Password else keyboardType
        )
    )
}

@Composable
private fun ForgotPasswordDialog(
    initialEmail: String,
    isSending: Boolean,
    onDismiss: () -> Unit,
    onSendReset: (String) -> Unit
) {
    var email by remember { mutableStateOf(initialEmail) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.Email,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text("Reset Password", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Enter your registered FloSync email and we'll send a password reset link.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email Address") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("forgot_password_email_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSendReset(email) },
                enabled = !isSending && email.isNotBlank(),
                modifier = Modifier.testTag("forgot_password_send_button")
            ) {
                Text(if (isSending) "Sending..." else "Send Reset Link")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun AuthScreenPreview() {
    FloSyncTheme(darkTheme = false, dynamicColor = false) {
        AuthScreen(onAuthSuccess = {})
    }
}
