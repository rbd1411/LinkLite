# Replay the public HTTP flow without following redirects or using browser credentials.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$base = 'http://127.0.0.1:8082'
$handler = [System.Net.Http.HttpClientHandler]::new()
$handler.AllowAutoRedirect = $false
$handler.UseProxy = $false
$handler.CookieContainer = [System.Net.CookieContainer]::new()
$http = [System.Net.Http.HttpClient]::new($handler)
$http.Timeout = [TimeSpan]::FromSeconds(10)

function Invoke-LinkLiteRequest {
    param([string]$Verb, [string]$Path, [int]$Status, [string]$Step,
          [string]$Location = '', [hashtable]$Json, [switch]$ConfirmVisit)
    $method = [System.Net.Http.HttpMethod]::new($Verb)
    $request = [System.Net.Http.HttpRequestMessage]::new($method, "$base$Path")
    try {
        if ($Json) {
            $request.Content = [System.Net.Http.StringContent]::new(
                ($Json | ConvertTo-Json -Compress -Depth 5), [Text.Encoding]::UTF8, 'application/json')
        } elseif ($ConfirmVisit) {
            $request.Content = [System.Net.Http.StringContent]::new(
                'confirm=yes', [Text.Encoding]::UTF8, 'application/x-www-form-urlencoded')
        }
        $response = $http.SendAsync($request).GetAwaiter().GetResult()
        $code = [int]$response.StatusCode
        if ($code -ne $Status) { throw "$Step expected $Status but received $code." }
        if ($Location -and [string]$response.Headers.Location -ne $Location) { throw "$Step received the wrong destination." }
        Write-Host ("{0}  {1,-28} {2}" -f $code, $Step, $Location) -ForegroundColor Green
        if ($Json) {
            $data = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json
            if ($data.id -notmatch '^[a-f0-9]{16}$') { throw 'Unexpected managed link ID.' }
            return $data.id
        }
    } finally {
        if ($response) { $response.Dispose() }
        $request.Dispose()
    }
}

try {
    $expires = (Get-Date).AddMinutes(5).ToString('yyyy-MM-ddTHH:mm:ss')
    $first = "$base/ui/mark.svg"
    $second = "$base/?demo=updated"
    Write-Host 'LinkLite practice run. Two temporary local links expire in five minutes.'
    Invoke-LinkLiteRequest GET '/api/links' 200 'New demo browser session'
    $dynamic = Invoke-LinkLiteRequest POST '/api/links' 201 'Create dynamic link' -Json @{
        routes = @{url=$first}
        expiresAt = $expires
    }
    Write-Host "Dynamic URL  $base/$dynamic"
    Invoke-LinkLiteRequest GET "/$dynamic" 302 'Before edit' -Location $first
    $edited = Invoke-LinkLiteRequest PUT "/api/links/$dynamic" 200 'Change destination' -Json @{url=$second}
    if ($dynamic -ne $edited) { throw 'The short URL changed.' }
    Invoke-LinkLiteRequest GET "/$dynamic" 302 'Same URL after edit' -Location $second

    $once = Invoke-LinkLiteRequest POST '/api/links' 201 'Create one-time link' -Json @{
        routes = @{url=$first}
        maxUses = 1
        expiresAt = $expires
    }
    Write-Host "One-time URL $base/$once"
    Invoke-LinkLiteRequest GET "/$once" 200 'Preview'
    Invoke-LinkLiteRequest GET "/$once" 200 'Preview again'
    Invoke-LinkLiteRequest POST "/open/$once" 303 'First confirmation' -Location $first -ConfirmVisit
    Invoke-LinkLiteRequest POST "/open/$once" 410 'Second confirmation' -ConfirmVisit
    Write-Host 'Passed. Editing preserved the URL and only one confirmation succeeded.' -ForegroundColor Green
} finally {
    $http.Dispose()
}
