#!/usr/bin/env bash

# 统一管理工作树级构建/清理互斥锁，避免 quality、java、build-model、consumer、signing 并发操作同一工作树 target/。

acquire_worktree_lock() {
  local raw_root="$1"
  local canonical_root git_dir lock_key lock_file
  canonical_root="$(realpath -m -- "$raw_root")"
  # 外层入口已持有同一工作树的锁时直接重入，避免子步骤自锁。
  if [[ "${MIMIR_WORKTREE_LOCK_ROOT:-}" == "$canonical_root" ]]; then
    return 0
  fi
  git_dir="$(git -C "$canonical_root" rev-parse --path-format=absolute --git-dir 2>/dev/null || true)"
  if [[ -n "$git_dir" && -d "$git_dir" && -w "$git_dir" ]]; then
    lock_file="$git_dir/mimir-quality-worktree.lock"
  else
    lock_key="$(printf '%s' "$canonical_root" | sha256sum | cut -d' ' -f1)"
    lock_file="${TMPDIR:-/tmp}/mimir-quality-worktree-${EUID:-0}-$lock_key.lock"
  fi
  { exec 7<>"$lock_file"; } 2>/dev/null || {
    echo "无法打开工作树锁文件：$lock_file" >&2
    exit 2
  }
  if ! flock -n 7; then
    echo "当前工作树正在运行另一构建或质量检查（锁文件：$lock_file），请等待其完成后再试" >&2
    exit 2
  fi
  export MIMIR_WORKTREE_LOCK_ROOT="$canonical_root"
}
