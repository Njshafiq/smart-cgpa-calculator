/**
 * Automated Test Suite: Multiple Document Extraction & Review Synchronization
 * Verifies document-specific state isolation, bidirectional navigation,
 * asynchronous completion ordering, and independent confirmation.
 */

console.log('--- Running Multi-Document Extraction & Review Synchronization Tests ---');

let passedTests = 0;

function assert(condition: boolean, message: string) {
  if (!condition) {
    console.error(`FAILED: ${message}`);
    throw new Error(`Assertion failed: ${message}`);
  }
  passedTests++;
}

// Simulated types matching DocumentExtractionState and Batch review
interface Subject {
  subjectCode: string;
  subjectName: string;
  credits: number;
  grade: string;
  creditSource?: string;
  evidence?: any;
}

interface DocumentExtraction {
  id: string;
  uploadId?: string;
  fileName: string;
  fileUrl: string;
  fileType: string;
  semesterNumber: number;
  regulationYear: string;
  universityName: string;
  subjects: Subject[];
  isSaved?: boolean;
}

// Simulated Multi-Document Review Manager replicating App.tsx + ReviewCorrection behavior
class MultiDocumentReviewManager {
  batchQueue: DocumentExtraction[] = [];
  currentIndex: number = 0;
  dashboardVisited: boolean = false;

  loadBatch(documents: DocumentExtraction[]) {
    this.batchQueue = documents.map((doc, idx) => ({
      ...doc,
      id: doc.id || `doc-${idx}`,
      isSaved: false,
      subjects: doc.subjects.map((s) => ({ ...s })),
    }));
    this.currentIndex = 0;
  }

  getCurrentDocument(): DocumentExtraction | null {
    if (this.batchQueue.length === 0) return null;
    return this.batchQueue[this.currentIndex];
  }

  navigateToDocument(targetIndex: number) {
    if (targetIndex >= 0 && targetIndex < this.batchQueue.length) {
      this.currentIndex = targetIndex;
    }
  }

  updateCurrentDocument(updates: Partial<DocumentExtraction>) {
    if (this.batchQueue.length === 0) return;
    const current = this.batchQueue[this.currentIndex];
    this.batchQueue[this.currentIndex] = {
      ...current,
      ...updates,
      subjects: updates.subjects ? updates.subjects.map((s) => ({ ...s })) : current.subjects,
    };
  }

  editSubjectGrade(subjectCode: string, newGrade: string) {
    const current = this.getCurrentDocument();
    if (!current) return;
    const updatedSubjects = current.subjects.map((s) =>
      s.subjectCode === subjectCode ? { ...s, grade: newGrade } : s
    );
    this.updateCurrentDocument({ subjects: updatedSubjects });
  }

  confirmCurrentDocument(): { savedDoc: DocumentExtraction; remainingCount: number } {
    if (this.batchQueue.length === 0) throw new Error('No active documents to confirm');
    
    // Mark current as saved
    this.batchQueue[this.currentIndex] = {
      ...this.batchQueue[this.currentIndex],
      isSaved: true,
    };

    const savedDoc = this.batchQueue[this.currentIndex];
    const unsavedIndices = this.batchQueue
      .map((doc, idx) => (!doc.isSaved ? idx : -1))
      .filter((idx) => idx !== -1);

    if (unsavedIndices.length === 0) {
      this.dashboardVisited = true;
      return { savedDoc, remainingCount: 0 };
    }

    // Move to next unsaved document
    const nextUnsaved =
      unsavedIndices.find((idx) => idx > this.currentIndex) ?? unsavedIndices[0];
    this.currentIndex = nextUnsaved;
    return { savedDoc, remainingCount: unsavedIndices.length };
  }
}

// =========================================================================
// TEST 1 & 2: Upload two different marksheets with independent subjects
// =========================================================================
console.log('Test 1 & 2: Uploading two distinct marksheets...');
const doc1: DocumentExtraction = {
  id: 'doc-upload-sem1-001',
  uploadId: 'uuid-sem1',
  fileName: 'sem1_marksheet.pdf',
  fileUrl: 'blob:http://localhost/blob-sem1',
  fileType: 'application/pdf',
  semesterNumber: 1,
  regulationYear: '2021',
  universityName: 'Anna University',
  subjects: [
    { subjectCode: 'HS3152', subjectName: 'Professional English I', credits: 3, grade: 'A+' },
    { subjectCode: 'MA3151', subjectName: 'Matrices and Calculus', credits: 4, grade: 'O' },
    { subjectCode: 'PH3151', subjectName: 'Engineering Physics', credits: 3, grade: 'A' },
  ],
};

