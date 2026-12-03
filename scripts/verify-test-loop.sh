#!/usr/bin/env bash
# Verificação determinística: roda uma classe de teste N vezes (taskset -c 0, --max-workers=1),
# preservando evidência por execução. Uso:
#   ./scripts/verify-test-loop.sh [N] [task] [filtro --tests]
# Exemplo:
#   ./scripts/verify-test-loop.sh 30 :app:testReleaseUnitTest "com.fernando.centraldomotorista.costcenter.AccountsVaultsViewModelTest"
set -u

N="${1:-30}"
TASK="${2:-:app:testDebugUnitTest}"
FILTER="${3:-}"
STAMP=$(date +%Y%m%d-%H%M%S)
CAP="app/build/test-loops/${TASK#:app:}-${STAMP}"
mkdir -p "$CAP"

ok=0; fail=0
for i in $(seq 1 "$N"); do
  out="$CAP/run_$(printf '%02d' "$i").log"
  mem_before=$(awk '/MemTotal/{t=$2}/MemAvailable/{a=$2}END{print t" "a}' /proc/meminfo)
  if taskset -c 0 ./gradlew "$TASK" --rerun --max-workers=1 $([ -n "$FILTER" ] && echo "--tests $FILTER") --quiet >/dev/null 2>"$out"; then
    ok=$((ok+1))
  else
    fail=$((fail+1))
    echo "FALHA na execução $i/$N"
    echo "  log gradlew : $out"
    echo "  memória (Totais de /proc/meminfo em kB: total disponível): $mem_before"
    # Snapshot do XML na hora da falha (a próxima execução sobrescreveria)
    variant="${TASK#*:}"
    xmldir="app/build/test-results/$variant"
    if [ -d "$xmldir" ]; then
      cp -r "$xmldir" "$CAP/xml-run-$i" 2>/dev/null && echo "  xml salvo  : $CAP/xml-run-$i"
    fi
  fi
done
echo "RESULTADO: ok=$ok fail=$fail"
[ "$fail" = "0" ] && echo "LOOP_OK" || echo "LOOP_FAIL"
