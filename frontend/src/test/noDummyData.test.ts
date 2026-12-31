import { readFileSync } from 'fs';

function assert(cond: boolean, msg: string) {
  if (!cond) throw new Error(msg);
}

const calc = readFileSync(new URL('../components/CalculatorWidget.tsx', import.meta.url), 'utf8');
const dash = readFileSync(new URL('../components/dashboard/AcademicDashboard.tsx', import.meta.url), 'utf8');
const app = readFileSync(new URL('../App.tsx', import.meta.url), 'utf8');

for (const dummy of ['HS3152', 'MA3151', 'Professional English - I', 'Reset Standard Sem 1', 'Elective Course']) {
  assert(!calc.includes(dummy), `Calculator must not ship dummy data: ${dummy}`);
}
assert(calc.includes('initialDraft?.subjects ?? []'), 'Calculator starts with no subjects (only the student own unsaved draft is restored)');
assert(calc.includes('No subjects added yet'), 'Calculator shows honest empty state');
assert(dash.includes('No semester records yet'), 'Dashboard shows honest empty state');
assert(dash.includes('Nothing is pre-filled'), 'Dashboard states nothing is pre-filled');
assert(app.includes('Your real CGPA out'), 'Refreshed hero is present');

console.log('noDummyData: all assertions passed');
