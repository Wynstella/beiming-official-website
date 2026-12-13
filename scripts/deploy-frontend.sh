#!/usr/bin/env bash
# 前端真部署：构建 → 重建镜像 → 换容器 → 比对产物。
#
# 为什么需要它：`frontend/Dockerfile` 是 `COPY dist ./`，容器自己不会构建。
# 只要顺序错一步、或 build 吃到缓存，`docker compose up` 就会把**旧产物**装进新容器，
# 而容器照样 `healthy`、命令照样 exit 0 —— 这就是「假部署」，肉眼查不出来。
#
# 用法（在仓库根目录）：
#   scripts/deploy-frontend.sh            # 正常部署
#   scripts/deploy-frontend.sh --no-test  # 跳过前端全量测试（急用，不推荐）
#
# 退出码：0 = 产物已确认换成新的；非 0 = 部署没生效，别信容器状态。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

RUN_TEST=1
[[ "${1:-}" == "--no-test" ]] && RUN_TEST=0

say() { printf '\n[deploy] %s\n' "$*"; }

if [[ $RUN_TEST -eq 1 ]]; then
  say "前端全量测试（必须串行，并行会假红且更慢）"
  ( cd frontend && npx vitest run --no-file-parallelism )
fi

say "构建产物"
( cd frontend && npm run build )

HOST_INDEX="$(ls frontend/dist/assets/ | grep -E '^index-.*\.js$' || true)"
if [[ -z "$HOST_INDEX" ]]; then
  echo "[deploy] 构建没有产出 index-*.js，停在这里" >&2
  exit 1
fi
say "宿主产物：$HOST_INDEX"

say "重建镜像（必须 --no-cache：COPY dist 那层会命中缓存）"
docker compose build --no-cache frontend

say "换容器"
docker compose up -d --force-recreate frontend

say "等容器就绪"
for _ in $(seq 1 30); do
  if docker exec beiming-frontend sh -c 'ls /usr/share/beiming-frontend/assets/' >/dev/null 2>&1; then
    break
  fi
  sleep 2
done

CONTAINER_INDEX="$(docker exec beiming-frontend sh -c 'ls /usr/share/beiming-frontend/assets/ | grep -E "^index-.*\.js$"' || true)"

say "容器产物：${CONTAINER_INDEX:-<取不到>}"

if [[ "$CONTAINER_INDEX" != "$HOST_INDEX" ]]; then
  cat >&2 <<EOF

[deploy] ✗ 部署没生效
         宿主：$HOST_INDEX
         容器：${CONTAINER_INDEX:-<取不到>}
         容器 health 和命令 exit 0 都不能证明产物是新的，别把这一次算成成功。
EOF
  exit 1
fi

say "✓ 产物已确认切到 $HOST_INDEX"
