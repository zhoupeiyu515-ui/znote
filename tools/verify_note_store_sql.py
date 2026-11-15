"""验证 NoteStore 的 SQL 改动 —— 在真实 SQLite 上跑一遍。

**为什么需要这个脚本**：本项目的 Kotlin 测试全是纯 JVM（无 Robolectric / 无
instrumented test），**没有任何测试会真正执行 NoteStore 的 SQL**。
所以 2026-11-15 的 `queryBlocks` 批量化改造（消除 N+1）与 `search` 的 JOIN 改造，
无法靠 `gradlew test` 验证 —— 语法错误或语义漂移会直接漏到真机。

这个脚本用 Python 的 sqlite3（真实 SQLite，含 FTS5）复刻 `ZNoteDb` 的 schema
与 `NoteStore` 的查询，逐条比对**改造前后的语义是否一致**。

**用法**：`python tools/verify_note_store_sql.py`
"""

import json
import os
import sqlite3
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

TABLE_BLOCKS = "blocks"
TABLE_PROPERTIES = "properties"
TABLE_FTS = "block_fts"
TABLE_SEARCH = "block_search"

# 与 ZNoteDb.kt 的 CREATE_* 逐字对齐
SCHEMA = [
    f"""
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
    """,
    f"""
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
    """,
    f"""
    CREATE TABLE IF NOT EXISTS {TABLE_SEARCH} (
      block_id  TEXT PRIMARY KEY NOT NULL,
      text      TEXT NOT NULL
    )
    """,
]

FAILURES = []


def check(name, actual, expected):
    ok = actual == expected
    print(f"  {'OK  ' if ok else 'FAIL'}  {name}")
    if not ok:
        print(f"        期望: {expected!r}")
        print(f"        实际: {actual!r}")
        FAILURES.append(name)
    return ok


def text_value(s):
    """对齐 Kotlin 的 ValueCodec：{\"t\":\"Text\",\"v\":\"...\"}。"""
    return json.dumps({"t": "Text", "v": s}, ensure_ascii=False, separators=(",", ":"))


def enum_value(s):
    """对齐 Kotlin 的 ValueCodec：{\"t\":\"Enum\",\"v\":\"...\"}。"""
    return json.dumps({"t": "Enum", "v": s}, ensure_ascii=False, separators=(",", ":"))


def tags_value(items):
    return json.dumps({"t": "Tags", "v": items}, ensure_ascii=False, separators=(",", ":"))


def as_text(raw):
    """对齐 Kotlin 的 ValueCodec.asText —— Text / Date / Enum 返回字符串，其余 null。"""
    if raw is None:
        return None
    try:
        obj = json.loads(raw)
    except (ValueError, TypeError):
        return None
    if obj.get("t") in ("Text", "Date", "Enum"):
        return obj.get("v")
    return None


