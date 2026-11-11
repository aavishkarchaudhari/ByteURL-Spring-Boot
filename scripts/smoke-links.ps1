<#
.SYNOPSIS
Runs a create/list/update/delete smoke check against ByteURL.
.EXAMPLE
  .\scripts\smoke-links.ps1 -BaseUrl https://byteurl-test-api.onrender.com
Choose login or registration when prompted. Registration requires the email verification token from your inbox.
#>
param(
    [Parameter(Mandatory = $true)]
    [uri] $BaseUrl
)

$ErrorActionPreference = 'Stop'
$root = $BaseUrl.AbsoluteUri.TrimEnd('/')
$mode = (Read-Host 'Type login or register').Trim().ToLowerInvariant()
if ($mode -notin @('login', 'register')) { throw 'Choose login or register.' }
$email = Read-Host 'Email address'
$secure = Read-Host 'Password' -AsSecureString
$pointer = [Runtime.InteropServices.Marshal]::SecureStringToGlobalAllocUnicode($secure)
try { $password = [Runtime.InteropServices.Marshal]::PtrToStringUni($pointer) }
finally { [Runtime.InteropServices.Marshal]::ZeroFreeGlobalAllocUnicode($pointer) }

if ($mode -eq 'register') {
    Invoke-RestMethod -Method Post -Uri "$root/api/v1/auth/register" -ContentType 'application/json' `
        -Body (@{ email = $email; password = $password } | ConvertTo-Json -Compress) | Out-Null
    $verification = Read-Host 'Paste the email verification token'
    Invoke-RestMethod -Method Post -Uri "$root/api/v1/auth/verify-email" -ContentType 'application/json' `
        -Body (@{ token = $verification } | ConvertTo-Json -Compress) | Out-Null
}
$session = Invoke-RestMethod -Method Post -Uri "$root/api/v1/auth/login" -ContentType 'application/json' `
    -Body (@{ email = $email; password = $password } | ConvertTo-Json -Compress)
$headers = @{ Authorization = "Bearer $($session.accessToken)" }

$created = Invoke-RestMethod -Method Post -Uri "$root/api/v1/links" -Headers $headers -ContentType 'application/json' `
    -Body (@{ destinationUrl = 'https://example.com/byteurl-smoke'; title = 'ByteURL smoke check' } | ConvertTo-Json -Compress)
if (-not $created.id -or -not $created.code -or $created.status -ne 'ACTIVE') { throw 'Create response was incomplete.' }
Write-Host "PASS create $($created.code)"

$listed = Invoke-RestMethod -Method Get -Uri "$root/api/v1/links?q=smoke" -Headers $headers
if (@($listed.content | Where-Object id -EQ $created.id).Count -ne 1) { throw 'Created link was not present in the list.' }
Write-Host 'PASS list'

$patched = Invoke-RestMethod -Method Patch -Uri "$root/api/v1/links/$($created.id)" -Headers $headers `
    -ContentType 'application/json' -Body (@{ title = 'ByteURL smoke updated'; status = 'DISABLED' } | ConvertTo-Json -Compress)
if ($patched.title -ne 'ByteURL smoke updated' -or $patched.status -ne 'DISABLED') { throw 'Patch response did not contain the requested changes.' }
Write-Host 'PASS patch'

Invoke-RestMethod -Method Delete -Uri "$root/api/v1/links/$($created.id)" -Headers $headers | Out-Null
Write-Host 'PASS delete'
Write-Host 'Link API smoke check completed.'
