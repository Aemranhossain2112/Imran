package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.UrlPreferencesRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class WebAppViewModel(
    private val urlRepository: UrlPreferencesRepository,
) : ViewModel() {

    private val initialUrl = urlRepository.loadHomeUrl()

    private val _uiState = MutableStateFlow(
        WebAppUiState(
            homeUrl = initialUrl,
            currentUrl = initialUrl,
            isLoading = true,
        ),
    )
    val uiState: StateFlow<WebAppUiState> = _uiState.asStateFlow()

    private val _commands = MutableSharedFlow<WebAppCommand>(extraBufferCapacity = 8)
    val commands: SharedFlow<WebAppCommand> = _commands.asSharedFlow()

    private var googleBannerDismissedForCurrentHost = false

    fun onPageStarted(url: String, canGoBack: Boolean, canGoForward: Boolean) {
        val isGoogleAuth = isGoogleAccountsHost(url)
        if (!isGoogleAuth) {
            googleBannerDismissedForCurrentHost = false
        }
        _uiState.update { state ->
            state.copy(
                currentUrl = url,
                isLoading = true,
                errorState = null,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                showGoogleSignInBanner = isGoogleAuth && !googleBannerDismissedForCurrentHost,
            )
        }
    }

    fun onPageFinished(url: String, title: String, canGoBack: Boolean, canGoForward: Boolean) {
        val isGoogleAuth = isGoogleAccountsHost(url)
        _uiState.update { state ->
            state.copy(
                currentUrl = url.ifBlank { state.currentUrl },
                pageTitle = title.ifBlank { state.pageTitle },
                progress = 100,
                isLoading = false,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                showGoogleSignInBanner = isGoogleAuth && !googleBannerDismissedForCurrentHost,
            )
        }
    }

    fun onProgressChanged(progress: Int) {
        _uiState.update { state ->
            state.copy(
                progress = progress.coerceIn(0, 100),
                isLoading = progress < 100,
            )
        }
    }

    fun onTitleReceived(title: String) {
        if (title.isBlank()) return
        _uiState.update { state -> state.copy(pageTitle = title) }
    }

    fun onHistoryChanged(canGoBack: Boolean, canGoForward: Boolean) {
        _uiState.update { state ->
            state.copy(canGoBack = canGoBack, canGoForward = canGoForward)
        }
    }

    fun onMainFrameError(failingUrl: String, errorCode: Int, description: String) {
        _uiState.update { state ->
            state.copy(
                isLoading = false,
                progress = 100,
                errorState = PageErrorState.Offline(
                    failingUrl = failingUrl.ifBlank { state.currentUrl },
                    errorCode = errorCode,
                    description = description,
                ),
            )
        }
    }

    fun onMainFrameHttpError(failingUrl: String, statusCode: Int, reasonPhrase: String) {
        if (statusCode < 400) return
        val error = if (statusCode == 401 || statusCode == 403) {
            PageErrorState.AuthRequired(
                failingUrl = failingUrl,
                statusCode = statusCode,
            )
        } else {
            PageErrorState.Generic(
                failingUrl = failingUrl,
                statusCode = statusCode,
                detail = reasonPhrase.ifBlank { "HTTP $statusCode" },
            )
        }
        _uiState.update { state ->
            state.copy(
                isLoading = false,
                progress = 100,
                errorState = error,
            )
        }
    }

    fun onSslError(failingUrl: String) {
        _uiState.update { state ->
            state.copy(
                isLoading = false,
                progress = 100,
                errorState = PageErrorState.SslFailed(
                    failingUrl = failingUrl.ifBlank { state.currentUrl },
                ),
            )
        }
    }

    fun dismissGoogleSignInBanner() {
        googleBannerDismissedForCurrentHost = true
        _uiState.update { it.copy(showGoogleSignInBanner = false) }
    }

    fun openEditUrlDialog() {
        _uiState.update { it.copy(isEditUrlDialogOpen = true) }
    }

    fun closeEditUrlDialog() {
        _uiState.update { it.copy(isEditUrlDialogOpen = false) }
    }

    fun saveHomeUrl(validatedUrl: String) {
        urlRepository.saveHomeUrl(validatedUrl)
        googleBannerDismissedForCurrentHost = false
        _uiState.update { state ->
            state.copy(
                homeUrl = validatedUrl,
                currentUrl = validatedUrl,
                pageTitle = "",
                errorState = null,
                isEditUrlDialogOpen = false,
                isLoading = true,
                progress = 0,
            )
        }
        emitCommand(WebAppCommand.LoadUrl(validatedUrl))
    }

    fun resetHomeUrl() {
        val defaultUrl = urlRepository.resetHomeUrl()
        googleBannerDismissedForCurrentHost = false
        _uiState.update { state ->
            state.copy(
                homeUrl = defaultUrl,
                currentUrl = defaultUrl,
                pageTitle = "",
                errorState = null,
                isEditUrlDialogOpen = false,
                isLoading = true,
                progress = 0,
            )
        }
        emitCommand(WebAppCommand.LoadUrl(defaultUrl))
    }

    fun requestReloadOrStop() {
        if (_uiState.value.isLoading) {
            emitCommand(WebAppCommand.Stop)
            _uiState.update { it.copy(isLoading = false, progress = 100) }
        } else {
            _uiState.update { it.copy(errorState = null, isLoading = true, progress = 10) }
            emitCommand(WebAppCommand.Reload)
        }
    }

    fun requestRetry() {
        val targetUrl = _uiState.value.errorState?.failingUrl ?: _uiState.value.currentUrl
        _uiState.update { it.copy(errorState = null, isLoading = true, progress = 10) }
        emitCommand(WebAppCommand.LoadUrl(targetUrl))
    }

    fun requestGoHome() {
        val home = _uiState.value.homeUrl
        googleBannerDismissedForCurrentHost = false
        _uiState.update { it.copy(errorState = null, isLoading = true, progress = 10) }
        emitCommand(WebAppCommand.LoadUrl(home))
    }

    fun requestGoBack() {
        emitCommand(WebAppCommand.GoBack)
    }

    fun requestGoForward() {
        emitCommand(WebAppCommand.GoForward)
    }

    private fun emitCommand(command: WebAppCommand) {
        viewModelScope.launch {
            _commands.emit(command)
        }
    }

    class Factory(
        private val urlRepository: UrlPreferencesRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(WebAppViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return WebAppViewModel(urlRepository) as T
        }
    }
}
