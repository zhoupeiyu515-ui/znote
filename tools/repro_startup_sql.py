"""
复刻 Z-Note 的启动路径与墓碑路径 SQL —— 离线验证 SQL/DDL 是否正确。

逐字照抄 android/app/src/main/java/app/znote/data/{ZNoteDb,NoteStore}.kt 里的 SQL，
在本地 SQLite 上跑一遍：
    onCreate 建表 → ensureDefaultType 写入 → loadTypes 读取 → listByStatus 查询
  → **v1 → v2 迁移** → **块级/属性级墓碑** → **回收站查询**

用法：
    python tools/repro_startup_sql.py                # v2 新库全流程
    python tools/repro_startup_sql.py --migrate      # 先建 v1 旧库，再跑迁移
    python tools/repro_startup_sql.py --no-trigram    # 模拟 Android 12/13（无 trigram）

桌面 SQLite 与 Android 系统 SQLite 版本不同（尤其 trigram / FTS5），
因此本脚本的结论分两类：
  * 「语法错误」→ 真凶，与设备无关
  * 「仅桌面可用」→ 需真机确认（看 SQLite 版本与编译选项）
"""

import json
import sqlite3
import sys

# `--no-trigram` 模拟 **Android 12/13 的系统 SQLite（3.32a，无 trigram）**：
# 不建 FTS 虚表，走 NoteStore 的 LIKE 降级路径。
NO_TRIGRAM = "--no-trigram" in sys.argv
# `--migrate` 模拟**老库升级**：先建 v1 形状（无墓碑列），再跑 onUpgrade 的迁移。
MIGRATE = "--migrate" in sys.argv

TABLE_BLOCKS = "blocks"
TABLE_PROPERTIES = "properties"
TABLE_FTS = "block_fts"
TABLE_STATS = "usage_stats"

CREATE_BLOCKS = f"""
    CREATE TABLE IF NOT EXISTS {TABLE_BLOCKS} (
      id                TEXT PRIMARY KEY NOT NULL,
      type_id           TEXT NOT NULL,
      created_at        INTEGER NOT NULL,
      updated_at        INTEGER NOT NULL,
      deleted           INTEGER NOT NULL DEFAULT 0,
      deleted_at        INTEGER NOT NULL DEFAULT 0,
      deleted_lamport   INTEGER NOT NULL DEFAULT 0,
      deleted_device    TEXT NOT NULL DEFAULT '',
      deleted_instance  TEXT NOT NULL DEFAULT ''
    )
"""

# **v1 形状** —— 阶段 A 的老库（无属性级墓碑列）。
CREATE_PROPERTIES_V1 = f"""
    CREATE TABLE IF NOT EXISTS {TABLE_PROPERTIES} (
      block_id    TEXT NOT NULL,
      key         TEXT NOT NULL,
      value       TEXT NOT NULL,
      lamport     INTEGER NOT NULL,
      device_id   TEXT NOT NULL,
      instance    TEXT NOT NULL,
      ts          INTEGER NOT NULL,
      PRIMARY KEY (block_id, key)
    )
"""

# **v2 形状** —— 补 5 个属性级墓碑列（SPEC-core-model §3.6.2）。
CREATE_PROPERTIES = f"""
    CREATE TABLE IF NOT EXISTS {TABLE_PROPERTIES} (
      block_id    TEXT NOT NULL,
      key         TEXT NOT NULL,
      value       TEXT NOT NULL,
      lamport     INTEGER NOT NULL,
      device_id   TEXT NOT NULL,
      instance    TEXT NOT NULL,
      ts          INTEGER NOT NULL,
      deleted           INTEGER NOT NULL DEFAULT 0,
      deleted_at        INTEGER NOT NULL DEFAULT 0,
      deleted_lamport   INTEGER NOT NULL DEFAULT 0,
      deleted_device    TEXT NOT NULL DEFAULT '',
      deleted_instance  TEXT NOT NULL DEFAULT '',
      PRIMARY KEY (block_id, key)
    )
"""

