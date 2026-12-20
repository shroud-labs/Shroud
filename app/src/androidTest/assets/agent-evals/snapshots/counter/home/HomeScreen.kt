package com.shroudlabs.hello.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun HomeRoute(
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = koinViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HomeScreen(uiState = uiState, contract = viewModel, modifier = modifier)
}

@Composable
fun HomeScreen(
    uiState: HomeUiState,
    contract: HomeContract,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.safeDrawingPadding()) {
            when (uiState) {
                HomeUiState.Loading -> Unit
                is HomeUiState.Loaded -> HomeContent(
                    title = uiState.title,
                    count = uiState.count,
                    onAddOneClick = contract::onAddOneClick,
                )
            }
        }
    }
}
