package com.healthcare.elder

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.healthcare.elder.ui.AddFollowupScreen
import com.healthcare.elder.ui.AddMedicationScreen
import com.healthcare.elder.ui.AppGreen
import com.healthcare.elder.ui.BackupScreen
import com.healthcare.elder.ui.DietScreen
import com.healthcare.elder.ui.DrugDetailScreen
import com.healthcare.elder.ui.MembersScreen
import com.healthcare.elder.ui.PillOcrScreen
import com.healthcare.elder.ui.ReportsScreen
import com.healthcare.elder.ui.ElderViewModel
import com.healthcare.elder.ui.FollowupListScreen
import com.healthcare.elder.ui.FoodDetailScreen
import com.healthcare.elder.ui.HealthTheme
import com.healthcare.elder.ui.MedicationListScreen
import com.healthcare.elder.ui.MineScreen
import com.healthcare.elder.ui.SharingScreen
import com.healthcare.elder.ui.TodayScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val vm: ElderViewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = ElderViewModel.factory(application))
            val fontScale by vm.fontScale.collectAsStateWithLifecycle()
            HealthTheme(fontScale) { AppRoot(vm) }
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: String)

private val tabs = listOf(
    Tab("today", "今天", "☀"),
    Tab("diet", "饮食", "🍚"),
    Tab("mine", "我的", "👤"),
)

@Composable
private fun AppRoot(vm: ElderViewModel) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    Scaffold(
        containerColor = com.healthcare.elder.ui.AppBg,
        bottomBar = {
            if (route in tabs.map { it.route }) {
                NavigationBar(containerColor = Color.White) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Text(tab.icon, fontSize = 24.sp) },
                            label = { Text(tab.label, fontSize = 18.sp, fontWeight = if (route == tab.route) FontWeight.Bold else FontWeight.Normal) },
                            colors = NavigationBarItemDefaults.colors(selectedIconColor = AppGreen, selectedTextColor = AppGreen, indicatorColor = com.healthcare.elder.ui.AppGreenLight),
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(navController = nav, startDestination = "today", modifier = Modifier.padding(padding)) {
            composable("today") {
                TodayScreen(
                    vm = vm,
                    onOpenMeds = { nav.navigate("meds") },
                    onAddMed = { nav.navigate("med_add") },
                    onOpenFollowups = { nav.navigate("followups") },
                    onOpenDiet = { nav.navigate("diet") },
                    onOpenSharing = { nav.navigate("sharing") },
                    onOpenMembers = { nav.navigate("members") },
                    onOpenReports = { nav.navigate("reports") },
                )
            }
            composable("meds") { MedicationListScreen(vm, onBack = { nav.popBackStack() }, onAdd = { nav.navigate("med_add") }) }
            composable("med_add") { AddMedicationScreen(vm, onDone = { nav.popBackStack() }, onOcr = { nav.navigate("ocr") }) }
            composable("ocr") { PillOcrScreen(vm, onBack = { nav.popBackStack() }) }
            composable("followups") { FollowupListScreen(vm, onBack = { nav.popBackStack() }, onAdd = { nav.navigate("followup_add") }, onOpenReports = { nav.navigate("reports") }) }
            composable("followup_add") { AddFollowupScreen(vm, onDone = { nav.popBackStack() }) }
            composable("diet") {
                DietScreen(vm, onOpenFood = { id -> nav.navigate("food/$id") }, onOpenDrug = { idx -> nav.navigate("drug/$idx") })
            }
            composable("food/{id}") { entry ->
                FoodDetailScreen(vm, entry.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
            }
            composable("drug/{index}") { entry ->
                DrugDetailScreen(vm, entry.arguments?.getString("index")?.toIntOrNull() ?: -1, onBack = { nav.popBackStack() })
            }
            composable("mine") {
                MineScreen(
                    vm,
                    onOpenSharing = { nav.navigate("sharing") },
                    onOpenMembers = { nav.navigate("members") },
                    onOpenReports = { nav.navigate("reports") },
                    onOpenBackup = { nav.navigate("backup") },
                )
            }
            composable("sharing") { SharingScreen(vm, onBack = { nav.popBackStack() }) }
            composable("members") { MembersScreen(vm, onBack = { nav.popBackStack() }) }
            composable("reports") { ReportsScreen(vm, onBack = { nav.popBackStack() }) }
            composable("backup") { BackupScreen(vm, onBack = { nav.popBackStack() }) }
        }
    }
}
