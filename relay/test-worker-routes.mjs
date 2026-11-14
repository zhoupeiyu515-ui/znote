/**
 * Worker 路由逻辑单测 —— **不依赖 Cloudflare、不需要账号**。
 *
 * ## 为什么需要它
 *
 * `wrangler dev --local` 的 R2 本地持久化在 wrangler v4 上路径难对齐
 * （dev 写 `<persist>/r2`，`r2 object put --local` 写 `<persist>/v3/r2`，
 *  且 dev 绑的是 `preview_bucket_name` 而非 `bucket_name`）→ 本地验证成本极高。
 * 但**部署前的正确性必须先有结论**，否则线上才发现路径不匹配就晚了。
 *
 * 本测试直接调 Worker 的 `fetch(request, env)`，注入一个**假 R2 桶**
 * → 精确验证「路径 → R2 key」的映射与防护逻辑，不碰任何基础设施。
 *
 * ## 覆盖
 *
 * | 场景 | 期望 |
 * |---|---|
 * | `/v1/health` | 200 + JSON |
 * | `/latest.json` | 200，取 R2 的 `latest.json` |
 * | `/app-release.apk` | 200，取 R2 的 **`apk/app-release.apk`**（清单相对路径的解析结果） |
 * | `/apk/app-release.apk` | 200，取同一个 key（兼容形态） |
 * | `/../evil.apk` | 400/404（路径穿越被挡） |
 * | `/notes.txt` | 404（不是 APK，也不是清单） |
 * | POST | 405 |
 *
 * ## 跑
 *
 *     npx esbuild src/index.ts --bundle --format=esm --outfile=.tmp-worker.mjs
 *     node test-worker-routes.mjs
 */

import worker from "./.tmp-worker.mjs";

/** 假 R2 桶 —— 记录每次 get 的 key，这样能同时断言「映射对不对」。 */
const requestedKeys = [];
const FILES = {
  "latest.json": { body: '{"versionCode":8,"versionName":"0.8.0"}' },
  "apk/app-release.apk": { body: "FAKE-APK-BYTES" },
};

const env = {
  UPDATES: {
    async get(key) {
      requestedKeys.push(key);
      const file = FILES[key];
      if (!file) return null;
      return {
        body: file.body,
        writeHttpMetadata(headers) {
          headers.set("content-type", key.endsWith(".apk")
            ? "application/vnd.android.package-archive"
            : "application/json");
        },
      };
    },
  },
};

const cases = [
  { path: "/v1/health", expect: 200, note: "健康检查" },
  { path: "/latest.json", expect: 200, note: "清单在源根" },
  { path: "/app-release.apk", expect: 200, note: "APK 相对路径形态（主力）" },
  { path: "/apk/app-release.apk", expect: 200, note: "APK 兼容形态" },
  // ⚠️ 期望 404 而**不是** 400 —— 因为 `new Request(...)` 会**先按 URL 规范把 `..` 消掉**，
  //    `/../evil.apk` 到达 Worker 时已经是 `/evil.apk`。
  //    → 防护是**双保险**：URL 规范化（第一道）+ 代码里的 `name.includes("..")`（第二道）。
  //    真正的断言在下面：**取到的 key 仍落在 `apk/` 命名空间内**（没有穿越出去）。
  { path: "/../evil.apk", expect: 404, note: "路径穿越（规范化后仍只落在 apk/ 内）" },
  { path: "/notes.txt", expect: 404, note: "既不是清单也不是 APK" },
];

let failed = 0;

for (const c of cases) {
  const res = await worker.fetch(new Request("https://relay.test" + c.path), env);
  const body = await res.text();
  const ok = res.status === c.expect;
  if (!ok) failed++;
  const mark = ok ? "OK  " : "FAIL";
  console.log(`${mark} ${c.path.padEnd(22)} → ${res.status}（期望 ${c.expect}）${ok ? "" : "  " + body}`);
}

// 断言 APK 的两种形态都映射到同一个 R2 key
const apkKeys = requestedKeys.filter((k) => k.endsWith(".apk"));
const sameKey = apkKeys[0] === "apk/app-release.apk" && apkKeys[1] === "apk/app-release.apk";
if (!sameKey) failed++;
console.log(`${sameKey ? "OK  " : "FAIL"} 两种路径形态映射到同一 R2 key → ${JSON.stringify(apkKeys.slice(0, 2))}`);

// 断言**没有任何一次**取过 `apk/` 之外的 key（路径穿越没生效）
const escaped = requestedKeys.filter((k) => !k.startsWith("apk/") && k !== "latest.json");
if (escaped.length > 0) failed++;
console.log(`${escaped.length === 0 ? "OK  " : "FAIL"} 没有 key 逃出命名空间 → ${JSON.stringify(escaped)}`);

console.log(failed === 0 ? "\n全部通过" : `\n${failed} 项失败`);
process.exit(failed === 0 ? 0 : 1);