const doc2: DocumentExtraction = {
  id: 'doc-upload-sem2-002',
  uploadId: 'uuid-sem2',
  fileName: 'sem2_marksheet.png',
  fileUrl: 'blob:http://localhost/blob-sem2',
  fileType: 'image/png',
  semesterNumber: 2,
  regulationYear: '2021',
  universityName: 'Anna University',
  subjects: [
    { subjectCode: 'HS3252', subjectName: 'Professional English II', credits: 2, grade: 'A' },
    { subjectCode: 'MA3251', subjectName: 'Statistics and Numerical Methods', credits: 4, grade: 'B+' },
    { subjectCode: 'CS3251', subjectName: 'Programming in C', credits: 3, grade: 'O' },
    { subjectCode: 'GE3251', subjectName: 'Engineering Graphics', credits: 4, grade: 'A+' },
  ],
};

const manager = new MultiDocumentReviewManager();
manager.loadBatch([doc1, doc2]);

assert(manager.batchQueue.length === 2, 'Batch must contain 2 uploaded documents');
assert(manager.currentIndex === 0, 'Initial active document must be index 0');

const active1 = manager.getCurrentDocument()!;
assert(active1.id === 'doc-upload-sem1-001', 'Active document must have Doc 1 ID');
assert(active1.semesterNumber === 1, 'Active document must be Semester 1');
assert(active1.subjects.length === 3, 'Semester 1 must have 3 subjects');
assert(active1.fileUrl === 'blob:http://localhost/blob-sem1', 'Original preview must be Doc 1 blob URL');
assert(active1.subjects[0].subjectCode === 'HS3152', 'Doc 1 Subject 0 must be HS3152');

// =========================================================================
// TEST 3 & 4: Navigate Doc 1 -> Doc 2 and confirm subject list changes
// =========================================================================
console.log('Test 3 & 4: Navigating from Document 1 to Document 2...');
manager.navigateToDocument(1);

assert(manager.currentIndex === 1, 'Current index must be 1');
const active2 = manager.getCurrentDocument()!;
assert(active2.id === 'doc-upload-sem2-002', 'Active document must have Doc 2 ID');
assert(active2.semesterNumber === 2, 'Active document must be Semester 2');
assert(active2.subjects.length === 4, 'Semester 2 must have 4 subjects (different from Doc 1)');
assert(active2.fileUrl === 'blob:http://localhost/blob-sem2', 'Original preview must change to Doc 2 blob URL');
assert(active2.subjects[0].subjectCode === 'HS3252', 'Doc 2 Subject 0 must be HS3252, not HS3152');
assert(active2.subjects[2].subjectCode === 'CS3251', 'Doc 2 Subject 2 must be CS3251');

// =========================================================================
// TEST 5 & 6: Navigate back Doc 2 -> Doc 1 and verify original data restored
// =========================================================================
console.log('Test 5 & 6: Navigating back from Document 2 to Document 1...');
manager.navigateToDocument(0);

assert(manager.currentIndex === 0, 'Current index must be 0 after navigating back');
const restored1 = manager.getCurrentDocument()!;
assert(restored1.id === 'doc-upload-sem1-001', 'Restored document must be Doc 1');
assert(restored1.semesterNumber === 1, 'Restored document must be Semester 1');
assert(restored1.subjects.length === 3, 'Restored document must retain exactly 3 subjects');
assert(restored1.subjects[0].subjectCode === 'HS3152', 'Subject 0 must be HS3152');
assert(restored1.subjects[1].subjectCode === 'MA3151', 'Subject 1 must be MA3151');
assert(restored1.fileUrl === 'blob:http://localhost/blob-sem1', 'Preview must restore Doc 1 URL');

// =========================================================================
// TEST 7: Edit a grade in Document 2 and verify Document 1 remains unchanged
// =========================================================================
console.log('Test 7: Editing grade in Document 2 and verifying Document 1 isolation...');
// Navigate to Document 2
manager.navigateToDocument(1);
assert(manager.getCurrentDocument()!.subjects[1].grade === 'B+', 'Original MA3251 grade must be B+');

// User corrects grade from B+ to O in Document 2
manager.editSubjectGrade('MA3251', 'O');
assert(manager.getCurrentDocument()!.subjects[1].grade === 'O', 'MA3251 grade in Document 2 must now be O');

// Navigate back to Document 1
manager.navigateToDocument(0);
const doc1AfterDoc2Edit = manager.getCurrentDocument()!;
assert(doc1AfterDoc2Edit.subjects[0].grade === 'A+', 'Doc 1 HS3152 grade must still be A+');
assert(doc1AfterDoc2Edit.subjects[1].grade === 'O', 'Doc 1 MA3151 grade must still be O');
assert(!doc1AfterDoc2Edit.subjects.some((s) => s.subjectCode === 'MA3251'), 'Doc 1 must NOT contain MA3251');

