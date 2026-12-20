#!/usr/bin/env bash
# set-sdk-token.ps1 の bash 版（WSL / Linux 用）
# 使い方: scripts/set-sdk-token.sh mgst_xxxx... [--open-pairing]
set -euo pipefail

if [[ $# -lt 1 ]]; then
  echo "usage: $0 <mgst_token> [--open-pairing]" >&2
  exit 2
fi

token="$(echo -n "$1" | tr -d '[:space:]')"
open_pairing=false
[[ "${2:-}" == "--open-pairing" ]] && open_pairing=true

if [[ ! "$token" =~ ^mgst_[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$ ]]; then
  echo "SDKトークンの形式が不正です。gadgets.muse.ai で発行された 48文字の mgst_... トークンを指定してください。" >&2
  exit 1
fi

command -v adb >/dev/null || { echo "adb が見つかりません。Android SDK platform-tools を確認してください。" >&2; exit 1; }

echo "Echo Show 5 の Echo Muse へ SDKトークンを送信しています..."
out="$(adb shell "am broadcast -a jp.nuits.echomuse.ACTION_SET_TOKEN -n jp.nuits.echomuse/.service.AdminCommandReceiver --es token '$token'")"
echo "$out"
if [[ "$out" != *"result=0"* ]]; then
  echo "SDKトークンの設定に失敗しました" >&2
  exit 1
fi

if $open_pairing; then
  echo "BLEペアリング受付（10分間）を開始しています..."
  adb shell "am broadcast -a jp.nuits.echomuse.ACTION_START_PAIRING -n jp.nuits.echomuse/.service.AdminCommandReceiver"
fi
