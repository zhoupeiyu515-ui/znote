package app.znote.data

import android.content.Context

/**
 * 「这次捕获用哪个 typeId」的**唯一决策点** —— S22 首次设置向导的第 ③ 步。
 *
 * ## 为什么要有这一步
 *
 * 用户在首次设置里选了「新捕获的内容先放进哪个类型」，那个选择存在
 * [OnboardingStore.defaultTypeId]（本机偏好，不是 `type_def` 数据 —— D31）。
 * 捕获是**零决策路径**（P1），所以「读偏好」这件事必须发生在这里，
 * 而不是让用户在捕获页再选一次。
 *
 * ## 三条约束
 *
 * 1. **偏好里的 type 必须仍然存在** —— 类型是数据，用户可以删掉它
 *    （`NoteStore.deleteType`）。删掉之后还照用偏好 → `store.capture()` 里
 *    `types[typeId]` 为 `null` → 落进去的块**没有类型定义** → 详情页渲染不出来。
 *    → 找不到就**回落** [fallback]（`NoteStore.DEFAULT_TYPE_ID`）。
 * 2. **没选过 = 回落**（用户点了「跳过」）。
 * 3. **纯函数** —— 三个捕获入口（`CaptureActivity` / `ShareTargetActivity` /
 *    `CaptureSheet`）共用同一份判定，且可 JVM 单测（不碰 Android / SQLite）。
 */
object DefaultTypePick {

    /**
     * 选一个 typeId。
     *
     * @param preferred 用户在首次设置里选的类型（`null` = 没选 / 跳过了）
     * @param available 当前**库里真实存在**的类型 ID 集合
     * @param fallback 回落值（正常是 `NoteStore.DEFAULT_TYPE_ID`）
     */
    fun pick(preferred: String?, available: Collection<String>, fallback: String): String {
        val id = preferred?.trim().orEmpty()
        return if (id.isNotEmpty() && id in available) id else fallback
    }
}

/**
 * 捕获入口的取法 —— **三个调用点共用这一处**（`CaptureActivity` /
 * `ShareTargetActivity` / `CaptureSheet`），避免三处各写一遍「读偏好 + 校验」。
 *
 * ⚠️ `store.allTypesForExport()` 读的是**内存里的类型注册表**
 *    （`NoteStore.loadTypes()` 在启动时就装好了）—— 不查库，捕获路径上零 SQL 开销。
 */
fun defaultCaptureTypeId(context: Context, store: NoteStore): String = DefaultTypePick.pick(
    preferred = OnboardingStore(context).defaultTypeId,
    available = store.allTypesForExport().map { it.typeId },
    fallback = NoteStore.DEFAULT_TYPE_ID,
)