def seed(db):
    """铺一份含各种边界情况的数据。"""
    # b1: 普通待办（body + status=inbox + tags + due）
    db.execute(f"INSERT INTO {TABLE_BLOCKS} VALUES ('b1','todo',1000,1000,0,0,0,'','')")
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('b1','body',?,5,'local','a',1000,0,0,0,'','')", (text_value("第一条"),))
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('b1','status',?,5,'local','a',1000,0,0,0,'','')", (enum_value("inbox"),))
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('b1','tags',?,5,'local','a',1000,0,0,0,'','')", (tags_value(["咖啡"]),))
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('b1','due',?,5,'local','a',1000,0,0,0,'','')", (text_value("2026-11-20"),))

    # b2: 没有 body 的块（body 缺失 → 应为空串）
    db.execute(f"INSERT INTO {TABLE_BLOCKS} VALUES ('b2','todo',2000,2000,0,0,0,'','')")
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('b2','status',?,5,'local','a',2000,0,0,0,'','')", (enum_value("open"),))

    # b3: body 是空文本（空串，不是缺失）
    db.execute(f"INSERT INTO {TABLE_BLOCKS} VALUES ('b3','todo',3000,3000,0,0,0,'','')")
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('b3','body',?,5,'local','a',3000,0,0,0,'','')", (text_value(""),))
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('b3','status',?,5,'local','a',3000,0,0,0,'','')", (enum_value("done"),))

    # b4: body 属性被墓碑（deleted=1）→ 列表里 body 应为空
    db.execute(f"INSERT INTO {TABLE_BLOCKS} VALUES ('b4','todo',4000,4000,0,0,0,'','')")
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('b4','body',?,5,'local','a',4000,1,5000,9,'local','a')", (text_value("已删正文"),))
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('b4','status',?,5,'local','a',4000,0,0,0,'','')", (enum_value("inbox"),))

    # b5: 整块被删（deleted=1）→ 不该出现在任何列表里
    db.execute(f"INSERT INTO {TABLE_BLOCKS} VALUES ('b5','todo',5000,5000,1,6000,9,'local','a')")
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('b5','body',?,5,'local','a',5000,0,0,0,'','')", (text_value("回收站里的"),))
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('b5','status',?,5,'local','a',5000,0,0,0,'','')", (enum_value("inbox"),))

    # b6: status 属性被墓碑 → 该块不算 inbox
    db.execute(f"INSERT INTO {TABLE_BLOCKS} VALUES ('b6','todo',6000,6000,0,0,0,'','')")
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('b6','body',?,5,'local','a',6000,0,0,0,'','')", (text_value("状态已删"),))
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('b6','status',?,5,'local','a',6000,1,7000,9,'local','a')", (enum_value("inbox"),))

    # b7: 类型定义块（type_def）—— 列表查询不排除它，但计数与检索要注意
    db.execute(f"INSERT INTO {TABLE_BLOCKS} VALUES ('type:todo','type_def',7000,7000,0,0,0,'','')")
    db.execute(f"INSERT INTO {TABLE_PROPERTIES} VALUES ('type:todo','label',?,5,'local','a',7000,0,0,0,'','')", (text_value("待办"),))

    # 检索索引
    for bid, txt in (("b1", "第一条 待办 咖啡"), ("b2", "待办"), ("b3", "待办"), ("b4", "待办"), ("b6", "状态已删 待办")):
        db.execute(f"INSERT INTO {TABLE_SEARCH} VALUES (?,?)", (bid, txt))


# ---------------------------------------------------------------- 改造后的实现

def new_query_blocks(db, sql, args):
    """复刻改造后的 NoteStore.queryBlocks（2 次 SQL）。"""
    meta = []
    for row in db.execute(sql, args):
        meta.append((row[0], row[1], row[2]))
    if not meta:
        return []

    ids = [m[0] for m in meta]
    props = {}
    for i in range(0, len(ids), 500):
        chunk = ids[i:i + 500]
        placeholders = ",".join("?" * len(chunk))
        sql2 = (
            f"SELECT block_id, key, value FROM {TABLE_PROPERTIES} "
            f"WHERE block_id IN ({placeholders}) AND key IN ('body','status') AND deleted = 0"
        )
        for row in db.execute(sql2, chunk):
            t = as_text(row[2])
            if t is None:
                continue
            props.setdefault(row[0], {})[row[1]] = t

    return [
        {"id": m[0], "typeId": m[1], "body": props.get(m[0], {}).get("body", ""),
         "status": props.get(m[0], {}).get("status"), "updatedAt": m[2]}
        for m in meta
    ]


# ---------------------------------------------------------------- 改造前的实现（N+1）

def old_query_blocks(db, sql, args):
    """复刻改造前的实现 —— 每行一次 detail()。"""
    out = []
    for row in db.execute(sql, args):
        bid = row[0]
        b = db.execute(
            f"SELECT id, type_id, created_at, updated_at FROM {TABLE_BLOCKS} WHERE id = ? AND deleted = 0",
            (bid,),
        ).fetchone()
        if b is None:
            continue

        def prop_text(key):
            r = db.execute(
                f"SELECT value FROM {TABLE_PROPERTIES} WHERE block_id = ? AND key = ? AND deleted = 0",
                (bid, key),
            ).fetchone()
            return as_text(r[0]) if r else None

        out.append({
            "id": b[0], "typeId": b[1],
            "body": prop_text("body") or "",
            "status": prop_text("status"),
            "updatedAt": b[3],
        })
    return out


