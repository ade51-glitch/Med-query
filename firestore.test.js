import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require('@firebase/rules-unit-testing');

const PROJECT_ID = 'demo-no-project';
const DB_ID = 'ai-studio-android-clinicqu-4e7953b6-7d35-4761-8599-69551f07b8ab';
const ADMIN_EMAIL = 'ADEButt51@gmail.com';
const RULES = fs.readFileSync('firestore.rules', 'utf8');

function hoursFromNow(h) {
  return new Date(Date.now() + h * 3600 * 1000);
}
function daysFromNow(d) {
  return new Date(Date.now() + d * 24 * 3600 * 1000);
}
function pastTime() {
  return new Date(Date.now() - 5000);
}

function makeTrialDoc(uid, overrides = {}) {
  return {
    userId: uid,
    email: `${uid}@clinic.test`,
    clinicName: "Dr Ali's Clinic",
    licenseKey: 'TRIAL-1234',
    lastRedeemedCode: '',
    status: 'TRIAL',
    boundDeviceId: 'dev-android-001',
    maxDevices: 1,
    expiresAt: daysFromNow(14),
    notes: '',
    createdAt: pastTime(),
    updatedAt: pastTime(),
    lastVerifiedAt: pastTime(),
    ...overrides,
  };
}

let testEnv;

test.before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      host: '127.0.0.1',
      port: 8085,
      rules: RULES,
    },
  });
});

test.after(async () => {
  if (testEnv) await testEnv.cleanup();
});

test.beforeEach(async () => {
  await testEnv.clearFirestore();
});

test('unauthenticated users cannot read or write any collection', async () => {
  const unauth = testEnv.unauthenticatedContext().firestore(DB_ID);
  await assertFails(unauth.collection('licenses').doc('alice').get());
  await assertFails(unauth.collection('licenses').get());
  await assertFails(unauth.collection('users').doc('alice').get());
  await assertFails(unauth.collection('license_codes').doc('CQ-ABCD-1234').get());
  await assertFails(unauth.collection('licenses').doc('alice').set(makeTrialDoc('alice')));
});

test('owner can create own 14-day trial and read it back', async () => {
  const alice = testEnv.authenticatedContext('alice', { email: 'alice@test.com', email_verified: true }).firestore(DB_ID);
  await assertSucceeds(alice.collection('licenses').doc('alice').set(makeTrialDoc('alice')));
  await assertSucceeds(alice.collection('licenses').doc('alice').get());
  // Owner can list only when filtered by their own userId
  await assertSucceeds(alice.collection('licenses').where('userId', '==', 'alice').get());
  // Unfiltered list is denied for non-admin
  await assertFails(alice.collection('licenses').get());
});

test('owner cannot create tampered trial (long expiry, ACTIVE status, or other UID)', async () => {
  const alice = testEnv.authenticatedContext('alice', { email: 'alice@test.com', email_verified: true }).firestore(DB_ID);
  // 365-day trial denied
  await assertFails(
    alice.collection('licenses').doc('alice').set(makeTrialDoc('alice', { expiresAt: daysFromNow(365) }))
  );
  // Self-assigned ACTIVE status denied
  await assertFails(
    alice.collection('licenses').doc('alice').set(makeTrialDoc('alice', { status: 'ACTIVE' }))
  );
  // Creating license under someone else's doc ID denied
  await assertFails(
    alice.collection('licenses').doc('bob').set(makeTrialDoc('bob'))
  );
  // Spoofing maxDevices > 1 denied
  await assertFails(
    alice.collection('licenses').doc('alice').set(makeTrialDoc('alice', { maxDevices: 5 }))
  );
  // Future createdAt timestamp denied
  await assertFails(
    alice.collection('licenses').doc('alice').set(makeTrialDoc('alice', { createdAt: hoursFromNow(2) }))
  );
});

