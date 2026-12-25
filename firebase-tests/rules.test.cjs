const { readFileSync } = require('node:fs');
const { before, after, beforeEach, test } = require('node:test');
const { initializeTestEnvironment, assertFails, assertSucceeds } = require('@firebase/rules-unit-testing');
const { doc, getDoc, setDoc, deleteDoc, serverTimestamp } = require('firebase/firestore');
let env;
const path = 'users/alice/loaner/workspace';
const payload = (revision = 1) => ({ payload: '{"formatVersion":1,"lenders":[],"loans":[]}', revision, updatedAt: serverTimestamp() });
before(async () => { env = await initializeTestEnvironment({ projectId: 'demo-loaner', firestore: { rules: readFileSync('firestore.rules', 'utf8') } }); });
beforeEach(async () => env.clearFirestore());
after(async () => env.cleanup());
test('owner can create and read their own workspace', async () => {
  const db = env.authenticatedContext('alice').firestore();
  await assertSucceeds(setDoc(doc(db, path), payload()));
  await assertSucceeds(getDoc(doc(db, path)));
});
test('signed-out and other-account access is denied', async () => {
  for (const db of [env.unauthenticatedContext().firestore(), env.authenticatedContext('bob').firestore()]) {
    await assertFails(getDoc(doc(db, path)));
    await assertFails(setDoc(doc(db, path), payload()));
  }
});
test('revision must start at one and advance exactly once', async () => {
  const db = env.authenticatedContext('alice').firestore();
  await assertFails(setDoc(doc(db, path), payload(4)));
  await assertSucceeds(setDoc(doc(db, path), payload()));
  await assertFails(setDoc(doc(db, path), payload(1)));
  await assertFails(setDoc(doc(db, path), payload(3)));
  await assertSucceeds(setDoc(doc(db, path), payload(2)));
});
test('extra fields, client timestamps, oversized data and deletion are denied', async () => {
  const db = env.authenticatedContext('alice').firestore();
  await assertFails(setDoc(doc(db, path), { ...payload(), pin: '1234' }));
  await assertFails(setDoc(doc(db, path), { ...payload(), updatedAt: 'yesterday' }));
  await assertFails(setDoc(doc(db, path), { ...payload(), payload: 'x'.repeat(800001) }));
  await assertSucceeds(setDoc(doc(db, path), payload()));
  await assertFails(deleteDoc(doc(db, path)));
  await assertFails(setDoc(doc(db, 'users/alice/other/private'), payload()));
});
