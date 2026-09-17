# Keep an SSH tunnel so local HAPR talks to cloud Ollama without opening TCP/11434 publicly.
# Usage:
#   .\scripts\start-cloud-ollama-tunnel.ps1
#   .\scripts\start-cloud-ollama-tunnel.ps1 -RemoteHost 54.226.240.107 -LocalPort 11435
#
# Then:
#   $env:OLLAMA = "http://127.0.0.1:11435"
#   .\scripts\run-d4j-suite.ps1 -LlmProbability -1 -CompareModels "qwen2.5-coder:7b,hapr-repair-model"
param(
  [string]$RemoteHost = "54.226.240.107",
  [string]$Pem = "$env:USERPROFILE\Downloads\java_model.pem",
  [string]$User = "ubuntu",
  [int]$LocalPort = 11435,
  [int]$RemotePort = 11434
)

if (-not (Test-Path $Pem)) {
  Write-Error "PEM not found: $Pem"
  exit 1
}

Get-CimInstance Win32_Process -Filter "Name='ssh.exe'" -ErrorAction SilentlyContinue |
  Where-Object { $_.CommandLine -match "-L\s*$LocalPort:" } |
  ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }

Write-Host "Tunnel: localhost:$LocalPort -> ${RemoteHost}:$RemotePort"
Start-Process -FilePath ssh -ArgumentList @(
  "-i", $Pem,
  "-o", "StrictHostKeyChecking=accept-new",
  "-o", "ServerAliveInterval=30",
  "-N",
  "-L", "${LocalPort}:127.0.0.1:${RemotePort}",
  "${User}@${RemoteHost}"
) -WindowStyle Hidden

Start-Sleep -Seconds 2
$probe = curl.exe -s -m 8 "http://127.0.0.1:$LocalPort/api/tags"
if ($LASTEXITCODE -ne 0 -or -not $probe) {
  Write-Error "Tunnel up but /api/tags failed. Is Ollama running on the instance?"
  exit 1
}
Write-Host "OK. Set:`n  `$env:OLLAMA = 'http://127.0.0.1:$LocalPort'"
Write-Host "Or pass: -Ollama http://127.0.0.1:$LocalPort"
Write-Host "Remember to stop/terminate the EC2 instance after the suite finishes."
