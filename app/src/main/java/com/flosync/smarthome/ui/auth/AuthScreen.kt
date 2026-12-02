package com.flosync.smarthome.ui.auth

import android.graphics.BlurMaskFilter
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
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
import com.flosync.smarthome.ui.theme.*
import kotlin.math.min

// Data class is unchanged
data class Blob(
    val color: Color,
    val initialX: Float,
    val initialY: Float,
    val xAmplitude: Float,
    val yAmplitude: Float,
    val delay: Int
)

@Composable
fun AuthScreen(
    // NEW: Parameters to handle successful authentication
    onAuthSuccess: () -> Unit,
    // NEW: Get an instance of our ViewModel
    authViewModel: AuthViewModel = viewModel()
) {
    // NEW: Collect the UI state from the ViewModel
    val uiState by authViewModel.uiState.collectAsState()
    val context = LocalContext.current

    // NEW: Effect to handle navigation on success
    LaunchedEffect(uiState.isAuthenticated) {
        if (uiState.isAuthenticated) {
            onAuthSuccess()
        }
    }

    // NEW: Effect to show error messages as Toasts
    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
        }
    }

    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp
    val screenHeight = configuration.screenHeightDp

    val blobs = listOf(
        Blob(CyanGlow, 0.1f, 0.1f, 0.3f, 0.2f, 0),
        Blob(BlueGlow, 0.9f, 0.2f, 0.2f, 0.4f, 2000),
        Blob(IndigoGlow, 0.3f, 0.8f, 0.3f, 0.3f, 4000)
    )

    val backgroundColor = if (isSystemInDarkTheme()) AppBackgroundDark else AppBackgroundLight

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = backgroundColor
    ) {
        Box(modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
        ) {
            AnimatedBlobBackground(blobs = blobs, screenWidth = screenWidth, screenHeight = screenHeight)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                GradientText()
                Spacer(modifier = Modifier.height(8.dp))

                AnimatedContent(
                    targetState = uiState.isLoginScreen, // Use state from ViewModel
                    transitionSpec = {
                        fadeIn(animationSpec = tween(300, 150)) togetherWith
                                fadeOut(animationSpec = tween(150))
                    }, label = "title_text_animation"
                ) { isLogin ->
                    Text(
                        text = if (isLogin) "Welcome Back" else "Create Account",
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        fontSize = 18.sp
                    )
                }

                Spacer(modifier = Modifier.height(48.dp))

                AnimatedVisibility(
                    visible = !uiState.isLoginScreen, // Use state from ViewModel
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column {
                        FrostedGlassTextField(
                            value = uiState.fullName, // Use state from ViewModel
                            onValueChange = { authViewModel.onEvent(AuthEvent.FullNameChanged(it)) }, // Send event
                            label = "Full Name"
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        FrostedGlassTextField(
                            value = uiState.phoneNumber, // Use state from ViewModel
                            onValueChange = { authViewModel.onEvent(AuthEvent.PhoneNumberChanged(it)) }, // Send event
                            label = "Phone Number",
                            keyboardType = KeyboardType.Phone
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        FrostedGlassTextField(
                            value = uiState.deviceSerialNumber, // Use state from ViewModel
                            onValueChange = { authViewModel.onEvent(AuthEvent.DeviceSerialChanged(it)) }, // Send event
                            label = "Device Serial Number"
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        FrostedGlassTextField(
                            value = uiState.sonarSerialNumber, // Use state from ViewModel
                            onValueChange = { authViewModel.onEvent(AuthEvent.SonarSerialChanged(it)) }, // Send event
                            label = "Sonar Serial Number (Optional)"
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }

                FrostedGlassTextField(
                    value = uiState.emailOrPhone, // Use state from ViewModel
                    onValueChange = { authViewModel.onEvent(AuthEvent.EmailOrPhoneChanged(it)) }, // Send event
                    label = "Email Address" // Firebase phone auth is complex, so we'll stick to email for now
                )
                Spacer(modifier = Modifier.height(16.dp))
                FrostedGlassTextField(
                    value = uiState.password, // Use state from ViewModel
                    onValueChange = { authViewModel.onEvent(AuthEvent.PasswordChanged(it)) }, // Send event
                    label = "Password",
                    isPassword = true
                )
                Spacer(modifier = Modifier.height(32.dp))

                Button(
                    onClick = { authViewModel.onEvent(AuthEvent.Submit) }, // Send event
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !uiState.isLoading, // Disable button when loading
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanGlow.copy(alpha = 0.8f)
                    )
                ) {
                    if (uiState.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        AnimatedContent(
                            targetState = uiState.isLoginScreen,
                            transitionSpec = {
                                fadeIn(animationSpec = tween(300, 150)) togetherWith
                                        fadeOut(animationSpec = tween(150))
                            }, label = "button_text_animation"
                        ) { isLogin ->
                            Text(
                                text = if (isLogin) "Login" else "Sign Up",
                                modifier = Modifier.padding(vertical = 8.dp),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))

                AuthScreenToggler(isLoginScreen = uiState.isLoginScreen) {
                    authViewModel.onEvent(AuthEvent.ToggleScreen) // Send event
                }
            }
        }
    }
}

@Composable
fun AuthScreenToggler(isLoginScreen: Boolean, onClick: () -> Unit) {
    val text = if (isLoginScreen) {
        buildAnnotatedString {
            append("Don't have an account? ")
            withStyle(style = SpanStyle(color = CyanGlow, fontWeight = FontWeight.Bold)) {
                append("Sign Up")
            }
        }
    } else {
        buildAnnotatedString {
            append("Already have an account? ")
            withStyle(style = SpanStyle(color = CyanGlow, fontWeight = FontWeight.Bold)) {
                append("Login")
            }
        }
    }

    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        textAlign = TextAlign.Center,
        modifier = Modifier.clickable(onClick = onClick)
    )
}


@Composable
fun GradientText() {
    val gradientColors = listOf(CyanGlow, BlueGlow)
    Text(
        text = "FloSync",
        style = TextStyle(
            brush = Brush.linearGradient(colors = gradientColors),
            fontSize = 60.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FrostedGlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    isPassword: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    val textFieldColors = if (isSystemInDarkTheme()) {
        Color.White.copy(alpha = 0.1f) to Color.White.copy(alpha = 0.7f)
    } else {
        Color.Black.copy(alpha = 0.1f) to Color.Black.copy(alpha = 0.5f)
    }

    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(textFieldColors.first),
        label = { Text(label) },
        shape = RoundedCornerShape(12.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            cursorColor = CyanGlow,
            focusedLabelColor = CyanGlow,
            unfocusedLabelColor = textFieldColors.second
        ),
        singleLine = true,
        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType)
    )
}


@Composable
fun AnimatedBlobBackground(blobs: List<Blob>, screenWidth: Int, screenHeight: Int) {
    val infiniteTransition = rememberInfiniteTransition(label = "blob_transition")
    val progress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ), label = "blob_progress"
    )

    val density = LocalDensity.current
    val blurRadius = with(density) { 200f }
    val blobAlpha = if (isSystemInDarkTheme()) 0.5f else 0.8f

    Canvas(modifier = Modifier.fillMaxSize()) {
        val paint = Paint().asFrameworkPaint().apply {
            isAntiAlias = true
            maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)
        }

        blobs.forEach { blob ->
            val x = blob.initialX * screenWidth + (kotlin.math.sin(progress * 2 * Math.PI + blob.delay) * blob.xAmplitude * screenWidth)
            val y = blob.initialY * screenHeight + (kotlin.math.cos(progress * 2 * Math.PI + blob.delay) * blob.yAmplitude * screenHeight)
            val radius = min(screenWidth, screenHeight) * 0.4f

            drawIntoCanvas { canvas ->
                paint.color = blob.color.copy(alpha = blobAlpha).toArgb()
                canvas.nativeCanvas.drawCircle(
                    x.toFloat(),
                    y.toFloat(),
                    radius,
                    paint
                )
            }
        }
    }
}


@Preview(showBackground = true, showSystemUi = true)
@Composable
fun AuthScreenPreview() {
    // We pass a dummy function for the preview
    FloSyncTheme {
        AuthScreen(onAuthSuccess = {})
    }
}
