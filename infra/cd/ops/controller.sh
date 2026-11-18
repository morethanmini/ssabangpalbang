# shellcheck shell=bash
# Step "controller": apply infra/cd/patch_controller.py to the existing CD controller files as root
# (exact reviewed sha256 only, syntax-check + self-test before an atomic replace, original kept as
# <file>.before-228). Never reinstalls; idempotent (ALREADY_PATCHED on re-run).
if activity=$(deploy_activity); then fail DEPLOY_ALREADY_RUNNING "$activity"; fi
sudo -n python3 -I "$F104_OPS_TMP/patch_controller.py" --reviewed-hash-file "$OPS_STATE/controller-reviewed.sha256" \
  > "$OPS_STATE/controller-patch.out" 2>&1
cat "$OPS_STATE/controller-patch.out"
grep -q '^CONTROLLER_PATCH=PASS$' "$OPS_STATE/controller-patch.out" \
  || fail CONTROLLER_PATCH_FAILED "$(grep -m1 '^CONTROLLER_PATCH=FAIL' "$OPS_STATE/controller-patch.out" | cut -c1-200)"
req controller_self_test sudo -n "$CONTROLLER" --self-test
finish_step
