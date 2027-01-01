// Regenerate the static client curriculum from the backend source of
// truth. Run after any curriculum data change:
//   npm run sync:curriculum
// Optional explicit source (e.g. the all-regulations branch data):
//   node scripts/sync-client-curriculum.mjs /path/to/curriculumData.json
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const source =
  process.argv[2] ||
  join(here, '..', '..', 'backend', 'src', 'main', 'resources', 'data', 'curriculumData.json');
const target = join(here, '..', 'public', 'curriculum', 'curriculum.json');
const entries = JSON.parse(readFileSync(source, 'utf8')).map((r) => ({
  regulation: r.regulation,
  department: r.department,
  semester: r.semester,
  subjectCode: r.subjectCode,
  subjectName: r.subjectName,
  credits: r.credits,
}));
mkdirSync(dirname(target), { recursive: true });
writeFileSync(target, JSON.stringify(entries));
console.log(`client curriculum: ${entries.length} subjects -> ${target}`);
