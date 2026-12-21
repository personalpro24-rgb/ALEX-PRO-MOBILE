# ALEX PRO Mobile secure LAN gateway. Run elevated; keep the main ALEX PRO server running.
$ErrorActionPreference = 'Stop'
$port = 8766
$localBase = 'http://127.0.0.1:8765'
$dataDir = Join-Path $env:LOCALAPPDATA 'ALEX-PRO'
[IO.Directory]::CreateDirectory($dataDir) | Out-Null
$tokenFile = Join-Path $dataDir 'mobile-token.txt'
if (-not (Test-Path $tokenFile)) {
    $bytes = New-Object byte[] 32
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    [IO.File]::WriteAllText($tokenFile, ([Convert]::ToBase64String($bytes)), (New-Object Text.UTF8Encoding($false)))
}
$token = (Get-Content -Raw -LiteralPath $tokenFile).Trim()
$prefix = "http://+:$port/"
$ruleName = 'ALEX PRO Mobile Gateway 8766'
try { netsh http add urlacl url=$prefix user="$env:USERDOMAIN\$env:USERNAME" 2>$null | Out-Null } catch {}
try { Get-NetFirewallRule -DisplayName $ruleName -ErrorAction SilentlyContinue | Remove-NetFirewallRule } catch {}
New-NetFirewallRule -DisplayName $ruleName -Direction Inbound -Action Allow -Protocol TCP -LocalPort $port -Profile Private -RemoteAddress LocalSubnet | Out-Null
$allowed = @('/api/state','/api/chat','/api/models','/api/status','/api/search','/api/docx')
$listener = New-Object Net.HttpListener
$listener.Prefixes.Add($prefix)
$listener.Start()
Write-Host ''
Write-Host 'ALEX PRO Mobile Gateway запущен.' -ForegroundColor Green
Write-Host "Порт: $port"
Write-Host "Ключ доступа: $token" -ForegroundColor Yellow
Write-Host 'Оставьте это окно открытым. Для остановки нажмите Ctrl+C.'
Write-Host 'В телефоне укажите адрес http://IP_ЭТОГО_ПК:8766 и ключ выше.'
Write-Host ''
try {
  while ($listener.IsListening) {
    $ctx = $listener.GetContext()
    $req = $ctx.Request; $res = $ctx.Response
    try {
      if ($req.Headers['X-ALEX-Token'] -cne $token) { $res.StatusCode = 401; $bytes = [Text.Encoding]::UTF8.GetBytes('Unauthorized'); $res.OutputStream.Write($bytes,0,$bytes.Length); continue }
      $path = $req.Url.AbsolutePath
      if ($path -notin $allowed) { $res.StatusCode = 404; continue }
      if ($req.HttpMethod -notin @('GET','POST')) { $res.StatusCode = 405; continue }
      $target = $localBase + $path
      if ($req.Url.Query) { $target += $req.Url.Query }
      $up = [Net.HttpWebRequest]::Create($target)
      $up.Method = $req.HttpMethod
      $up.Proxy = $null
      $up.Timeout = 180000
      $up.ReadWriteTimeout = 180000
      if ($req.ContentType) { $up.ContentType = $req.ContentType }
      if ($req.HttpMethod -eq 'POST') {
        $up.ContentLength = $req.ContentLength64
        $stream = $up.GetRequestStream()
        try { $req.InputStream.CopyTo($stream) } finally { $stream.Dispose() }
      }
      try { $remote = $up.GetResponse() } catch [Net.WebException] { $remote = $_.Exception.Response; if (-not $remote) { throw } }
      try {
        $res.StatusCode = [int]$remote.StatusCode
        if ($remote.ContentType) { $res.ContentType = $remote.ContentType }
        if ($path -eq '/api/chat') { $res.SendChunked = $true }
        $input = $remote.GetResponseStream()
        try { $input.CopyTo($res.OutputStream); $res.OutputStream.Flush() } finally { $input.Dispose() }
      } finally { $remote.Close() }
    } catch {
      try { $res.StatusCode = 502; $b = [Text.Encoding]::UTF8.GetBytes($_.Exception.Message); $res.OutputStream.Write($b,0,$b.Length) } catch {}
    } finally { try { $res.Close() } catch {} }
  }
} finally {
  $listener.Stop(); $listener.Close()
  try { Remove-NetFirewallRule -DisplayName $ruleName -ErrorAction SilentlyContinue } catch {}
}
