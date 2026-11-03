Get-Content .env | ForEach-Object {
    $line = $_.Trim()
    if ($line -and -not $line.StartsWith('#') -and $line.Contains('=')) {
        $idx = $line.IndexOf('=')
        $key = $line.Substring(0, $idx).Trim()
        $val = $line.Substring($idx + 1).Trim()
        [System.Environment]::SetEnvironmentVariable($key, $val, 'Process')
    }
}
Write-Host "Environment loaded from .env. Starting Spring Boot backend..."
java -jar backend/target/smart-cgpa-backend-1.0.0-SNAPSHOT.jar
