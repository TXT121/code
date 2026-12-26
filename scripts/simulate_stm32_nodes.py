#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
STM32 + ESP8266 六参数室内环境监测终端模拟器 & 同步/异步高并发 A/B 压测脚本（零第三方依赖）

用法示例：
  1. 模拟 4 台真实台账设备每 5 秒上报一次（Ctrl+C 停止）：
     python scripts/simulate_stm32_nodes.py --mode simulate --base-url http://127.0.0.1:8080 --interval 5

  2. 触发越限模拟数据（便于观察一级预警 / 二级告警效果）：
     python scripts/simulate_stm32_nodes.py --mode simulate --rounds 3 --inject-alert

  3. 运行同步直写 vs 异步批量落库 A/B 压测对比：
     python scripts/simulate_stm32_nodes.py --mode benchmark --base-url http://127.0.0.1:18080 --threads 50 --requests 300
"""

from __future__ import annotations

import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
import http.client
import json
import math
import random
import statistics
import sys
import threading
import time
from typing import Any, Dict, List, Tuple
from urllib.parse import urlparse


NODES: List[Dict[str, Any]] = [
    {
        "iotId": "onenet-a302-001",
        "deviceName": "ENV-STM32-A302",
        "productKey": "ONENET_ENV_STM32_V1",
        "baseline": {"temp": 24.3, "humi": 52.4, "pm25": 28, "hcho": 0.034, "co2": 860, "noise": 44.5},
    },
    {
        "iotId": "onenet-b204-002",
        "deviceName": "ENV-STM32-B204",
        "productKey": "ONENET_ENV_STM32_V1",
        "baseline": {"temp": 27.6, "humi": 45.0, "pm25": 41, "hcho": 0.048, "co2": 1180, "noise": 56.2},
    },
    {
        "iotId": "onenet-c101-003",
        "deviceName": "ENV-STM32-C101",
        "productKey": "ONENET_ENV_STM32_V1",
        "baseline": {"temp": 25.4, "humi": 57.2, "pm25": 52, "hcho": 0.062, "co2": 1460, "noise": 61.5},
    },
    {
        "iotId": "onenet-d405-004",
        "deviceName": "ENV-STM32-D405",
        "productKey": "ONENET_ENV_AIR_PRO",
        "baseline": {"temp": 23.1, "humi": 49.8, "pm25": 22, "hcho": 0.084, "co2": 720, "noise": 41.2},
    },
]

_thread_local = threading.local()


def _get_conn(host: str, port: int, is_https: bool) -> http.client.HTTPConnection:
    conn = getattr(_thread_local, "conn", None)
    if conn is None:
        conn = (
            http.client.HTTPSConnection(host, port, timeout=15)
            if is_https
            else http.client.HTTPConnection(host, port, timeout=15)
        )
        _thread_local.conn = conn
    return conn


def _reset_conn() -> None:
    conn = getattr(_thread_local, "conn", None)
    if conn is not None:
        try:
            conn.close()
        except Exception:
            pass
        _thread_local.conn = None


def http_json(
    method: str,
    base_url: str,
    path: str,
    payload: Dict[str, Any] | None = None,
) -> Tuple[int, str]:
    parsed = urlparse(base_url)
    host = parsed.hostname or "127.0.0.1"
    is_https = parsed.scheme == "https"
    port = parsed.port or (443 if is_https else 80)
    full_path = (parsed.path.rstrip("/") if parsed.path else "") + path

    body = json.dumps(payload, ensure_ascii=False).encode("utf-8") if payload is not None else None
    headers = {"Content-Type": "application/json", "Accept": "application/json"}

    for attempt in range(2):
        conn = _get_conn(host, port, is_https)
        try:
            conn.request(method, full_path, body=body, headers=headers)
            resp = conn.getresponse()
            raw = resp.read().decode("utf-8", errors="replace")
            return resp.status, raw
        except Exception:
            _reset_conn()
            if attempt == 1:
                raise
    return 500, "{}"


def build_payload(node: Dict[str, Any], inject_alert: bool = False) -> Dict[str, Any]:
    base = node["baseline"]
    params = {
        "temp": round(base["temp"] + random.uniform(-0.4, 0.4), 1),
        "humi": round(base["humi"] + random.uniform(-1.2, 1.2), 1),
        "pm25": max(5, int(round(base["pm25"] + random.uniform(-3, 3)))),
        "hcho": round(max(0.01, base["hcho"] + random.uniform(-0.003, 0.003)), 3),
        "co2": max(400, int(round(base["co2"] + random.uniform(-35, 35)))),
        "noise": round(max(30.0, base["noise"] + random.uniform(-1.8, 1.8)), 1),
    }
    if inject_alert:
        params["co2"] = random.randint(1550, 1780)
        params["hcho"] = round(random.uniform(0.085, 0.115), 3)
        params["pm25"] = random.randint(78, 96)

    return {
        "iotId": node["iotId"],
        "deviceName": node["deviceName"],
        "productKey": node["productKey"],
        "timestamp": int(time.time() * 1000),
        "params": params,
    }


def run_simulate(base_url: str, interval: float, rounds: int, inject_alert: bool) -> None:
    print(f"[Simulate] Target={base_url}/iot/onenet/notify, nodes={len(NODES)}, interval={interval}s, rounds={rounds or 'infinite'}")
    round_idx = 0
    while rounds == 0 or round_idx < rounds:
        round_idx += 1
        for node in NODES:
            payload = build_payload(node, inject_alert=inject_alert)
            t0 = time.perf_counter()
            status, raw = http_json("POST", base_url, "/iot/onenet/notify", payload)
            rt_ms = (time.perf_counter() - t0) * 1000
            p = payload["params"]
            print(
                f"  [R{round_idx}] {node['iotId']} HTTP={status} ({rt_ms:.1f}ms) | "
                f"T={p['temp']}C H={p['humi']}% PM2.5={p['pm25']} HCHO={p['hcho']} CO2={p['co2']} Noise={p['noise']}"
            )
            if status != 200:
                print(f"    Response: {raw}")
        if rounds == 0 or round_idx < rounds:
            time.sleep(interval)


def percentile(sorted_vals: List[float], pct: float) -> float:
    if not sorted_vals:
        return 0.0
    idx = max(0, min(len(sorted_vals) - 1, math.ceil(pct / 100.0 * len(sorted_vals)) - 1))
    return sorted_vals[idx]


def run_stage_load(label: str, base_url: str, path: str, threads: int, total_requests: int) -> Dict[str, Any]:
    latencies_ms: List[float] = []
    errors = 0
    lock = threading.Lock()

    def worker(seq: int) -> None:
        nonlocal errors
        node = NODES[seq % len(NODES)]
        payload = build_payload(node)
        t0 = time.perf_counter()
        try:
            status, raw = http_json("POST", base_url, path, payload)
            dt = (time.perf_counter() - t0) * 1000
            ok = status == 200 and '"code":200' in raw
            with lock:
                latencies_ms.append(dt)
                if not ok:
                    errors += 1
        except Exception:
            dt = (time.perf_counter() - t0) * 1000
            with lock:
                latencies_ms.append(dt)
                errors += 1

    # Warm-up 8 requests so JIT & connection pools initialize cleanly
    for i in range(min(8, len(NODES) * 2)):
        http_json("POST", base_url, path, build_payload(NODES[i % len(NODES)]))

    wall_start = time.perf_counter()
    with ThreadPoolExecutor(max_workers=threads) as pool:
        futures = [pool.submit(worker, i) for i in range(total_requests)]
        for f in as_completed(futures):
            f.result()
    wall_sec = time.perf_counter() - wall_start

    latencies_ms.sort()
    qps = total_requests / wall_sec if wall_sec > 0 else 0.0
    result = {
        "label": label,
        "requests": total_requests,
        "threads": threads,
        "errors": errors,
        "wallSec": wall_sec,
        "qps": qps,
        "avgMs": statistics.mean(latencies_ms) if latencies_ms else 0.0,
        "p50Ms": percentile(latencies_ms, 50),
        "p95Ms": percentile(latencies_ms, 95),
        "p99Ms": percentile(latencies_ms, 99),
        "maxMs": max(latencies_ms) if latencies_ms else 0.0,
    }
    return result


def wait_async_drain(base_url: str, timeout_sec: float = 15.0) -> Dict[str, Any]:
    deadline = time.perf_counter() + timeout_sec
    last_metrics: Dict[str, Any] = {}
    while time.perf_counter() < deadline:
        status, raw = http_json("GET", base_url, "/iot/onenet/metrics")
        if status == 200:
            data = json.loads(raw).get("data", {})
            last_metrics = data
            if data.get("queueSize", 0) == 0 and data.get("flushPoolActive", 0) == 0:
                break
        time.sleep(0.25)
    return last_metrics


def run_benchmark(base_url: str, threads: int, requests: int) -> None:
    print(f"[Benchmark] BaseURL={base_url}, concurrency={threads}, requestsPerPhase={requests} (each = 6 sensor records)")

    sync_res = run_stage_load("同步直写基线 (/notify/sync)", base_url, "/iot/onenet/notify/sync", threads, requests)
    async_res = run_stage_load("异步批量链路 (/notify)", base_url, "/iot/onenet/notify", threads, requests)

    drain_start = time.perf_counter()
    final_metrics = wait_async_drain(base_url)
    drain_wait = time.perf_counter() - drain_start

    qps_speedup = async_res["qps"] / sync_res["qps"] if sync_res["qps"] > 0 else 0.0
    avg_reduction = (1.0 - async_res["avgMs"] / sync_res["avgMs"]) * 100 if sync_res["avgMs"] > 0 else 0.0
    p95_reduction = (1.0 - async_res["p95Ms"] / sync_res["p95Ms"]) * 100 if sync_res["p95Ms"] > 0 else 0.0

    print("\n=== A/B 压测结果汇总 ===")
    print(f"| 链路方案 | 总耗时(s) | 吞吐 QPS | 记录写入(条/s) | 平均 RT(ms) | P50 RT(ms) | P95 RT(ms) | P99 RT(ms) | 失败数 |")
    print(f"| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |")
    for r in (sync_res, async_res):
        print(
            f"| {r['label']} | {r['wallSec']:.3f} | {r['qps']:.1f} | {r['qps'] * 6:.1f} | "
            f"{r['avgMs']:.2f} | {r['p50Ms']:.2f} | {r['p95Ms']:.2f} | {r['p99Ms']:.2f} | {r['errors']} |"
        )
    print(f"\n吞吐提升: {qps_speedup:.2f}x | 平均 RT 降幅: {avg_reduction:.1f}% | P95 RT 降幅: {p95_reduction:.1f}%")
    print(f"异步队列排空等待: {drain_wait:.2f}s | 管道统计: {json.dumps(final_metrics, ensure_ascii=False)}")


def main() -> None:
    parser = argparse.ArgumentParser(description="STM32 环境节点模拟器 & 高并发接入 A/B 压测工具")
    parser.add_argument("--base-url", default="http://127.0.0.1:8080", help="后端地址，默认 http://127.0.0.1:8080")
    parser.add_argument("--mode", choices=["simulate", "benchmark"], default="simulate", help="运行模式")
    parser.add_argument("--interval", type=float, default=5.0, help="simulate 模式下上报周期（秒）")
    parser.add_argument("--rounds", type=int, default=0, help="simulate 模式下上报轮数，0 表示持续运行")
    parser.add_argument("--inject-alert", action="store_true", help="注入超标告警测试值")
    parser.add_argument("--threads", type=int, default=50, help="benchmark 模式并发线程数")
    parser.add_argument("--requests", type=int, default=300, help="benchmark 模式每阶段请求总数")
    args = parser.parse_args()

    try:
        if args.mode == "simulate":
            run_simulate(args.base_url, args.interval, args.rounds, args.inject_alert)
        else:
            run_benchmark(args.base_url, args.threads, args.requests)
    except KeyboardInterrupt:
        print("\n已停止。")
        sys.exit(0)


if __name__ == "__main__":
    main()
