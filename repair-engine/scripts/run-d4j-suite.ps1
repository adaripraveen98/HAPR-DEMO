# Run Defects4J suite (classical by default).
#   .\scripts\run-d4j-suite.ps1
#   .\scripts\run-d4j-suite.ps1 -Suite smoke
#   .\scripts\run-d4j-suite.ps1 -Workdir D:\hapr-d4j-suite -CompareModels "qwen2.5-coder:7b,hapr-repair-model"
#   .\scripts\run-d4j-suite.ps1 -BuildImage
#
# Ollama endpoint: -Ollama / $env:OLLAMA / $env:OLLAMA_HOST (cloud GPU e.g.
# http://54.226.240.107:11434). Local keep-alive only matters for localhost.
# COMPARE_MODELS is batched by model (all bugs for A, then B).
param(
  [string]$Workdir = "",
  [string]$Suite = "medium",
  [string]$CompareModels = "",
  [int]$Population = 20,
  [int]$Generations = 5,
  [double]$LlmProbability = 0,
  [string]$Ollama = "",
  [string]$NtfyTopic = "model_testing",
  [switch]$SkipNtfy,
  [switch]$BuildImage,
  [switch]$SkipWarmup
)
if (-not $Ollama) {
  if ($env:OLLAMA) { $Ollama = $env:OLLAMA }
  elseif ($env:OLLAMA_HOST) { $Ollama = $env:OLLAMA_HOST }
  else { $Ollama = "http://localhost:11434" }
}
# Allow host-only env values like 54.x.x.x:11434
if ($Ollama -notmatch '^https?://') { $Ollama = "http://$Ollama" }

$Root = Split-Path -Parent $PSScriptRoot
$Jar = Join-Path $Root "hapr-defects4j\target\hapr-defects4j-0.1.0-SNAPSHOT.jar"
$SuiteFile = Join-Path $Root "suites\$Suite.txt"
if (-not $Workdir) { $Workdir = Join-Path $Root "d4j-suite-work" }
$Results = Join-Path $Workdir "$Suite-results.json"

if (-not (Test-Path $SuiteFile)) {
  Write-Error "Unknown suite '$Suite' (expected $SuiteFile)"
  exit 1
}

if (-not (Test-Path $Jar)) {
  Write-Host "Building hapr-defects4j JAR…"
  Push-Location $Root
  try { mvn -q -pl hapr-defects4j -am package -DskipTests } finally { Pop-Location }
}

$imageOk = $false
docker image inspect hapr-defects4j:latest 2>$null | Out-Null
if ($LASTEXITCODE -eq 0) { $imageOk = $true }
if (-not $imageOk) {
  if ($BuildImage) {
    Write-Host "Building Docker image hapr-defects4j:latest (long)…"
    docker build -t hapr-defects4j:latest -f (Join-Path $Root "docker\Dockerfile.defects4j") $Root
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
  } else {
    Write-Error "Missing image hapr-defects4j:latest. Pass -BuildImage or build manually."
    exit 1
  }
}

function Warm-OllamaModel([string]$Base, [string]$Model) {
  $payload = @{
    model = $Model
    prompt = "warmup"
    stream = $false
    keep_alive = "24h"
    options = @{ num_predict = 4; temperature = 0 }
  } | ConvertTo-Json -Compress
  $tmp = Join-Path $env:TEMP ("hapr-warmup-" + ($Model -replace '[^a-zA-Z0-9._-]', '_') + ".json")
  Set-Content -Path $tmp -Value $payload -Encoding ascii
  Write-Host "[warmup] $Model …"
  $sw = [Diagnostics.Stopwatch]::StartNew()
  & curl.exe -s -m 600 "$Base/api/generate" -H "Content-Type: application/json" --data-binary "@$tmp" -o NUL
  $sw.Stop()
  if ($LASTEXITCODE -ne 0) {
    Write-Warning "[warmup] $Model failed (exit=$LASTEXITCODE) after $($sw.ElapsedMilliseconds)ms"
  } else {
    Write-Host "[warmup] $Model ok in $($sw.ElapsedMilliseconds)ms"
  }
}

$modelsToWarm = @()
if ($CompareModels) {
  $modelsToWarm = @($CompareModels.Split(",") | ForEach-Object { $_.Trim() } | Where-Object { $_ })
} elseif ($LlmProbability -ne 0) {
  $modelsToWarm = @("hapr-repair-model")
}
if (-not $SkipWarmup -and $modelsToWarm.Count -gt 0) {
  Write-Host "[warmup] OLLAMA_KEEP_ALIVE tip: set User env to 24h and restart ollama serve before long suites."
  foreach ($m in $modelsToWarm) { Warm-OllamaModel -Base $Ollama.TrimEnd("/") -Model $m }
  Write-Host "[warmup] /api/ps:"
  & curl.exe -s -m 10 "$($Ollama.TrimEnd('/'))/api/ps"
  Write-Host ""
}

New-Item -ItemType Directory -Force -Path $Workdir | Out-Null
$javaArgs = @(
  "-jar", $Jar,
  "--bugs-file", $SuiteFile,
  "--suite-name", $Suite,
  "--workdir", $Workdir,
  "--d4j-mode", "DOCKER",
  "--population", "$Population",
  "--generations", "$Generations",
  "--llm-probability", "$LlmProbability",
  "--ollama", $Ollama,
  "--results-json", $Results
)
if ($CompareModels) {
  $javaArgs += @("--compare-models", $CompareModels)
}
# Always real Ochiai SBFL for suite runs (never oracle).
$loc = if ($env:LOCALIZATION) { $env:LOCALIZATION } else { "gzoltar" }
$javaArgs += @("--localization", $loc)
Write-Host "Running suite=$Suite population=$Population generations=$Generations llmProbability=$LlmProbability workdir=$Workdir results=$Results localization=$loc ollama=$Ollama"
$sw = [Diagnostics.Stopwatch]::StartNew()
& java @javaArgs
$exit = $LASTEXITCODE
$sw.Stop()
$elapsed = [TimeSpan]::FromMilliseconds($sw.ElapsedMilliseconds)
$elapsedStr = "{0:d2}h {1:d2}m {2:d2}s" -f [int]$elapsed.TotalHours, $elapsed.Minutes, $elapsed.Seconds

if (-not $SkipNtfy -and $NtfyTopic) {
  $status = if ($exit -eq 0) { "OK" } else { "FAILED (exit=$exit)" }
  $title = "HAPR suite $Suite $status"
  $body = @"
suite=$Suite
models=$CompareModels
population=$Population
generations=$Generations
llmProbability=$LlmProbability
elapsed=$elapsedStr
results=$Results
ollama=$Ollama
"@
  $priority = if ($exit -eq 0) { "default" } else { "high" }
  Write-Host "[ntfy] posting to ntfy.sh/$NtfyTopic"
  & curl.exe -sS -m 15 `
    -H "Title: $title" `
    -H "Priority: $priority" `
    -H "Tags: computer,hapr" `
    -d $body `
    "https://ntfy.sh/$NtfyTopic" | Out-Null
  if ($LASTEXITCODE -ne 0) {
    Write-Warning "[ntfy] notify failed (exit=$LASTEXITCODE)"
  }
}

exit $exit
