package com.liuqingxue.bedcc.ui

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 一个键位能绑定的内容。
 *
 * 用「键序列」而不是单个键名，是为了支持组合键：
 * 按顺序按下前 n-1 个（修饰键），点一下最后一个，再把前面的释放。
 * 例如 Ctrl+C 就是 ["Control_L", "c"]。
 */
@Serializable
data class KeyBinding(
    /** 显示在键面上的文字 */
    val label: String,
    /** 依次操作的键名，最后一个才是「主键」 */
    val keys: List<String>,
) {
    init {
        require(keys.isNotEmpty()) { "绑定「$label」至少需要一个键" }
    }

    /** 修饰键部分（除主键外的全部） */
    val modifiers: List<String> get() = keys.dropLast(1)

    /** 主键 */
    val primaryKey: String get() = keys.last()

    companion object {
        /** 单键绑定的快捷构造 */
        fun single(label: String, key: String) = KeyBinding(label, listOf(key))
    }
}

/**
 * 键盘上所有可配置槽位的集合。
 *
 * 槽位标识是稳定的字符串（"f0".."f11"、"r0".."r7"、"q.up" 等），
 * 与布局位置解耦：以后调整格子数量不影响已保存的配置。
 */
/**
 * v1 时期各键的默认值。
 *
 * 迁移时用来识别「这条是旧快照写进来的，不是用户改的」。
 * 只记录语义发生过变化的键，其余不必列入。
 */
private val LegacyDefaults: Map<String, KeyBinding> = buildMap {
    // q~p 上滑曾经是 F1~F10，现在是大写
    "qwertyuiop".forEachIndexed { i, ch ->
        put(Slots.direction(ch.toString(), SwipeDir.Up), KeyBinding.single("F${i + 1}", "F${i + 1}"))
    }
}

@Serializable
data class SlotConfig(
    val bindings: Map<String, KeyBinding> = emptyMap(),
    /**
     * 用户显式清空过的槽位。
     *
     * 没有这个集合的话，「清空」和「还没配过」无法区分：读取时若用默认值
     * 补全缺失槽位，清空过的槽位会自己长回来。
     */
    val cleared: Set<String> = emptySet(),
) {
    /**
     * 取槽位内容。
     *
     * 查找顺序：显式清空 → 用户配置 → 默认值。
     * 这样程序新增的默认值对老用户也会生效，而用户主动清掉的不会复活。
     */
    operator fun get(slotId: String): KeyBinding? {
        if (slotId in cleared) return null
        val custom = bindings[slotId]
        // 旧版「恢复默认」会把当时的默认值复制进配置，那些条目从此以
        // 「个人配置」的身份压住新的默认值。值恰好等于已知旧默认值的，
        // 视为快照残留，回落到当前默认。用户真正改过的值不受影响。
        if (custom != null && custom == LegacyDefaults[slotId]) {
            return DefaultSlots.bindings[slotId]
        }
        return custom ?: DefaultSlots.bindings[slotId]
    }

    fun withBinding(slotId: String, binding: KeyBinding?): SlotConfig =
        if (binding == null) {
            copy(bindings = bindings - slotId, cleared = cleared + slotId)
        } else {
            copy(bindings = bindings + (slotId to binding), cleared = cleared - slotId)
        }
}

/** 槽位的稳定标识，集中在这里定义，避免各处拼字符串 */
object Slots {
    /** F 行（Esc 右侧）12 格 */
    fun functionRow(index: Int): String = "f$index"

    /** 右侧槽位区 2 列 × 4 行，按行优先编号 */
    fun sideColumn(index: Int): String = "r$index"

    /** 某个键的某个方向副槽 */
    fun direction(keyLabel: String, dir: SwipeDir): String = "$keyLabel.${dir.id}"
}

/** 按键的四个滑动方向 */
enum class SwipeDir(val id: String) {
    Up("up"),
    Down("down"),
    Left("left"),
    Right("right"),
}

