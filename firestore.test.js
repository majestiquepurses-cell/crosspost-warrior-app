import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds
} from '@firebase/rules-unit-testing';

const DB_ID = 'ai-studio-android-crosspos-8eb4a519-c3ea-4fd3-8c4e-1077f9ff1b59';
const rules = fs.readFileSync('firestore.rules', 'utf8');

async function createEnv() {
  return initializeTestEnvironment({
    projectId: 'gen-lang-client-0170959296',
    firestore: {
      databaseId: DB_ID,
      rules,
      host: '127.0.0.1',
      port: 8085
    }
  });
}

test('denies unauthenticated access to user workspace', async () => {
  const env = await createEnv();
  try {
    const anonDb = env.unauthenticatedContext().firestore();
    await assertFails(anonDb.doc('users/userA/videos/vid1').get());
    await assertFails(anonDb.collection('users/userA/videos').get());
  } finally {
    await env.cleanup();
  }
});

test('enforces cross-user isolation on videos and batches', async () => {
  const env = await createEnv();
  try {
    const userADb = env.authenticatedContext('userA').firestore();
    const userBDb = env.authenticatedContext('userB').firestore();
    const past = new Date(Date.now() - 1000);

    await assertSucceeds(userADb.doc('users/userA/videos/vid1').set({
      userId: 'userA',
      title: 'Studio Demo',
      filename: 'demo.mp4',
      localUri: 'content://media/video/1',
      durationMs: 12000,
      width: 1080,
      height: 1920,
      aspectRatio: 'PORTRAIT',
      mimeType: 'video/mp4',
      fileSizeBytes: 4096000,
      sha256Hash: 'abc123def456',
      category: 'Tech',
      tags: ['demo', 'shorts'],
      rightsConfirmed: true,
      processingStatus: 'READY',
      publishingStatus: 'UNPUBLISHED',
      createdAt: past,
      updatedAt: past
    }));

    // Cross-user read & write must fail
    await assertFails(userBDb.doc('users/userA/videos/vid1').get());
    await assertFails(userBDb.collection('users/userA/videos').get());
    await assertFails(userBDb.doc('users/userA/videos/vid1').update({
      title: 'Hijacked',
      updatedAt: past
    }));
  } finally {
    await env.cleanup();
  }
});

test('rejects shadow ghost fields and invalid idempotency changes', async () => {
  const env = await createEnv();
  try {
    const userADb = env.authenticatedContext('userA').firestore();
    const past = new Date(Date.now() - 1000);

    await assertFails(userADb.doc('users/userA/batches/b1').set({
      userId: 'userA',
      name: 'Launch Batch',
      videoIds: ['vid1'],
      platforms: ['YOUTUBE'],
      state: 'READY_FOR_REVIEW',
      approved: false,
      totalJobs: 1,
      completedJobs: 0,
      failedJobs: 0,
      isAdmin: true,
      createdAt: past,
      updatedAt: past
    }));

    await assertSucceeds(userADb.doc('users/userA/publishingJobs/job1').set({
      userId: 'userA',
      batchId: 'b1',
      videoId: 'vid1',
      videoTitle: 'Studio Demo',
      platform: 'YOUTUBE',
      idempotencyKey: 'key_12345678',
      state: 'APPROVED',
      bytesUploaded: 0,
      totalBytes: 1000,
      retryCount: 0,
      privacyStatus: 'unlisted',
      timezone: 'UTC',
      createdAt: past,
      updatedAt: past
    }));

    // Mutating idempotencyKey must fail
    await assertFails(userADb.doc('users/userA/publishingJobs/job1').update({
      idempotencyKey: 'different_key',
      updatedAt: past
    }));
  } finally {
    await env.cleanup();
  }
});

test('allows activity logs create and forbids update', async () => {
  const env = await createEnv();
  try {
    const userADb = env.authenticatedContext('userA').firestore();
    const past = new Date(Date.now() - 1000);
    await assertSucceeds(userADb.doc('users/userA/activityLogs/log1').set({
      userId: 'userA',
      action: 'VIDEO_IMPORTED',
      category: 'LIBRARY',
      detail: 'Imported demo.mp4',
      severity: 'INFO',
      createdAt: past
    }));
    await assertFails(userADb.doc('users/userA/activityLogs/log1').update({
      detail: 'Tampered'
    }));
  } finally {
    await env.cleanup();
  }
});
