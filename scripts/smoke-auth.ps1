[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [uri] $BaseUrl,
    [string] $EmailAddress,
    [uri] $MailpitUrl = [uri] 'http://localhost:8025',
    [uri] $LocalOpenApiUrl = [uri] 'http://localhost:8081/v3/api-docs',
    [switch] $ManualEmailTokens
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$script:Http = [System.Net.Http.HttpClient]::new()
$script:RefreshTokens = [System.Collections.Generic.List[string]]::new()
$script:VerificationTokens = [System.Collections.Generic.List[string]]::new()
$script:ResetTokens = [System.Collections.Generic.List[string]]::new()
$script:Passwords = [System.Collections.Generic.List[string]]::new()

function Invoke-Http {
    param(
        [Parameter(Mandatory = $true)][string] $Method,
        [Parameter(Mandatory = $true)][uri] $Uri,
        [hashtable] $Json,
        [string] $BearerToken
    )

    $request = [System.Net.Http.HttpRequestMessage]::new(
        [System.Net.Http.HttpMethod]::new($Method), $Uri)
    if ($null -ne $Json) {
        $payload = ConvertTo-Json -InputObject $Json -Compress -Depth 10
        $request.Content = [System.Net.Http.StringContent]::new(
            $payload, [System.Text.Encoding]::UTF8, 'application/json')
    }
    if ($BearerToken) {
        $request.Headers.Authorization =
            [System.Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $BearerToken)
    }

    try {
        $response = $script:Http.SendAsync($request).GetAwaiter().GetResult()
        try {
            $body = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            $headers = @{}
            foreach ($header in $response.Headers) { $headers[$header.Key] = $header.Value -join ',' }
            foreach ($header in $response.Content.Headers) { $headers[$header.Key] = $header.Value -join ',' }
            return [pscustomobject]@{
                Status = [int] $response.StatusCode
                Body = $body
                Headers = $headers
            }
        } finally {
            $response.Dispose()
        }
    } finally {
        $request.Dispose()
    }
}

function Invoke-Api {
    param([string] $Method, [string] $Path, [hashtable] $Json, [string] $BearerToken)
    $root = $BaseUrl.AbsoluteUri.TrimEnd('/')
    return Invoke-Http -Method $Method -Uri ([uri] "$root$Path") -Json $Json -BearerToken $BearerToken
}

function Assert-Status {
    param($Response, [int] $Expected, [string] $Label)
    if ($Response.Status -ne $Expected) {
        throw "$Label expected HTTP $Expected, got HTTP $($Response.Status)."
    }
}

function Write-Pass([string] $Label) { Write-Host "PASS $Label" }

function Get-Json($Response) {
    if ([string]::IsNullOrWhiteSpace($Response.Body)) { return $null }
    return ConvertFrom-Json -InputObject $Response.Body
}

function Get-SecurePrompt([string] $Label) {
    $secure = Read-Host -Prompt $Label -AsSecureString
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToGlobalAllocUnicode($secure)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringUni($pointer) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeGlobalAllocUnicode($pointer) }
}

function Get-MailToken([string] $Email, [string] $SubjectText) {
    $deadline = [DateTime]::UtcNow.AddSeconds(30)
    while ([DateTime]::UtcNow -lt $deadline) {
        $listResponse = Invoke-Http -Method 'GET' -Uri ([uri] "$($MailpitUrl.AbsoluteUri.TrimEnd('/'))/api/v1/messages")
        Assert-Status $listResponse 200 'Mailpit message list'
        $list = Get-Json $listResponse
        foreach ($summary in $list.messages) {
            $summaryText = ConvertTo-Json -InputObject $summary -Compress -Depth 20
            if (-not $summaryText.Contains($Email)) { continue }
            $id = [string] $summary.ID
            if ([string]::IsNullOrWhiteSpace($id)) { $id = [string] $summary.id }
            if ([string]::IsNullOrWhiteSpace($id)) { continue }
            $detailResponse = Invoke-Http -Method 'GET' -Uri ([uri] "$($MailpitUrl.AbsoluteUri.TrimEnd('/'))/api/v1/message/$id")
            Assert-Status $detailResponse 200 'Mailpit message detail'
            if ($detailResponse.Body.Contains($SubjectText)) {
                $match = [regex]::Match($detailResponse.Body, 'token=([A-Za-z0-9_-]+)')
                if ($match.Success) { return $match.Groups[1].Value }
            }
        }
        Start-Sleep -Milliseconds 250
    }
    throw "Mailpit did not provide the expected message for the generated test account."
}

