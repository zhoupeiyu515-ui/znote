package app.znote

import android.app.Application
import app.znote.data.NoteStore
import app.znote.data.ReminderScheduler
import app.znote.data.ensureSearchIndex
import app.znote.data.pruneLegacyStatusProps
import app.znote.data.ZNoteDb
import app.znote.data.sqliteEngineVersion
import app.znote.diag.BootTrace
import app.znote.diag.CrashReporter
import app.znote.update.UpdateStore

/**
 * 阶段 A 应用入口。
 *
 * 阶段 A 不做后台工作（D7：自动整理放在「打开 App 时」执行），因此这里只持有容器。
 * 正式版本需要在此持有数据库 / 仓库 / 设置的完整容器。
 *
 * ⚠️ **初始化失败不许让进程死掉** —— `Application.onCreate` 抛异常等于 App 直接闪退，
 * 用户什么都看不到。因此这里的初始化是「尽力而为」：失败时记录 [initError]，
 * 由界面显示可读的错误页。
 */
class ZNoteApp : Application() {

    lateinit var db: ZNoteDb
        private set

    /** 数据仓库。初始化失败时为 null —— 界面据此显示错误页。 */
    var store: NoteStore? = null
        private set

    /** 初始化失败的说明（可读）。 */
    var initError: String? = null
        private set

    override fun onCreate() {
        super.onCreate()
        // ⚠️ 必须是第一件业务逻辑 —— 之后的任何异常都要能被记录下来
        CrashReporter.install(this)
        // 应用内更新：升级后的首次启动补记「最高 versionCode」+「安装成功」——
        // 不依赖 `PACKAGE_ADDED` 广播（更新安装会把 App 置为 stopped，广播未必送达）。
        runCatching { UpdateStore(this).noteInstalledVersion(BuildConfig.VERSION_CODE) }
        BootTrace.mark(this, STAGE_APP_START)
        // S15 到期提醒：每次启动确保每日 9:00 的本地提醒还排着
        // （`setInexactRepeating` 在重启/强停后会丢 → BOOT_COMPLETED 的 Receiver 重排，这里兜底）。
        // 只是设置一个本地 AlarmManager，不联网、不读库 —— 包 runCatching 以免拖垮启动。
        runCatching { ReminderScheduler.ensureScheduled(this) }
        try {
            BootTrace.mark(this, STAGE_DB_CREATING)
            db = ZNoteDb(this)
            BootTrace.mark(this, STAGE_DB_CREATED)
            val s = NoteStore(db)
            // 首次启动写入默认类型定义（`type:todo`）—— 与 core-model 的"类型即数据"一致：
            // 类型本身也是普通块 + 扁平属性，不需要任何代码改动就能加新类型。
            s.ensureDefaultType()
            BootTrace.mark(this, STAGE_DEFAULT_TYPE)
            s.loadTypes()
            BootTrace.mark(this, STAGE_TYPES_LOADED)
            // V2.124 数据修补：删掉**历史遗留**的孤儿 `status` 属性（老 note 块上那个
            // 「类型定义里不存在」的属性）——**幂等**（第二遍一行都不命中、零写入）。
            // ⚠️ 包 runCatching：一次性补丁失败不该拖垮启动（下次启动会再试）。
            runCatching { s.pruneLegacyStatusProps() }
            // 检索索引自愈 —— 老库没有 `block_search` 行时全量重建一次。
            // ⚠️ 必须在 loadTypes 之后（算类型名需要类型注册表）。
            // ⚠️ **这一步只做「是否需要重建」的判断**（两条 COUNT，微秒级）；
            //    真正的全量重建已在 `ensureSearchIndex` 内部转 IO 线程
            //    （2026-11-15 改）—— 不再阻塞冷启动首帧。
            s.ensureSearchIndex()
            BootTrace.mark(this, STAGE_INDEX_CHECKED)
            store = s
            BootTrace.mark(this, STAGE_READY)
        } catch (e: Throwable) {
            initError = buildString {
                append("异常类型: ").append(e.javaClass.name).append('\n')
                append("信息: ").append(e.message ?: "(无)").append('\n')
                append("SQLite 版本: ").append(
                    // ⚠️ `db` 可能未完成赋值（lateinit）→ 访问它会抛 → 整段包 runCatching
                    runCatching { sqliteEngineVersion(db.readableDatabase) }.getOrNull()
                        ?: "(取不到)",
                )
            }
        }
    }

    companion object {
        /** 启动完成的标记 —— 到达这里说明启动路径走完了。 */
        const val STAGE_READY = "app:ready"

        const val STAGE_APP_START = "app:onCreate"
        const val STAGE_DB_CREATING = "db:creating"
        const val STAGE_DB_CREATED = "db:created"
        const val STAGE_DEFAULT_TYPE = "store:defaultType"
        const val STAGE_TYPES_LOADED = "store:typesLoaded"

        /**
         * 索引**已检查**（不代表已建好）。
         *
         * ⚠️ 2026-11-15 起语义变了：全量重建在后台进行，这个标记只表示
         * 「已判断是否需要重建」。原名 `STAGE_INDEX_OK`（"indexEnsured"）
         * 会误导成「索引已就绪」—— 改名为 `STAGE_INDEX_CHECKED`。
         */
        const val STAGE_INDEX_CHECKED = "store:indexChecked"
    }
}
