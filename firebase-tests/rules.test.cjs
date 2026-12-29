const { readFileSync } = require('node:fs');
const { before, after, beforeEach, test } = require('node:test');
const { initializeTestEnvironment, assertFails, assertSucceeds } = require('@firebase/rules-unit-testing');
const { doc, getDoc, setDoc, deleteDoc, serverTimestamp } = require('firebase/firestore');
let env;
let lockedEnv;
const productionRules = readFileSync('firestore.rules', 'utf8');
// Only emulator fixtures receive test approvals; production remains deny-by-default.
const testRules = productionRules.replace(/request\.auth\.uid in \[[\s\S]*?\]/, "request.auth.uid in ['alice', 'bob']");
const emptyRules = productionRules.replace(/request\.auth\.uid in \[[\s\S]*?\]/, 'request.auth.uid in []');
const path = 'users/alice/loaner/workspace';
const personalPath = 'users/alice/loaner/personalWorkspace';
const payload = (revision = 1) => ({ payload: '{"formatVersion":1,"lenders":[],"loans":[]}', revision, updatedAt: serverTimestamp() });
before(async () => {
  env = await initializeTestEnvironment({ projectId: 'demo-loaner', firestore: { rules: testRules } });
  lockedEnv = await initializeTestEnvironment({ projectId: 'demo-loaner-locked', firestore: { rules: emptyRules } });
});
beforeEach(async () => env.clearFirestore());
after(async () => { await env.cleanup(); await lockedEnv.cleanup(); });
test('empty allowlist denies all users', async () => {
  const db = lockedEnv.authenticatedContext('alice').firestore();
  await assertFails(getDoc(doc(db, path)));
  await assertFails(setDoc(doc(db, path), payload()));
});
test('unapproved user cannot read, create, update or delete their own workspace', async () => {
  const ownPath = 'users/mallory/loaner/workspace';
  const db = env.authenticatedContext('mallory').firestore();
  await assertFails(getDoc(doc(db, ownPath)));
  await assertFails(setDoc(doc(db, ownPath), payload()));
  await assertFails(setDoc(doc(db, 'users/mallory/loaner/personalWorkspace'), payload()));
  await env.withSecurityRulesDisabled(async context => { await setDoc(doc(context.firestore(), ownPath), payload()); });
  await assertFails(getDoc(doc(db, ownPath)));
  await assertFails(setDoc(doc(db, ownPath), payload(2)));
  await assertFails(deleteDoc(doc(db, ownPath)));
});
test('owner can create and read their own workspace', async () => {
  const db = env.authenticatedContext('alice').firestore();
  await assertSucceeds(setDoc(doc(db, path), payload()));
  await assertSucceeds(getDoc(doc(db, path)));
  await assertSucceeds(setDoc(doc(db, personalPath), { ...payload(), payload: '{"vaultVersion":1,"ciphertext":"encrypted"}' }));
  await assertSucceeds(getDoc(doc(db, personalPath)));
});
test('signed-out and other-account access is denied', async () => {
  for (const db of [env.unauthenticatedContext().firestore(), env.authenticatedContext('bob').firestore()]) {
    await assertFails(getDoc(doc(db, path)));
    await assertFails(setDoc(doc(db, path), payload()));
    await assertFails(getDoc(doc(db, personalPath)));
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
  await assertFails(setDoc(doc(db, 'users/alice/loaner/unknownWorkspace'), payload()));
});
