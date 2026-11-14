package app.znote.nav

/**
 * 路由表 —— **与 `docs/SPEC-screens.md` §3.1 逐条对应**。
 *
 * ⚠️ **只登记「本轮已落地」的路由。**
 *    未落地的屏**不登记** —— 登记了但里面是空白 = 死路，
 *    违反全局导航硬性要求 #5「任何屏都不得是死路」。
 *
 * 阶段 B 的落地批次（`SPEC-screens.md` §3.1.1 ③）：
 * - **B-1a 导航骨架**：`home` · `block/{id}` · `settings/about`
 * - **B-1b 删除闭环**：`trash` · `search?q={q}`
 *
 * 其余 19 条（S03 today / S04 view / S06 canvas / S07 capture / S08 attachment /
 * S09 types / S10 type / S11 prop-sheet / S13 settings / S14–S19 settings 群 /
 * S21 update / S22 onboarding / S23 transfer / S24 history / S25 error）
 * 随对应批次落地。
 */
object Routes {

    /** S01 首屏·工作区。 */
    const val HOME = "home"

    /** S02 搜索结果（`q` 可空）。 */
    const val SEARCH = "search?q={q}"

    /** S05 条目详情。`id` = ULID 形态字符串（**不是 UUID**）。 */
    const val BLOCK = "block/{id}"

    /** S12 回收站。 */
    const val TRASH = "trash"

    /** S04 视图页（预置视图 = 预置 filter）。 */
    const val VIEW = "view/{viewId}"

    /** S18 导出。 */
    const val SETTINGS_EXPORT = "settings/export"

    /** S20 关于与更新。 */
    const val SETTINGS_ABOUT = "settings/about"

    /** 时间线（底栏一级页）。 */
    const val TIMELINE = "timeline"

    /** 类型清单（底栏一级页）。 */
    const val TYPES = "types"

    /** 待整理（底栏一级页 · S29 · v1.3）。 */
    const val INBOX = "inbox"

    /** 我的（底栏一级页）。 */
    const val ME = "me"

    /**
     * 底栏四个一级页 —— **顺序即 tab 顺序**（今日 / 待整理 / 时间线 / 我的）。
     *
     * ⚠️ 底栏只在**这些路由**上显示；其余（详情 / 搜索 / 回收站 / 导出 / 关于）
     *    是全屏页，不挂底栏。
     *
     * ⚠️ v1.3（D38）目标态是 今日 / 待整理 / 全部 / 我的 —— 「全部」与时间线视图
     *    的合并属 P4（`view/{viewId}` → `all?view=`），本轮先把「类型」换成「待整理」，
     *    保证四格**每一格都有已落地的屏**（登记空屏 = 死路）。
     */
    val TABS = listOf(HOME, INBOX, TIMELINE, ME)

    /**
     * 构造 [SEARCH] 的实际路由。
     *
     * ⚠️ 参数值必须 **URL 编码** —— 搜索词里可能有 `?` / `&` / 空格 / 中文标点，
     *    不编码会被 NavController 截断（查询串变形）。
     */
    fun search(query: String): String = "search?q=${encodeComponent(query)}"

    /** 构造 [BLOCK] 的实际路由。 */
    fun block(id: String): String = "block/$id"

    /** 构造 [VIEW] 的实际路由。 */
    fun view(viewId: String): String = "view/$viewId"

    /**
     * URL 组件编码（UTF-8 + 百分号）。
     *
     * ⚠️ **自己实现而不用 `android.net.Uri.encode`** —— 后者是 Android framework，
     *    JVM 单元测试里是 stub（调用即抛「not mocked」）→ 路由表就**没法测**了。
     *    这里的行为与 `Uri.encode(s, null)` 一致：
     *    unreserved 字符原样保留，其余按 UTF-8 字节逐个 `%XX`。
     */
    private fun encodeComponent(s: String): String {
        val sb = StringBuilder(s.length)
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt().toChar()
            if (c in UNRESERVED) {
                sb.append(c)
            } else {
                sb.append('%')
                sb.append(HEX[(b.toInt() shr 4) and 0x0F])
                sb.append(HEX[b.toInt() and 0x0F])
            }
        }
        return sb.toString()
    }

    /** RFC 3986 的 unreserved 字符集（与 Android `Uri.encode` 一致）。 */
    private const val UNRESERVED =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-!.~'()*"

    private const val HEX = "0123456789ABCDEF"
}
