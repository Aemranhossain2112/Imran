package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import com.example.data.UrlPreferencesRepository
import com.example.ui.WebAppViewModel
import com.example.ui.WebViewScreen
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val repository = UrlPreferencesRepository(applicationContext)
        val viewModel = ViewModelProvider(
            this,
            WebAppViewModel.Factory(repository),
        )[WebAppViewModel::class.java]

        setContent {
            MyApplicationTheme {
                WebViewScreen(viewModel = viewModel)
            }
        }
    }
}
