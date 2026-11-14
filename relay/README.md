# Z-Note 中继（relay/）

> **这一层只做一件事**：把 APK 与版本清单放到一个**固定的公网地址**，
> 让 App 点一下「检查更新」就能拿到新包 —— 不管手机在不在电脑旁边。
>
> 规格：[`docs/SPEC-update.md`](../docs/SPEC-update.md) §4.6 · §2

---

## 信任模型（先读这段）

⚠️ **信任根不在中继** —— 信任根是 **Android 的签名验证**（SPEC §2）：

| 攻击者能力 | 结果 |
|---|---|
| CF 账号失陷 → 中继被完全控制 | ❌ **装不上** —— 签名不匹配，系统直接拒绝覆盖安装 |
| 中继被控制 → 返回别人的 APK | ❌ **客户端提前拒绝** —— 校验签名证书指纹（SPEC §2.3） |
| 中继被控制 → 谎报更低的 versionCode | ⚠️ 客户端自防（SPEC §2.4，本地记录最高 versionCode） |
| 中继被控制 → 挂掉 | ✅ 不影响已装版本；更新是可选项 |

**所以这个 Worker 不需要任何鉴权、也不持有任何密钥** —— 加了反而是负担。

---

## 部署（**需要 Zpy 的 Cloudflare 账号**）

⚠️ 这是本项目当前**唯一的外部阻塞项**（`relay/` 的同步中继部分同样卡在这里）。

```bash
cd relay
npm install

# 1) 登录（浏览器授权，一次性）
npx wrangler login

# 2) 建桶（桶名全局唯一，要改成你自己的）
npx wrangler r2 bucket create znote-updates
#    → 同步改 wrangler.toml 里的 bucket_name

# 3) 部署
npx wrangler deploy
#    → 输出形如 https://znote-relay.<你的子域>.workers.dev
```

自检：

```bash
curl https://znote-relay.<你的子域>.workers.dev/v1/health
# → {"ok":true,"service":"znote-relay"}
```

### 把地址填进 App

```properties
# android/local.properties
relay.updateUrl=https://znote-relay.<你的子域>.workers.dev
```

这个文件**不入库**（`.gitignore` 已忽略）。填好后重新 `assembleRelease`，
`BuildConfig.RELAY_UPDATE_URL` 就会带上这个地址 —— **App 里有固定地址，用户不需要配置任何东西**。

---

## 发布一个新版本

```bash
# 1) 版本号 +1（漏了 = 用户收不到更新提示）
#    android/app/build.gradle.kts 的 versionCode / versionName

# 2) 打 release 包
cd android && ./gradlew assembleRelease

# 3) 算 sha256 + 签名证书指纹 + 生成清单
#    ⚠️ --url-prefix **不带前导斜杠** —— Git Bash 会把 `/apk` 路径转换成
#       `C:/Program Files/Git/apk`，生成指向本机目录的坏 URL
python tools/serve_update.py \
  --apk android/app/build/outputs/apk/release/app-release.apk \
  --url-prefix apk \
  --no-serve
#    → 生成 app/build/outputs/apk/release/latest.json

# 4) 上传到 R2
cd relay
npx wrangler r2 object put znote-updates/latest.json \
  --file ../android/app/build/outputs/apk/release/latest.json \
  --content-type "application/json; charset=utf-8"

npx wrangler r2 object put znote-updates/apk/app-release.apk \
  --file ../android/app/build/outputs/apk/release/app-release.apk \
  --content-type "application/vnd.android.package-archive"

# 5) 手机端：关于与更新 → 检查更新
```

> ⚠️ **APK 的文件名最好带版本号**（`app-release-0.7.0.apk`）——
> Worker 给 APK 的缓存是 1 小时，文件名不变时手机可能在 1 小时内拿到旧包。
> 清单里的 `url` 要跟着改成 `/apk/app-release-0.7.0.apk`。

### 清单长什么样

```json
{
  "versionCode": 7,
  "versionName": "0.7.0",
  "url": "apk/app-release.apk",
  "size": 5432112,
  "sha256": "…64 位小写 hex…",
  "certSha256": "…64 位小写 hex…",
  "publishedAt": "2026-11-10T09:00:00Z",
  "notes": "阶段 B：唤醒层"
}
```

`url` 是**相对路径**（SPEC §3.1.1）—— 客户端用**实际连上的源**把它绝对化，
所以清单不必关心自己被从哪个域名访问。

---

## 路由

| 路由 | 内容 | 缓存 |
|---|---|---|
| `GET /latest.json` | 版本清单 | `no-store`（每次检查都要新的） |
| `GET /apk/<name>` | APK 本体 | `public, max-age=3600` |
| `GET /v1/health` | 健康检查 | — |

---

## 故障排查

| 现象 | 原因 | 处理 |
|---|---|---|
| `/latest.json` 404 | 清单没传上去 | 走上面的第 4 步 |
| 客户端报「更新源返回的数据无法识别」 | 清单被改坏了 | 检查 `latest.json` 的字段（SPEC §3.2） |
| 客户端报「签名与已安装版本不一致」 | APK 是别的密钥签的 | 用了 debug 包 → 重新 `assembleRelease` |
| 客户端报「这是旧版本」 | `versionCode` 没 +1 | 改 `build.gradle.kts` 重新出包 |
| 客户端连不上 | 地址填错 / Worker 没部署 | `curl /v1/health` 自检 |

---

## ⚠️ 还没做的（阶段 C）

**同步中继**（oplog 存储 / 仲裁 / 换机 join / 附件通道）**不在这一层**：

| 项 | 状态 |
|---|---|
| 协议与状态机 | ✅ `docs/SPEC-core-sync.md` · `core-sync/` 已实现 |
| 本地双设备验证器 | ✅ `core-cli relay` + `core-cli sync-demo`（真 HTTP，无需 CF 账号） |
| **CF 上的同步中继（DO + SQLite）** | ❌ **未实现** —— 需 DO 绑定 + 仲裁（`lamport` 必须用 BigInt，见 SPEC §4.2） |
| 附件通道（R2） | ❌ 未实现 |

> ⚠️ **仲裁规则必须与客户端逐字节一致**（D23）——
> 生产中继是 TypeScript，`core-sync` 是 Rust，两边必须共用同一份规则。
> 本地验证器 `core-cli/src/relay.rs` 直接调 `core_model::cmp_arbitration_meta`，
> 写生产版时**照抄它**，别自己写第二份。
