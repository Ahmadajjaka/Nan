package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.AuthRepository
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUiState(
    val currentUser: FirebaseUser? = null,
    val isLoading: Boolean = false,
    val isAttemptingAutoSignIn: Boolean = false,
    val errorMessage: String? = null
)

class LoginViewModel(
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LoginUiState(currentUser = authRepository.currentUser)
    )
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private var autoSignInTried = false

    init {
        viewModelScope.launch {
            authRepository.observeAuthState().collect { user ->
                _uiState.update { state ->
                    state.copy(
                        currentUser = user,
                        isLoading = if (user != null) false else state.isLoading
                    )
                }
            }
        }
    }

    fun attemptAutoSignInIfNeeded() {
        if (autoSignInTried || _uiState.value.currentUser != null) return
        autoSignInTried = true
        viewModelScope.launch {
            _uiState.update { it.copy(isAttemptingAutoSignIn = true) }
            authRepository.attemptAutoSignIn(viewModelScope)
            _uiState.update { it.copy(isAttemptingAutoSignIn = false) }
        }
    }

    fun signInWithGoogle(activityContext: Context) {
        if (_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = authRepository.signInWithGoogle(activityContext, viewModelScope)
            result.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.localizedMessage ?: "تعذّر تسجيل الدخول بحساب Google"
                    )
                }
            }.onSuccess { user ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        currentUser = user ?: authRepository.currentUser
                    )
                }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun signOut() {
        viewModelScope.launch {
            authRepository.signOut(viewModelScope)
        }
    }

    companion object {
        fun factory(authRepository: AuthRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return LoginViewModel(authRepository) as T
                }
            }
    }
}
