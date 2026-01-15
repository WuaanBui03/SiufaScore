package com.jerry.ronaldo.siufascore.presentation.auth

import android.content.Context
import androidx.lifecycle.viewModelScope
import com.jerry.ronaldo.siufascore.base.BaseViewModel
import com.jerry.ronaldo.siufascore.domain.usecase.auth.AuthUseCases
import com.jerry.ronaldo.siufascore.utils.AuthException
import com.jerry.ronaldo.siufascore.utils.AuthResult
import com.jerry.ronaldo.siufascore.utils.AuthValidator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class SignInViewModel @Inject constructor(
    private val authUseCases: AuthUseCases
) : BaseViewModel<AuthIntent, SignInUiState, AuthUiEvent>() {

    private val _uiState = MutableStateFlow(SignInUiState())
    override val uiState: StateFlow<SignInUiState> = _uiState.asStateFlow()

    private fun updateState(update: (SignInUiState) -> SignInUiState) {
        _uiState.value = update(_uiState.value)
    }

    override suspend fun processIntent(intent: AuthIntent) {
        when (intent) {
            is AuthIntent.UpdateEmail -> updateEmail(intent.email)
            is AuthIntent.UpdatePassword -> updatePassword(intent.password)
            is AuthIntent.TogglePasswordVisibility -> togglePasswordVisibility()
            is AuthIntent.SignInWithEmail -> signInWithEmail()
            is AuthIntent.SignInWithGoogle -> signInWithGoogle(intent.context)
            is AuthIntent.SignInWithFacebook -> signInWithFacebook()
            is AuthIntent.SendPasswordReset -> sendPasswordReset(intent.email)
            is AuthIntent.ClearError -> clearError()
            is AuthIntent.NavigateToSignUp -> sendEvent(AuthUiEvent.NavigateToSignUp)
            else -> {}
        }
    }

    private fun updateEmail(email: String) {
        val validation = validateEmail(email)
        updateState { it.copy(
            email = email,
            emailValidation = validation,
            isFormValid = validation.isValid && it.passwordValidation.isValid
        )}
    }

    private fun updatePassword(password: String) {
        val validation = validatePassword(password)
        updateState { it.copy(
            password = password,
            passwordValidation = validation,
            isFormValid = it.emailValidation.isValid && validation.isValid
        )}
    }

    private fun togglePasswordVisibility() {
        updateState { it.copy(isPasswordVisible = !it.isPasswordVisible) }
    }

    private fun signInWithEmail() {
        viewModelScope.launch {
            val state = _uiState.value

            if (!state.isFormValid) {
                sendEvent(AuthUiEvent.ShowError("Please fill in all fields correctly"))
                return@launch
            }

            updateState { it.copy(isLoading = true, error = null) }

            try {
                when (val result = authUseCases.signInWithEmail(state.email.trim(), state.password)) {
                    is AuthResult.AuthenticatedSuccess -> {
                        updateState { it.copy(isLoading = false, error = null) }
                        if (result.user.isEmailVerified) {
                            sendEvent(AuthUiEvent.NavigateToHome)
                        } else {
                            sendEvent(AuthUiEvent.ShowEmailVerificationDialog)
                        }
                    }
                    is AuthResult.Error -> {
                        val msg = mapAuthExceptionToMessage(result.exception)
                        updateState { it.copy(error = msg, isLoading = false) }
                        sendEvent(AuthUiEvent.ShowError(msg))
                    }
                    AuthResult.Unauthenticated -> {
                        updateState { it.copy(isLoading = false) }
                        sendEvent(AuthUiEvent.ShowError("Authentication failed"))
                    }
                    else -> {}
                }
            } catch (e: Exception) {
                updateState { it.copy(isLoading = false, error = e.message) }
                sendEvent(AuthUiEvent.ShowError(e.message ?: "An error occurred"))
            }
        }
    }

    private fun signInWithGoogle(context: Context) {
        viewModelScope.launch {
            updateState { it.copy(isLoading = true, error = null) }

            try {
                when (val result = authUseCases.signInWithGoogle(context)) {
                    is AuthResult.AuthenticatedSuccess -> {
                        updateState { it.copy(isLoading = false) }
                        sendEvent(AuthUiEvent.NavigateToHome)
                    }
                    is AuthResult.Error -> {
                        val msg = mapAuthExceptionToMessage(result.exception)
                        updateState { it.copy(error = msg, isLoading = false) }
                        Timber.e("Google Sign-In Error: $msg")
                        sendEvent(AuthUiEvent.ShowError(msg))
                    }
                    else -> updateState { it.copy(isLoading = false) }
                }
            } catch (e: Exception) {
                updateState { it.copy(isLoading = false, error = e.message) }
                sendEvent(AuthUiEvent.ShowError(e.message ?: "An error occurred"))
            }
        }
    }

    private fun signInWithFacebook() {
        // Facebook Sign-In flow handled in UI layer
    }

    private fun sendPasswordReset(email: String) {
        viewModelScope.launch {
            updateState { it.copy(isLoading = true) }

            val result = authUseCases.sendPasswordReset(email)
            updateState { it.copy(isLoading = false) }

            if (result.isSuccess) {
                sendEvent(AuthUiEvent.ShowSuccess("Password reset email sent"))
            } else {
                val error = result.exceptionOrNull()?.message ?: "Failed to send reset email"
                sendEvent(AuthUiEvent.ShowError(error))
            }
        }
    }

    private fun clearError() {
        updateState { it.copy(error = null) }
    }

    private fun validateEmail(email: String): ValidationState {
        val result = AuthValidator.validateEmail(email)
        return if (result.isValid) {
            ValidationState.success()
        } else {
            ValidationState.error(result.errorMessage ?: "Invalid email")
        }
    }

    private fun validatePassword(password: String): ValidationState {
        return if (password.isNotEmpty()) {
            ValidationState.success()
        } else {
            ValidationState.error("Password is required")
        }
    }

    private fun mapAuthExceptionToMessage(exception: AuthException): String {
        return when (exception) {
            is AuthException.InvalidCredentials -> "Invalid email or password"
            is AuthException.UserNotFound -> "No account found with this email"
            is AuthException.NetworkError -> "Network error. Please check your connection"
            is AuthException.CancelledByUser -> "Sign in was cancelled"
            is AuthException.Unknown -> exception.message
            else -> "An error occurred. Please try again"
        }
    }
}