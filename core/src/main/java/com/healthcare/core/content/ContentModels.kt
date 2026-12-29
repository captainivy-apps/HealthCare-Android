package com.healthcare.core.content

import kotlinx.serialization.Serializable

@Serializable
data class ContentPack(
    val meta: ContentMeta,
    val conditions: List<ConditionInfo> = emptyList(),
    val foods: List<FoodInfo> = emptyList(),
    val drugs: List<DrugInfo> = emptyList(),
    val interactions: List<InteractionInfo> = emptyList(),
    val mealTemplates: List<MealTemplate> = emptyList(),
    val followupTemplates: List<FollowupTemplate> = emptyList(),
)

@Serializable
data class ContentMeta(
    val version: Int = 1,
    val updatedAt: String = "",
    val disclaimer: String = "",
    val sources: List<SourceRef> = emptyList(),
)

@Serializable
data class SourceRef(val id: String, val title: String)

@Serializable
data class ConditionInfo(
    val code: String,
    val name: String,
    val summary: String = "",
    val rules: List<DietRule> = emptyList(),
)

@Serializable
data class DietRule(
    val level: String, // RECOMMEND / LIMIT / AVOID
    val title: String,
    val content: String,
    val source: String,
)

@Serializable
data class FoodInfo(
    val id: String,
    val name: String,
    val pinyin: String = "",
    val initials: String = "",
    val category: String = "",
    val kcal: Int = 0,
    val nutrients: String = "",
    val tags: List<String> = emptyList(),
    val serving: String = "",
    val preparation: String = "",
    val benefit: String = "",
    val caution: String = "",
    val source: String = "",
)

@Serializable
data class DrugInfo(
    val name: String,
    val aliases: String = "",
    val category: String = "",
    val uses: String = "",
    val sideEffects: String = "",
    val cautions: String = "",
    val source: String = "",
)

@Serializable
data class InteractionInfo(
    val drugKeyword: String,
    val foodKeyword: String,
    val severity: String,
    val advice: String,
    val source: String,
)

@Serializable
data class MealTemplate(
    val condition: String,
    val breakfast: String = "",
    val lunch: String = "",
    val dinner: String = "",
    val snack: String = "",
    val tips: String = "",
)

@Serializable
data class FollowupTemplate(
    val title: String,
    val dept: String = "",
    val advanceDays: Int = 3,
    val note: String = "",
)

enum class FoodVerdict(val label: String) {
    RECOMMEND("推荐"),
    MODERATE("适量"),
    CAUTION("慎吃"),
}

data class MatchedInteraction(
    val interaction: InteractionInfo,
    val matchedDrug: String,
    val matchedFood: String,
)

/**
 * Deterministic, rule-based diet engine. No generative model, no network.
 * Rules are intentionally conservative: a food is only marked "推荐" when a
 * selected condition has a matching positive tag, and "慎吃" whenever it hits a
 * restriction tag of any selected condition.
 */
object DietEngine {
    private val restrictTags: Map<String, Set<String>> = mapOf(
        "hypertension" to setOf("HIGH_NA"),
        "diabetes_t2" to setOf("HIGH_GI"),
        "hyperlipidemia" to setOf("HIGH_FAT"),
        "gout" to setOf("HIGH_PURINE"),
        "ckd" to setOf("HIGH_K", "HIGH_PHOS"),
        "chd" to setOf("HIGH_NA", "HIGH_FAT"),
        "osteoporosis" to emptySet(),
        "obesity" to setOf("HIGH_FAT", "HIGH_GI"),
    )

    private val preferTags: Map<String, Set<String>> = mapOf(
        "hypertension" to setOf("HIGH_K", "HIGH_FIBER"),
        "diabetes_t2" to setOf("LOW_GI", "HIGH_FIBER"),
        "hyperlipidemia" to setOf("LOW_GI", "HIGH_FIBER"),
        "gout" to setOf("LOW_GI"),
        "ckd" to emptySet(),
        "chd" to setOf("HIGH_FIBER", "LOW_GI"),
        "osteoporosis" to setOf("HIGH_CA"),
        "obesity" to setOf("HIGH_FIBER", "LOW_GI"),
    )

