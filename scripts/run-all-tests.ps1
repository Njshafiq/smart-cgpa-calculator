Write-Host "=========================================" -ForegroundColor Cyan
Write-Host " Running Full Smart CGPA MVP Test Suite " -ForegroundColor Cyan
Write-Host "=========================================" -ForegroundColor Cyan

Write-Host "`n1. Running Backend Unit, Integration and E2E Tests..." -ForegroundColor Yellow
mvn -f backend/pom.xml test
if ($LASTEXITCODE -ne 0) {
    Write-Host "Backend tests failed!" -ForegroundColor Red
    exit 1
}

Write-Host "`n2. Running TypeScript Parity Tests..." -ForegroundColor Yellow
cd frontend
npx tsx src/test/parityCalculation.test.ts
if ($LASTEXITCODE -ne 0) {
    Write-Host "TypeScript parity tests failed!" -ForegroundColor Red
    exit 1
}

Write-Host "`n3. Verifying Production Frontend Build..." -ForegroundColor Yellow
npm run build
if ($LASTEXITCODE -ne 0) {
    Write-Host "Frontend build failed!" -ForegroundColor Red
    exit 1
}

cd ..
Write-Host "`n=========================================" -ForegroundColor Green
Write-Host " ALL MVP PHASES VERIFIED SUCCESSFULLY! " -ForegroundColor Green
Write-Host "=========================================" -ForegroundColor Green

