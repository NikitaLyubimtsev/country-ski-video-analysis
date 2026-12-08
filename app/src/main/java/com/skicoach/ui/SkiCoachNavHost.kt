package com.skicoach.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.skicoach.analysis.AthleteSeed
import com.skicoach.analysis.BBox
import com.skicoach.data.Technique
import java.util.Locale

private fun selectRoute(technique: Technique, path: String): String =
    "select/${technique.name}/${Uri.encode(path)}"

private fun analysisRoute(technique: Technique, path: String, seed: AthleteSeed?): String {
    val seedValue = encodeSeed(seed)
    return "analysis/${technique.name}/${Uri.encode(path)}?seed=${Uri.encode(seedValue)}"
}

private fun encodeSeed(seed: AthleteSeed?): String {
    if (seed == null) return "-"
    return String.format(
        Locale.US,
        "%d,%.4f,%.4f,%.4f,%.4f",
        seed.tMs,
        seed.bbox.left,
        seed.bbox.top,
        seed.bbox.right,
        seed.bbox.bottom,
    )
}

private fun decodeSeed(value: String?): AthleteSeed? {
    if (value.isNullOrBlank() || value == "-") return null
    val parts = value.split(",")
    if (parts.size != 5) return null
    return runCatching {
        AthleteSeed(
            tMs = parts[0].toLong(),
            bbox = BBox(
                left = parts[1].toFloat(),
                top = parts[2].toFloat(),
                right = parts[3].toFloat(),
                bottom = parts[4].toFloat(),
            ),
        )
    }.getOrNull()
}

@Composable
fun SkiCoachNavHost() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onRecord = { technique -> navController.navigate("camera/${technique.name}") },
                onImported = { technique, path ->
                    navController.navigate(selectRoute(technique, path))
                },
                onSample = { path ->
                    navController.navigate(selectRoute(Technique.SKATE_V2, path))
                },
                onOpenSession = { id -> navController.navigate("result/$id") },
                onOpenHistory = { navController.navigate("history") },
                onOpenSettings = { navController.navigate("settings") },
            )
        }

        composable(
            route = "camera/{technique}",
            arguments = listOf(navArgument("technique") { type = NavType.StringType }),
        ) { entry ->
            val name = entry.arguments?.getString("technique")
            val technique = runCatching { Technique.valueOf(name.orEmpty()) }
                .getOrDefault(Technique.CLASSIC_DIAGONAL)
            CameraScreen(
                technique = technique,
                onBack = { navController.popBackStack() },
                onRecorded = { path ->
                    navController.navigate(selectRoute(technique, path)) {
                        popUpTo("home")
                    }
                },
            )
        }

        composable(
            route = "select/{technique}/{path}",
            arguments = listOf(
                navArgument("technique") { type = NavType.StringType },
                navArgument("path") { type = NavType.StringType },
            ),
        ) { entry ->
            val name = entry.arguments?.getString("technique")
            val technique = runCatching { Technique.valueOf(name.orEmpty()) }
                .getOrDefault(Technique.CLASSIC_DIAGONAL)
            val path = Uri.decode(entry.arguments?.getString("path").orEmpty())
            SelectAthleteScreen(
                videoPath = path,
                technique = technique,
                onBack = { navController.popBackStack() },
                onSelected = { seed ->
                    navController.navigate(analysisRoute(technique, path, seed)) {
                        popUpTo("home")
                    }
                },
                onSkip = {
                    navController.navigate(analysisRoute(technique, path, null)) {
                        popUpTo("home")
                    }
                },
            )
        }

        composable(
            route = "analysis/{technique}/{path}?seed={seed}",
            arguments = listOf(
                navArgument("technique") { type = NavType.StringType },
                navArgument("path") { type = NavType.StringType },
                navArgument("seed") {
                    type = NavType.StringType
                    defaultValue = "-"
                },
            ),
        ) { entry ->
            val name = entry.arguments?.getString("technique")
            val technique = runCatching { Technique.valueOf(name.orEmpty()) }
                .getOrDefault(Technique.CLASSIC_DIAGONAL)
            val path = Uri.decode(entry.arguments?.getString("path").orEmpty())
            val seed = decodeSeed(entry.arguments?.getString("seed"))
            AnalysisScreen(
                videoPath = path,
                technique = technique,
                seed = seed,
                onBack = { navController.popBackStack() },
                onDone = { id ->
                    navController.navigate("result/$id") {
                        popUpTo("home")
                    }
                },
            )
        }

        composable(
            route = "result/{id}",
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            ResultScreen(
                sessionId = entry.arguments?.getString("id").orEmpty(),
                onBack = { navController.popBackStack() },
                onHome = { navController.popBackStack("home", inclusive = false) },
            )
        }

        composable("history") {
            HistoryScreen(
                onBack = { navController.popBackStack() },
                onOpenSession = { id -> navController.navigate("result/$id") },
            )
        }

        composable("settings") {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