    private val tagLabels: Map<String, String> = mapOf(
        "LOW_GI" to "低 GI",
        "HIGH_GI" to "高 GI",
        "HIGH_K" to "高钾",
        "HIGH_PURINE" to "高嘌呤",
        "HIGH_NA" to "高钠",
        "HIGH_CA" to "富钙",
        "HIGH_FAT" to "高脂肪",
        "HIGH_FIBER" to "高纤维",
        "HIGH_VITK" to "富含维生素 K",
        "HIGH_PHOS" to "高磷",
        "HIGH_OXALATE" to "含草酸",
    )

    fun tagLabel(tag: String): String = tagLabels[tag] ?: tag

    fun verdict(food: FoodInfo, conditionCodes: Set<String>): FoodVerdict {
        if (conditionCodes.isEmpty()) return FoodVerdict.MODERATE
        val tags = food.tags.toSet()
        val restricted = conditionCodes.any { code ->
            (restrictTags[code] ?: emptySet()).any { it in tags }
        }
        if (restricted) return FoodVerdict.CAUTION
        val preferred = conditionCodes.any { code ->
            (preferTags[code] ?: emptySet()).any { it in tags }
        }
        return if (preferred) FoodVerdict.RECOMMEND else FoodVerdict.MODERATE
    }

    fun verdictReason(food: FoodInfo, conditionCodes: Set<String>, pack: ContentPack): String {
        val names = pack.conditions.associate { it.code to it.name }
        val tags = food.tags.toSet()
        val hits = conditionCodes.filter { code ->
            (restrictTags[code] ?: emptySet()).any { it in tags }
        }
        if (hits.isNotEmpty()) {
            return hits.joinToString("、") { names[it] ?: it } + "：含" +
                tags.filter { tag -> hits.any { (restrictTags[it] ?: emptySet()).contains(tag) } }
                    .joinToString("、") { tagLabel(it) }
        }
        return ""
    }

    fun searchDrugs(drugs: List<DrugInfo>, query: String): List<DrugInfo> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return drugs
        return drugs.filter {
            it.name.lowercase().contains(q) || it.aliases.lowercase().contains(q) || it.category.lowercase().contains(q)
        }
    }

    fun searchFoods(foods: List<FoodInfo>, query: String): List<FoodInfo> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return foods
        return foods.filter {
            it.name.lowercase().contains(q) || it.pinyin.contains(q) || it.initials.contains(q) || it.category.contains(q)
        }
    }

    fun interactionsFor(medNames: List<String>, pack: ContentPack): List<MatchedInteraction> {
        val result = mutableListOf<MatchedInteraction>()
        for (raw in medNames) {
            val name = raw.trim()
            if (name.isEmpty()) continue
            for (it in pack.interactions) {
                val drugHit = it.drugKeyword.split("|").firstOrNull { kw -> kw.isNotBlank() && name.contains(kw) }
                    ?: continue
                val foodHit = it.foodKeyword.split("|").firstOrNull { it.isNotBlank() } ?: ""
                result += MatchedInteraction(it, drugHit, foodHit)
            }
        }
        return result.distinctBy { it.interaction.advice + it.matchedDrug }
    }

    fun mealTemplate(pack: ContentPack, conditionCodes: Set<String>): MealTemplate? =
        pack.mealTemplates.firstOrNull { it.condition in conditionCodes } ?: pack.mealTemplates.firstOrNull()

    fun mealTemplateFor(pack: ContentPack, conditionCode: String): MealTemplate? =
        pack.mealTemplates.firstOrNull { it.condition == conditionCode }

    fun swapSuggestions(food: FoodInfo, foods: List<FoodInfo>, conditionCodes: Set<String>): List<FoodInfo> =
        foods.filter { it.id != food.id && it.category == food.category && verdict(it, conditionCodes) != FoodVerdict.CAUTION }
            .sortedByDescending { verdict(it, conditionCodes) == FoodVerdict.RECOMMEND }
            .take(5)
}
