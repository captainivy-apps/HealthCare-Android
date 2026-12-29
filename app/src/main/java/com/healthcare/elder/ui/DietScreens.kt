package com.healthcare.elder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.healthcare.core.content.DietEngine
import com.healthcare.core.content.FoodInfo
import com.healthcare.core.content.FoodVerdict
import com.healthcare.elder.data.MedicationEntity

private fun conditionCodes(profileConditionsCsv: String?): Set<String> =
    profileConditionsCsv.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

private fun verdictColors(v: FoodVerdict): Pair<Color, Color> = when (v) {
    FoodVerdict.RECOMMEND -> AppGreenLight to AppGreenDark
    FoodVerdict.MODERATE -> Color(0xFFF0F0EE) to Color(0xFF444444)
    FoodVerdict.CAUTION -> AppRedLight to AppRed
}

@Composable
fun DietScreen(vm: ElderViewModel, onOpenFood: (String) -> Unit, onOpenDrug: (Int) -> Unit = {}) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val pack = ui.content
    val userConditions = conditionCodes(ui.activeProfile?.conditionsCsv)
    var selected by rememberSaveable { mutableStateOf("") }
    val condition = pack.conditions.firstOrNull { it.code == selected }
        ?: pack.conditions.firstOrNull { it.code in userConditions }
        ?: pack.conditions.firstOrNull()
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("全部") }
    var drugQuery by rememberSaveable { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ScreenTitle("饮食建议", "根据您的慢病给出日常饮食参考")

        SectionCard(title = "我的慢病（可多选，点选后自动保存）") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pack.conditions.forEach { c ->
                    val chosen = c.code in userConditions
                    FilterChip(
                        selected = chosen,
                        onClick = { vm.toggleCondition(c.code, userConditions) },
                        label = { Text((if (chosen) "✓ " else "") + c.name, fontSize = 17.sp) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AppGreenLight, selectedLabelColor = AppGreenDark),
                    )
                }
            }
            if (userConditions.isEmpty()) {
                Text("还没有选择慢病，下面默认展示高血压的通用建议。选择后会按您的病种给出“推荐 / 适量 / 慎吃”。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
            }
            Text("共 ${pack.foods.size} 种常见食材，内容随应用离线内置。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
        }

        // condition selector for browsing rules
        if (condition != null) {
            SectionCard(title = "疾病饮食原则") {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pack.conditions.forEach { c ->
                        FilterChip(
                            selected = condition.code == c.code,
                            onClick = { selected = c.code },
                            label = { Text(c.name, fontSize = 17.sp) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AppGreen, selectedLabelColor = Color.White),
                        )
                    }
                }
                Text(condition.name, style = MaterialTheme.typography.headlineSmall, color = AppGreenDark)
                Text(condition.summary, style = MaterialTheme.typography.bodyLarge)
                condition.rules.forEach { rule ->
                    val (bg, fg, labelText) = when (rule.level) {
                        "RECOMMEND" -> Triple(AppGreenLight, AppGreenDark, "推荐")
                        "LIMIT" -> Triple(AppAmberLight, AppAmber, "限制")
                        else -> Triple(AppRedLight, AppRed, "避免")
                    }
                    Column(Modifier.fillMaxWidth().background(bg, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(12.dp)) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            StatusPill(labelText, Color.White.copy(alpha = 0.8f), fg)
                            Spacer(Modifier.height(0.dp))
                            Text("  ${rule.title}", style = MaterialTheme.typography.titleMedium, color = fg)
                        }
                        Text(rule.content, style = MaterialTheme.typography.bodyMedium)
                        Text("来源：${rule.source}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
                    }
                }
                SpeakButton(condition.name + "。" + condition.rules.joinToString("；") { it.title + "，" + it.content })
            }

            // meal template
            val meal = DietEngine.mealTemplateFor(pack, condition.code)
            if (meal != null) {
                SectionCard(title = "今日怎么吃（${condition.name}示例）") {
                    Text("早餐：${meal.breakfast}", style = MaterialTheme.typography.bodyLarge)
                    Text("午餐：${meal.lunch}", style = MaterialTheme.typography.bodyLarge)
                    Text("晚餐：${meal.dinner}", style = MaterialTheme.typography.bodyLarge)
                    if (meal.snack.isNotBlank()) Text("加餐：${meal.snack}", style = MaterialTheme.typography.bodyLarge)
                    if (meal.tips.isNotBlank()) Text("提示：${meal.tips}", style = MaterialTheme.typography.bodyLarge, color = AppAmber)
                    Text("仅为通用示例，合并多种慢病或需要限制蛋白、钾、磷时，请按医生或营养师方案执行。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
                }
            }
        }

        // interactions
        val medNames = ui.meds.flatMap { listOf(it.name, it.genericName) }.filter { it.isNotBlank() }
        val matched = DietEngine.interactionsFor(medNames, pack)
        if (matched.isNotEmpty()) {
            SectionCard(title = "服药与饮食提示", background = AppAmberLight) {
                matched.forEach { m ->
                    Column {
                        val severity = when (m.interaction.severity) {
                            "high" -> "重要"
                            "moderate" -> "注意"
                            else -> "提示"
                        }
                        Text("【$severity】${m.matchedDrug} × ${m.interaction.foodKeyword.replace("|", "、")}", style = MaterialTheme.typography.titleMedium, color = AppAmber)
                        Text(m.interaction.advice, style = MaterialTheme.typography.bodyMedium)
                        Text("依据：${m.interaction.source}。具体请遵医嘱或咨询药师。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
                    }
                }
            }
        }

        // food library
        SectionCard(title = "食物库") {
            OutlinedTextField(
                query, { query = it },
                label = { Text("搜索食物名称或拼音，如 菠菜 / bocai", fontSize = 18.sp) },
                textStyle = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            val categories = listOf("全部") + pack.foods.map { it.category }.distinct()
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                categories.forEach { c ->
                    FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c, fontSize = 17.sp) })
                }
            }
            val foods = DietEngine.searchFoods(pack.foods, query).filter { category == "全部" || it.category == category }
            if (foods.isEmpty()) {
                Text("没有找到“$query”，换个名称或拼音试试。", style = MaterialTheme.typography.bodyLarge)
            }
            val activeConditions = userConditions.ifEmpty { setOf(condition?.code.orEmpty()) }
            foods.forEach { food -> FoodRow(food, activeConditions, pack) { onOpenFood(food.id) } }
        }
        SectionCard(title = "药品查询（作用 · 不良反应 · 注意事项）") {
            Text("共收录 ${pack.drugs.size} 个常用药品通用名，内容按国家药监局核准的说明书整理；具体用药请以您手中的药品说明书和医生医嘱为准。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
            OutlinedTextField(
                drugQuery, { drugQuery = it },
                label = { Text("搜索药名，如 氨氯地平 / 二甲双胍", fontSize = 18.sp) },
                textStyle = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            val matchedDrugs = DietEngine.searchDrugs(pack.drugs, drugQuery)
            if (matchedDrugs.isEmpty()) Text("没有找到“$drugQuery”，可尝试通用名的一部分。", style = MaterialTheme.typography.bodyLarge)
            matchedDrugs.take(if (drugQuery.isBlank()) 8 else 40).forEach { d ->
                val idx = pack.drugs.indexOf(d)
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenDrug(idx) }.padding(vertical = 8.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(d.name, style = MaterialTheme.typography.titleMedium)
                        if (d.category.isNotBlank()) Text(d.category, style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
                    }
                    Text("查看 ›", style = MaterialTheme.typography.bodyMedium, color = AppGreen)
                }
                DividerLine()
            }
        }

        Text(pack.meta.disclaimer, style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666), modifier = Modifier.padding(vertical = 12.dp))
    }
}

