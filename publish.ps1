# 一键发布：登录 gh → 配置 git 凭据 → 推送到 GitHub → 设置仓库简介
#
# 用法（在本目录执行）：
#   pwsh -File .\publish.ps1              # 已登录过 gh 时，直接推
#   pwsh -File .\publish.ps1 -Login       # 没登录：走浏览器 device flow，按提示填验证码
#   pwsh -File .\publish.ps1 -Token ghp_xxx   # 用 PAT 登录（不出浏览器）
#
# 只做三件事，没有破坏性操作：默认是快进推送，不会 force push。

param(
  [switch]$Login,
  [string]$Token
)

$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $MyInvocation.MyCommand.Path
$gh = Join-Path $env:LOCALAPPDATA 'gh-cli\bin\gh.exe'
if (-not (Test-Path $gh)) { $gh = 'gh' }

# gh 走系统代理时 TLS 握手会超时，这里显式指定本地代理
$env:HTTPS_PROXY = 'http://127.0.0.1:7890'
$env:HTTP_PROXY  = 'http://127.0.0.1:7890'

Write-Host '== 1/4 登录状态 ==' -ForegroundColor Cyan
& $gh auth status 2>&1 | Out-Host
if ($LASTEXITCODE -ne 0) {
  if ($Token) {
    Write-Host '用 PAT 登录…'
    $Token.Trim() | & $gh auth login --hostname github.com --git-protocol https --with-token
  } elseif ($Login) {
    Write-Host '打开浏览器，把显示的验证码填到 https://github.com/login/device …'
    & $gh auth login --hostname github.com --git-protocol https --web --scopes repo
  } else {
    Write-Host '还没登录。加 -Login（浏览器）或 -Token（PAT）重跑。' -ForegroundColor Yellow
    exit 1
  }
}

Write-Host '== 2/4 让 git 使用 gh 的凭据 ==' -ForegroundColor Cyan
& $gh auth setup-git

Write-Host '== 3/4 推送 main ==' -ForegroundColor Cyan
git -C $repo push -u origin main

Write-Host '== 4/4 仓库主页信息 ==' -ForegroundColor Cyan
& $gh repo edit thehaiyang/staraccount `
  --description "星流账号 · 把账号地图和两步验证码收进一处的本地优先 Android 应用（基于账号星图 Atlas 二次开发，GPL-3.0）" `
  --homepage "https://github.com/thehaiyang/staraccount/releases"

Write-Host '完成。 Releases: https://github.com/thehaiyang/staraccount/releases' -ForegroundColor Green