function Get-EmailToken([string] $Email, [string] $SubjectText, [string] $Prompt) {
    if ($ManualEmailTokens) { return Get-SecurePrompt $Prompt }
    return Get-MailToken -Email $Email -SubjectText $SubjectText
}

function New-Password([string] $Label, [string] $RunId) {
    $value = "Smoke-$Label-$RunId-Aa9!"
    $script:Passwords.Add($value)
    return $value
}

function New-Email([string] $Label, [string] $RunId) {
    if ([string]::IsNullOrWhiteSpace($EmailAddress)) { return "$Label-$RunId@example.com" }
    $parts = $EmailAddress.Split('@', 2)
    if ($parts.Count -ne 2) { throw 'EmailAddress must be a valid mailbox address.' }
    return "$($parts[0])+$Label-$RunId@$($parts[1])"
}

function New-Login([string] $Email, [string] $Password) {
    $result = Invoke-Api 'POST' '/api/v1/auth/login' @{ email = $Email; password = $Password }
    Assert-Status $result 200 'Login'
    $body = Get-Json $result
    $script:RefreshTokens.Add([string] $body.refreshToken)
    return $body
}

function Get-Sha256Hex([string] $Value) {
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $hash = $sha.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($Value))
        return [BitConverter]::ToString($hash).Replace('-', '').ToLowerInvariant()
    } finally { $sha.Dispose() }
}

function ConvertTo-SqlList([string[]] $Values) {
    return (($Values | ForEach-Object { "'" + $_.Replace("'", "''") + "'" }) -join ',')
}

