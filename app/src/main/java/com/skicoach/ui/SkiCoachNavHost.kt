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
import com.skicoach.data.CameraView
import com.skicoach.data.Technique
import java.util.Locale

private fun trimRoute(technique: Technique, view: CameraView, path: String): String =
    "trim/${technique.name}/${view.name}/${Uri.encode(path)}"

private fun selectRoute(technique: Technique, view: CameraView, path: String): String =
    "select/${technique.name}/${view.name}/${Uri.encode(path)}"

private fun analysisRoute(
    technique: Technique,
    view: CameraView,
    path: String,
    seed: AthleteSeed?,
): String {
    val seedValue = encodeSeed(seed)
    return "analysis/${technique.name}/${Uri.encode(path)}?seed=${Uri.encode(seedValue)}&view=${view.name}"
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

private fun parseView(name: String?): CameraView =
    runCatching { CameraView.valueOf(name.orEmpty()) }.getOrDefault(CameraView.SIDE)

private fun parseTechnique(name: String?): Technique =
    runCatching { Technique.valueOf(name.orEmpty()) }.getOrDefault(Technique.CLASSIC_DIAGONAL)

@Composable
fun SkiCoachNavHost() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onRecord = { technique, view ->
                    navController.navigate("camera/${technique.name}/${view.name}")
                },
                onImported = { technique, view, path ->
                    navController.navigate(trimRoute(technique, view, path))
                },
                onSample = { path ->
                    navController.navigate(trimRoute(Technique.SKATE_V2, CameraView.SIDE, path))
                },
                onOpenSession = { id -> navController.navigate("result/$id") },
                onOpenHistory = { navController.navigate("history") },
                onOpenSettings = { navController.navigate("settings") },
            )
        }

        composable(
            route = "camera/{technique}/{view}",
            arguments = listOf(
                navArgument("technique") { type = NavType.StringType },
                navArgument("view") { type = NavType.StringType },
            ),
        ) { entry ->
            val technique = parseTechnique(entry.arguments?.getString("technique"))
            val view = parseView(entry.arguments?.getString("view"))
            CameraScreen(
                technique = technique,
                view = view,
                onBack = { navController.popBackStack() },
                onRecorded = { path ->
                    navController.navigate(trimRoute(technique, view, path)) {
                        popUpTo("home")
                    }
                },
            )
        }

        composable(
            route = "trim/{technique}/{view}/{path}",
            arguments = listOf(
                navArgument("technique") { type = NavType.StringType },
                navArgument("view") { type = NavType.StringType },
                navArgument("path") { type = NavType.StringType },
            ),
        ) { entry ->
            val technique = parseTechnique(entry.arguments?.getString("technique"))
            val view = parseView(entry.arguments?.getString("view"))
            val path = Uri.decode(entry.arguments?.getString("path").orEmpty())
            TrimScreen(
                videoPath = path,
                technique = technique,
                view = view,
                onBack = { navController.popBackStack() },
                onReady = { trimmedPath ->
                    navController.navigate(selectRoute(technique, view, trimmedPath)) {
                        popUpTo("home")
                    }
                },
            )
        }

        composable(
            route = "select/{technique}/{view}/{path}",
            arguments = listOf(
                navArgument("technique") { type = NavType.StringType },
                navArgument("view") { type = NavType.StringType },
                navArgument("path") { type = NavType.StringType },
            ),
        ) { entry ->
            val technique = parseTechnique(entry.arguments?.getString("technique"))
            val view = parseView(entry.arguments?.getString("view"))
            val path = Uri.decode(entry.arguments?.getString("path").orEmpty())
            SelectAthleteScreen(
                videoPath = path,
                technique = technique,
                view = view,
                onBack = { navController.popBackStack() },
                onSelected = { seed ->
                    navController.navigate(analysisRoute(technique, view, path, seed)) {
                        popUpTo("home")
                    }
                },
                onSkip = {
                    navController.navigate(analysisRoute(technique, view, path, null)) {
                        popUpTo("home")
                    }
                },
            )
        }

        composable(
            route = "analysis/{technique}/{path}?seed={seed}&view={view}",
            arguments = listOf(
                navArgument("technique") { type = NavType.StringType },
                navArgument("path") { type = NavType.StringType },
                navArgument("seed") {
                    type = NavType.StringType
                    defaultValue = "-"
                },
                navArgument("view") {
                    type = NavType.StringType
                    defaultValue = CameraView.SIDE.name
                },
            ),
        ) { entry ->
            val technique = parseTechnique(entry.arguments?.getString("technique"))
            val view = parseView(entry.arguments?.getString("view"))
            val path = Uri.decode(entry.arguments?.getString("path").orEmpty())
            val seed = decodeSeed(entry.arguments?.getString("seed"))
            AnalysisScreen(
                videoPath = path,
                technique = technique,
                view = view,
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
