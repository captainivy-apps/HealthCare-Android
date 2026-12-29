package com.healthcare.family

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.healthcare.family.ui.DetailScreen
import com.healthcare.family.ui.FBlue
import com.healthcare.family.ui.FamilyViewModel
import com.healthcare.family.ui.HomeScreen
import com.healthcare.family.ui.ScanScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = FBlue, background = Color(0xFFF5F7FA), surface = Color.White)) {
                FamilyRoot()
            }
        }
    }
}

@Composable
private fun FamilyRoot() {
    val vm: FamilyViewModel = viewModel(factory = FamilyViewModel.factory(androidx.compose.ui.platform.LocalContext.current.applicationContext as android.app.Application))
    val nav = rememberNavController()
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            HomeScreen(vm, onScan = { nav.navigate("scan") }, onOpenElder = { id, userId ->
                val enc = java.net.URLEncoder.encode(userId.ifBlank { "-" }, "UTF-8")
                nav.navigate("detail/$id/$enc")
            })
        }
        composable("scan") {
            ScanScreen(vm, onBack = { nav.popBackStack() }, onBound = { nav.popBackStack() })
        }
        composable("detail/{elderId}/{userId}") { entry ->
            val id = entry.arguments?.getString("elderId").orEmpty()
            val raw = entry.arguments?.getString("userId").orEmpty()
            val userId = if (raw == "-" || raw.isBlank()) "" else runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault("")
            DetailScreen(vm, elderId = id, initialUserId = userId, onBack = { nav.popBackStack() })
        }
    }
}