@Composable
fun DrugDetailScreen(vm: ElderViewModel, index: Int, onBack: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val pack = ui.content
    val drug = pack.drugs.getOrNull(index)
    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BackHeader("药品详情", onBack)
        if (drug == null) {
            Text("没有找到这个药品。", style = MaterialTheme.typography.bodyLarge)
            return@Column
        }
        SectionCard {
            Text(drug.name, style = MaterialTheme.typography.headlineSmall)
            if (drug.aliases.isNotBlank()) Text("常见别名/商品名：${drug.aliases.replace("|", "、")}", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF555555))
            if (drug.category.isNotBlank()) Text(drug.category, style = MaterialTheme.typography.bodyLarge, color = AppGreenDark)
        }
        SectionCard(title = "主要作用") { Text(drug.uses, style = MaterialTheme.typography.bodyLarge) }
        SectionCard(title = "常见不良反应") { Text(drug.sideEffects, style = MaterialTheme.typography.bodyLarge) }
        SectionCard(title = "注意事项", background = AppAmberLight) { Text(drug.cautions, style = MaterialTheme.typography.bodyLarge, color = AppAmber) }
        SectionCard(title = "来源") {
            Text(drug.source, style = MaterialTheme.typography.bodyMedium)
            Text("本页仅作用药科普，不能替代医生或药师的面诊与处方。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
        }
        SpeakButton("${drug.name}。主要作用：${drug.uses}。常见不良反应：${drug.sideEffects}。注意事项：${drug.cautions}")
        Text(pack.meta.disclaimer, style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666), modifier = Modifier.padding(vertical = 12.dp))
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun FoodRow(food: FoodInfo, conditions: Set<String>, pack: com.healthcare.core.content.ContentPack, onClick: () -> Unit) {
    val verdict = DietEngine.verdict(food, conditions)
    val (bg, fg) = verdictColors(verdict)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(food.name, style = MaterialTheme.typography.titleMedium)
            Text("${food.category} · ${food.kcal} 千卡/100g", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
        }
        StatusPill(verdict.label, bg, fg)
        Text("  ›", fontSize = 24.sp, color = Color(0xFF888888))
    }
    DividerLine()
}