// Navigate back to Document 2 and verify edit is preserved!
manager.navigateToDocument(1);
const doc2AfterReturn = manager.getCurrentDocument()!;
assert(doc2AfterReturn.subjects[1].subjectCode === 'MA3251', 'Doc 2 Subject 1 must be MA3251');
assert(doc2AfterReturn.subjects[1].grade === 'O', 'Doc 2 MA3251 grade must preserve user edit O');

// =========================================================================
// TEST 8: Asynchronous responses arriving in reverse order
// =========================================================================
console.log('Test 8: Testing asynchronous extraction responses in reverse order...');
interface QueueItem {
  id: string;
  status: 'pending' | 'uploading' | 'completed' | 'error';
  data?: any;
}

let queue: QueueItem[] = [
  { id: 'item-first-1', status: 'pending' },
  { id: 'item-second-2', status: 'pending' },
];

// Response for item 2 arrives FIRST
const response2 = { uploadId: 'id-2', semesterNumber: 4, subjects: [{ subjectCode: 'CS3401', grade: 'A' }] };
queue = queue.map((item) =>
  item.id === 'item-second-2' ? { ...item, status: 'completed' as const, data: response2 } : item
);

assert(queue[0].status === 'pending', 'Item 1 must remain pending when Item 2 finishes first');
assert(queue[1].status === 'completed', 'Item 2 must be marked completed');
assert(queue[1].data.semesterNumber === 4, 'Item 2 must hold Semester 4 data');

// Response for item 1 arrives SECOND
const response1 = { uploadId: 'id-1', semesterNumber: 3, subjects: [{ subjectCode: 'CS3301', grade: 'O' }] };
queue = queue.map((item) =>
  item.id === 'item-first-1' ? { ...item, status: 'completed' as const, data: response1 } : item
);

assert(queue[0].status === 'completed', 'Item 1 must now be marked completed');
assert(queue[0].data.semesterNumber === 3, 'Item 1 must hold Semester 3 data');
assert(queue[1].data.semesterNumber === 4, 'Item 2 data must not have been overwritten by Item 1');

// =========================================================================
// TEST 9: One successful extraction and one failed extraction
// =========================================================================
console.log('Test 9: Testing one successful extraction and one failed extraction...');
let mixedQueue: QueueItem[] = [
  { id: 'valid-file-1', status: 'pending' },
  { id: 'corrupt-file-2', status: 'pending' },
];

// File 1 succeeds
mixedQueue = mixedQueue.map((item) =>
  item.id === 'valid-file-1' ? { ...item, status: 'completed' as const, data: { id: item.id, subjects: ['CS101'] } } : item
);

// File 2 fails with error
mixedQueue = mixedQueue.map((item) =>
  item.id === 'corrupt-file-2' ? { ...item, status: 'error' as const, data: undefined } : item
);

const successfulBatch = mixedQueue.filter((item) => item.status === 'completed' && item.data);
assert(successfulBatch.length === 1, 'Only 1 item should proceed to review');
assert(successfulBatch[0].id === 'valid-file-1', 'Successful item must be valid-file-1');
assert(mixedQueue[1].status === 'error', 'Corrupt file must have status error and not crash batch');

// =========================================================================
// TEST 10: Confirm both documents independently
// =========================================================================
console.log('Test 10: Confirming both documents independently...');
// Start with fresh manager
const independentManager = new MultiDocumentReviewManager();
independentManager.loadBatch([doc1, doc2]);

assert(!independentManager.batchQueue[0].isSaved, 'Doc 1 must initially be unsaved');
assert(!independentManager.batchQueue[1].isSaved, 'Doc 2 must initially be unsaved');
assert(!independentManager.dashboardVisited, 'Dashboard must not be visited initially');

// Confirm Document 1
const result1 = independentManager.confirmCurrentDocument();
assert(result1.savedDoc.id === 'doc-upload-sem1-001', 'First confirmation must be Doc 1');
assert(independentManager.batchQueue[0].isSaved === true, 'Doc 1 must be marked saved');
assert(independentManager.batchQueue[1].isSaved === false, 'Doc 2 must still be unsaved');
assert(result1.remainingCount === 1, '1 document must remain unsaved');
assert(independentManager.currentIndex === 1, 'Manager must automatically advance to Doc 2');

// Confirm Document 2
const result2 = independentManager.confirmCurrentDocument();
assert(result2.savedDoc.id === 'doc-upload-sem2-002', 'Second confirmation must be Doc 2');
assert(independentManager.batchQueue[0].isSaved === true, 'Doc 1 must remain saved');
assert(independentManager.batchQueue[1].isSaved === true, 'Doc 2 must now be marked saved');
assert(result2.remainingCount === 0, '0 documents should remain unsaved');
assert(independentManager.dashboardVisited === true, 'Dashboard must be visited after all documents are confirmed');

console.log(`\nALL ${passedTests} Multi-Document Review Tests PASSED successfully!`);

