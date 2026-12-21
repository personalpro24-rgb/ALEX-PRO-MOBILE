# Run locally on the owner's trusted Windows PC. No credentials are printed.
$ErrorActionPreference = 'Stop'
$repo = 'personalpro24-rgb/ALEX-PRO-MOBILE'
$root = Join-Path $env:LOCALAPPDATA 'ALEX-PRO-Signing'
$ks = Join-Path $root 'alex-pro-permanent.p12'
$alias = 'alexpro'
function Run-Gh {
    & gh @args
    if ($LASTEXITCODE -ne 0) { throw 'GitHub CLI command failed.' }
}
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { throw 'Install official GitHub CLI (gh) first.' }
if (-not (Get-Command keytool -ErrorAction SilentlyContinue)) { throw 'Java JDK 17 keytool must be available in PATH.' }
& gh auth status --hostname github.com
if ($LASTEXITCODE -ne 0) { Run-Gh auth login --hostname github.com --web --git-protocol https }
$login = & gh api user --jq '.login'
if ($LASTEXITCODE -ne 0 -or $login -ne 'personalpro24-rgb') { throw 'Sign in as personalpro24-rgb. No signing material was sent.' }
$secrets = & gh secret list --repo $repo --json name --jq '.[].name'
if ($LASTEXITCODE -ne 0) { throw 'Cannot access repository secrets.' }
if (-not (Test-Path $ks) -and ($secrets -contains 'ALEX_SIGNING_KEYSTORE_B64')) { throw 'The repository already has a permanent key. Recover it; do not generate again.' }
New-Item -ItemType Directory -Force -Path $root | Out-Null
if (Test-Path $ks) {
    Write-Host "Existing permanent key found: $ks"
    $secure = Read-Host 'Enter the existing keystore password' -AsSecureString
} else {
    Write-Host 'Create a strong password (at least 16 characters, no whitespace). Save it in your password manager.'
    $secure = Read-Host 'New permanent key password' -AsSecureString
}
$bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
    $pass = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
    if ($pass.Length -lt 16 -or $pass -match '\s') { throw 'Use 16+ characters without whitespace.' }
    $env:ALEX_SIGNING_PASSWORD = $pass
    if (-not (Test-Path $ks)) {
        & keytool -genkeypair -storetype PKCS12 -keystore $ks -alias $alias -keyalg RSA -keysize 3072 -validity 12000 -dname 'CN=ALEX PRO, O=ALEX PRO' -storepass:env ALEX_SIGNING_PASSWORD -keypass:env ALEX_SIGNING_PASSWORD
        if ($LASTEXITCODE -ne 0) { throw 'Key generation failed.' }
    }
    $certFile = Join-Path $root 'alex-pro-certificate.der'
    & keytool -exportcert -storetype PKCS12 -keystore $ks -alias $alias -storepass:env ALEX_SIGNING_PASSWORD -file $certFile
    if ($LASTEXITCODE -ne 0) { throw 'Keystore validation failed.' }
    $fingerprint = (Get-FileHash $certFile -Algorithm SHA256).Hash.ToLowerInvariant()
    $savedPrint = Join-Path $root 'certificate-sha256.txt'
    if ((Test-Path $savedPrint) -and ((Get-Content $savedPrint -Raw).Trim() -ne $fingerprint)) { throw 'Local key changed. Refusing to replace secrets.' }
    Set-Content -Path $savedPrint -Value $fingerprint -Encoding ascii
    # Send the key and password to GitHub only via CLI stdin, not command arguments or repository files.
    $b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($ks))
    $b64 | & gh secret set ALEX_SIGNING_KEYSTORE_B64 --repo $repo
    if ($LASTEXITCODE -ne 0) { throw 'Uploading encrypted keystore secret failed.' }
    $pass | & gh secret set ALEX_SIGNING_PASSWORD --repo $repo
    if ($LASTEXITCODE -ne 0) { throw 'Uploading password secret failed.' }
    $fingerprint | & gh secret set ALEX_SIGNING_CERT_SHA256 --repo $repo
    if ($LASTEXITCODE -ne 0) { throw 'Uploading fingerprint secret failed.' }
    Write-Host "Certificate SHA-256: $fingerprint"
    Write-Host "Back up $ks to encrypted offline storage. Keep the password separately in your password manager."
    Run-Gh workflow run android.yml --repo $repo --ref android-public-2.8
    Write-Host 'Build queued. Check GitHub Actions for the signed APK and publication.'
} finally {
    Remove-Item Env:ALEX_SIGNING_PASSWORD -ErrorAction SilentlyContinue
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    $pass = $null
    $b64 = $null
}
