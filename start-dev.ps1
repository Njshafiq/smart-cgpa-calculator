$envFiles = @('.env', '.env.local')
foreach ($envFile in $envFiles) {
    if (Test-Path $envFile) {
        Get-Content $envFile | ForEach-Object {
            $line = $_.Trim()
            if ($line -and -not $line.StartsWith('#') -and $line.Contains('=')) {
                $idx = $line.IndexOf('=')
                $key = $line.Substring(0, $idx).Trim()
                $val = $line.Substring($idx + 1).Trim()
                if ($val.StartsWith('"') -and $val.EndsWith('"') -and $val.Length -ge 2) {
                    $val = $val.Substring(1, $val.Length - 2)
                }
                [System.Environment]::SetEnvironmentVariable($key, $val, 'Process')
            }
        }
        Write-Host "Loaded environment variables from $envFile"
    }
}
Write-Host "Starting Spring Boot backend..."
java -jar backend/target/smart-cgpa-backend-1.0.0-SNAPSHOT.jar
