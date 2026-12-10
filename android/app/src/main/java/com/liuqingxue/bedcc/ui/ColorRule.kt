package com.liuqingxue.bedcc.ui

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.serialization.json.Json

/**
 * 修饰键颜色规则。
 *
 * 键面上不放修饰键文字，改用颜色表达「这个槽位带哪些修饰键」。
 * 文字一多就要缩字号、折行、抢主键的位置，颜色则完全不占空间。
 *
 * 规则是用户自己加的列表，顺序即优先级：**先命中的生效**。
 * 没有任何规则命中就不上色 —— 保持默认灰，不引入额外噪音。
 */
@Serializable
data class ColorRule(
    /** 需要完全匹配的修饰键集合；空集表示「没有修饰键」 */
    val modifiers: Set<String> = emptySet(),
    /** 颜色值，0xAARRGGBB */
    val color: Long = 0xFF3B82F6,
) {
    /** 这条规则是否命中给定的修饰键 */
    fun matches(mods: Collection<String>): Boolean = mods.toSet() == modifiers
}

@Serializable
data class ColorRuleSet(
    val rules: List<ColorRule> = emptyList(),
) {
    /** 找第一条命中的规则；没有则返回 null（不上色） */
    fun colorFor(mods: Collection<String>): Long? =
        rules.firstOrNull { it.matches(mods) }?.color

    fun plus(rule: ColorRule): ColorRuleSet = copy(rules = rules + rule)

    fun replacing(index: Int, rule: ColorRule): ColorRuleSet =
        copy(rules = rules.toMutableList().also { it[index] = rule })

    fun removing(index: Int): ColorRuleSet =
        copy(rules = rules.filterIndexed { i, _ -> i != index })
}

/** 颜色规则的序列化 */
internal object ColorRuleCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(set: ColorRuleSet): String = json.encodeToString(set)

    /** 解析失败就当作「没有规则」，不影响键盘本身可用 */
    fun decode(raw: String?): ColorRuleSet {
        if (raw.isNullOrBlank()) return ColorRuleSet()
        return runCatching { json.decodeFromString<ColorRuleSet>(raw) }
            .getOrElse { ColorRuleSet() }
    }
}

/** 修饰键的显示名，给设置页用 */
internal fun modifierDisplayName(key: String): String = when (key) {
    "Control_L" -> "Ctrl"
    "Shift_L" -> "Shift"
    "Alt_L" -> "Alt"
    "Super_L" -> "Win"
    else -> key
}

/** 可选修饰键，顺序固定，便于比较 */
internal val AllModifiers = listOf("Control_L", "Shift_L", "Alt_L", "Super_L")

/**
 * 当前生效的颜色规则。
 *
 * 用 CompositionLocal 而不是逐层传参：规则是全局设置，经过
 * KeyGrid → KeyCell → KeyButton 四五层传递只会让签名越来越长。
 */
internal val LocalColorRules = staticCompositionLocalOf { ColorRuleSet() }
