package com.example.ui

import android.net.Uri

object WebViewDefaults {
    const val DEFAULT_APP_URL =
        "https://ais-dev-cljbx4wcko5prrtq3gd5ok-183534993851.asia-northeast1.run.app/"
}

sealed interface PageErrorState {
    val failingUrl: String

    data class AuthRequired(
        override val failingUrl: String,
        val statusCode: Int,
    ) : PageErrorState

    data class Offline(
        override val failingUrl: String,
        val errorCode: Int,
        val description: String,
    ) : PageErrorState

    data class SslFailed(
        override val failingUrl: String,
    ) : PageErrorState

    data class Generic(
        override val failingUrl: String,
        val statusCode: Int? = null,
        val detail: String,
    ) : PageErrorState
}

data class WebAppUiState(
    val homeUrl: String = WebViewDefaults.DEFAULT_APP_URL,
    val currentUrl: String = WebViewDefaults.DEFAULT_APP_URL,
    val pageTitle: String = "",
    val progress: Int = 0,
    val isLoading: Boolean = true,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val errorState: PageErrorState? = null,
    val showGoogleSignInBanner: Boolean = false,
    val isEditUrlDialogOpen: Boolean = false,
) {
    val currentHost: String
        get() = extractHost(currentUrl).ifBlank { extractHost(homeUrl) }

    val isSecureConnection: Boolean
        get() = currentUrl.startsWith("https://", ignoreCase = true)

    val displayTitle: String
        get() = pageTitle.trim().ifBlank { currentHost.ifBlank { "Web App" } }
}

sealed interface WebAppCommand {
    data class LoadUrl(val url: String) : WebAppCommand
    data object Reload : WebAppCommand
    data object Stop : WebAppCommand
    data object GoBack : WebAppCommand
    data object GoForward : WebAppCommand
}

fun extractHost(rawUrl: String): String {
    return runCatching { Uri.parse(rawUrl).host.orEmpty() }.getOrDefault("")
}

fun normalizeAndValidateHttpsUrl(rawInput: String): String? {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return null
    val candidate = if ("://" !in trimmed) "https://$trimmed" else trimmed
    val uri = runCatching { Uri.parse(candidate) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    val host = uri.host?.trim().orEmpty()
    if (scheme != "https" || host.isEmpty() || !host.contains(".")) return null
    return uri.toString()
}

fun isGoogleAccountsHost(url: String): Boolean {
    val host = extractHost(url).lowercase()
    return host == "accounts.google.com" || host.endsWith(".accounts.google.com")
}
