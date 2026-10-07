param(
    [switch]$IncludeHistory
)

$ErrorActionPreference = "Stop"

# This scanner intentionally prints only rule names and file locations. It never
# prints the matched value, so running it in CI or sharing its output cannot leak
# the secret it is trying to find.
$rules = [ordered]@{
    "private-key" = '-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----'
    "github-token" = '(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{40,}'
    "openai-key" = 'sk-(?:proj-)?[A-Za-z0-9_-]{20,}'
    "google-api-key" = 'AIza[0-9A-Za-z_-]{30,}'
    "aws-access-key" = '(?:AKIA|ASIA)[0-9A-Z]{16}'
    "slack-token" = 'xox[baprs]-[0-9A-Za-z-]{10,}'
    "stripe-secret" = 'sk_(?:live|test)_[0-9A-Za-z]{16,}'
    "telegram-token" = '[0-9]{8,10}:[A-Za-z0-9_-]{30,}'
    "jwt" = 'eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}'
    "basic-auth-url" = 'https?://[^/\s:@]+:[^/\s@]+@'
    "android-store-password" = '(?i)storePassword\s*[=:]\s*["''][^"'']+["'']'
    "android-key-password" = '(?i)keyPassword\s*[=:]\s*["''][^"'']+["'']'
    "generic-secret-assignment" = '(?i)(?:api[_-]?key|client[_-]?secret|access[_-]?token|refresh[_-]?token|auth[_-]?token|password|passwd)\s*[=:]\s*["''][A-Za-z0-9_./+=:@-]{12,}["'']'
}

$excludedPrefixes = @(
    "app/build/",
    "build/",
    ".gradle/",
    ".kotlin/",
    "dist/",
    "docs/reference-source/"
)

$forbiddenTrackedPaths = @(
    '(?i)(?:^|/)local\.properties$',
    '(?i)(?:^|/)\.env(?:\..+)?$',
    '(?i)\.(?:jks|keystore|p12|pfx|pem|key)$',
    '(?i)(?:^|/)(?:google-services|credentials|service-account[^/]*)\.json$',
    '(?i)(?:^|/)(?:secrets|signing)\.properties$',
    '(?i)^docs/verification/.*/exported-log[^/]*\.txt$'
)

function Is-Excluded([string]$path) {
    $normalized = $path.Replace("\", "/")
    foreach ($prefix in $excludedPrefixes) {
        if ($normalized.StartsWith($prefix, [System.StringComparison]::OrdinalIgnoreCase)) {
            return $true
        }
    }
    return $false
}

function Is-TextFile([string]$path) {
    try {
        $stream = [System.IO.File]::OpenRead($path)
        try {
            $buffer = New-Object byte[] ([Math]::Min(8192, [int]$stream.Length))
            $read = $stream.Read($buffer, 0, $buffer.Length)
            for ($i = 0; $i -lt $read; $i++) {
                if ($buffer[$i] -eq 0) { return $false }
            }
            return $true
        } finally {
            $stream.Dispose()
        }
    } catch {
        return $false
    }
}

$findings = New-Object System.Collections.Generic.List[string]
$tracked = & git -c core.quotepath=false ls-files
foreach ($path in $tracked) {
    foreach ($pattern in $forbiddenTrackedPaths) {
        if ($path -match $pattern) {
            $findings.Add("CURRENT`tforbidden-file`t$path")
        }
    }
    if ([string]::IsNullOrWhiteSpace($path) -or (Is-Excluded $path) -or !(Test-Path -LiteralPath $path)) {
        continue
    }
    if (!(Is-TextFile $path)) { continue }

    $lineNumber = 0
    foreach ($line in [System.IO.File]::ReadLines((Resolve-Path -LiteralPath $path))) {
        $lineNumber++
        foreach ($entry in $rules.GetEnumerator()) {
            if ([regex]::IsMatch($line, $entry.Value)) {
                $findings.Add("CURRENT`t$($entry.Key)`t$path`:$lineNumber")
            }
        }
    }
}

if ($IncludeHistory) {
    $combined = ($rules.Values | ForEach-Object { "(?:$_)" }) -join "|"
    $historyHits = New-Object System.Collections.Generic.HashSet[string]
    foreach ($commit in (& git rev-list --all)) {
        $paths = & git -c core.quotepath=false grep -I -l -P $combined $commit -- 2>$null
        foreach ($hit in $paths) {
            $colon = $hit.IndexOf(":")
            $path = if ($colon -ge 0) { $hit.Substring($colon + 1) } else { $hit }
            if (!(Is-Excluded $path)) {
                [void]$historyHits.Add("HISTORY`t$($commit.Substring(0, 12))`t$path")
            }
        }
    }
    foreach ($hit in ($historyHits | Sort-Object)) { $findings.Add($hit) }
}

if ($findings.Count -eq 0) {
    Write-Output "Secret scan passed: no credential-shaped values found."
    exit 0
}

Write-Output "Potential secrets found (values redacted):"
$findings | Sort-Object -Unique | ForEach-Object { Write-Output $_ }
exit 1
