package io.github.king0james0.a0pocket.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.demo.DemoServer
import io.github.king0james0.a0pocket.ui.main.MainScaffold
import io.github.king0james0.a0pocket.ui.setup.PairScreen
import io.github.king0james0.a0pocket.ui.setup.WelcomeScreen

private const val ROUTE_WELCOME = "welcome"
private const val ROUTE_SCAN = "pair/scan"
private const val ROUTE_TYPE = "pair/type"
private const val ROUTE_MAIN = "main"

@Composable
fun A0PocketNavHost() {
    val navController = rememberNavController()
    val startDestination = remember { if (ConfigManager.isConfigured()) ROUTE_MAIN else ROUTE_WELCOME }
    val toMain = { navController.navigate(ROUTE_MAIN) { popUpTo(ROUTE_WELCOME) { inclusive = true } } }

    NavHost(navController = navController, startDestination = startDestination) {
        composable(ROUTE_WELCOME) {
            WelcomeScreen(
                onScan = { navController.navigate(ROUTE_SCAN) },
                onType = { navController.navigate(ROUTE_TYPE) },
                onDemo = { DemoServer.enter(); toMain() },
            )
        }
        composable(ROUTE_SCAN) { PairScreen(scan = true, onPaired = toMain) }
        composable(ROUTE_TYPE) { PairScreen(scan = false, onPaired = toMain) }
        composable(ROUTE_MAIN) {
            MainScaffold(onForgotten = {
                navController.navigate(ROUTE_WELCOME) { popUpTo(ROUTE_MAIN) { inclusive = true } }
            })
        }
    }
}