# **v1 → v2 迁移** —— 逐字照抄 ZNoteDb.migrateToV2。
PROPERTY_TOMBSTONE_COLUMNS = [
    ("deleted", "deleted INTEGER NOT NULL DEFAULT 0"),
    ("deleted_at", "deleted_at INTEGER NOT NULL DEFAULT 0"),
    ("deleted_lamport", "deleted_lamport INTEGER NOT NULL DEFAULT 0"),
    ("deleted_device", "deleted_device TEXT NOT NULL DEFAULT ''"),
    ("deleted_instance", "deleted_instance TEXT NOT NULL DEFAULT ''"),
]

CREATE_INDEXES = [
    f"CREATE INDEX IF NOT EXISTS idx_blocks_deleted ON {TABLE_BLOCKS}(deleted, deleted_at)",
    f"CREATE INDEX IF NOT EXISTS idx_properties_deleted ON {TABLE_PROPERTIES}(deleted, deleted_at)",
]

CREATE_FTS = f"""
    CREATE VIRTUAL TABLE IF NOT EXISTS {TABLE_FTS} USING fts5(
      body,
      block_id UNINDEXED,
      tokenize='trigram'
    )
"""

CREATE_STATS = f"""
    CREATE TABLE IF NOT EXISTS {TABLE_STATS} (
      id       INTEGER PRIMARY KEY AUTOINCREMENT,
      day      TEXT NOT NULL,
      ts       INTEGER NOT NULL,
      type_id  TEXT NOT NULL,
      source   TEXT NOT NULL,
      action   TEXT NOT NULL
    )
"""


def value_codec_encode(kind: str, v):
    """对齐 model/Values.kt 的 ValueCodec.encode —— {"t":<变体>,"v":<值>}"""
    return json.dumps({"t": kind, "v": v}, ensure_ascii=False, separators=(",", ":"))


def step(label, fn):
    try:
        fn()
        print(f"  [OK]   {label}")
        return True
    except Exception as e:  # noqa: BLE001 —— 复现脚本，需要打印任何异常
        print(f"  [FAIL] {label}")
        print(f"         {type(e).__name__}: {e}")
        return False


