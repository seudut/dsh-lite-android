# DSH Lite for Android 项目规则

## 版本与发版

- 版本号由 `app/build.gradle` 从 Git 标签与提交数自动推导：禁止在提交中手写或修改 versionName / versionCode，也不新增“升版本号”提交。
- 普通提交只包含本次代码或文档改动，使用 Conventional Commits（feat / fix / docs / refactor / test / chore），提交信息末尾不附版本号。
- 需要手机验证修复时，可以本地构建或手动触发 GitHub Actions 的 `build-apk`（`workflow_dispatch`）生成测试包；测试构建不改 README 版本记录、不打 tag、不创建 GitHub Release、不提交 `dist*/` 或 `signing/`。
- 只有用户明确要求“发版 / release vX.Y.Z”时才发版：
  1. 确认目标提交是 `main` 最新提交且已在手机上验证；
  2. 在目标提交上创建 annotated tag `vX.Y.Z`，只推送该 tag：`git push origin vX.Y.Z`；
  3. 不新建版本号提交，不改版本字段，不推送其他无关标签。
- 未经明确要求，禁止执行 `git tag`、`git push --tags`、`git push --follow-tags` 或创建 GitHub Release。
- 不改 applicationId 和签名流程。`versionCode` 由提交数决定，重写历史导致回退时用 `-PversionCodeOverride=<更大的数>` 临时指定。
- README 不再逐版本维护版本表或版本记录，发布说明写在 GitHub Release。
