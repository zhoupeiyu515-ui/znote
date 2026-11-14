/**
 * Z-Note 中继 —— **更新分发通道**（[`docs/SPEC-update.md`](../../docs/SPEC-update.md) §4.6）。
 *
 * ## 这一层做什么
 *
 * 把 APK 与版本清单放到一个**固定的公网地址**，让 App「点一下检查更新」就能拿到新包 ——
 * 不管手机在不在电脑旁边。
 *
 * ## 这一层**不**做什么
 *
 * - ❌ **不解密、不存任何用户数据** —— 桶里只有应用二进制与分发元信息
 *   （`CLAUDE.md` §7.2：中继不得持有 `k_data`）
 * - ❌ **不做同步中继** —— oplog / 仲裁 / 换机 join 属阶段 C
 *   （协议见 `docs/SPEC-core-sync.md`，本地验证器见 `core-cli relay`）
 *
 * ## 为什么信任它
 *
 * ⚠️ **信任根不在这里** —— 信任根是 **Android 的签名验证**（SPEC §2）：
 * 中继被完全控制也换不掉 APK（签名对不上，系统直接拒绝覆盖安装），
 * 最多只能**阻止更新**，不能换包、不能降级（降级由客户端自防，SPEC §2.4）。
 * 所以本 Worker **不需要任何鉴权**，也因此**不持有任何密钥**。
 */

/** 运行时绑定 —— R2 桶。 */
export interface Env {
  /** 存 `latest.json` 与 `apk/<文件名>`。 */
  UPDATES: R2Bucket;
}

/** 清单的缓存策略 —— 每次检查都要拿到最新的，不能缓存。 */
const MANIFEST_CACHE = "no-store";

/** APK 的缓存策略 —— 1 小时。 */
const APK_CACHE = "public, max-age=3600";

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method !== "GET" && request.method !== "HEAD") {
      return new Response("只支持 GET / HEAD", {
        status: 405,
        headers: { Allow: "GET, HEAD" },
      });
    }

    const path = new URL(request.url).pathname;

    // 健康检查 —— 部署后先打这个
    if (path === "/v1/health") {
      return json({ ok: true, service: "znote-relay" });
    }

    // 版本清单
    if (path === "/latest.json") {
      return serveObject(env, "latest.json", MANIFEST_CACHE);
    }

    // APK 本体
    //
    // ⚠️ **两种路径形态都认**（docs/SPEC-update.md §4.6）：
    //   - `/app-release.apk`    ← 清单的**相对路径**按「源根 + 路径」解析后的结果
    //                             （**主力形态** —— 同一份清单要能同时给
    //                               局域网源和中继源用）
    //   - `/apk/app-release.apk` ← 兼容形态（清单里写绝对路径时用）
    // 两者都映射到 R2 的 `apk/<name>` 键。
    if (path.endsWith(".apk")) {
      const name = path.slice(path.lastIndexOf("/") + 1);
      // ⚠️ **挡掉路径穿越** —— key 必须是单个文件名，不许出现 `..`
      if (!name || name.includes("..")) {
        return new Response("bad apk name", { status: 400 });
      }
      return serveObject(env, `apk/${name}`, APK_CACHE);
    }

    return new Response("not found", { status: 404 });
  },
};

/** 从 R2 取对象并回给客户端。 */
async function serveObject(
  env: Env,
  key: string,
  cacheControl: string,
): Promise<Response> {
  const object = await env.UPDATES.get(key);
  if (object === null) {
    return new Response("not found", { status: 404 });
  }
  const headers = new Headers();
  // ⚠️ **content-type 来自上传时的元信息** —— 清单是 json、APK 是
  //    application/vnd.android.package-archive（`wrangler r2 object put` 会带上）
  object.writeHttpMetadata(headers);
  headers.set("Cache-Control", cacheControl);
  return new Response(object.body, { headers });
}

function json(body: unknown): Response {
  return new Response(JSON.stringify(body), {
    headers: { "Content-Type": "application/json; charset=utf-8" },
  });
}
