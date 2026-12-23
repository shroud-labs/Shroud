package demo.platform

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlin.time.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlinx.serialization.Serializable
import org.koin.compose.KoinApplication
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.dsl.koinConfiguration

@Serializable
data object Home : NavKey

@Serializable
data class Detail(val jokeId: Int) : NavKey

@Composable
fun App() {
    val dataStorePath = rememberDataStorePath("sample.preferences_pb")
    KoinApplication(configuration = koinConfiguration { modules(appModule(dataStorePath)) }) {
        MaterialTheme {
            val backStack = rememberNavBackStack(Home)
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeLastOrNull() },
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                entryProvider = entryProvider {
                    entry<Home> { HomeScreen(onOpen = { backStack.add(Detail(it)) }) }
                    entry<Detail> { key -> Text("Joke ${key.jokeId}") }
                },
            )
        }
    }
}

@Composable
private fun HomeScreen(onOpen: (Int) -> Unit, modifier: Modifier = Modifier) {
    val viewModel = koinViewModel<JokeViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val counter = koinInject<StartCounter>()
    val clock = koinInject<Clock>()
    val starts by counter.starts.collectAsStateWithLifecycle(initialValue = 0)
    LaunchedEffect(Unit) { viewModel.refresh() }
    LaunchedEffect(Unit) { counter.recordStart() }
    Column(modifier.padding(16.dp)) {
        Text("Starts: $starts")
        Text("Today: ${clock.todayIn(TimeZone.currentSystemDefault())}")
        when (val s = state) {
            JokeUiState.Loading -> Text("Loading")
            JokeUiState.Error -> Text("Something went wrong")
            is JokeUiState.Loaded -> {
                Text(s.joke.setup, style = MaterialTheme.typography.titleMedium)
                Text("Fetched ${s.fetchedAt.date}")
                Button(onClick = { onOpen(s.joke.id) }) { Text("Punchline") }
            }
        }
        Button(onClick = viewModel::refresh) {
            Icon(Icons.Filled.Refresh, contentDescription = null)
            Text("Another one")
        }
    }
}
