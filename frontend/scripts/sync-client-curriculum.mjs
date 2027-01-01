// Regenerate the static client curriculum from the backend source of
// truth. Run after any curriculum data change (e.g. PR #12 merge):
//   npm run sync:curriculum
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const source = join(here, '..', '..', 'backend', 'src', 'main', 'resources', 'data', 'curriculumData.json');
const target = join(here, '..', 'public', 'curriculum', 'curriculum.json');
const entries = JSON.parse(readFileSync(source, 'utf8'));
mkdirSync(dirname(target), { recursive: true });
writeFileSync(target, JSON.stringify(entries));
console.log(`client curriculum: ${entries.length} subjects -> ${target}`);
