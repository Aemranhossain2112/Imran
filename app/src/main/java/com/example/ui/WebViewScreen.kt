package com.example.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import kotlinx.coroutines.launch

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewScreen(
    viewModel: WebAppViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val copiedLabel = stringResource(R.string.label_copied)
    val noBrowserLabel = stringResource(R.string.label_no_browser)
    val shareTitle = stringResource(R.string.title_share_link)

    val surfaceBackgroundArgb = MaterialTheme.colorScheme.background.toArgb()

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var webViewGeneration by remember { mutableIntStateOf(0) }
    var pendingReloadUrl by remember { mutableStateOf<String?>(null) }
    var filePathCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val callback = filePathCallback ?: return@rememberLauncherForActivityResult
        val uris = if (result.resultCode == Activity.RESULT_OK) {
            WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        } else {
            null
        }
        callback.onReceiveValue(uris)
        filePathCallback = null
    }

    val openExternal: (String) -> Unit = remember(context, noBrowserLabel) {
        { url ->
            val opened = launchExternalUrl(context, url)
            if (!opened) {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(noBrowserLabel)
                }
            }
        }
    }

    val shareUrl: (String) -> Unit = remember(context, shareTitle) {
        { url ->
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, url)
            }
            val chooser = Intent.createChooser(sendIntent, shareTitle)
            runCatching { context.startActivity(chooser) }
        }
    }

    val copyUrl: (String) -> Unit = remember(context, copiedLabel) {
        { url ->
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("url", url))
            coroutineScope.launch {
                snackbarHostState.showSnackbar(copiedLabel)
            }
        }
    }

    BackHandler(enabled = uiState.canGoBack) {
        val webView = webViewRef
        if (webView != null && webView.canGoBack()) {
            webView.goBack()
            viewModel.onHistoryChanged(webView.canGoBack(), webView.canGoForward())
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.commands.collect { command ->
            val webView = webViewRef
            when (command) {
                is WebAppCommand.LoadUrl -> {
                    if (webView != null) {
                        webView.loadUrl(command.url)
                    } else {
                        pendingReloadUrl = command.url
                        webViewGeneration += 1
                    }
                }
                WebAppCommand.Reload -> {
                    if (webView != null) {
                        webView.reload()
                    } else {
                        pendingReloadUrl = uiState.currentUrl.ifBlank { uiState.homeUrl }
                        webViewGeneration += 1
                    }
                }
                WebAppCommand.Stop -> webView?.stopLoading()
                WebAppCommand.GoBack -> if (webView?.canGoBack() == true) webView.goBack()
                WebAppCommand.GoForward -> if (webView?.canGoForward() == true) webView.goForward()
            }
        }
    }

    DisposableEffect(lifecycleOwner, webViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> webViewRef?.onResume()
                Lifecycle.Event.ON_PAUSE -> {
                    webViewRef?.onPause()
                    CookieManager.getInstance().flush()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(webViewGeneration) {
        onDispose {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
            CookieManager.getInstance().flush()
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            WebAppTopBar(
                uiState = uiState,
                onReloadOrStop = viewModel::requestReloadOrStop,
                onShare = { shareUrl(uiState.currentUrl) },
                onCopyLink = { copyUrl(uiState.currentUrl) },
                onOpenInBrowser = { openExternal(uiState.currentUrl) },
                onEditUrl = viewModel::openEditUrlDialog,
            )
        },
        bottomBar = {
            WebAppBottomBar(
                canGoBack = uiState.canGoBack,
                canGoForward = uiState.canGoForward,
                onBack = viewModel::requestGoBack,
                onForward = viewModel::requestGoForward,
                onHome = viewModel::requestGoHome,
                onOpenInBrowser = { openExternal(uiState.currentUrl) },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
        ) {
            GoogleSignInBanner(
                visible = uiState.showGoogleSignInBanner,
                onOpenInBrowser = { openExternal(uiState.currentUrl) },
                onDismiss = viewModel::dismissGoogleSignInBanner,
            )

            Box(modifier = Modifier.weight(1f)) {
                key(webViewGeneration) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { viewContext ->
                            WebView(viewContext).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                setBackgroundColor(surfaceBackgroundArgb)

                            val cookieManager = CookieManager.getInstance()
                            cookieManager.setAcceptCookie(true)
                            cookieManager.setAcceptThirdPartyCookies(this, true)

                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                loadsImagesAutomatically = true
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                setSupportZoom(true)
                                builtInZoomControls = true
                                displayZoomControls = false
                                setSupportMultipleWindows(false)
                                javaScriptCanOpenWindowsAutomatically = false
                                allowFileAccess = false
                                allowContentAccess = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean {
                                    val uri = request?.url ?: return false
                                    val scheme = uri.scheme?.lowercase().orEmpty()
                                    return if (scheme == "https" || scheme == "http") {
                                        false
                                    } else {
                                        launchExternalUri(viewContext, uri)
                                        true
                                    }
                                }

                                override fun onPageStarted(
                                    view: WebView?,
                                    url: String?,
                                    favicon: Bitmap?,
                                ) {
                                    viewModel.onPageStarted(
                                        url = url.orEmpty(),
                                        canGoBack = view?.canGoBack() == true,
                                        canGoForward = view?.canGoForward() == true,
                                    )
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    viewModel.onPageFinished(
                                        url = url.orEmpty(),
                                        title = view?.title.orEmpty(),
                                        canGoBack = view?.canGoBack() == true,
                                        canGoForward = view?.canGoForward() == true,
                                    )
                                }

                                override fun doUpdateVisitedHistory(
                                    view: WebView?,
                                    url: String?,
                                    isReload: Boolean,
                                ) {
                                    viewModel.onHistoryChanged(
                                        canGoBack = view?.canGoBack() == true,
                                        canGoForward = view?.canGoForward() == true,
                                    )
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?,
                                ) {
                                    if (request?.isForMainFrame != true) return
                                    viewModel.onMainFrameError(
                                        failingUrl = request.url?.toString().orEmpty(),
                                        errorCode = error?.errorCode ?: ERROR_UNKNOWN,
                                        description = error?.description?.toString().orEmpty(),
                                    )
                                }

                                override fun onReceivedHttpError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    errorResponse: WebResourceResponse?,
                                ) {
                                    if (request?.isForMainFrame != true) return
                                    val statusCode = errorResponse?.statusCode ?: return
                                    if (statusCode >= 400) {
                                        viewModel.onMainFrameHttpError(
                                            failingUrl = request.url?.toString().orEmpty(),
                                            statusCode = statusCode,
                                            reasonPhrase = errorResponse.reasonPhrase.orEmpty(),
                                        )
                                    }
                                }

                                override fun onReceivedSslError(
                                    view: WebView?,
                                    handler: SslErrorHandler?,
                                    error: SslError?,
                                ) {
                                    handler?.cancel()
                                    viewModel.onSslError(error?.url.orEmpty())
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?,
                                ): Boolean {
                                    val failedUrl = view?.url.orEmpty().ifBlank { uiState.currentUrl }
                                    val crashed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                                        detail?.didCrash() == true
                                    view?.let { deadView ->
                                        (deadView.parent as? ViewGroup)?.removeView(deadView)
                                        deadView.destroy()
                                    }
                                    if (webViewRef === view) {
                                        webViewRef = null
                                    }
                                    pendingReloadUrl = failedUrl
                                    viewModel.onMainFrameError(
                                        failingUrl = failedUrl,
                                        errorCode = ERROR_UNKNOWN,
                                        description = if (crashed) {
                                            "Web renderer stopped unexpectedly."
                                        } else {
                                            "Web renderer was reclaimed by the system."
                                        },
                                    )
                                    return true
                                }
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    viewModel.onProgressChanged(newProgress)
                                }

                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    viewModel.onTitleReceived(title.orEmpty())
                                }

                                override fun onShowFileChooser(
                                    webView: WebView?,
                                    callback: ValueCallback<Array<Uri>>?,
                                    params: FileChooserParams?,
                                ): Boolean {
                                    filePathCallback?.onReceiveValue(null)
                                    filePathCallback = callback
                                    val intent = params?.createIntent()
                                        ?: return run {
                                            filePathCallback?.onReceiveValue(null)
                                            filePathCallback = null
                                            false
                                        }
                                    return runCatching {
                                        fileChooserLauncher.launch(intent)
                                        true
                                    }.getOrElse {
                                        filePathCallback?.onReceiveValue(null)
                                        filePathCallback = null
                                        false
                                    }
                                }
                            }

                                val startUrl = pendingReloadUrl ?: uiState.homeUrl
                                pendingReloadUrl = null
                                webViewRef = this
                                loadUrl(startUrl)
                            }
                        },
                    )
                }

                val currentError = uiState.errorState
                if (currentError != null) {
                    ErrorOverlay(
                        errorState = currentError,
                        onRetry = {
                            if (webViewRef == null) {
                                pendingReloadUrl = currentError.failingUrl.ifBlank { uiState.homeUrl }
                                webViewGeneration += 1
                                viewModel.requestRetry()
                            } else {
                                viewModel.requestRetry()
                            }
                        },
                        onOpenInBrowser = { openExternal(currentError.failingUrl) },
                        onChangeUrl = viewModel::openEditUrlDialog,
                    )
                }
            }
        }
    }

    if (uiState.isEditUrlDialogOpen) {
        EditUrlDialog(
            currentHomeUrl = uiState.homeUrl,
            onDismiss = viewModel::closeEditUrlDialog,
            onSave = viewModel::saveHomeUrl,
            onResetDefault = viewModel::resetHomeUrl,
        )
    }
}

private fun launchExternalUrl(context: Context, url: String): Boolean {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    return launchExternalUri(context, uri)
}

private fun launchExternalUri(context: Context, uri: Uri): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