test('single-device lock prevents owner from changing boundDeviceId once set', async () => {
  const alice = testEnv.authenticatedContext('alice', { email: 'alice@test.com', email_verified: true }).firestore(DB_ID);
  // Create initially unbound
  await assertSucceeds(
    alice.collection('licenses').doc('alice').set(makeTrialDoc('alice', { boundDeviceId: '' }))
  );
  // First bind succeeds
  await assertSucceeds(
    alice.collection('licenses').doc('alice').update({
      boundDeviceId: 'device-AAA',
      updatedAt: pastTime(),
      lastVerifiedAt: pastTime(),
    })
  );
  // Re-binding to a second device fails!
  await assertFails(
    alice.collection('licenses').doc('alice').update({
      boundDeviceId: 'device-BBB',
      updatedAt: pastTime(),
      lastVerifiedAt: pastTime(),
    })
  );
  // Clearing boundDeviceId by owner fails!
  await assertFails(
    alice.collection('licenses').doc('alice').update({
      boundDeviceId: '',
      updatedAt: pastTime(),
      lastVerifiedAt: pastTime(),
    })
  );
  // Same device heartbeat + clinicName update succeeds
  await assertSucceeds(
    alice.collection('licenses').doc('alice').update({
      clinicName: 'City Care Clinic',
      updatedAt: pastTime(),
      lastVerifiedAt: pastTime(),
    })
  );
});

test('owner cannot self-extend expiresAt or unblock status', async () => {
  const alice = testEnv.authenticatedContext('alice', { email: 'alice@test.com', email_verified: true }).firestore(DB_ID);
  await assertSucceeds(alice.collection('licenses').doc('alice').set(makeTrialDoc('alice')));
  await assertFails(
    alice.collection('licenses').doc('alice').update({
      expiresAt: daysFromNow(30),
      updatedAt: pastTime(),
    })
  );
  await assertFails(
    alice.collection('licenses').doc('alice').update({
      status: 'ACTIVE',
      updatedAt: pastTime(),
    })
  );
});

test('cross-user read/write isolation is strictly enforced', async () => {
  const alice = testEnv.authenticatedContext('alice', { email: 'alice@test.com', email_verified: true }).firestore(DB_ID);
  await assertSucceeds(alice.collection('licenses').doc('alice').set(makeTrialDoc('alice')));
  await assertSucceeds(alice.collection('users').doc('alice').set({
    userId: 'alice',
    email: 'alice@test.com',
    displayName: 'Dr Alice',
    deviceId: 'dev-1',
    createdAt: pastTime(),
    updatedAt: pastTime(),
  }));

  const bob = testEnv.authenticatedContext('bob', { email: 'bob@test.com', email_verified: true }).firestore(DB_ID);
  await assertFails(bob.collection('licenses').doc('alice').get());
  await assertFails(bob.collection('licenses').doc('alice').update({ clinicName: 'Hacked' }));
  await assertFails(bob.collection('licenses').where('userId', '==', 'alice').get());
  await assertFails(bob.collection('users').doc('alice').get());
});

