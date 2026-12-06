#!/usr/bin/env bash
# Kullanım: yukle.sh ETIKET DOSYA
# GitHub sürüm dosyası en fazla 2 GiB olabilir; büyükse 1900 MiB'lik parçalara bölünür
# (ad.000, ad.001 ...). Uygulama parçaları sırayla indirip birleştirir.
set -euo pipefail
ETIKET="$1"; DOSYA="$2"
BOYUT=$(stat -c %s "$DOSYA")
SINIR=$((1900 * 1024 * 1024))
echo "$DOSYA: $BOYUT bayt"
if [ "$BOYUT" -gt "$SINIR" ]; then
  split -b 1900M -d -a 3 "$DOSYA" "$DOSYA."
  rm -f "$DOSYA"
  for p in "$DOSYA".[0-9][0-9][0-9]; do
    gh release upload "$ETIKET" "$p" -R "$GITHUB_REPOSITORY" --clobber
  done
else
  gh release upload "$ETIKET" "$DOSYA" -R "$GITHUB_REPOSITORY" --clobber
fi
