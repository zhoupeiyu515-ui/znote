//! **双设备真 HTTP 收发**的集成测试。
//!
//! 与 `core-sync/tests/sync_tests.rs`（内存假中继）的区别：
//!
//! | | 覆盖 |
//! |---|---|
//! | `core-sync/tests/` | **协议语义**（验签 / 验链 / 仲裁 / 幂等 / 降级） |
//! | **本文件** | **传输层**（JSON 序列化 / HTTP 状态码 / 游标分页 / 请求-响应往返） |
//!
//! 真起一个 axum 中继 + 两个客户端设备走 HTTP。

use core_cli::relay::{router, RelayState};

/// 起一个本地中继，返回它的 base URL。
async fn spawn_relay() -> String {
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let port = listener.local_addr().unwrap().port();
    tokio::spawn(async move {
        let _ = axum::serve(listener, router(RelayState::default())).await;
    });
    format!("http://127.0.0.1:{port}")
}

#[tokio::test]
async fn 两个设备经真_http_双向收发() {
    let base = spawn_relay().await;

    // 健康检查 —— 中继确实在跑
    let health: serde_json::Value = reqwest::get(format!("{base}/v1/health"))
        .await
        .unwrap()
        .json()
        .await
        .unwrap();
    assert_eq!(health["ok"], true, "中继健康检查应返回 ok");

    // 双设备收发（内部含断言，失败会返回 Err）
    core_cli::sync_demo::run(&base)
        .await
        .expect("双设备经真 HTTP 收发应成功");
}

// ---------------------------------------------------------------- 退避重试

use std::sync::atomic::{AtomicU32, Ordering};
use std::sync::Arc;
use std::time::Duration;

use axum::http::StatusCode;
use axum::routing::get;
use axum::Router;
use core_cli::http_transport::HttpTransport;
use core_sync::retry::{Backoff, RetryPolicy};
use core_sync::transport::Transport;

/// 起一个"前 N 次失败、之后成功"的服务器，返回 base URL 与计数器。
async fn spawn_flaky(fail_times: u32, status: StatusCode) -> (String, Arc<AtomicU32>) {
    let counter = Arc::new(AtomicU32::new(0));
    let state = counter.clone();
    let app = Router::new()
        .route(
            "/v1/changes",
            get(move || {
                let n = state.fetch_add(1, Ordering::SeqCst);
                async move {
                    if n < fail_times {
                        (status, "boom".to_owned())
                    } else {
                        (StatusCode::OK, "{\"cursor\":0,\"changes\":[],\"next_cursor\":0}".to_owned())
                    }
                }
            }),
        )
        .with_state(counter.clone());
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let port = listener.local_addr().unwrap().port();
    tokio::spawn(async move {
        let _ = axum::serve(listener, app).await;
    });
    (format!("http://127.0.0.1:{port}"), counter)
}

/// 快退避策略（测试用，避免真等 2s）。
fn fast_policy(max_retries: u32) -> RetryPolicy {
    RetryPolicy {
        backoff: Backoff {
            base: Duration::from_millis(10),
            cap: Duration::from_millis(100),
            jitter: 0.0,
        },
        session_budget: Duration::from_secs(5),
        max_retries,
    }
}

#[tokio::test]
async fn 服务端_5xx_会退避重试() {
    let (base, counter) = spawn_flaky(2, StatusCode::INTERNAL_SERVER_ERROR).await;
    let transport = HttpTransport::new(&base)
        .unwrap()
        .with_retry_policy(fast_policy(4));

    // 第 3 次成功 → 返回正常结果
    let page = transport.fetch_changes(0).await.expect("重试后应成功");
    assert_eq!(page.cursor, 0);
    assert_eq!(
        counter.load(Ordering::SeqCst),
        3,
        "⚠️ 5xx 必须退避重试（前两次失败、第三次成功）"
    );
}

#[tokio::test]
async fn 服务端_4xx_不重试() {
    let (base, counter) = spawn_flaky(5, StatusCode::BAD_REQUEST).await;
    let transport = HttpTransport::new(&base)
        .unwrap()
        .with_retry_policy(fast_policy(4));

    // 4xx 不可重试 → 立刻失败
    let err = transport
        .fetch_changes(0)
        .await
        .expect_err("4xx 应当失败");
    assert!(!err.is_retryable(), "4xx 属于不可重试类");
    assert_eq!(
        counter.load(Ordering::SeqCst),
        1,
        "⚠️ 4xx 绝不能进重试循环（否则疯狂重试一个必然失败的请求）"
    );
}

#[tokio::test]
async fn 重试耗尽后交出最后一次错误() {
    let (base, counter) = spawn_flaky(99, StatusCode::SERVICE_UNAVAILABLE).await;
    let transport = HttpTransport::new(&base)
        .unwrap()
        .with_retry_policy(fast_policy(3));

    let err = transport.fetch_changes(0).await.expect_err("应当失败");
    assert!(err.is_retryable(), "5xx 属于可重试类");
    assert_eq!(
        counter.load(Ordering::SeqCst),
        4,
        "⚠️ 总请求次数 = 1（首次）+ max_retries（3 次重试）= 4，到顶后必须停止"
    );
}