function Invoke-LocalStorageChecks([string] $MainEmail) {
    $environment = (& docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' byteurl-postgres 2>$null) -join "`n"
    if ($LASTEXITCODE -ne 0) { throw 'Could not inspect the local PostgreSQL container.' }
    $dbName = [regex]::Match($environment, '(?m)^POSTGRES_DB=(.+)$').Groups[1].Value
    $dbUser = [regex]::Match($environment, '(?m)^POSTGRES_USER=(.+)$').Groups[1].Value
    if (-not $dbName -or -not $dbUser) { throw 'Could not read local PostgreSQL database settings.' }

    $refreshHashes = @($script:RefreshTokens | ForEach-Object { Get-Sha256Hex $_ } | Select-Object -Unique)
    $verifyHashes = @($script:VerificationTokens | ForEach-Object { Get-Sha256Hex $_ } | Select-Object -Unique)
    $resetHashes = @($script:ResetTokens | ForEach-Object { Get-Sha256Hex $_ } | Select-Object -Unique)
    $refreshIn = ConvertTo-SqlList $refreshHashes
    $verifyIn = ConvertTo-SqlList $verifyHashes
    $resetIn = ConvertTo-SqlList $resetHashes
    $secretSearch = @($script:RefreshTokens + $script:VerificationTokens + $script:ResetTokens + $script:Passwords | Select-Object -Unique)
    $eventPredicates = @($secretSearch | ForEach-Object { "position('" + $_.Replace("'", "''") + "' in serialized_event) > 0" })
    $eventWhere = $eventPredicates -join ' OR '
    $safeEmail = $MainEmail.Replace("'", "''")
    $sql = @"
SELECT
 (SELECT count(*) FROM refresh_tokens WHERE token_hash IN ($refreshIn))::text || '|' ||
 (SELECT count(*) FROM email_verifications WHERE encode(token_hash, 'hex') IN ($verifyIn))::text || '|' ||
 (SELECT count(*) FROM password_reset_tokens WHERE encode(token_hash, 'hex') IN ($resetIn))::text || '|' ||
 (SELECT count(*) FROM users WHERE email='$safeEmail' AND password_hash LIKE '`$argon2id`$%')::text || '|' ||
 (SELECT count(*) FROM event_publication WHERE $eventWhere)::text;
"@

    $docker = (Get-Command docker -ErrorAction Stop).Source
    $process = [System.Diagnostics.Process]::new()
    $process.StartInfo = [System.Diagnostics.ProcessStartInfo]::new()
    $process.StartInfo.FileName = $docker
    $process.StartInfo.Arguments = "exec -i -u postgres byteurl-postgres psql -X -qAt -U $dbUser -d $dbName"
    $process.StartInfo.UseShellExecute = $false
    $process.StartInfo.RedirectStandardInput = $true
    $process.StartInfo.RedirectStandardOutput = $true
    $process.StartInfo.RedirectStandardError = $true
    if (-not $process.Start()) { throw 'Could not start local psql.' }
    $process.StandardInput.WriteLine($sql)
    $process.StandardInput.Close()
    $output = $process.StandardOutput.ReadToEnd().Trim()
    $errorOutput = $process.StandardError.ReadToEnd()
    $process.WaitForExit()
    if ($process.ExitCode -ne 0) { throw 'Local PostgreSQL verification query failed.' }

    $counts = $output.Split('|')
    if ($counts.Count -ne 5) { throw 'PostgreSQL verification returned an unexpected result.' }
    if ([int]$counts[0] -lt $refreshHashes.Count -or
        [int]$counts[1] -lt $verifyHashes.Count -or
        [int]$counts[2] -lt $resetHashes.Count -or
        [int]$counts[3] -ne 1 -or
        [int]$counts[4] -ne 0) {
        throw 'PostgreSQL token hash, Argon2id password, or event-publication check failed.'
    }
    Write-Pass "PostgreSQL verified SHA-256 rows (refresh/verify/reset): $($counts[0])/$($counts[1])/$($counts[2]); Argon2id user count: $($counts[3]); event_publication secret hits: $($counts[4])"

    $logText = (& docker logs --tail 5000 byteurl-app 2>&1 | Out-String)
    if ($LASTEXITCODE -ne 0) { throw 'Could not read local application logs.' }
    foreach ($secret in $secretSearch) {
        if ($logText.Contains($secret)) { throw 'A generated password or token appeared in application logs.' }
    }
    Write-Pass 'Generated passwords and tokens absent from local application logs'
}

$runId = [guid]::NewGuid().ToString('N')
if (-not $BaseUrl.IsLoopback -and (-not $ManualEmailTokens -or [string]::IsNullOrWhiteSpace($EmailAddress))) {
    throw 'For a remote BaseUrl, pass -EmailAddress for a deliverable mailbox and -ManualEmailTokens.'
}
$email = New-Email 'gate' $runId
$otherEmail = New-Email 'other' $runId
$password = New-Password 'Initial' $runId
$newPassword = New-Password 'Replacement' $runId

# Register, read the verification email, verify, log in, and use /me.
$response = Invoke-Api 'POST' '/api/v1/auth/register' @{ email = $email; password = $password }
Assert-Status $response 202 'Register'
$verificationToken = Get-EmailToken $email 'Verify your ByteURL email' 'Paste the email verification token'
$script:VerificationTokens.Add($verificationToken)
$response = Invoke-Api 'POST' '/api/v1/auth/verify-email' @{ token = $verificationToken }
Assert-Status $response 204 'Email verification'
$login = New-Login $email $password
$accessToken = [string] $login.accessToken
$response = Invoke-Api 'GET' '/api/v1/me' $null $accessToken
Assert-Status $response 200 '/me with bearer token'
Write-Pass 'register, Mailpit verification, login, and /me'

# Duplicate and new registration must have indistinguishable public replies.
$duplicate = Invoke-Api 'POST' '/api/v1/auth/register' @{ email = $email; password = $password }
$newRegistration = Invoke-Api 'POST' '/api/v1/auth/register' @{ email = $otherEmail; password = $password }
Assert-Status $duplicate 202 'Duplicate registration'
Assert-Status $newRegistration 202 'New registration'
if ($duplicate.Body -ne $newRegistration.Body) { throw 'Duplicate and new registration responses differed.' }
Write-Pass 'duplicate registration matches new registration response'

# Replay of a rotated refresh token revokes the whole family, including its newest token.
$oldRefresh = [string] $login.refreshToken
$rotatedResponse = Invoke-Api 'POST' '/api/v1/auth/refresh' @{ refreshToken = $oldRefresh }
Assert-Status $rotatedResponse 200 'Refresh rotation'
$rotated = Get-Json $rotatedResponse
$script:RefreshTokens.Add([string] $rotated.refreshToken)
$response = Invoke-Api 'POST' '/api/v1/auth/refresh' @{ refreshToken = $oldRefresh }
Assert-Status $response 401 'Old refresh-token reuse'
$response = Invoke-Api 'POST' '/api/v1/auth/refresh' @{ refreshToken = [string] $rotated.refreshToken }
Assert-Status $response 401 'Newest token after family reuse'
Write-Pass 'refresh rotation and reuse revokes the entire family'

# Logout, logout-all, unauthenticated access, and a modified JWT.
$session = New-Login $email $password
$response = Invoke-Api 'POST' '/api/v1/auth/logout' @{ refreshToken = [string] $session.refreshToken }
Assert-Status $response 204 'Logout'
$response = Invoke-Api 'POST' '/api/v1/auth/refresh' @{ refreshToken = [string] $session.refreshToken }
Assert-Status $response 401 'Refresh after logout'
$allSession = New-Login $email $password
$response = Invoke-Api 'POST' '/api/v1/auth/logout-all' $null ([string] $allSession.accessToken)
Assert-Status $response 204 'Logout-all'
$response = Invoke-Api 'POST' '/api/v1/auth/refresh' @{ refreshToken = [string] $allSession.refreshToken }
Assert-Status $response 401 'Refresh after logout-all'
$response = Invoke-Api 'GET' '/api/v1/me'
Assert-Status $response 401 'Unauthenticated protected endpoint'
$parts = ([string]$login.accessToken).Split('.')
if ($parts.Count -ne 3 -or $parts[2].Length -eq 0) { throw 'Could not construct a tampered JWT test value.' }
$parts[2] = $(if ($parts[2][0] -eq 'a') { 'b' } else { 'a' }) + $parts[2].Substring(1)
$response = Invoke-Api 'GET' '/api/v1/me' $null ($parts -join '.')
Assert-Status $response 401 'Tampered JWT'
Write-Pass 'logout, logout-all, unauthenticated 401, and tampered JWT 401'

# Password reset, one-time token, old password and refresh-token rejection, security email.
$preResetSession = New-Login $email $password
$response = Invoke-Api 'POST' '/api/v1/auth/forgot-password' @{ email = $email }
Assert-Status $response 202 'Forgot password'
$resetToken = Get-EmailToken $email 'Reset your ByteURL password' 'Paste the password reset token'
$script:ResetTokens.Add($resetToken)
$response = Invoke-Api 'POST' '/api/v1/auth/reset-password' @{ token = $resetToken; newPassword = $newPassword }
Assert-Status $response 204 'Password reset'
$response = Invoke-Api 'POST' '/api/v1/auth/reset-password' @{ token = $resetToken; newPassword = $newPassword }
Assert-Status $response 400 'Reset-token reuse'
$response = Invoke-Api 'POST' '/api/v1/auth/login' @{ email = $email; password = $password }
Assert-Status $response 401 'Old password after reset'
$response = Invoke-Api 'POST' '/api/v1/auth/refresh' @{ refreshToken = [string] $preResetSession.refreshToken }
Assert-Status $response 401 'Old refresh token after password reset'
$newSession = New-Login $email $newPassword
if ($ManualEmailTokens) {
    $changed = (Read-Host 'Did the PASSWORD_CHANGED email arrive? Type Y to confirm').Trim().ToUpperInvariant()
    if ($changed -ne 'Y') { throw 'PASSWORD_CHANGED email arrival was not confirmed.' }
} else {
    $deadline = [DateTime]::UtcNow.AddSeconds(30)
    $arrived = $false
    while ([DateTime]::UtcNow -lt $deadline -and -not $arrived) {
        $list = Get-Json (Invoke-Http 'GET' ([uri] "$($MailpitUrl.AbsoluteUri.TrimEnd('/'))/api/v1/messages"))
        foreach ($message in $list.messages) {
            $summary = ConvertTo-Json -InputObject $message -Compress -Depth 20
            if ($summary.Contains($email) -and $summary.Contains('Your ByteURL password was changed')) { $arrived = $true; break }
        }
        if (-not $arrived) { Start-Sleep -Milliseconds 250 }
    }
    if (-not $arrived) { throw 'PASSWORD_CHANGED email was not found in Mailpit.' }
}
Write-Pass 'password reset, reset-token reuse rejection, old credential rejection, and password-change email'

# Wrong-password and unknown-email login failures must match apart from correlation IDs.
$wrong = Invoke-Api 'POST' '/api/v1/auth/login' @{ email = $email; password = $password }
$unknown = Invoke-Api 'POST' '/api/v1/auth/login' @{ email = (New-Email 'unknown' $runId); password = $password }
Assert-Status $wrong 401 'Wrong-password login'
Assert-Status $unknown 401 'Unknown-email login'
$wrongJson = Get-Json $wrong
$unknownJson = Get-Json $unknown
foreach ($field in @('type', 'title', 'status', 'detail', 'instance', 'code')) {
    if ([string]$wrongJson.$field -ne [string]$unknownJson.$field) { throw 'Login failure responses differed.' }
}
Write-Pass 'wrong-password and unknown-email login responses match'

# Exhaust each IP policy using unique subjects so email-level policies do not mask the IP limit.
$loginLimited = $false
for ($i = 0; $i -lt 25 -and -not $loginLimited; $i++) {
    $probe = Invoke-Api 'POST' '/api/v1/auth/login' @{
        email = (New-Email "login-$i" $runId)
        password = $password
    }
    if ($probe.Status -eq 429) { $loginLimited = $true; $loginLimitResponse = $probe }
    elseif ($probe.Status -ne 401) { throw "Login limiter probe returned unexpected HTTP $($probe.Status)." }
}
if (-not $loginLimited -or -not $loginLimitResponse.Headers['Retry-After']) { throw 'Login rate limit did not return 429 with Retry-After.' }

$registerLimited = $false
for ($i = 0; $i -lt 15 -and -not $registerLimited; $i++) {
    $probe = Invoke-Api 'POST' '/api/v1/auth/register' @{
        email = (New-Email "register-$i" $runId)
        password = $password
    }
    if ($probe.Status -eq 429) { $registerLimited = $true; $registerLimitResponse = $probe }
    elseif ($probe.Status -ne 202) { throw "Register limiter probe returned unexpected HTTP $($probe.Status)." }
}
if (-not $registerLimited -or -not $registerLimitResponse.Headers['Retry-After']) { throw 'Register rate limit did not return 429 with Retry-After.' }

$forgotLimited = $false
for ($i = 0; $i -lt 8 -and -not $forgotLimited; $i++) {
    $probe = Invoke-Api 'POST' '/api/v1/auth/forgot-password' @{ email = (New-Email "forgot-$i" $runId) }
    if ($probe.Status -eq 429) { $forgotLimited = $true; $forgotLimitResponse = $probe }
    elseif ($probe.Status -ne 202) { throw "Forgot-password limiter probe returned unexpected HTTP $($probe.Status)." }
}
if (-not $forgotLimited -or -not $forgotLimitResponse.Headers['Retry-After']) { throw 'Forgot-password rate limit did not return 429 with Retry-After.' }
foreach ($limited in @($loginLimitResponse, $registerLimitResponse, $forgotLimitResponse)) {
    $problem = Get-Json $limited
    if ($problem.code -ne 'AUTH_RATE_LIMITED') { throw 'Rate-limit response code was not AUTH_RATE_LIMITED.' }
}
Write-Pass 'login, register, and forgot-password limits return 429 with Retry-After'

# Verify local OpenAPI and ensure the prod-style app does not expose it.
$prodDocs = Invoke-Api 'GET' '/v3/api-docs'
if ($prodDocs.Status -eq 200) { throw 'The prod-style profile exposed /v3/api-docs.' }
$localDocsResponse = Invoke-Http 'GET' $LocalOpenApiUrl
Assert-Status $localDocsResponse 200 'Local OpenAPI'
$openApi = Get-Json $localDocsResponse
$paths = @($openApi.paths.PSObject.Properties.Name)
foreach ($path in @(
    '/api/v1/auth/register', '/api/v1/auth/verify-email', '/api/v1/auth/login',
    '/api/v1/auth/refresh', '/api/v1/auth/logout', '/api/v1/auth/logout-all',
    '/api/v1/auth/forgot-password', '/api/v1/auth/reset-password', '/api/v1/me'
)) {
    if ($path -notin $paths) { throw "OpenAPI did not list $path." }
}
if (-not $openApi.components.securitySchemes.bearerAuth) { throw 'OpenAPI bearerAuth scheme is missing.' }
if (-not $openApi.components.responses.AuthRateLimited) { throw 'OpenAPI AuthRateLimited response is missing.' }
Write-Pass 'local OpenAPI lists auth routes and bearerAuth/429 components; prod-style OpenAPI is disabled'

if ($BaseUrl.IsLoopback) {
    Invoke-LocalStorageChecks $email
} else {
    Write-Host 'SKIP local Docker log/database checks for a non-local BaseUrl.'
}

$script:Http.Dispose()
Write-Host 'Authentication smoke check completed.'