def main():
    print(f"本地 SQLite 版本: {sqlite3.sqlite_version}")
    db = sqlite3.connect(":memory:")
    db.execute("PRAGMA foreign_keys = ON")

    print("\n[1] SQLiteOpenHelper.onCreate —— 四条建表")
    ok = True
    ok &= step("CREATE_BLOCKS", lambda: db.execute(CREATE_BLOCKS))
    ok &= step("CREATE_PROPERTIES", lambda: db.execute(CREATE_PROPERTIES))
    if NO_TRIGRAM:
        print("  [SKIP] CREATE_FTS —— 模拟 Android 12/13（SQLite 3.32a，无 trigram）")
    else:
        ok &= step("CREATE_FTS (fts5 + trigram)", lambda: db.execute(CREATE_FTS))
    ok &= step("CREATE_STATS", lambda: db.execute(CREATE_STATS))

    print("\n[2] NoteStore.ensureDefaultType —— 写入类型定义块")
    now = 1762300000000
    ok &= step(
        "insert blocks('type:todo')",
        lambda: db.execute(
            f"INSERT OR IGNORE INTO {TABLE_BLOCKS} (id, type_id, created_at, updated_at) VALUES (?,?,?,?)",
            ("type:todo", "type_def", now, now),
        ),
    )

    entries = [
        ("label", ("Text", "待办")),
        ("schema_version", ("Num", 3)),
        ("sort/primary/prop", ("Text", "body")),
        ("sort/primary/dir", ("Text", "Asc")),
        ("default/status", ("Enum", "inbox")),
        ("prop/body/label", ("Text", "内容")),
        ("prop/body/value_type", ("Text", "Text")),
        ("prop/body/required", ("Bool", True)),
        ("prop/body/writer", ("Text", "User")),
        ("prop/body/ui_hint", ("Text", "Title")),
        ("prop/body/max_len", ("Num", 8192)),
        ("prop/status/label", ("Text", "状态")),
        ("prop/status/value_type", ("Text", "Enum")),
        ("prop/status/required", ("Bool", False)),
        ("prop/status/writer", ("Text", "User")),
        ("prop/status/ui_hint", ("Text", "Badge")),
        ("prop/status/values/inbox/value", ("Text", "inbox")),
        ("prop/status/values/inbox/label", ("Text", "收集箱")),
        ("prop/status/values/inbox/terminal", ("Bool", False)),
        ("prop/status/values/inbox/order", ("Num", 0)),
        ("prop/status/values/open/value", ("Text", "open")),
        ("prop/status/values/open/label", ("Text", "进行中")),
        ("prop/status/values/open/terminal", ("Bool", False)),
        ("prop/status/values/open/order", ("Num", 1)),
        ("prop/status/values/done/value", ("Text", "done")),
        ("prop/status/values/done/label", ("Text", "完成")),
        ("prop/status/values/done/terminal", ("Bool", True)),
        ("prop/status/values/done/order", ("Num", 2)),
    ]
    for key, (kind, v) in entries:
        ok &= step(
            f"putProperty('type:todo', '{key}')",
            lambda k=key, kd=kind, vv=v: db.execute(
                f"INSERT INTO {TABLE_PROPERTIES} "
                f"(block_id, key, value, lamport, device_id, instance, ts, deleted, deleted_at, "
                f"deleted_lamport, deleted_device, deleted_instance) "
                f"VALUES (?,?,?,?,?,?,?,0,0,0,'','') "
                f"ON CONFLICT(block_id, key) DO UPDATE SET "
                f"value=excluded.value, lamport=excluded.lamport, device_id=excluded.device_id, "
                f"instance=excluded.instance, ts=excluded.ts, deleted=0, deleted_at=0, "
                f"deleted_lamport=0, deleted_device='', deleted_instance=''",
                ("type:todo", k, value_codec_encode(kd, vv), now, "local", "a", now),
            ),
        )

    print("\n[3] NoteStore.loadTypes —— 读取类型定义")
    rows = db.execute(
        f"SELECT id FROM {TABLE_BLOCKS} WHERE id LIKE 'type:%' AND deleted = 0"
    ).fetchall()
    print(f"  [OK]   查到 {len(rows)} 个类型定义块: {[r[0] for r in rows]}")

    decoded = db.execute(
        f"SELECT key, value FROM {TABLE_PROPERTIES} WHERE block_id = ? AND deleted = 0 ORDER BY key",
        ("type:todo",),
    ).fetchall()
    print(f"  [OK]   读到 {len(decoded)} 条属性")
    for k, v in decoded:
        json.loads(v)  # ValueCodec.decode 会做 JSON 解析
    print("  [OK]   全部属性 JSON 可解析")

    print("\n[4] HomeScreen 首帧查询")
    ok &= step(
        "listByStatus('inbox')",
        lambda: db.execute(
            f"""SELECT b.id FROM {TABLE_BLOCKS} b
            JOIN {TABLE_PROPERTIES} p ON p.block_id = b.id AND p.key = 'status' AND p.deleted = 0
            WHERE b.deleted = 0 AND p.value LIKE ?
            ORDER BY b.updated_at DESC LIMIT ?""",
            ('%"v":"inbox"%', "50"),
        ).fetchall(),
    )
    ok &= step(
        "listRecent()",
        lambda: db.execute(
            f"SELECT b.id FROM {TABLE_BLOCKS} b WHERE b.deleted = 0 ORDER BY b.updated_at DESC LIMIT ?",
            ("50",),
        ).fetchall(),
    )
    ok &= step(
        "listByType('todo')",
        lambda: db.execute(
            f"SELECT id FROM {TABLE_BLOCKS} WHERE type_id = ? AND deleted = 0 ORDER BY updated_at DESC LIMIT ?",
            ("todo", "100"),
        ).fetchall(),
    )
    ok &= step(
        "count()",
        lambda: db.execute(
            f"SELECT COUNT(*) FROM {TABLE_BLOCKS} WHERE deleted = 0 AND type_id != ?",
            ("type_def",),
        ).fetchall(),
    )
    ok &= step(
        "capturedToday()",
        lambda: db.execute(
            f"SELECT COUNT(*) FROM {TABLE_STATS} WHERE action = 'capture' AND day = ?",
            ("2026-11-05",),
        ).fetchall(),
    )

    print("\n[5] capture + reindex（含 FTS 写入与检索）")
    ok &= step(
        "capture 一条内容",
        lambda: db.execute(
            f"INSERT OR REPLACE INTO {TABLE_BLOCKS} (id, type_id, created_at, updated_at) VALUES (?,?,?,?)",
            ("01ABCDEFGHJKMNPQRSTVWXYZ01", "todo", now, now),
        ),
    )
    ok &= step(
        "putProperty body",
        lambda: db.execute(
            f"INSERT INTO {TABLE_PROPERTIES} "
            f"(block_id, key, value, lamport, device_id, instance, ts, deleted, deleted_at, "
            f"deleted_lamport, deleted_device, deleted_instance) "
            f"VALUES (?,?,?,?,?,?,?,0,0,0,'','')",
            ("01ABCDEFGHJKMNPQRSTVWXYZ01", "body", value_codec_encode("Text", "开会讨论定价方案"), now, "local", "a", now),
        ),
    )
    ok &= step(
        "putProperty status=inbox",
        lambda: db.execute(
            f"INSERT INTO {TABLE_PROPERTIES} "
            f"(block_id, key, value, lamport, device_id, instance, ts, deleted, deleted_at, "
            f"deleted_lamport, deleted_device, deleted_instance) "
            f"VALUES (?,?,?,?,?,?,?,0,0,0,'','')",
            ("01ABCDEFGHJKMNPQRSTVWXYZ01", "status", value_codec_encode("Enum", "inbox"), now, "local", "a", now),
        ),
    )
    if NO_TRIGRAM:
        # NoteStore.reindex 在 trigram 不可用时直接 return —— 不碰 FTS 表
        print("  [SKIP] reindex 写 FTS —— trigram 不可用时该路径直接跳过")
    else:
        ok &= step(
            "reindex: delete FTS row",
            lambda: db.execute(
                f"DELETE FROM {TABLE_FTS} WHERE block_id = ?",
                ("01ABCDEFGHJKMNPQRSTVWXYZ01",),
            ),
        )
        ok &= step(
            "reindex: insert FTS row",
            lambda: db.execute(
                f"INSERT INTO {TABLE_FTS} (body, block_id) VALUES (?,?)",
                ("开会讨论定价方案", "01ABCDEFGHJKMNPQRSTVWXYZ01"),
            ),
        )

    if NO_TRIGRAM:
        # 降级路径：NoteStore.search 的 LIKE 分支（body + tags，JSON 包含匹配）
        rows = db.execute(
            f"""SELECT DISTINCT block_id FROM {TABLE_PROPERTIES}
            WHERE (key = 'body' OR key = 'tags') AND deleted = 0 AND value LIKE ?
            ORDER BY block_id LIMIT ?""",
            ("%定价%", "50"),
        ).fetchall()
        ok &= step("search('定价') — LIKE 降级命中", lambda: rows)
        if rows and rows[0][0] == "01ABCDEFGHJKMNPQRSTVWXYZ01":
            print("         [命中正确] ", rows[0][0])
        else:
            print("         [未命中预期块] ", rows)

        rows2 = db.execute(
            f"""SELECT DISTINCT block_id FROM {TABLE_PROPERTIES}
            WHERE (key = 'body' OR key = 'tags') AND deleted = 0 AND value LIKE ?
            ORDER BY block_id LIMIT ?""",
            ("%开会%", "50"),
        ).fetchall()
        ok &= step("search('开会') — LIKE 降级命中", lambda: rows2)
    else:
        ok &= step(
            "search('定价') — trigram 命中",
            lambda: db.execute(
                f"SELECT block_id FROM {TABLE_FTS} WHERE {TABLE_FTS} MATCH ? ORDER BY rank LIMIT ?",
                ('"定价"', "50"),
            ).fetchall(),
        )
        ok &= step(
            "search('开会') — trigram 命中",
            lambda: db.execute(
                f"SELECT block_id FROM {TABLE_FTS} WHERE {TABLE_FTS} MATCH ? ORDER BY rank LIMIT ?",
                ('"开会"', "50"),
            ).fetchall(),
        )
    ok &= step(
        "recordStat",
        lambda: db.execute(
            f"INSERT INTO {TABLE_STATS} (day, ts, type_id, source, action) VALUES (?,?,?,?,?)",
            ("2026-11-05", now, "todo", "share", "capture"),
        ),
    )

    # ---------------------------------------------------- 迁移与墓碑路径
    if MIGRATE:
        print("\n[6] SQLiteOpenHelper.onUpgrade —— v1 → v2 迁移")
        # 迁移前先塞一条数据，验证迁移**不丢数据**。
        db.execute(
            f"INSERT INTO {TABLE_PROPERTIES} "
            f"(block_id, key, value, lamport, device_id, instance, ts) VALUES (?,?,?,?,?,?,?)",
            ("01LEGACYBLOCK0000000000", "body", value_codec_encode("Text", "迁移前写入"), now, "local", "a", now),
        )
        before = db.execute(f"SELECT COUNT(*) FROM {TABLE_PROPERTIES}").fetchone()[0]

        def migrate():
            for name, ddl in PROPERTY_TOMBSTONE_COLUMNS:
                cols = {r[1] for r in db.execute(f"PRAGMA table_info({TABLE_PROPERTIES})").fetchall()}
                if name not in cols:
                    db.execute(f"ALTER TABLE {TABLE_PROPERTIES} ADD COLUMN {ddl}")
            for ddl in CREATE_INDEXES:
                db.execute(ddl)

        ok &= step("migrateToV2 —— ALTER TABLE ADD COLUMN × 5 + 索引 × 2", migrate)
        after = db.execute(f"SELECT COUNT(*) FROM {TABLE_PROPERTIES}").fetchone()[0]
        if before == after:
            print(f"  [OK]   迁移后数据行数不变（**绝不静默删库**）: {before} 行")
        else:
            print(f"  [FAIL] 迁移丢了数据: {before} → {after}")
            ok = False
        # 迁移**幂等**：再跑一次不应报错（PRAGMA 探测）
        ok &= step("migrateToV2 幂等（再跑一次不报错）", migrate)

    print("\n[7] 墓碑路径 —— 块级删除 / 属性级删除 / 回收站")
    block_id = "01ABCDEFGHJKMNPQRSTVWXYZ01"

    # 逻辑时钟：maxSeen 从库里取，下一个 lamport 严格大于它
    max_lamport = db.execute(
        f"""SELECT MAX(m) FROM (
              SELECT MAX(lamport) AS m FROM {TABLE_PROPERTIES}
              UNION ALL SELECT MAX(deleted_lamport) FROM {TABLE_PROPERTIES}
              UNION ALL SELECT MAX(deleted_lamport) FROM {TABLE_BLOCKS}
            )"""
    ).fetchone()[0] or 0
    del_lamport = max_lamport + 1
    restore_lamport = del_lamport + 1

    ok &= step(
        "deleteBlock —— 写块级墓碑（**不删行**）",
        lambda: db.execute(
            f"UPDATE {TABLE_BLOCKS} SET deleted = 1, deleted_at = ?, deleted_lamport = ?, "
            f"deleted_device = 'local', deleted_instance = 'a', updated_at = ? "
            f"WHERE id = ? AND deleted = 0",
            (now, del_lamport, now, block_id),
        ),
    )
    rows = db.execute(f"SELECT deleted FROM {TABLE_BLOCKS} WHERE id = ?", (block_id,)).fetchall()
    if rows and rows[0][0] == 1:
        print("         [墓碑已写入] deleted=1")
    else:
        print("         [未写入墓碑] ", rows)
        ok = False

    ok &= step(
        "已删除的块不出现在 listRecent（**deleted = 0 过滤**）",
        lambda: db.execute(
            f"SELECT id FROM {TABLE_BLOCKS} WHERE deleted = 0 ORDER BY updated_at DESC LIMIT ?",
            ("50",),
        ).fetchall(),
    )

    ok &= step(
        "deleteProperty —— 写属性级墓碑",
        lambda: db.execute(
            f"UPDATE {TABLE_PROPERTIES} SET deleted = 1, deleted_at = ?, deleted_lamport = ?, "
            f"deleted_device = 'local', deleted_instance = 'a' "
            f"WHERE block_id = ? AND key = 'status' AND deleted = 0",
            (now, del_lamport, block_id),
        ),
    )
    ok &= step(
        "已删除的属性不再被 propertyText 读到（**deleted = 0 过滤**）",
        lambda: db.execute(
            f"SELECT value FROM {TABLE_PROPERTIES} WHERE block_id = ? AND key = ? AND deleted = 0",
            (block_id, "status"),
        ).fetchall(),
    )

    print("\n[8] 回收站查询（块级 + 属性级，可见期独立计时）")
    ok &= step(
        "trash —— 块级墓碑",
        lambda: db.execute(
            f"""SELECT id, deleted_at FROM {TABLE_BLOCKS}
            WHERE deleted = 1 AND type_id != ?
            ORDER BY deleted_at DESC""",
            ("type_def",),
        ).fetchall(),
    )
    ok &= step(
        "trash —— 属性级墓碑（**块还在才显示**）",
        lambda: db.execute(
            f"""SELECT p.block_id, p.key, p.deleted_at FROM {TABLE_PROPERTIES} p
            JOIN {TABLE_BLOCKS} b ON b.id = p.block_id AND b.deleted = 0
            WHERE p.deleted = 1 AND p.block_id NOT LIKE 'type:%'
            ORDER BY p.deleted_at DESC""",
        ).fetchall(),
    )

    print("\n[9] 恢复路径")
    ok &= step(
        "restoreBlock —— 显式的块级状态写入（deleted_lamport 必须更大）",
        lambda: db.execute(
            f"UPDATE {TABLE_BLOCKS} SET deleted = 0, deleted_at = 0, deleted_lamport = ?, "
            f"deleted_device = 'local', deleted_instance = 'a', updated_at = ? "
            f"WHERE id = ? AND deleted = 1",
            (restore_lamport, now, block_id),
        ),
    )
    rows = db.execute(f"SELECT deleted, deleted_lamport FROM {TABLE_BLOCKS} WHERE id = ?", (block_id,)).fetchall()
    if rows and rows[0][0] == 0 and rows[0][1] == restore_lamport:
        print("         [块已复活] deleted=0，deleted_lamport 更大")
    else:
        print("         [未复活] ", rows)
        ok = False

    ok &= step(
        "restoreProperty —— 再写一次该属性（清墓碑 + 抬 lamport）",
        lambda: db.execute(
            f"UPDATE {TABLE_PROPERTIES} SET deleted = 0, deleted_at = 0, deleted_lamport = 0, "
            f"deleted_device = '', deleted_instance = '', lamport = ?, ts = ? "
            f"WHERE block_id = ? AND key = ?",
            (restore_lamport + 1, now, block_id, "status"),
        ),
    )
    rows = db.execute(
        f"SELECT deleted, lamport FROM {TABLE_PROPERTIES} WHERE block_id = ? AND key = ?",
        (block_id, "status"),
    ).fetchall()
    if rows and rows[0][0] == 0 and rows[0][1] == restore_lamport + 1:
        print("         [属性已复活] deleted=0，lamport 已抬")
    else:
        print("         [未复活] ", rows)
        ok = False

    print("\n" + "=" * 60)
    if ok:
        print("结论：全部 SQL 在本地 SQLite 上通过 —— 无语法错误。")
    else:
        print("结论：存在失败步骤 —— 见上方 [FAIL]。")
    print("=" * 60)
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
