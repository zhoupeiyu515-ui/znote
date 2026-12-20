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
 * - **B-1d 首次设置**：`onboarding`（S22 · `ROADMAP-oss.md` M1「陌生人闭环」第一块）
 *
 * 其余未落地的屏（S06 canvas / S08 attachment / S10 type / S11 prop-sheet /
 * S15–S16 settings 群 / S19 sync / S21 update / S23 transfer / S24 history 等）
 * 随对应批次落地 —— 逐条见 `SPEC-screens.md` §3.1.2。
 */
object Routes {

    /** S01 首屏·工作区。 */
    const val HOME = "home"

    /**
     * S02 搜索结果 —— **已下线为独立屏**（D61）· 现在是 S04 的**搜索模式**。
     *
     * ⚠️ **URL 保留**（`SPEC-screens.md:597` 明文要求）：旧深链 `search?q={q}`
     *    与分享链接必须仍能落地 → 这条路由**仍在 NavHost 注册**，
     *    但它渲染的是 **S04「全部」屏的搜索模式**（预填搜索词），**不是独立屏**。
     *
     * ⚠️ **注册 ≠ 有独立屏** —— 下线的是「独立搜索屏」，不是这条 URL。
     *    删掉它 = 旧深链落空 = 死路（违反 `SPEC-screens.md` 的全局导航硬性要求 #5）。
     */
    const val SEARCH = "search?q={q}"

    /** S05 条目详情。`id` = ULID 形态字符串（**不是 UUID**）。 */
    const val BLOCK = "block/{id}"

    /** S12 回收站。 */
    const val TRASH = "trash"

    /** S04 视图页（预置视图 = 预置 filter）。 */
    const val VIEW = "view/{viewId}"

    /** S14 捕获入口设置。 */
    const val SETTINGS_CAPTURE = "settings/capture"

    /** S18 导出。 */
    const val SETTINGS_EXPORT = "settings/export"

    /** S20 关于与更新。 */
    const val SETTINGS_ABOUT = "settings/about"

    /**
     * S17 隐私与明文窗口（`SPEC-screens.md` §3.1 · D32）。
     *
     * ⚠️ 本屏**只持久化两档明文开关的偏好**（`data/PrivacyStore`）——
     *    真正的 AI 出设备行为属**阶段 D**；敏感数据模式（按类型标记）也未落地。
     */
    const val SETTINGS_PRIVACY = "settings/privacy"

    /**
     * S22 首次设置向导（`SPEC-screens.md` §3.1 的路由名）。
     *
     * ⚠️ **不在 [TABS] 里** → `MainActivity` 的 `tabIndex = -1` → 整屏**没有底栏**
     *    （向导是一次性流程，底栏会让人以为可以中途跳去别处）。
     * ⚠️ 它是**首次启动的起点**（`MainActivity` 的三重判定），
     *    完成时 `popUpTo(ONBOARDING) { inclusive = true }` → 返回键不会再回到向导。
     */
    const val ONBOARDING = "onboarding"

    /**
     * 旧「时间线」一级页 —— **v1.3 已降为 [ALL] 内的一个视图**（`all?view=timeline`）。
     *
     * ⚠️ 常量保留一个版本：`SPEC-screens.md` §3.1.1 要求「保留别名一个版本」。
     *    NavHost 里仍注册，渲染的是 [ALL] 那一屏（`viewId = timeline`），
     *    以免旧返回栈 / 深链落空。
     */
    const val TIMELINE = "timeline"

    /** S04 全部（底栏一级格 3 · 查找）。`viewId` 默认 [DEFAULT_ALL_VIEW]。 */
    const val ALL = "all?view={viewId}"

    /** `all` 的默认视图 —— 时间线（底栏第 3 格是「全部」，落进去先看时间线）。 */
    const val DEFAULT_ALL_VIEW = "timeline"

    /** 类型清单（底栏一级页）。 */
    const val TYPES = "types"

    /** 待整理（底栏一级页 · S29 · v1.3）。 */
    const val INBOX = "inbox"

    /** 我的（底栏一级页）。 */
    const val ME = "me"

    /**
     * 底栏四个一级页 —— **顺序即 tab 顺序**（今日 / 待整理 / 全部 / 我的）。
     *
     * ⚠️ 底栏只在**这些路由**上显示；其余（详情 / 搜索 / 回收站 / 导出 / 关于）
     *    是全屏页，不挂底栏。
     *
     * ⚠️ v1.3（D38）已落地目标态：第 3 格从「时间线」改为「**全部**」（S04）——
     *    时间线降为该屏内的一个视图，符合 `SPEC-screens.md` INV-N2。
     *
     * ⚠️ 这里存的是**路由 pattern**（用于匹配 `NavDestination.route` 做高亮），
     *    带参数的 pattern **不能直接拿去 navigate** —— 用 [tabTarget] 转换。
     */
    val TABS = listOf(HOME, INBOX, ALL, ME)

    /**
     * 底栏 tab 的**实际导航目标**。
     *
     * `all` 带查询参数：直接 navigate pattern 会把 `{viewId}` 当字面值传进去。
     */
    fun tabTarget(pattern: String): String = if (pattern == ALL) all() else pattern

    /**
     * 构造 [SEARCH] 的实际路由。
     *
     * ⚠️ 参数值必须 **URL 编码** —— 搜索词里可能有 `?` / `&` / 空格 / 中文标点，
     *    不编码会被 NavController 截断（查询串变形）。
     */
    fun search(query: String): String = "search?q=${encodeComponent(query)}"

    /** 构造 [BLOCK] 的实际路由。 */
    fun block(id: String): String = "block/$id"

    /** 构造 [VIEW] 的实际路由（**旧别名**，一个版本后移除）。 */
    fun view(viewId: String): String = "view/$viewId"

    /** 构造 [ALL] 的实际路由 —— `viewId` 缺省为时间线。 */
    fun all(viewId: String = DEFAULT_ALL_VIEW): String = "all?view=$viewId"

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