test('verified admin can list, extend, block, and reset device lock; spoofed unverified admin is denied', async () => {
  const alice = testEnv.authenticatedContext('alice', { email: 'alice@test.com', email_verified: true }).firestore(DB_ID);
  await assertSucceeds(alice.collection('licenses').doc('alice').set(makeTrialDoc('alice')));

  // Spoofed admin with email_verified: false is DENIED
  const fakeAdmin = testEnv.authenticatedContext('fakeAdmin', {
    email: ADMIN_EMAIL,
    email_verified: false,
  }).firestore(DB_ID);
  await assertFails(fakeAdmin.collection('licenses').get());
  await assertFails(fakeAdmin.collection('licenses').doc('alice').update({ status: 'ACTIVE', updatedAt: pastTime() }));

  // Real verified admin succeeds (case-insensitive email check)
  const admin = testEnv.authenticatedContext('realAdmin', {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore(DB_ID);
  await assertSucceeds(admin.collection('licenses').get());
  await assertSucceeds(
    admin.collection('licenses').doc('alice').update({
      status: 'ACTIVE',
      expiresAt: daysFromNow(365),
      boundDeviceId: '',
      notes: 'Paid via Easypaisa',
      updatedAt: pastTime(),
    })
  );
  await assertSucceeds(
    admin.collection('licenses').doc('alice').update({
      status: 'BLOCKED',
      updatedAt: pastTime(),
    })
  );
});

test('admin-generated license code can be atomically redeemed once by owner', async () => {
  const admin = testEnv.authenticatedContext('realAdmin', {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore(DB_ID);
  const alice = testEnv.authenticatedContext('alice', {
    email: 'alice@test.com',
    email_verified: true,
  }).firestore(DB_ID);

  // Alice creates trial
  await assertSucceeds(alice.collection('licenses').doc('alice').set(makeTrialDoc('alice')));

  // Non-admin cannot create or list codes
  await assertFails(alice.collection('license_codes').get());
  await assertFails(
    alice.collection('license_codes').doc('CQ-HACK-9999').set({
      clinicLabel: 'Evil',
      durationDays: 365,
      used: false,
      usedByUid: '',
      createdByUid: 'alice',
      createdAt: pastTime(),
    })
  );

  // Admin creates a 30-day renewal code
  await assertSucceeds(
    admin.collection('license_codes').doc('CQ-RENEW-30D1').set({
      clinicLabel: "Dr Ali's Clinic",
      durationDays: 30,
      used: false,
      usedByUid: '',
      createdByUid: 'realAdmin',
      createdAt: pastTime(),
    })
  );

  // Alice atomically redeems the code for 30 days
  const batch = alice.batch();
  batch.update(alice.collection('license_codes').doc('CQ-RENEW-30D1'), {
    used: true,
    usedByUid: 'alice',
    usedAt: pastTime(),
  });
  batch.update(alice.collection('licenses').doc('alice'), {
    status: 'ACTIVE',
    licenseKey: 'CQ-RENEW-30D1',
    lastRedeemedCode: 'CQ-RENEW-30D1',
    expiresAt: daysFromNow(44), // 14 remaining + 30 days
    updatedAt: pastTime(),
    lastVerifiedAt: pastTime(),
  });
  await assertSucceeds(batch.commit());

  // Re-using the same code fails!
  const replay = alice.batch();
  replay.update(alice.collection('license_codes').doc('CQ-RENEW-30D1'), {
    used: true,
    usedByUid: 'alice',
    usedAt: pastTime(),
  });
  replay.update(alice.collection('licenses').doc('alice'), {
    status: 'ACTIVE',
    licenseKey: 'CQ-RENEW-30D1',
    lastRedeemedCode: 'CQ-RENEW-30D1',
    expiresAt: daysFromNow(74),
    updatedAt: pastTime(),
    lastVerifiedAt: pastTime(),
  });
  await assertFails(replay.commit());
});

test('blocked owner cannot redeem a license code to self-unblock', async () => {
  const admin = testEnv.authenticatedContext('realAdmin', {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore(DB_ID);
  await assertSucceeds(admin.collection('licenses').doc('alice').set(
    makeTrialDoc('alice', { status: 'BLOCKED' })
  ));
  await assertSucceeds(admin.collection('license_codes').doc('CQ-SAVE-30D1').set({
    clinicLabel: "Dr Ali's Clinic",
    durationDays: 30,
    used: false,
    usedByUid: '',
    createdByUid: 'realAdmin',
    createdAt: pastTime(),
  }));

  const alice = testEnv.authenticatedContext('alice', {
    email: 'alice@test.com',
    email_verified: true,
  }).firestore(DB_ID);

  const batch = alice.batch();
  batch.update(alice.collection('license_codes').doc('CQ-SAVE-30D1'), {
    used: true,
    usedByUid: 'alice',
    usedAt: pastTime(),
  });
  batch.update(alice.collection('licenses').doc('alice'), {
    status: 'ACTIVE',
    licenseKey: 'CQ-SAVE-30D1',
    lastRedeemedCode: 'CQ-SAVE-30D1',
    expiresAt: daysFromNow(30),
    updatedAt: pastTime(),
    lastVerifiedAt: pastTime(),
  });
  await assertFails(batch.commit());
});

test('app_config/latest allows signed-in reads and admin-only HTTPS updates', async () => {
  const unauth = testEnv.unauthenticatedContext().firestore(DB_ID);
  const alice = testEnv.authenticatedContext('alice', { email: 'alice@test.com', email_verified: true }).firestore(DB_ID);
  const admin = testEnv.authenticatedContext('realAdmin', { email: ADMIN_EMAIL, email_verified: true }).firestore(DB_ID);

  const validUpdate = {
    latestVersionCode: 2,
    latestVersionName: '1.1',
    apkUrl: 'https://example.com/clinic-queue-v1.1.apk',
    releaseNotes: 'Bug fixes and faster TV audio sync.',
    forceUpdate: false,
    githubRepo: 'myuser/clinic-queue',
    updatedByUid: 'realAdmin',
    updatedAt: pastTime(),
  };

  // Non-admin cannot write
  await assertFails(alice.collection('app_config').doc('latest').set(validUpdate));
  // Admin cannot publish insecure http:// URL
  await assertFails(admin.collection('app_config').doc('latest').set({
    ...validUpdate,
    apkUrl: 'http://insecure.example.com/app.apk',
  }));
  // Admin cannot publish invalid githubRepo string
  await assertFails(admin.collection('app_config').doc('latest').set({
    ...validUpdate,
    githubRepo: 'not a valid repo!!',
  }));
  // Admin publishes valid HTTPS update with githubRepo
  await assertSucceeds(admin.collection('app_config').doc('latest').set(validUpdate));
  // Unauth cannot read
  await assertFails(unauth.collection('app_config').doc('latest').get());
  // Signed-in user can read single latest doc, cannot list
  await assertSucceeds(alice.collection('app_config').doc('latest').get());
  await assertFails(alice.collection('app_config').get());
  // Delete always denied
  await assertFails(admin.collection('app_config').doc('latest').delete());
});

test('clinic cloud sync settings, desks, and tokens enforce ownership and billing validation', async () => {
  const unauth = testEnv.unauthenticatedContext().firestore(DB_ID);
  const alice = testEnv.authenticatedContext('alice', { email: 'alice@test.com', email_verified: true }).firestore(DB_ID);
  const bob = testEnv.authenticatedContext('bob', { email: 'bob@test.com', email_verified: true }).firestore(DB_ID);

  const validSettings = {
    clinicName: 'City Care Clinic',
    activeDeskId: 1,
    nextTokenNumber: 1,
    defaultDoctorFee: 500,
    defaultLabFee: 300,
    defaultPharmacyFee: 0,
    voiceLanguage: 'URDU',
    voiceSpeed: 0.95,
    chimeEnabled: true,
    speakOnMobileController: false,
    updatedAt: pastTime(),
  };

  const validDesk = {
    deskId: 1,
    name: 'Doctor Room 1',
    urduName: 'ڈاکٹر روم 1',
    category: 'Doctor',
    defaultFee: 500,
    updatedAt: pastTime(),
  };

  const validToken = {
    tokenId: 1700000000001,
    tokenNumber: 1,
    patientName: 'Ahmed',
    patientAge: '32',
    patientGender: 'Male',
    patientPhone: '03001234567',
    category: 'Doctor',
    deskId: 1,
    deskName: 'Doctor Room 1',
    urduDeskName: 'ڈاکٹر روم 1',
    status: 'WAITING',
    feeAmount: 500,
    paymentStatus: 'PENDING',
    paymentMethod: 'NONE',
    issuedAtMillis: Date.now() - 1000,
    createdAt: pastTime(),
    updatedAt: pastTime(),
  };

  // Owner creates settings, desk, token
  await assertSucceeds(alice.doc('clinics/alice/meta/settings').set(validSettings));
  await assertSucceeds(alice.doc('clinics/alice/desks/1').set(validDesk));
  await assertSucceeds(alice.doc('clinics/alice/tokens/1700000000001').set(validToken));

  // Owner marks token PAID via EASYPAISA
  await assertSucceeds(alice.doc('clinics/alice/tokens/1700000000001').update({
    paymentStatus: 'PAID',
    paymentMethod: 'EASYPAISA',
    feeAmount: 500,
    updatedAt: pastTime(),
  }));

  // Owner can list own desks and tokens
  await assertSucceeds(alice.collection('clinics/alice/desks').get());
  await assertSucceeds(alice.collection('clinics/alice/tokens').get());

  // Cross-user and unauth strictly denied
  await assertFails(unauth.doc('clinics/alice/meta/settings').get());
  await assertFails(unauth.collection('clinics/alice/tokens').get());
  await assertFails(bob.doc('clinics/alice/meta/settings').get());
  await assertFails(bob.doc('clinics/alice/meta/settings').set(validSettings));
  await assertFails(bob.collection('clinics/alice/tokens').get());
  await assertFails(bob.doc('clinics/alice/tokens/1700000000001').update({ paymentStatus: 'PAID', updatedAt: pastTime() }));
  await assertFails(bob.doc('clinics/alice/desks/1').delete());

  // Invalid billing values denied
  await assertFails(alice.doc('clinics/alice/tokens/1700000000002').set({
    ...validToken,
    tokenId: 1700000000002,
    feeAmount: -100,
  }));
  await assertFails(alice.doc('clinics/alice/tokens/1700000000003').set({
    ...validToken,
    tokenId: 1700000000003,
    paymentMethod: 'BITCOIN',
  }));
  await assertFails(alice.doc('clinics/alice/tokens/1700000000004').set({
    ...validToken,
    tokenId: 1700000000004,
    paymentStatus: 'UNPAID',
  }));
  await assertFails(alice.doc('clinics/alice/tokens/1700000000005').set({
    ...validToken,
    tokenId: 1700000000005,
    createdAt: hoursFromNow(1),
  }));
  await assertFails(alice.doc('clinics/alice/tokens/1700000000006').set({
    ...validToken,
    tokenId: 1700000000006,
    patientGender: 'Unknown',
  }));
  await assertFails(alice.doc('clinics/alice/tokens/1700000000007').set({
    ...validToken,
    tokenId: 1700000000007,
    patientPhone: '0'.repeat(25),
  }));
  await assertFails(alice.doc('clinics/alice/tokens/1700000000008').set({
    ...validToken,
    tokenId: 1700000000008,
    patientAge: '9'.repeat(21),
  }));
  // Invalid voiceSpeed denied
  await assertFails(alice.doc('clinics/alice/meta/settings').update({
    voiceSpeed: 3.0,
    updatedAt: pastTime(),
  }));
  // Delete settings denied, delete token allowed for counter reset
  await assertFails(alice.doc('clinics/alice/meta/settings').delete());
  await assertSucceeds(alice.doc('clinics/alice/tokens/1700000000001').delete());
});

test('accounting rules validate discounts, partial payments, refunds, commissions, expenses, and closings', async () => {
  const unauth = testEnv.unauthenticatedContext().firestore(DB_ID);
  const alice = testEnv.authenticatedContext('alice', { email: 'alice@test.com', email_verified: true }).firestore(DB_ID);
  const bob = testEnv.authenticatedContext('bob', { email: 'bob@test.com', email_verified: true }).firestore(DB_ID);

  // Desk with commissionPercent valid (0..100), >100 denied
  await assertSucceeds(alice.doc('clinics/alice/desks/1').set({
    deskId: 1,
    name: 'Dr Ali',
    urduName: 'ڈاکٹر علی',
    category: 'Doctor',
    defaultFee: 1000,
    commissionPercent: 60,
    updatedAt: pastTime(),
  }));
  await assertFails(alice.doc('clinics/alice/desks/2').set({
    deskId: 2,
    name: 'Invalid Share',
    urduName: '',
    category: 'Doctor',
    commissionPercent: 120,
    updatedAt: pastTime(),
  }));

  // Partial payment with discount + reason
  await assertSucceeds(alice.doc('clinics/alice/tokens/1700000000101').set({
    tokenId: 1700000000101,
    tokenNumber: 1,
    patientName: 'Sana',
    category: 'Doctor',
    deskId: 1,
    deskName: 'Dr Ali',
    urduDeskName: 'ڈاکٹر علی',
    status: 'WAITING',
    originalFee: 1000,
    discountAmount: 200,
    discountReason: 'Follow-up patient',
    feeAmount: 800,
    paidAmount: 500,
    refundAmount: 0,
    refundReason: '',
    paymentStatus: 'PARTIAL',
    paymentMethod: 'CASH',
    issuedAtMillis: Date.now() - 1000,
    createdAt: pastTime(),
    updatedAt: pastTime(),
  }));

  // Refund transition allowed
  await assertSucceeds(alice.doc('clinics/alice/tokens/1700000000101').update({
    paymentStatus: 'REFUNDED',
    paidAmount: 0,
    refundAmount: 500,
    refundReason: 'Doctor unavailable',
    refundedAtMillis: Date.now() - 500,
    updatedAt: pastTime(),
  }));

  // Expense valid & cross-user denied
  const validExpense = {
    expenseId: 1700000000201,
    title: 'Clinic Rent',
    category: 'RENT',
    amount: 25000,
    paymentMethod: 'CASH',
    notes: 'December rent',
    spentAtMillis: Date.now() - 1000,
    createdAt: pastTime(),
    updatedAt: pastTime(),
  };
  await assertSucceeds(alice.doc('clinics/alice/expenses/1700000000201').set(validExpense));
  await assertFails(bob.doc('clinics/alice/expenses/1700000000201').get());
  await assertFails(unauth.collection('clinics/alice/expenses').get());
  await assertFails(alice.doc('clinics/alice/expenses/1700000000202').set({
    ...validExpense,
    expenseId: 1700000000202,
    amount: 0,
  }));

  // Daily closing valid date key, invalid key denied, cross-user denied
  const closing = {
    closingId: '2026-12-19',
    dateKey: '2026-12-19',
    openingCash: 5000,
    grossCollected: 12000,
    cashCollected: 8000,
    easypaisaCollected: 3000,
    jazzcashCollected: 1000,
    cardCollected: 0,
    totalDiscounts: 500,
    totalRefunds: 500,
    totalExpenses: 2500,
    cashExpenses: 2500,
    pendingDues: 800,
    expectedDrawerCash: 10000,
    actualDrawerCash: 9900,
    variance: -100,
    tokenCount: 15,
    notes: '100 short for tea/change',
    closedAtMillis: Date.now() - 1000,
    createdAt: pastTime(),
    updatedAt: pastTime(),
  };
  await assertSucceeds(alice.doc('clinics/alice/closings/2026-12-19').set(closing));
  await assertFails(alice.doc('clinics/alice/closings/not-a-date').set({ ...closing, closingId: 'not-a-date', dateKey: 'not-a-date' }));
  await assertFails(bob.doc('clinics/alice/closings/2026-12-19').get());
  await assertFails(unauth.doc('clinics/alice/closings/2026-12-19').get());
});

test('clinics prescriptions enforce owner isolation, shape limits, and immutable createdAt', async () => {
  const alice = testEnv.authenticatedContext('alice', { email: 'alice@test.com', email_verified: true }).firestore(DB_ID);
  const bob = testEnv.authenticatedContext('bob', { email: 'bob@test.com', email_verified: true }).firestore(DB_ID);
  const unauth = testEnv.unauthenticatedContext().firestore(DB_ID);

  const validRx = {
    rxId: 1700000000301,
    tokenId: 1700000000101,
    tokenNumber: 12,
    deskId: 1,
    doctorName: 'Dr Ali Khan',
    patientName: 'Muhammad Usman',
    patientAgeGender: '34 / Male',
    vitals: 'BP 120/80 · Temp 99°F',
    diagnosis: 'Acute upper respiratory tract infection',
    medicines: [
      {
        name: 'Tab Panadol',
        dosage: '500mg',
        frequency: '1-1-1',
        duration: '5 Days',
        instruction: 'After meal / کھانے کے بعد',
      },
    ],
    advisoryNotes: 'Take warm fluids and plenty of rest.',
    labTests: 'CBC if fever persists',
    followUpDate: 'After 5 days',
    issuedAtMillis: Date.now() - 1000,
    createdAt: pastTime(),
    updatedAt: pastTime(),
  };

  await assertSucceeds(alice.doc('clinics/alice/prescriptions/1700000000301').set(validRx));
  await assertSucceeds(alice.collection('clinics/alice/prescriptions').get());

  // Cross-user and unauthenticated access denied
  await assertFails(bob.doc('clinics/alice/prescriptions/1700000000301').get());
  await assertFails(bob.collection('clinics/alice/prescriptions').get());
  await assertFails(unauth.collection('clinics/alice/prescriptions').get());
  await assertFails(bob.doc('clinics/alice/prescriptions/1700000000302').set({ ...validRx, rxId: 1700000000302 }));

  // Update allowed when preserving rxId and createdAt
  await assertSucceeds(alice.doc('clinics/alice/prescriptions/1700000000301').update({
    diagnosis: 'Viral pharyngitis',
    updatedAt: pastTime(),
  }));

  // Mutating createdAt or rxId denied
  await assertFails(alice.doc('clinics/alice/prescriptions/1700000000301').update({
    rxId: 999,
    updatedAt: pastTime(),
  }));
  await assertFails(alice.doc('clinics/alice/prescriptions/1700000000301').update({
    createdAt: pastTime(),
    updatedAt: pastTime(),
  }));

  // Empty patient name or >25 medicines denied
  await assertFails(alice.doc('clinics/alice/prescriptions/1700000000303').set({
    ...validRx,
    rxId: 1700000000303,
    patientName: '',
  }));
  await assertFails(alice.doc('clinics/alice/prescriptions/1700000000304').set({
    ...validRx,
    rxId: 1700000000304,
    medicines: Array.from({ length: 26 }, (_, i) => ({ name: `Med ${i}`, dosage: '1', frequency: 'OD', duration: '3d', instruction: '' })),
  }));
  // Owner can delete own prescription
  await assertSucceeds(alice.doc('clinics/alice/prescriptions/1700000000301').delete());
});




