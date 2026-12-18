package app.znote.data

import android.content.Context

/**
 * 导出备份的本地记录（C-8.2 方案 A 的配套）。
 *
 * | 字段 | 用途 |
 * |---|---|
 * | `lastBackupAt` | 上次成功写出快照文件的墙钟时间（0 = 从未导出过）—— 只在导出屏展示，**不参与任何仲裁** |
 *
 * ⚠️ 这不是同步状态，也不是「数据已被备份」的保证 —— 文件是否真的到了用户手里，
 *    只有用户自己知道。这里只记录「本机曾经成功写出过一次快照」。
 */
class BackupStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 上次成功导出快照的时间戳（0 = 从未导出过）。 */
    var lastBackupAt: Long
        get() = prefs.getLong(KEY_LAST_BACKUP_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_BACKUP_AT, value).apply()

    private companion object {
        const val PREFS_NAME = "znote_backup"
        const val KEY_LAST_BACKUP_AT = "last_backup_at"
    }
}