def main():
    db = sqlite3.connect(":memory:")
    for stmt in SCHEMA:
        db.execute(stmt)
    # FTS5（trigram 在多数 Python 构建里没有，用默认 tokenizer 验证 JOIN 语法即可）
    try:
        db.execute(f"CREATE VIRTUAL TABLE IF NOT EXISTS {TABLE_FTS} USING fts5(body, block_id UNINDEXED)")
        has_fts = True
    except sqlite3.OperationalError:
        has_fts = False
    seed(db)

    print("=== 1. 新旧实现语义一致性（6 个列表查询）===")

    queries = [
        ("listRecent",
         f"SELECT b.id, b.type_id, b.updated_at FROM {TABLE_BLOCKS} b WHERE b.deleted = 0 ORDER BY b.updated_at DESC LIMIT ?",
         ["50"], "50"),
        ("listByStatus(inbox)",
         f"SELECT b.id, b.type_id, b.updated_at FROM {TABLE_BLOCKS} b "
         f"JOIN {TABLE_PROPERTIES} p ON p.block_id = b.id AND p.key = 'status' AND p.deleted = 0 "
         f"WHERE b.deleted = 0 AND p.value LIKE ? ORDER BY b.updated_at DESC LIMIT ?",
         ['%"v":"inbox"%', "50"], "50"),
        ("listInbox",
         f"SELECT b.id, b.type_id, b.updated_at FROM {TABLE_BLOCKS} b "
         f"JOIN {TABLE_PROPERTIES} p ON p.block_id = b.id AND p.key = 'status' AND p.deleted = 0 "
         f"WHERE b.deleted = 0 AND p.value LIKE ? ORDER BY b.created_at DESC LIMIT ?",
         ['%"v":"inbox"%', "50"], "50"),
        ("listByType(todo)",
         f"SELECT id, type_id, updated_at FROM {TABLE_BLOCKS} WHERE type_id = ? AND deleted = 0 ORDER BY updated_at DESC LIMIT ?",
         ["todo", "50"], "50"),
        ("search(LIKE 降级路径)",
         f"SELECT b.id, b.type_id, b.updated_at FROM {TABLE_SEARCH} s "
         f"JOIN {TABLE_BLOCKS} b ON b.id = s.block_id "
         f"WHERE s.text LIKE ? ESCAPE '\\' AND b.deleted = 0 ORDER BY s.block_id LIMIT ?",
         ["%待办%", "50"], "50"),
    ]

    for name, new_sql, new_args, *rest in queries:
        # 旧实现的 SQL 只有 id 一列 —— 复原
        old_sql = new_sql
        if " b.id, b.type_id, b.updated_at " in old_sql:
            old_sql = old_sql.replace("b.id, b.type_id, b.updated_at", "b.id")
        elif "SELECT id, type_id, updated_at" in old_sql:
            old_sql = old_sql.replace("SELECT id, type_id, updated_at", "SELECT id")
        # ⚠️ **参数个数必须与复原后的 SQL 对齐** —— 旧 SQL 里的 `?` 数量可能变了
        #    （例如 listRecent 旧版是 `LIMIT ?` 一个参数，而新版有两个）。
        old_args = list(new_args)
        n_placeholders = old_sql.count("?")
        if len(old_args) != n_placeholders:
            # listRecent：新版 args = [limit]，旧版 SQL 也是 [limit] —— 这里只兜底
            old_args = old_args[:n_placeholders] if n_placeholders > 0 else []
        try:
            old = old_query_blocks(db, old_sql, old_args)
        except sqlite3.OperationalError as e:
            print(f"  FAIL  {name} 旧实现 SQL 错误: {e}")
            FAILURES.append(name)
            continue
        new = new_query_blocks(db, new_sql, new_args)
        check(f"{name} 新旧结果一致", new, old)

    print()
    print("=== 2. 关键语义断言 ===")

    # listInbox：只有 status=inbox 且块未删的
    inbox = new_query_blocks(db, queries[2][1], queries[2][2])
    check("listInbox 只含 b1/b4（b6 的 status 已墓碑，b5 整块已删）",
          sorted(x["id"] for x in inbox), ["b1", "b4"])
    check("listInbox 按 created_at 倒序（b4 的 created_at=4000 晚于 b1 的 1000 → b4 在前）",
          [x["id"] for x in inbox], ["b4", "b1"])

    # body 缺失 → 空串；body 墓碑 → 空串
    recent = new_query_blocks(db, queries[0][1], queries[0][2])
    by_id = {x["id"]: x for x in recent}
    check("b1 body 正常", by_id["b1"]["body"], "第一条")
    check("b2 body 缺失 → 空串", by_id["b2"]["body"], "")
    check("b3 body 是空串（不是缺失）", by_id["b3"]["body"], "")
    check("b4 body 被墓碑 → 空串", by_id["b4"]["body"], "")
    check("b1 status 正常", by_id["b1"]["status"], "inbox")
    check("b2 status 正常", by_id["b2"]["status"], "open")
    check("b6 status 被墓碑 → null", by_id["b6"]["status"], None)

    # 搜索：已删除的块不出现
    s = new_query_blocks(db, queries[4][1], queries[4][2])
    check("搜索结果不含已删除的 b5", "b5" in [x["id"] for x in s], False)

    print()
    print("=== 3. countByStatus 与 listByStatus 的计数一致性 ===")

    def count_by_status(status):
        return db.execute(
            f"SELECT COUNT(*) FROM {TABLE_BLOCKS} b "
            f"JOIN {TABLE_PROPERTIES} p ON p.block_id = b.id AND p.key = 'status' AND p.deleted = 0 "
            f"WHERE b.deleted = 0 AND p.value LIKE ?",
            ('%"v":"' + status + '"%',),
        ).fetchone()[0]

    for st in ("inbox", "open", "done"):
        like = '%"v":"' + st + '"%'
        listed = new_query_blocks(db, queries[1][1], [like, "50"])
        # 注意：列表有 LIMIT，计数没有 —— 计数 >= 列表数
        check("countByStatus({}) >= listByStatus({}) 数量".format(st, st),
              count_by_status(st) >= len(listed), True)

    print()
    print("=== 4. FTS JOIN 语法（若本机 SQLite 有 FTS5）===")
    if has_fts:
        db.execute(f"INSERT INTO {TABLE_FTS} (body, block_id) VALUES (?,?)", ("第一条 咖啡", "b1"))
        db.execute(f"INSERT INTO {TABLE_FTS} (body, block_id) VALUES (?,?)", ("回收站里的", "b5"))
        try:
            rows = db.execute(
                f"SELECT b.id, b.type_id, b.updated_at FROM {TABLE_FTS} f "
                f"JOIN {TABLE_BLOCKS} b ON b.id = f.block_id "
                f"WHERE {TABLE_FTS} MATCH ? AND b.deleted = 0 ORDER BY rank LIMIT ?",
                ('"第一条"', "50"),
            ).fetchall()
            check("FTS JOIN 查询可执行", [r[0] for r in rows], ["b1"])
        except sqlite3.OperationalError as e:
            check(f"FTS JOIN 查询可执行（错误: {e}）", False, True)
    else:
        print("  SKIP  本机 SQLite 无 FTS5 —— JOIN 语法未验证")

    print()
    if FAILURES:
        print(f"❌ {len(FAILURES)} 项失败：{FAILURES}")
        return 1
    print("✅ 全部通过")
    return 0


if __name__ == "__main__":
    sys.exit(main())
