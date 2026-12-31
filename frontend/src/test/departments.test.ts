// Department list/normalization tests (run via jiti like the other frontend tests).
import { DEPARTMENTS, normalizeDepartmentCode } from '../utils/departments';

let passed = 0;
let failed = 0;
function check(name: string, cond: boolean) {
  if (cond) { passed++; console.log(`ok - ${name}`); }
  else { failed++; console.error(`FAIL - ${name}`); }
}

check('one consistent department list',
  DEPARTMENTS.map((d) => d.code).join(',') === 'CSE,IT,ECE,EEE,MECH,CIVIL,AIML');
check('CSE full name', normalizeDepartmentCode('Computer Science and Engineering') === 'CSE');
check('IT full name', normalizeDepartmentCode('Information Technology') === 'IT');
check('ECE full name', normalizeDepartmentCode('Electronics and Communication Engineering') === 'ECE');
check('EEE full name', normalizeDepartmentCode('Electrical and Electronics Engineering') === 'EEE');
check('MECH full name', normalizeDepartmentCode('Mechanical Engineering') === 'MECH');
check('CIVIL full name', normalizeDepartmentCode('Civil Engineering') === 'CIVIL');
check('AIML full name', normalizeDepartmentCode(
  'Computer Science and Engineering (Artificial Intelligence and Machine Learning)') === 'AIML');
check('code passthrough', normalizeDepartmentCode('ECE') === 'ECE');
check('unknown stays unknown, never CSE', normalizeDepartmentCode('Aeronautical Engineering') === '');
check('blank stays unknown', normalizeDepartmentCode('') === '' && normalizeDepartmentCode(null) === '');

console.log(`departments tests: ${passed} passed, ${failed} failed`);
if (failed > 0) process.exit(1);