@Composable
fun FoodDetailScreen(vm: ElderViewModel, foodId: String, onBack: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val pack = ui.content
    val food = pack.foods.firstOrNull { it.id == foodId }
    val userConditions = conditionCodes(ui.activeProfile?.conditionsCsv)
    Column(
        Modifier.fillMaxSize().background(AppBg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BackHeader("食物详情", onBack)
        if (food == null) {
            Text("没有找到这个食物。", style = MaterialTheme.typography.bodyLarge)
            return@Column
        }
        val verdict = DietEngine.verdict(food, userConditions)
        val (bg, fg) = verdictColors(verdict)
        SectionCard {
            Text(food.name, style = MaterialTheme.typography.headlineMedium)
            Text("${food.category} · 每 100 克约 ${food.kcal} 千卡", style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                StatusPill(verdict.label, bg, fg)
                val reason = DietEngine.verdictReason(food, userConditions, pack)
                if (reason.isNotBlank()) Text("  $reason", style = MaterialTheme.typography.bodyMedium, color = fg)
            }
            if (userConditions.isEmpty()) {
                Text("提示：在“饮食”页选择您的慢病后，会显示针对您的推荐等级。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
            }
            if (food.tags.isNotEmpty()) {
                Text("特点：${food.tags.joinToString("、") { DietEngine.tagLabel(it) }}", style = MaterialTheme.typography.bodyLarge)
            }
        }
        SectionCard(title = "营养成分") {
            Text(food.nutrients, style = MaterialTheme.typography.bodyLarge)
            Text("来源：${food.source}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
        }
        SectionCard(title = "怎么吃") {
            Text("建议量：${food.serving}", style = MaterialTheme.typography.bodyLarge)
            Text("做法：${food.preparation}", style = MaterialTheme.typography.bodyLarge)
            if (food.benefit.isNotBlank()) Text("营养特点：${food.benefit}（食物不能治疗疾病，不能替代药物）", style = MaterialTheme.typography.bodyMedium)
        }
        if (food.caution.isNotBlank()) {
            SectionCard(title = "哪些人要少吃或注意", background = AppAmberLight) {
                Text(food.caution, style = MaterialTheme.typography.bodyLarge, color = AppAmber)
            }
        }
        // drug-food interaction for current meds
        val medNames = ui.meds.flatMap { listOf(it.name, it.genericName) }.filter { it.isNotBlank() }
        val matched = DietEngine.interactionsFor(medNames, pack).filter { m ->
            m.interaction.foodKeyword.split("|").any { kw -> kw.isNotBlank() && (food.name.contains(kw) || kw.contains(food.name)) }
        }
        if (matched.isNotEmpty()) {
            SectionCard(title = "与您正在服用的药有关", background = AppRedLight) {
                matched.forEach { m ->
                    Text("${m.matchedDrug} × ${m.interaction.foodKeyword.replace("|", "、")}", style = MaterialTheme.typography.titleMedium, color = AppRed)
                    Text(m.interaction.advice, style = MaterialTheme.typography.bodyMedium)
                    Text("依据：${m.interaction.source}。具体请遵医嘱或咨询药师。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666))
                }
            }
        }
        val swaps = DietEngine.swapSuggestions(food, pack.foods, userConditions)
        if (swaps.isNotEmpty()) {
            SectionCard(title = "可以替换着吃") {
                swaps.forEach { s ->
                    val v = DietEngine.verdict(s, userConditions)
                    Text("• ${s.name}（${v.label}）", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        SpeakButton("${food.name}。${food.nutrients}。建议量：${food.serving}。做法：${food.preparation}。${if (food.caution.isNotBlank()) "注意：" + food.caution else ""}")
        Text(pack.meta.disclaimer, style = MaterialTheme.typography.bodySmall, color = Color(0xFF666666), modifier = Modifier.padding(vertical = 12.dp))
        Spacer(Modifier.height(20.dp))
    }
}