/**
 * 默认配置：首次启动时写入。
 *
 * 用户明确指定过：
 *   - F 行：Ins Home PgUp Del End PgDn PrtSc，然后 3 空，最后 F11 F12
 *   - 右侧：原来 Enter 周围那 8 个字符键
 *   - Q~P 的上滑方向：F1~F10
 */
val DefaultSlots: SlotConfig = SlotConfig(
    bindings = buildMap {
        // F 行
        listOf(
            "Ins" to "Insert",
            "Home" to "Home",
            "PgUp" to "Prior",
            "Del" to "Delete",
            "End" to "End",
            "PgDn" to "Next",
            "PrtSc" to "Print",
        ).forEachIndexed { i, (label, key) ->
            put(Slots.functionRow(i), KeyBinding.single(label, key))
        }
        // 第 7~9 格留空，第 10~11 格放 F11 / F12
        put(Slots.functionRow(10), KeyBinding.single("F11", "F11"))
        put(Slots.functionRow(11), KeyBinding.single("F12", "F12"))

        // 右侧 2 列 × 4 行，默认是原来 Enter 周围的 8 个字符键
        listOf(
            "[" to "BracketLeft", "]" to "BracketRight",
            "\\" to "Backslash", ";" to "Semicolon",
            "'" to "Apostrophe", "," to "Comma",
            "." to "Dot", "/" to "Slash",
        ).forEachIndexed { i, (label, key) ->
            put(Slots.sideColumn(i), KeyBinding.single(label, key))
            // 上滑给对应的 Shift 字符，和数字键的做法一致
            shiftSymbolOf(key)?.let { symbol ->
                put(
                    Slots.direction(Slots.sideColumn(i), SwipeDir.Up),
                    KeyBinding(symbol, listOf("Shift_L", key)),
                )
            }
        }

        // 所有字母的上滑 = 大写。大写不是独立键，而是 Shift + 小写，
        // 所以这里存的是组合序列而不是空想出来的键名。
        "qwertyuiopasdfghjklzxcvbnm".forEach { ch ->
            put(
                Slots.direction(ch.toString(), SwipeDir.Up),
                KeyBinding(ch.uppercase(), listOf("Shift_L", ch.toString())),
            )
        }

        // F1~F10 挂在数字键的右滑上
        "1234567890".forEachIndexed { i, ch ->
            put(
                Slots.direction(ch.toString(), SwipeDir.Right),
                KeyBinding.single("F${i + 1}", "F${i + 1}"),
            )
        }

        // 符号键的上滑同样是对应的 Shift 字符（` → ~、- → _、= → +）。
        // 它们进体系但不开放编辑，所以只给默认值。
        listOf("`" to "Grave", "-" to "Minus", "=" to "Equal").forEach { (label, key) ->
            put(
                Slots.direction(label, SwipeDir.Up),
                KeyBinding(
                    label = shiftSymbolOf(key) ?: label,
                    keys = listOf("Shift_L", key),
                ),
            )
        }

        // 数字 1~0 的上滑默认是对应的 Shift 字符（! @ # ...）。
        // 这只是初始值：用户可以把 1 的上滑改成别的组合，也可以把
        // Shift+1 挂到任何一个键上 —— 显示永远按实际绑定推导。
        "1234567890".forEach { ch ->
            put(
                Slots.direction(ch.toString(), SwipeDir.Up),
                KeyBinding(
                    label = shiftSymbolOf(ch.toString()) ?: ch.toString(),
                    keys = listOf("Shift_L", ch.toString()),
                ),
            )
        }
    },
)

/** 配置的序列化，用于持久化与导入导出 */
internal object SlotCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(config: SlotConfig): String = json.encodeToString(config)

    /** 解析失败时回落到空配置，不让一条坏数据把键盘变砖 */
    fun decode(raw: String?): SlotConfig {
        if (raw.isNullOrBlank()) return SlotConfig()
        return runCatching { json.decodeFromString<SlotConfig>(raw) }
            .getOrElse { SlotConfig() }
    }
}
