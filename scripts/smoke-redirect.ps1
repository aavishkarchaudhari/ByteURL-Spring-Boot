<#
.SYNOPSIS
Runs a create/redirect/disable/delete smoke check against ByteURL's public redirect endpoint.
.EXAMPLE
  .\scripts\smoke-redirect.ps1 -BaseUrl https://byteurl-test-api.onrender.com
Prompts for an existing verified account's email and password without storing secrets.
#>
param(
    [Parameter(Mandatory = $true)]
    [uri] $BaseUrl
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http

$root = $BaseUrl.AbsoluteUri.TrimEnd('/')
$email = Read-Host 'Email address'
$secure = Read-Host 'Password' -AsSecureString
$pointer = [Runtime.InteropServices.Marshal]::SecureStringToGlobalAllocUnicode($secure)
try { $password = [Runtime.InteropServices.Marshal]::PtrToStringUni($pointer) }
finally { [Runtime.InteropServices.Marshal]::ZeroFreeGlobalAllocUnicode($pointer) }

$session = Invoke-RestMethod -Method Post -Uri "$root/api/v1/auth/login" -ContentType 'application/json' `
    -Body (@{ email = $email; password = $password } | ConvertTo-Json -Compress)
$headers = @{ Authorization = "Bearer $($session.accessToken)" }

$destination = 'https://example.com/byteurl-redirect-smoke'
$created = Invoke-RestMethod -Method Post -Uri "$root/api/v1/links" -Headers $headers -ContentType 'application/json' `
    -Body (@{ destinationUrl = $destination; title = 'ByteURL redirect smoke' } | ConvertTo-Json -Compress)
if (-not $created.id -or -not $created.code) { throw 'Create response was incomplete.' }
Write-Host "PASS create $($created.code)"

$handler = New-Object System.Net.Http.HttpClientHandler
$handler.AllowAutoRedirect = $false
$client = New-Object System.Net.Http.HttpClient($handler)
try {
    $redirectResponse = $client.GetAsync("$root/$($created.code)").GetAwaiter().GetResult()
    if ([int]$redirectResponse.StatusCode -ne 302) {
        throw "Expected 302 from /$($created.code), got $([int]$redirectResponse.StatusCode)"
    }
    $location = $redirectResponse.Headers.Location.AbsoluteUri
    if ($location -ne $destination) {
        throw "Expected Location '$destination', got '$location'"
    }
    Write-Host "PASS redirect 302 -> $location"

    Invoke-RestMethod -Method Patch -Uri "$root/api/v1/links/$($created.id)" -Headers $headers `
        -ContentType 'application/json' -Body (@{ status = 'DISABLED' } | ConvertTo-Json -Compress) | Out-Null
    Write-Host 'PASS disable'

    $disabledResponse = $client.GetAsync("$root/$($created.code)").GetAwaiter().GetResult()
    if ([int]$disabledResponse.StatusCode -ne 404) {
        throw "Expected 404 after disable, got $([int]$disabledResponse.StatusCode)"
    }
    Write-Host 'PASS disabled -> 404'
}
finally {
    $client.Dispose()
    $handler.Dispose()
}

Invoke-RestMethod -Method Delete -Uri "$root/api/v1/links/$($created.id)" -Headers $headers | Out-Null
Write-Host 'PASS delete'
Write-Host 'Redirect smoke check completed.'
