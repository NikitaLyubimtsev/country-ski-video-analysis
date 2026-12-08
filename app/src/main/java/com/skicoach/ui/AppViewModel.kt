package com.skicoach.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.skicoach.AppContainer
import com.skicoach.SkiCoachApp

class AppViewModelFactory<VM : ViewModel>(
    private val container: AppContainer,
    private val create: (AppContainer) -> VM,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = create(container) as T
}

/**
 * Достаёт ViewModel из общего контейнера приложения.
 * VM создаётся один раз на экран (ключ) и переживает рекомпозиции.
 */
@Composable
inline fun <reified VM : ViewModel> appViewModel(
    key: String? = null,
    noinline create: (AppContainer) -> VM,
): VM {
    val application = LocalContext.current.applicationContext as SkiCoachApp
    return viewModel(key = key, factory = AppViewModelFactory(application.container, create))
}
