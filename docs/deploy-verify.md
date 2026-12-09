# 部署確認（Render）

合併動到 `server/` 的 PR 之後，GitHub Actions 的 **Deploy verify**（`.github/workflows/deploy-verify.yml`）會自動確認 Render 對這個 commit 的部署真的上線，再檢查網站回報的版本與這個 commit 相符。部署失敗、逾時（20 分鐘）或版本不符，job 會失敗，GitHub 會寄通知。

## 它做什麼

1. Java workflow 在 main 上跑成功後才開始（Render 服務設成「CI 通過後才部署」，所以不能在 push 時就開始等，否則會互相卡住）。
2. 如果這次 commit 沒改到 `server/`、`shared/` 或根 `pom.xml`（Render 的 build filter Included Paths 應為 `server/**`、`shared/**`、`pom.xml`），就略過，不會有部署。
3. 用 Render API 找這個 commit 的部署，等狀態變成 `live`；`build_failed`、`update_failed`、`pre_deploy_failed` 直接失敗；如果部署被後面的 commit 取代，就改追蹤後面那個。
4. 部署 live 之後 curl 首頁、`/ping`、`/api/site-version`（只回 commit sha 與建置時間，沒有任何秘密），確認 commit 與部署相符。
5. 部署 id、live 時間與 curl 結果會印在 log 與 job 摘要。

## 設定（只需做一次）

沒有設定 `RENDER_API_KEY` 時，job 會印一則提示後略過，不會失敗。

1. Render：右上角帳號 → **Account Settings** → **API Keys** → **Create API Key**，複製 key（只會顯示一次）。
2. GitHub：repo **Settings** → **Secrets and variables** → **Actions** → **New repository secret**，名稱 `RENDER_API_KEY`，貼上 key。
   命令列版：`gh secret set RENDER_API_KEY -R p4774756/PunchClock`，照提示貼上 key。
3. （可選）同一頁的 **Variables** 可設 `RENDER_SERVICE_ID`（預設 `srv-d9qofonavr4c7380qdn0`）與 `SITE_URL`（預設正式站）。
4. 想立刻試：Actions → **Deploy verify** → **Run workflow**，可填要確認的 commit sha（留空代表 main 最新）。

## 本機手動跑

```sh
export RENDER_API_KEY=...            # 不要貼進對話或寫進檔案
scripts/verify-render-deploy.sh <commit-sha>
# 不用 API key，只等網站的 /api/site-version 回報該 commit：
scripts/verify-render-deploy.sh <commit-sha> --site-only
```

選項與結束碼見腳本開頭的說明；單元測試（用本機 mock server 假裝 Render API）：`python3 scripts/test_verify_render_deploy.py`。

## 注意

- Render 服務的 build filter（#1604）：Included Paths 應設為 `server/**`、`shared/**`、`pom.xml`。`server/**` 已包含 `server/Dockerfile` 與 `server/pom.xml`。這個 repo 沒有連到 Render Blueprint，所以 `render.yaml` 裡的 `buildFilter` 只是記錄，實際要在 Render 後台 **Settings → Build → Build Filters** 設定。
- 外掛與 client 的 `pom.xml` 雖然會被 `server/Dockerfile` COPY（只為了讓 Maven reactor 讀得到），但不影響伺服器 jar，所以不列入，只改外掛或 client 的合併不會部署。
- 這個 workflow 的略過條件與上面的 build filter 一致。
- `workflow_run` 觸發的 job 也會在 main 最新的 commit 上顯示一個檢查；它只在 Java 成功之後才開始，所以不會擋住 Render 的「CI 通過後部署」。
