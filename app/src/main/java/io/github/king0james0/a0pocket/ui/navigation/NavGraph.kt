package io.github.king0james0.a0pocket.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.king0james0.a0pocket.config.ConfigManager
import io.github.king0james0.a0pocket.demo.DemoServer
import io.github.king0james0.a0pocket.ui.main.MainScaffold
import io.github.king0james0.a0pocket.ui.setup.SetupScreen
import io.github.king0james0.a0pocket.ui.setup.WelcomeScreen

private const val ROUTE_WELCOME = "welcome"
private const val ROUTE_SETUP = "setup"
private const val ROUTE_MAIN = "main"

@Composable
fun A0PocketNavHost() {
    val navController = rememberNavController()
    val startDestination = remember { if (ConfigManager.isConfigured()) ROUTE_MAIN else ROUTE_WELCOME }

    NavHost(navController = navController, startDestination = startDestination) {
        composable(ROUTE_WELCOME) {
            // Scan and Type both open the setup screen until A3's pairing screens (Stage 12b) replace it.
            WelcomeScreen(
                onScan = { navController.navigate(ROUTE_SETUP) },
                onType = { navController.navigate(ROUTE_SETUP) },
                onDemo = {
                    DemoServer.enter()
                    navController.navigate(ROUTE_MAIN) { popUpTo(ROUTE_WELCOME) { inclusive = true } }
                },
            )
        }
        composable(ROUTE_SETUP) {
            SetupScreen(onSetupComplete = {
                navController.navigate(ROUTE_MAIN) {
                    popUpTo(ROUTE_SETUP) { inclusive = true }
                }
            })
        }
        composable(ROUTE_MAIN) {
            MainScaffold(onForgotten = {
                navController.navigate(ROUTE_WELCOME) { popUpTo(ROUTE_MAIN) { inclusive = true } }
            })
        }
    }
}
