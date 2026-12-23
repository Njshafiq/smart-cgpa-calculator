import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';
import { calculateSgpa } from '../utils/calculator';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const vectorsPath = path.resolve(__dirname, '../../../shared/test-vectors/calculation-test-vectors.json');
const vectors = JSON.parse(fs.readFileSync(vectorsPath, 'utf-8'));

console.log(`Running parity tests on ${vectors.length} test vectors...`);
let passed = 0;

for (const vec of vectors) {
  const result = calculateSgpa(vec.regulation, vec.subjects);
  const actualSgpa = result.gpa === null ? null : result.gpa.toFixed(2);
  const actualPercent = result.percentageEquivalent === null ? null : result.percentageEquivalent.toFixed(2);
  const actualEarnedCredits = result.totalCreditsEarned.toFixed(2);

  if (actualSgpa !== vec.expectedSgpa) {
    throw new Error(`SGPA mismatch in ${vec.id}: expected ${vec.expectedSgpa}, got ${actualSgpa}`);
  }
  if (actualPercent !== vec.expectedPercentage) {
    throw new Error(`Percentage mismatch in ${vec.id}: expected ${vec.expectedPercentage}, got ${actualPercent}`);
  }
  if (actualEarnedCredits !== vec.expectedEarnedCredits) {
    throw new Error(`Earned credits mismatch in ${vec.id}: expected ${vec.expectedEarnedCredits}, got ${actualEarnedCredits}`);
  }

  passed++;
}

console.log(`All ${passed}/${vectors.length} cross-stack test vectors PASSED with 0.00 discrepancy.`);
