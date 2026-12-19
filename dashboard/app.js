import { initializeApp } from 'https://www.gstatic.com/firebasejs/11.4.0/firebase-app.js';
import {
  getAuth,
  GoogleAuthProvider,
  onAuthStateChanged,
  signInWithPopup,
  signOut,
} from 'https://www.gstatic.com/firebasejs/11.4.0/firebase-auth.js';
import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  getDocsFromServer,
  getFirestore,
  onSnapshot,
  runTransaction,
  serverTimestamp,
  setDoc,
  updateDoc,
  writeBatch,
  deleteField,
  Timestamp,
} from 'https://www.gstatic.com/firebasejs/11.4.0/firebase-firestore.js';

// Public Firebase client config matching app/google-services.json (gen-lang-client-0052934623)
const BASE_FIREBASE_CONFIG = {
  apiKey: 'AIzaSyAGXZbA38n9O1TCrorwTXxbKU4jd0iCZaw',
  authDomain: 'gen-lang-client-0052934623.firebaseapp.com',
  projectId: 'gen-lang-client-0052934623',
  storageBucket: 'gen-lang-client-0052934623.firebasestorage.app',
  messagingSenderId: '226939546831',
};

const DB_ID = 'ai-studio-android-clinicqu-4e7953b6-7d35-4761-8599-69551f07b8ab';
const STORAGE_APP_ID_KEY = 'clinic_queue_web_app_id';

const EXPENSE_LABELS = {
  RENT: 'Rent',
  UTILITIES: 'Utilities / Bills',
  STAFF: 'Staff Advance',
  SUPPLIES: 'Supplies',
  OTHER: 'Other',
};

function todayDateKey(nowMillis = Date.now()) {
  const d = new Date(nowMillis);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

const state = {
  user: null,
  db: null,
  auth: null,
  unsubs: [],
  settings: {
    clinicName: 'My Clinic',
    activeDeskId: 1,
    nextTokenNumber: 1,
    defaultDoctorFee: 500,
    defaultLabFee: 300,
    defaultPharmacyFee: 0,
    voiceLanguage: 'URDU',
    voiceSpeed: 0.95,
    chimeEnabled: true,
    speakOnMobileController: false,
  },
  desks: [],
  tokens: [],
  expenses: [],
  closings: [],
  prescriptions: [],
  rxDraftMeds: [],
  rxEditingId: 0,
  rxLinkedTokenId: 0,
  rxPreviewMode: 'thermal',
  queueFilter: 'WAITING',
  issueCategory: 'Doctor',
  issuePayStatus: 'PAID',
  issuePayMethod: 'CASH',
  reportRange: 'TODAY',
  customFrom: todayDateKey(),
  customTo: todayDateKey(),
  paySubTab: 'ledger',
  latestSlipTokenId: null,
  lastServedKey: null,
  initialTokensLoaded: false,
  audioEnabled: false,
  editingPaymentTokenId: null,
  editingDeskId: null,
  isAdmin: false,
  adminSubTab: 'licenses',
  adminLicenses: [],
  adminCodes: [],
  adminUpdateConfig: null,
  adminGeneratedCode: '',
  editingLicenseId: null,
  syncHealthy: false,
  syncError: null,
  lastSyncedAt: null,
};

const $ = (id) => document.getElementById(id);

function escapeHtml(text) {
  return String(text ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

function clampInt(value, min, max) {
  const n = Math.round(Number(value) || 0);
  return Math.max(min, Math.min(max, n));
}

function showToast(msg) {
  const el = $('toast');
  el.textContent = msg;
  el.classList.remove('hidden');
  clearTimeout(showToast._timer);
  showToast._timer = setTimeout(() => el.classList.add('hidden'), 3200);
}

function showAuthError(msg) {
  const el = $('auth-error');
  if (!msg) {
    el.classList.add('hidden');
    el.textContent = '';
  } else {
    el.textContent = msg;
    el.classList.remove('hidden');
  }
}

function setSyncStatus(mode, errorText = '') {
  const pill = $('sync-pill');
  const pillText = $('sync-pill-text');
  const banner = $('sync-error-banner');
  const bannerText = $('sync-error-text');
  if (mode === 'live') {
    state.syncHealthy = true;
    state.syncError = null;
    state.lastSyncedAt = Date.now();
    pill.className = 'sync-pill';
    pillText.textContent = 'Live Cloud Sync';
    banner.classList.add('hidden');
  } else if (mode === 'error') {
    state.syncHealthy = false;
    state.syncError = errorText || 'Sync error';
    pill.className = 'sync-pill error';
    pillText.textContent = 'Sync Error';
    bannerText.textContent = `Cloud sync error: ${state.syncError}`;
    banner.classList.remove('hidden');
  } else {
    state.syncHealthy = false;
    pill.className = 'sync-pill connecting';
    pillText.textContent = 'Connecting...';
  }
  updateSyncMeta();
}

function updateSyncMeta() {
  const el = $('sync-meta');
  if (!el) return;
  const timeStr = state.lastSyncedAt ? formatTime(state.lastSyncedAt) : 'waiting...';
  el.textContent = `${state.tokens.length} tokens · ${state.expenses.length} exp · ${timeStr}`;
}

function reportError(prefix, err) {
  const msg = `${prefix}: ${err?.message || err || 'Unknown error'}`;
  console.error(msg, err);
  setSyncStatus('error', msg);
  showToast(msg);
}

/* ─── Canonical Accounting Math (matches Kotlin TokenBillingMath & AccountingCalculator) ─── */
function normalizeBilling({
  feeAmount = 0,
  paymentStatus = 'PAID',
  paymentMethod = 'CASH',
  originalFee = 0,
  discountAmount = 0,
  discountReason = '',
  paidAmount = -1,
  refundAmount = 0,
  refundReason = '',
  existingRefundedAtMillis = null,
  nowMillis = Date.now(),
}) {
  const MAX_FEE = 1_000_000;
  const safeReason = String(discountReason || '').trim().slice(0, 120);
  const safeRefundReason = String(refundReason || '').trim().slice(0, 120);

  if (paymentStatus === 'FREE') {
    return {
      feeAmount: 0,
      originalFee: clampInt(originalFee, 0, MAX_FEE),
      discountAmount: 0,
      discountReason: safeReason,
      paidAmount: 0,
      refundAmount: 0,
      refundReason: '',
      refundedAtMillis: null,
      paymentStatus: 'FREE',
      paymentMethod: 'NONE',
    };
  }

  const safeDiscount = clampInt(discountAmount, 0, MAX_FEE);
  let baseOriginal;
  if (originalFee > 0) baseOriginal = clampInt(originalFee, 0, MAX_FEE);
  else if (safeDiscount > 0) baseOriginal = clampInt(Math.max(0, feeAmount) + safeDiscount, 0, MAX_FEE);
  else baseOriginal = clampInt(feeAmount, 0, MAX_FEE);

  const effectiveDiscount = Math.min(safeDiscount, baseOriginal);
  const netFee = (originalFee > 0 || safeDiscount > 0)
    ? clampInt(baseOriginal - effectiveDiscount, 0, MAX_FEE)
    : clampInt(feeAmount, 0, MAX_FEE);

  let safeMethod = paymentStatus === 'PENDING' ? 'NONE' : (paymentMethod === 'NONE' ? 'CASH' : paymentMethod);

  let resolvedPaid = 0;
  if (paymentStatus === 'PAID') {
    resolvedPaid = paidAmount > 0 ? clampInt(paidAmount, 0, netFee) : netFee;
  } else if (paymentStatus === 'PARTIAL') {
    resolvedPaid = paidAmount >= 0 ? clampInt(paidAmount, 0, netFee) : 0;
  } else if (paymentStatus === 'REFUNDED') {
    if (paidAmount > 0) resolvedPaid = clampInt(paidAmount, 0, netFee);
    else if (refundAmount > 0) resolvedPaid = clampInt(refundAmount, 0, netFee);
    else resolvedPaid = netFee;
  }

  let finalStatus = paymentStatus;
  if (paymentStatus === 'PARTIAL' && resolvedPaid >= netFee && netFee > 0) finalStatus = 'PAID';
  else if (paymentStatus === 'PARTIAL' && resolvedPaid === 0) finalStatus = 'PENDING';

  const finalMethod = (finalStatus === 'PENDING' || finalStatus === 'FREE')
    ? 'NONE'
    : (safeMethod === 'NONE' ? 'CASH' : safeMethod);

  let resolvedRefund = 0;
  if (finalStatus === 'REFUNDED') {
    resolvedRefund = refundAmount > 0 ? clampInt(refundAmount, 0, resolvedPaid) : resolvedPaid;
  } else if (finalStatus === 'PAID' || finalStatus === 'PARTIAL') {
    resolvedRefund = clampInt(refundAmount, 0, resolvedPaid);
  }

  return {
    feeAmount: netFee,
    originalFee: baseOriginal,
    discountAmount: effectiveDiscount,
    discountReason: effectiveDiscount > 0 ? safeReason : '',
    paidAmount: finalStatus === 'PENDING' ? 0 : resolvedPaid,
    refundAmount: resolvedRefund,
    refundReason: resolvedRefund > 0 ? safeRefundReason : '',
    refundedAtMillis: resolvedRefund > 0 ? (existingRefundedAtMillis || nowMillis) : null,
    paymentStatus: finalStatus,
    paymentMethod: finalMethod,
  };
}

function getEffectiveOriginalFee(t) {
  return (t.originalFee > 0 || t.discountAmount > 0) ? t.originalFee : t.feeAmount;
}

function getEffectivePaid(t) {
  const fee = Math.max(0, t.feeAmount || 0);
  if (t.paymentStatus === 'PAID') return t.paidAmount > 0 ? Math.min(t.paidAmount, fee) : fee;
  if (t.paymentStatus === 'PARTIAL') return clampInt(t.paidAmount, 0, fee);
  if (t.paymentStatus === 'REFUNDED') {
    if (t.paidAmount > 0) return Math.min(t.paidAmount, fee);
    if (t.refundAmount > 0) return Math.min(t.refundAmount, fee);
    return fee;
  }
  return 0;
}

function getEffectiveRefund(t) {
  const paid = getEffectivePaid(t);
  if (t.paymentStatus === 'REFUNDED') return t.refundAmount > 0 ? Math.min(t.refundAmount, paid) : paid;
  if (t.paymentStatus === 'PAID' || t.paymentStatus === 'PARTIAL') return clampInt(t.refundAmount, 0, paid);
  return 0;
}

function getDueAmount(t) {
  if (t.paymentStatus === 'PENDING') return Math.max(0, t.feeAmount || 0);
  if (t.paymentStatus === 'PARTIAL') return Math.max(0, (t.feeAmount || 0) - getEffectivePaid(t));
  return 0;
}

function dateKeyToStartMillis(dateKey) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(String(dateKey || '').trim())) return null;
  const [y, m, d] = dateKey.trim().split('-').map(Number);
  const dt = new Date(y, m - 1, d, 0, 0, 0, 0);
  if (Number.isNaN(dt.getTime())) return null;
  return dt.getTime();
}

function dateKeyToEndMillis(dateKey) {
  const start = dateKeyToStartMillis(dateKey);
  if (start == null) return null;
  const dt = new Date(start);
  dt.setHours(23, 59, 59, 999);
  return dt.getTime();
}

function getRangeBounds() {
  const now = new Date();
  const startToday = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 0, 0, 0, 0).getTime();
  const endToday = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 23, 59, 59, 999).getTime();
  if (state.reportRange === 'TODAY') return [startToday, endToday];
  if (state.reportRange === 'WEEK') {
    const dt = new Date(startToday);
    dt.setDate(dt.getDate() - 6);
    return [dt.getTime(), endToday];
  }
  if (state.reportRange === 'MONTH') {
    const dt = new Date(now.getFullYear(), now.getMonth(), 1, 0, 0, 0, 0);
    return [dt.getTime(), endToday];
  }
  if (state.reportRange === 'ALL') return [0, Number.MAX_SAFE_INTEGER];
  const from = dateKeyToStartMillis(state.customFrom) ?? startToday;
  const to = dateKeyToEndMillis(state.customTo) ?? endToday;
  return from <= to ? [from, to] : [to, from];
}

function getRangeLabel() {
  if (state.reportRange === 'TODAY') return `Today (${todayDateKey()})`;
  if (state.reportRange === 'WEEK') return 'Last 7 Days';
  if (state.reportRange === 'MONTH') {
    return new Date().toLocaleDateString('en-US', { month: 'long', year: 'numeric' });
  }
  if (state.reportRange === 'ALL') return 'All Records';
  return `${state.customFrom || 'Start'} to ${state.customTo || 'End'}`;
}

function summarizeAccounting(rangeLabel, tokens, expenses) {
  let grossCollected = 0;
  let cashCollected = 0;
  let easypaisaCollected = 0;
  let jazzcashCollected = 0;
  let cardCollected = 0;
  let cashRefunds = 0;
  let totalDiscounts = 0;
  let totalRefunds = 0;
  let pendingDues = 0;
  let paidCount = 0;
  let partialCount = 0;
  let pendingCount = 0;
  let freeCount = 0;
  let refundedCount = 0;

  for (const t of tokens) {
    const paid = getEffectivePaid(t);
    const refund = getEffectiveRefund(t);
    const due = getDueAmount(t);
    const method = t.paymentMethod === 'NONE' ? 'CASH' : (t.paymentMethod || 'CASH');

    if (t.paymentStatus === 'PAID') paidCount++;
    else if (t.paymentStatus === 'PARTIAL') partialCount++;
    else if (t.paymentStatus === 'PENDING') pendingCount++;
    else if (t.paymentStatus === 'FREE') freeCount++;
    else if (t.paymentStatus === 'REFUNDED') refundedCount++;

    if (paid > 0) {
      grossCollected += paid;
      if (method === 'EASYPAISA') easypaisaCollected += paid;
      else if (method === 'JAZZCASH') jazzcashCollected += paid;
      else if (method === 'CARD') cardCollected += paid;
      else cashCollected += paid;
    }
    if (refund > 0) {
      totalRefunds += refund;
      if (method === 'CASH') cashRefunds += refund;
    }
    totalDiscounts += Math.max(0, t.discountAmount || 0);
    pendingDues += due;
  }

  const totalExpenses = expenses.reduce((s, e) => s + Math.max(0, e.amount || 0), 0);
  const cashExpenses = expenses
    .filter((e) => (e.paymentMethod || 'CASH') === 'CASH')
    .reduce((s, e) => s + Math.max(0, e.amount || 0), 0);
  const netCollected = Math.max(0, grossCollected - totalRefunds);
  const netProfit = netCollected - totalExpenses;

  return {
    rangeLabel,
    tokenCount: tokens.length,
    paidCount,
    partialCount,
    pendingCount,
    freeCount,
    refundedCount,
    grossCollected,
    cashCollected,
    easypaisaCollected,
    jazzcashCollected,
    cardCollected,
    digitalCollected: easypaisaCollected + jazzcashCollected + cardCollected,
    cashRefunds,
    totalDiscounts,
    totalRefunds,
    pendingDues,
    totalExpenses,
    cashExpenses,
    netCollected,
    netProfit,
  };
}

function calculateDoctorShares(tokens, desks) {
  const deskMap = new Map(desks.map((d) => [d.id, d]));
  const grouped = new Map();
  for (const t of tokens) {
    if (!grouped.has(t.deskId)) grouped.set(t.deskId, []);
    grouped.get(t.deskId).push(t);
  }
  const allIds = Array.from(new Set([...desks.map((d) => d.id), ...grouped.keys()]));
  return allIds
    .map((id) => {
      const desk = deskMap.get(id);
      const list = grouped.get(id) || [];
      if (!desk && !list.length) return null;
      const gross = list.reduce((s, t) => s + getEffectivePaid(t), 0);
      const refunds = list.reduce((s, t) => s + getEffectiveRefund(t), 0);
      const net = Math.max(0, gross - refunds);
      const pct = clampInt(desk?.commissionPercent ?? 0, 0, 100);
      const doctorShare = Math.round((net * pct) / 100);
      const clinicShare = Math.max(0, net - doctorShare);
      return {
        deskId: id,
        deskName: desk?.name || list[0].deskName,
        category: desk?.category || list[0].category,
        totalPatients: list.length,
        completedCount: list.filter((t) => t.status === 'DONE').length,
        grossCollected: gross,
        refunds,
        netCollected: net,
        commissionPercent: pct,
        doctorShare,
        clinicShare,
      };
    })
    .filter(Boolean)
    .sort((a, b) => b.netCollected - a.netCollected || a.deskName.localeCompare(b.deskName));
}

function buildDailyClosing(dateKey, openingCash, actualDrawerCash, notes = '') {
  const start = dateKeyToStartMillis(dateKey) ?? 0;
  const end = dateKeyToEndMillis(dateKey) ?? Number.MAX_SAFE_INTEGER;
  const dayTokens = state.tokens.filter((t) => t.issuedAtMillis >= start && t.issuedAtMillis <= end);
  const dayExpenses = state.expenses.filter((e) => e.spentAtMillis >= start && e.spentAtMillis <= end);
  const sum = summarizeAccounting(dateKey, dayTokens, dayExpenses);
  const safeOpening = clampInt(openingCash, 0, 100_000_000);
  const safeActual = clampInt(actualDrawerCash, 0, 100_000_000);
  const expectedDrawerCash = safeOpening + sum.cashCollected - sum.cashRefunds - sum.cashExpenses;
  const variance = safeActual - expectedDrawerCash;
  return {
    dateKey,
    openingCash: safeOpening,
    grossCollected: sum.grossCollected,
    cashCollected: sum.cashCollected,
    easypaisaCollected: sum.easypaisaCollected,
    jazzcashCollected: sum.jazzcashCollected,
    cardCollected: sum.cardCollected,
    cashRefunds: sum.cashRefunds,
    totalDiscounts: sum.totalDiscounts,
    totalRefunds: sum.totalRefunds,
    totalExpenses: sum.totalExpenses,
    cashExpenses: sum.cashExpenses,
    pendingDues: sum.pendingDues,
    expectedDrawerCash,
    actualDrawerCash: safeActual,
    variance,
    tokenCount: sum.tokenCount,
    notes: String(notes || '').trim().slice(0, 300),
    closedAtMillis: Date.now(),
  };
}

function getFilteredPeriodData() {
  const [from, to] = getRangeBounds();
  const label = getRangeLabel();
  const tokens = state.tokens.filter((t) => t.issuedAtMillis >= from && t.issuedAtMillis <= to);
  const expenses = state.expenses
    .filter((e) => e.spentAtMillis >= from && e.spentAtMillis <= to)
    .sort((a, b) => b.spentAtMillis - a.spentAtMillis);
  const summary = summarizeAccounting(label, tokens, expenses);
  const doctorShares = calculateDoctorShares(tokens, state.desks);
  return { label, tokens, expenses, summary, doctorShares };
}

/* ─── Firebase Initialization & Sync ─── */
function getSavedWebAppId() {
  return (localStorage.getItem(STORAGE_APP_ID_KEY) || '').trim();
}

function initFirebase() {
  const appId = getSavedWebAppId();
  if (!appId) {
    $('setup-notice').classList.remove('hidden');
    return false;
  }
  const config = { ...BASE_FIREBASE_CONFIG, appId };
  const app = initializeApp(config);
  state.auth = getAuth(app);
  state.db = getFirestore(app, DB_ID);

  onAuthStateChanged(state.auth, async (user) => {
    state.user = user;
    cleanupListeners();
    state.isAdmin = false;
    state.adminLicenses = [];
    state.adminCodes = [];
    state.adminUpdateConfig = null;
    $('nav-admin-btn')?.classList.add('hidden');
    if (!$('tab-admin')?.classList.contains('hidden')) {
      document.querySelector('.nav-item[data-tab="call"]')?.click();
    }
    if (!user) {
      state.prescriptions = [];
      clearRxForm();
      renderRxHistory();
      $('auth-screen').classList.remove('hidden');
      $('app-shell').classList.add('hidden');
      return;
    }
    $('auth-screen').classList.add('hidden');
    $('app-shell').classList.remove('hidden');
    $('user-email').textContent = user.email || user.uid;
    $('user-uid').textContent = `ID: ${user.uid.slice(0, 8)}`;
    $('user-uid').title = `Full Sync Account ID: ${user.uid} (click to copy)`;
    $('cls-date').value = todayDateKey();
    $('report-from-date').value = state.customFrom;
    $('report-to-date').value = state.customTo;
    setSyncStatus('connecting');
    await ensureSeeded();
    startListeners();
    await checkAndStartAdmin(user);
  });
  return true;
}

function cleanupListeners() {
  state.unsubs.forEach((u) => u());
  state.unsubs = [];
  state.initialTokensLoaded = false;
  state.lastServedKey = null;
}

function clinicRefs() {
  const uid = state.user?.uid;
  if (!uid) throw new Error('Not signed in');
  return {
    settingsDoc: doc(state.db, 'clinics', uid, 'meta', 'settings'),
    desksCol: collection(state.db, 'clinics', uid, 'desks'),
    tokensCol: collection(state.db, 'clinics', uid, 'tokens'),
    expensesCol: collection(state.db, 'clinics', uid, 'expenses'),
    closingsCol: collection(state.db, 'clinics', uid, 'closings'),
    prescriptionsCol: collection(state.db, 'clinics', uid, 'prescriptions'),
    deskDoc: (id) => doc(state.db, 'clinics', uid, 'desks', String(id)),
    tokenDoc: (id) => doc(state.db, 'clinics', uid, 'tokens', String(id)),
    expenseDoc: (id) => doc(state.db, 'clinics', uid, 'expenses', String(id)),
    closingDoc: (dateKey) => doc(state.db, 'clinics', uid, 'closings', String(dateKey)),
    prescriptionDoc: (id) => doc(state.db, 'clinics', uid, 'prescriptions', String(id)),
  };
}

async function ensureSeeded() {
  try {
    const refs = clinicRefs();
    const desksSnap = await getDocs(refs.desksCol);
    if (desksSnap.empty) {
      const batch = writeBatch(state.db);
      [
        { deskId: 1, name: 'Doctor Room 1', urduName: 'ڈاکٹر روم 1', category: 'Doctor' },
        { deskId: 2, name: 'Diagnostic Lab', urduName: 'لیبارٹری', category: 'Lab' },
        { deskId: 3, name: 'Pharmacy', urduName: 'فارمیسی', category: 'Pharmacy' },
      ].forEach((d) => {
        batch.set(refs.deskDoc(d.deskId), { ...d, updatedAt: serverTimestamp() });
      });
      await batch.commit();
    }
    const settingsSnap = await getDoc(refs.settingsDoc);
    if (!settingsSnap.exists()) {
      await setDoc(refs.settingsDoc, { ...state.settings, updatedAt: serverTimestamp() });
    }
    setSyncStatus('live');
  } catch (err) {
    reportError('Sync setup error', err);
  }
}

async function upsertSettings(patch) {
  const refs = clinicRefs();
  const snap = await getDoc(refs.settingsDoc);
  if (snap.exists()) {
    await updateDoc(refs.settingsDoc, { ...patch, updatedAt: serverTimestamp() });
  } else {
    await setDoc(refs.settingsDoc, { ...state.settings, ...patch, updatedAt: serverTimestamp() });
  }
}

function parseDeskDoc(docSnap) {
  const d = docSnap.data();
  return {
    id: Number(d.deskId || docSnap.id),
    name: d.name || `Room ${docSnap.id}`,
    urduName: d.urduName || '',
    category: d.category || 'Doctor',
    defaultFee: d.defaultFee != null ? Number(d.defaultFee) : null,
    commissionPercent: d.commissionPercent != null ? clampInt(d.commissionPercent, 0, 100) : null,
  };
}

function parseTokenDoc(docSnap) {
  const d = docSnap.data();
  const feeAmount = Number(d.feeAmount || 0);
  const originalFee = d.originalFee != null ? Number(d.originalFee) : feeAmount;
  const discountAmount = d.discountAmount != null ? Number(d.discountAmount) : 0;
  const paymentStatus = d.paymentStatus || 'PAID';
  const paidAmount = d.paidAmount != null ? Number(d.paidAmount) : (paymentStatus === 'PAID' ? feeAmount : 0);
  const refundAmount = d.refundAmount != null ? Number(d.refundAmount) : 0;
  return {
    id: Number(d.tokenId || docSnap.id),
    tokenNumber: Number(d.tokenNumber || 0),
    patientName: d.patientName || '',
    patientAge: d.patientAge || '',
    patientGender: d.patientGender || '',
    patientPhone: d.patientPhone || '',
    category: d.category || 'Doctor',
    deskId: Number(d.deskId || 1),
    deskName: d.deskName || 'Room',
    urduDeskName: d.urduDeskName || '',
    status: d.status || 'WAITING',
    feeAmount,
    originalFee,
    discountAmount,
    discountReason: d.discountReason || '',
    paidAmount,
    refundAmount,
    refundReason: d.refundReason || '',
    refundedAtMillis: d.refundedAtMillis != null ? Number(d.refundedAtMillis) : null,
    paymentStatus,
    paymentMethod: d.paymentMethod || 'NONE',
    issuedAtMillis: Number(d.issuedAtMillis || Date.now()),
    calledAtMillis: d.calledAtMillis != null ? Number(d.calledAtMillis) : null,
    completedAtMillis: d.completedAtMillis != null ? Number(d.completedAtMillis) : null,
  };
}

function formatPatientAgeGender(t) {
  if (!t) return '';
  const rawAge = String(t.patientAge || '').trim();
  const agePart = rawAge && /^\d+$/.test(rawAge) ? `${rawAge} yrs` : rawAge;
  const genderPart = String(t.patientGender || '').trim();
  return [agePart, genderPart].filter(Boolean).join(' / ');
}

function parseExpenseDoc(docSnap) {
  const d = docSnap.data();
  return {
    id: Number(d.expenseId || docSnap.id),
    title: d.title || 'Expense',
    category: EXPENSE_LABELS[d.category] ? d.category : 'OTHER',
    amount: Math.max(0, Number(d.amount || 0)),
    paymentMethod: d.paymentMethod || 'CASH',
    notes: d.notes || '',
    spentAtMillis: Number(d.spentAtMillis || Date.now()),
  };
}

function parseClosingDoc(docSnap) {
  const d = docSnap.data();
  return {
    dateKey: d.dateKey || docSnap.id,
    openingCash: Number(d.openingCash || 0),
    grossCollected: Number(d.grossCollected || 0),
    cashCollected: Number(d.cashCollected || 0),
    easypaisaCollected: Number(d.easypaisaCollected || 0),
    jazzcashCollected: Number(d.jazzcashCollected || 0),
    cardCollected: Number(d.cardCollected || 0),
    totalDiscounts: Number(d.totalDiscounts || 0),
    totalRefunds: Number(d.totalRefunds || 0),
    totalExpenses: Number(d.totalExpenses || 0),
    cashExpenses: Number(d.cashExpenses || 0),
    pendingDues: Number(d.pendingDues || 0),
    expectedDrawerCash: Number(d.expectedDrawerCash || 0),
    actualDrawerCash: Number(d.actualDrawerCash || 0),
    variance: Number(d.variance || 0),
    tokenCount: Number(d.tokenCount || 0),
    notes: d.notes || '',
    closedAtMillis: Number(d.closedAtMillis || Date.now()),
  };
}

function parsePrescriptionDoc(docSnap) {
  const d = docSnap.data();
  const meds = Array.isArray(d.medicines)
    ? d.medicines
        .filter((m) => m && typeof m.name === 'string' && m.name.trim())
        .map((m) => ({
          name: String(m.name || '').trim().slice(0, 100),
          dosage: String(m.dosage || '').trim().slice(0, 60),
          frequency: String(m.frequency || '').trim().slice(0, 40),
          duration: String(m.duration || '').trim().slice(0, 40),
          instruction: String(m.instruction || '').trim().slice(0, 120),
        }))
    : [];
  return {
    id: Number(d.rxId || docSnap.id),
    tokenId: Number(d.tokenId || 0),
    tokenNumber: Number(d.tokenNumber || 0),
    deskId: Number(d.deskId || 1),
    doctorName: String(d.doctorName || ''),
    patientName: String(d.patientName || 'Patient'),
    patientAgeGender: String(d.patientAgeGender || ''),
    vitals: String(d.vitals || ''),
    diagnosis: String(d.diagnosis || ''),
    medicines: meds,
    advisoryNotes: String(d.advisoryNotes || ''),
    labTests: String(d.labTests || ''),
    followUpDate: String(d.followUpDate || ''),
    issuedAtMillis: Number(d.issuedAtMillis || Date.now()),
  };
}

async function forceRefreshFromServer() {
  if (!state.user) return;
  const btn = $('force-refresh-btn');
  const retryBtn = $('sync-retry-btn');
  btn.disabled = true;
  retryBtn.disabled = true;
  btn.textContent = 'Syncing...';
  setSyncStatus('connecting');
  try {
    await ensureSeeded();
    const refs = clinicRefs();
    const [sSnap, dSnap, tSnap, eSnap, cSnap, rxSnap] = await Promise.all([
      getDoc(refs.settingsDoc),
      getDocsFromServer(refs.desksCol),
      getDocsFromServer(refs.tokensCol),
      getDocsFromServer(refs.expensesCol),
      getDocsFromServer(refs.closingsCol),
      getDocsFromServer(refs.prescriptionsCol),
    ]);
    if (sSnap.exists()) {
      const d = sSnap.data();
      state.settings = {
        clinicName: d.clinicName || 'My Clinic',
        activeDeskId: Number(d.activeDeskId) || 1,
        nextTokenNumber: Number(d.nextTokenNumber) || 1,
        defaultDoctorFee: Number(d.defaultDoctorFee ?? 500),
        defaultLabFee: Number(d.defaultLabFee ?? 300),
        defaultPharmacyFee: Number(d.defaultPharmacyFee ?? 0),
        voiceLanguage: d.voiceLanguage || 'URDU',
        voiceSpeed: Number(d.voiceSpeed ?? 0.95),
        chimeEnabled: d.chimeEnabled !== false,
        speakOnMobileController: Boolean(d.speakOnMobileController),
      };
    }
    state.desks = dSnap.docs.map(parseDeskDoc).sort((a, b) => a.id - b.id);
    state.tokens = tSnap.docs.map(parseTokenDoc).sort((a, b) => a.tokenNumber - b.tokenNumber || a.id - b.id);
    state.expenses = eSnap.docs.map(parseExpenseDoc).sort((a, b) => b.spentAtMillis - a.spentAtMillis);
    state.closings = cSnap.docs.map(parseClosingDoc).sort((a, b) => b.dateKey.localeCompare(a.dateKey));
    state.prescriptions = rxSnap.docs.map(parsePrescriptionDoc).sort((a, b) => b.issuedAtMillis - a.issuedAtMillis);
    cleanupListeners();
    startListeners();
    if (state.isAdmin) startAdminListeners();
    renderDesks();
    renderAll();
    syncSettingsForm();
    setSyncStatus('live');
    showToast(`Cloud synced · ${state.tokens.length} tokens, ${state.expenses.length} expenses`);
  } catch (err) {
    reportError('Cloud refresh failed', err);
  } finally {
    btn.disabled = false;
    retryBtn.disabled = false;
    btn.textContent = 'Refresh Sync';
  }
}

function startListeners() {
  const refs = clinicRefs();

  state.unsubs.push(
    onSnapshot(refs.settingsDoc, (snap) => {
      if (snap.exists()) {
        const d = snap.data();
        state.settings = {
          clinicName: d.clinicName || 'My Clinic',
          activeDeskId: Number(d.activeDeskId) || 1,
          nextTokenNumber: Number(d.nextTokenNumber) || 1,
          defaultDoctorFee: Number(d.defaultDoctorFee ?? 500),
          defaultLabFee: Number(d.defaultLabFee ?? 300),
          defaultPharmacyFee: Number(d.defaultPharmacyFee ?? 0),
          voiceLanguage: d.voiceLanguage || 'URDU',
          voiceSpeed: Number(d.voiceSpeed ?? 0.95),
          chimeEnabled: d.chimeEnabled !== false,
          speakOnMobileController: Boolean(d.speakOnMobileController),
        };
      }
      setSyncStatus('live');
      renderAll();
      syncSettingsForm();
    }, (err) => reportError('Settings sync error', err))
  );

  state.unsubs.push(
    onSnapshot(refs.desksCol, (snap) => {
      state.desks = snap.docs.map(parseDeskDoc).sort((a, b) => a.id - b.id);
      setSyncStatus('live');
      renderDesks();
      renderAll();
      updateIssueFeeDefault();
    }, (err) => reportError('Rooms sync error', err))
  );

  state.unsubs.push(
    onSnapshot(refs.tokensCol, (snap) => {
      state.tokens = snap.docs
        .map(parseTokenDoc)
        .sort((a, b) => a.tokenNumber - b.tokenNumber || a.id - b.id);

      const serving = state.tokens.find((t) => t.status === 'SERVING');
      const key = serving ? `${serving.id}:${serving.calledAtMillis || 0}` : null;
      if (state.initialTokensLoaded && serving && key !== state.lastServedKey) {
        flashTvCard();
        if (state.audioEnabled) announceToken(serving);
      }
      state.lastServedKey = key;
      state.initialTokensLoaded = true;
      setSyncStatus('live');
      renderAll();
    }, (err) => reportError('Tokens sync error', err))
  );

  state.unsubs.push(
    onSnapshot(refs.expensesCol, (snap) => {
      state.expenses = snap.docs.map(parseExpenseDoc).sort((a, b) => b.spentAtMillis - a.spentAtMillis);
      setSyncStatus('live');
      renderAll();
    }, (err) => reportError('Expenses sync error', err))
  );

  state.unsubs.push(
    onSnapshot(refs.closingsCol, (snap) => {
      state.closings = snap.docs.map(parseClosingDoc).sort((a, b) => b.dateKey.localeCompare(a.dateKey));
      setSyncStatus('live');
      renderAll();
    }, (err) => reportError('Closings sync error', err))
  );

  state.unsubs.push(
    onSnapshot(refs.prescriptionsCol, (snap) => {
      state.prescriptions = snap.docs.map(parsePrescriptionDoc).sort((a, b) => b.issuedAtMillis - a.issuedAtMillis);
      setSyncStatus('live');
      renderRxHistory();
    }, (err) => reportError('Prescriptions sync error', err))
  );
}

function getActiveDesk() {
  return state.desks.find((d) => d.id === state.settings.activeDeskId) || state.desks[0] || {
    id: 1, name: 'Doctor Room 1', urduName: 'ڈاکٹر روم 1', category: 'Doctor', defaultFee: null, commissionPercent: null,
  };
}

function defaultFeeFor(category, desk) {
  if (desk && desk.defaultFee != null && desk.defaultFee >= 0) return desk.defaultFee;
  if (category.toLowerCase() === 'lab') return state.settings.defaultLabFee;
  if (category.toLowerCase() === 'pharmacy') return state.settings.defaultPharmacyFee;
  return state.settings.defaultDoctorFee;
}

function formatPaymentLabel(t) {
  const disc = t.discountAmount > 0 ? ` · -Rs ${t.discountAmount} disc` : '';
  if (t.paymentStatus === 'FREE') return 'FREE';
  if (t.paymentStatus === 'PENDING') return `Due · Rs ${t.feeAmount}${disc}`;
  if (t.paymentStatus === 'PARTIAL') {
    const paid = getEffectivePaid(t);
    const due = getDueAmount(t);
    return `Partial ${paid}/${t.feeAmount} · Due Rs ${due}`;
  }
  if (t.paymentStatus === 'REFUNDED') {
    return `Refunded Rs ${getEffectiveRefund(t)}`;
  }
  return `Paid Rs ${getEffectivePaid(t)} (${t.paymentMethod})${disc}`;
}

function formatTime(ms) {
  if (!ms) return '—';
  return new Date(ms).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

function formatDateTime(ms) {
  if (!ms) return '—';
  return new Date(ms).toLocaleString([], { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit' });
}

function genId() {
  return Date.now() * 10 + Math.floor(Math.random() * 9 + 1);
}

/* ─── Audio Chime + Web Speech API TTS ─── */
function playChime() {
  try {
    const ctx = new (window.AudioContext || window.webkitAudioContext)();
    const notes = [880, 1174.66];
    notes.forEach((freq, i) => {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = 'sine';
      osc.frequency.value = freq;
      gain.gain.setValueAtTime(0.001, ctx.currentTime + i * 0.22);
      gain.gain.exponentialRampToValueAtTime(0.25, ctx.currentTime + i * 0.22 + 0.03);
      gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + i * 0.22 + 0.55);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(ctx.currentTime + i * 0.22);
      osc.stop(ctx.currentTime + i * 0.22 + 0.6);
    });
  } catch { /* AudioContext blocked until gesture */ }
}

function announceToken(token) {
  if (state.settings.chimeEnabled) playChime();
  if (!('speechSynthesis' in window)) return;
  const lang = state.settings.voiceLanguage;
  const speed = Math.min(1.4, Math.max(0.6, state.settings.voiceSpeed || 0.95));
  const roomEn = token.deskName;
  const roomUr = token.urduDeskName || token.deskName;

  setTimeout(() => {
    window.speechSynthesis.cancel();
    if (lang === 'ENGLISH') {
      const u = new SpeechSynthesisUtterance(`Token number ${token.tokenNumber}, please proceed to ${roomEn}`);
      u.lang = 'en-US'; u.rate = speed;
      window.speechSynthesis.speak(u);
    } else if (lang === 'BILINGUAL') {
      const u1 = new SpeechSynthesisUtterance(`ٹوکن نمبر ${token.tokenNumber}، برائے مہربانی ${roomUr} تشریف لائیں`);
      u1.lang = 'ur-PK'; u1.rate = speed;
      const u2 = new SpeechSynthesisUtterance(`Token number ${token.tokenNumber}, please proceed to ${roomEn}`);
      u2.lang = 'en-US'; u2.rate = speed;
      window.speechSynthesis.speak(u1);
      window.speechSynthesis.speak(u2);
    } else {
      const u = new SpeechSynthesisUtterance(`ٹوکن نمبر ${token.tokenNumber}، برائے مہربانی ${roomUr} تشریف لائیں`);
      u.lang = 'ur-PK'; u.rate = speed;
      window.speechSynthesis.speak(u);
    }
  }, state.settings.chimeEnabled ? 550 : 0);
}

function flashTvCard() {
  const el = document.querySelector('.tv-now');
  if (!el) return;
  el.classList.add('flash');
  setTimeout(() => el.classList.remove('flash'), 1200);
}

/* ─── Issue Form Live Billing Preview ─── */
function updateIssueBillingPreview() {
  const isFree = state.issuePayStatus === 'FREE';
  const orig = isFree ? 0 : Math.max(0, Math.round(Number($('issue-fee-input').value || 0)));
  const disc = isFree ? 0 : clampInt($('issue-discount-input').value || 0, 0, orig);
  const net = Math.max(0, orig - disc);

  $('issue-fee-input').disabled = isFree;
  $('issue-discount-input').disabled = isFree;
  $('issue-discount-reason-group').classList.toggle('hidden', isFree || disc <= 0);
  $('issue-net-payable').textContent = `Rs ${net}`;

  const isPartial = state.issuePayStatus === 'PARTIAL';
  $('issue-partial-group').classList.toggle('hidden', !isPartial);
  if (isPartial) {
    const paidNow = clampInt($('issue-paid-now-input').value || 0, 0, net);
    $('issue-partial-due-hint').textContent = `(Due: Rs ${Math.max(0, net - paidNow)})`;
  }
  $('issue-method-group').classList.toggle('hidden', !(state.issuePayStatus === 'PAID' || state.issuePayStatus === 'PARTIAL'));
}

/* ─── Firestore Mutations ─── */
async function issueToken(printAfter = false) {
  const refs = clinicRefs();
  const deskId = Number($('issue-desk-select').value || getActiveDesk().id);
  const desk = state.desks.find((d) => d.id === deskId) || getActiveDesk();
  const patientName = $('issue-patient-name').value.trim().slice(0, 100);
  const patientAge = ($('issue-patient-age')?.value || '').trim().slice(0, 20);
  const rawGender = ($('issue-patient-gender')?.value || '').trim();
  const patientGender = ['Male', 'Female', 'Other'].includes(rawGender) ? rawGender : '';
  const patientPhone = ($('issue-patient-phone')?.value || '').trim().slice(0, 24);
  const origInput = Number($('issue-fee-input').value || 0);
  const discInput = Number($('issue-discount-input').value || 0);
  const discReason = $('issue-discount-reason').value.trim();
  const paidInput = state.issuePayStatus === 'PARTIAL' ? Number($('issue-paid-now-input').value || 0) : -1;

  const billing = normalizeBilling({
    feeAmount: origInput,
    originalFee: origInput,
    discountAmount: discInput,
    discountReason: discReason,
    paidAmount: paidInput,
    paymentStatus: state.issuePayStatus,
    paymentMethod: state.issuePayMethod,
  });

  const newId = genId();
  const now = Date.now();

  try {
    const created = await runTransaction(state.db, async (tx) => {
      const snap = await tx.get(refs.settingsDoc);
      const nextNum = snap.exists() ? Math.max(1, Number(snap.data().nextTokenNumber || 1)) : 1;
      const docData = {
        tokenId: newId,
        tokenNumber: nextNum,
        patientName,
        patientAge,
        patientGender,
        patientPhone,
        category: state.issueCategory,
        deskId: desk.id,
        deskName: desk.name.slice(0, 80),
        urduDeskName: (desk.urduName || '').slice(0, 80),
        status: 'WAITING',
        feeAmount: billing.feeAmount,
        originalFee: billing.originalFee,
        discountAmount: billing.discountAmount,
        discountReason: billing.discountReason,
        paidAmount: billing.paidAmount,
        refundAmount: billing.refundAmount,
        refundReason: billing.refundReason,
        paymentStatus: billing.paymentStatus,
        paymentMethod: billing.paymentMethod,
        issuedAtMillis: now,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      };
      if (billing.refundedAtMillis != null) docData.refundedAtMillis = billing.refundedAtMillis;
      tx.set(refs.tokenDoc(newId), docData);
      if (snap.exists()) {
        tx.update(refs.settingsDoc, { nextTokenNumber: nextNum + 1, updatedAt: serverTimestamp() });
      } else {
        tx.set(refs.settingsDoc, { ...state.settings, nextTokenNumber: nextNum + 1, updatedAt: serverTimestamp() });
      }
      return { ...docData, id: newId };
    });

    state.latestSlipTokenId = created.id;
    $('issue-patient-name').value = '';
    if ($('issue-patient-age')) $('issue-patient-age').value = '';
    if ($('issue-patient-gender')) $('issue-patient-gender').value = '';
    if ($('issue-patient-phone')) $('issue-patient-phone').value = '';
    $('issue-discount-input').value = '0';
    $('issue-discount-reason').value = '';
    $('issue-paid-now-input').value = '0';
    updateIssueBillingPreview();
    setSyncStatus('live');
    showToast(`Issued Token #${created.tokenNumber} · ${formatPaymentLabel(created)}`);
    renderSlip();
    if (printAfter) printReceipt(created);
  } catch (err) {
    reportError('Issue failed', err);
  }
}

async function callNext() {
  const waiting = state.tokens.filter((t) => t.status === 'WAITING');
  if (!waiting.length) {
    showToast('No waiting tokens left in queue');
    return;
  }
  await callTokenById(waiting[0].id);
}

async function callTokenById(tokenId) {
  const target = state.tokens.find((t) => t.id === tokenId);
  if (!target) return;
  try {
    const refs = clinicRefs();
    const desk = getActiveDesk();
    const now = Date.now();
    const current = state.tokens.find((t) => t.status === 'SERVING');

    const batch = writeBatch(state.db);
    if (current && current.id !== target.id) {
      batch.update(refs.tokenDoc(current.id), {
        status: 'DONE',
        completedAtMillis: now,
        updatedAt: serverTimestamp(),
      });
    }
    batch.update(refs.tokenDoc(target.id), {
      status: 'SERVING',
      deskId: desk.id,
      deskName: desk.name.slice(0, 80),
      urduDeskName: (desk.urduName || '').slice(0, 80),
      calledAtMillis: now,
      completedAtMillis: deleteField(),
      updatedAt: serverTimestamp(),
    });
    await batch.commit();
    setSyncStatus('live');
    showToast(`Calling Token #${target.tokenNumber} → ${desk.name}`);
  } catch (err) {
    reportError('Call token failed', err);
  }
}

async function callAgain() {
  const current = state.tokens.find((t) => t.status === 'SERVING');
  if (!current) { showToast('No token currently serving'); return; }
  try {
    await updateDoc(clinicRefs().tokenDoc(current.id), {
      calledAtMillis: Date.now(),
      updatedAt: serverTimestamp(),
    });
    setSyncStatus('live');
    showToast(`Re-calling Token #${current.tokenNumber}`);
  } catch (err) {
    reportError('Call again failed', err);
  }
}

async function updateCurrentStatus(newStatus) {
  const current = state.tokens.find((t) => t.status === 'SERVING');
  if (!current) return;
  try {
    await updateDoc(clinicRefs().tokenDoc(current.id), {
      status: newStatus,
      completedAtMillis: Date.now(),
      updatedAt: serverTimestamp(),
    });
    setSyncStatus('live');
    showToast(`Token #${current.tokenNumber} marked ${newStatus}`);
  } catch (err) {
    reportError('Status update failed', err);
  }
}

async function callSpecificNumber() {
  const num = Number($('specific-token-input').value);
  if (!Number.isInteger(num) || num < 1) { showToast('Enter a valid token number'); return; }
  const existing = state.tokens.find((t) => t.tokenNumber === num);
  if (existing) {
    await callTokenById(existing.id);
    $('specific-token-input').value = '';
    return;
  }
  try {
    const refs = clinicRefs();
    const desk = getActiveDesk();
    const now = Date.now();
    const newId = genId();
    const settingsSnap = await getDoc(refs.settingsDoc);
    const defaultFee = defaultFeeFor(desk.category, desk);
    const batch = writeBatch(state.db);
    const current = state.tokens.find((t) => t.status === 'SERVING');
    if (current) {
      batch.update(refs.tokenDoc(current.id), { status: 'DONE', completedAtMillis: now, updatedAt: serverTimestamp() });
    }
    batch.set(refs.tokenDoc(newId), {
      tokenId: newId,
      tokenNumber: num,
      patientName: '',
      category: desk.category,
      deskId: desk.id,
      deskName: desk.name.slice(0, 80),
      urduDeskName: (desk.urduName || '').slice(0, 80),
      status: 'SERVING',
      feeAmount: defaultFee,
      originalFee: defaultFee,
      discountAmount: 0,
      discountReason: '',
      paidAmount: 0,
      refundAmount: 0,
      refundReason: '',
      paymentStatus: 'PENDING',
      paymentMethod: 'NONE',
      issuedAtMillis: now,
      calledAtMillis: now,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    if (!settingsSnap.exists()) {
      batch.set(refs.settingsDoc, {
        ...state.settings,
        nextTokenNumber: Math.max(state.settings.nextTokenNumber, num + 1),
        updatedAt: serverTimestamp(),
      });
    } else if (num >= (Number(settingsSnap.data().nextTokenNumber) || 1)) {
      batch.update(refs.settingsDoc, { nextTokenNumber: num + 1, updatedAt: serverTimestamp() });
    }
    await batch.commit();
    setSyncStatus('live');
    showToast(`Calling Token #${num}`);
    $('specific-token-input').value = '';
  } catch (err) {
    reportError('Call specific # failed', err);
  }
}

/* ─── Payment Modal ─── */
function syncPaymentModalFields() {
  const status = $('modal-status-select').value;
  const isFree = status === 'FREE';
  const orig = isFree ? 0 : Math.max(0, Math.round(Number($('modal-orig-fee-input').value || 0)));
  const disc = isFree ? 0 : clampInt($('modal-discount-input').value || 0, 0, orig);
  const net = Math.max(0, orig - disc);
  $('modal-orig-fee-input').disabled = isFree;
  $('modal-discount-input').disabled = isFree;
  $('modal-net-payable').textContent = `Rs ${net}`;
  $('modal-paid-group').classList.toggle('hidden', status !== 'PARTIAL');
  $('modal-refund-group').classList.toggle('hidden', status !== 'REFUNDED');
  $('modal-method-group').classList.toggle('hidden', !(status === 'PAID' || status === 'PARTIAL' || status === 'REFUNDED'));
}

function openPaymentModal(tokenId) {
  const t = state.tokens.find((x) => x.id === tokenId);
  if (!t) return;
  state.editingPaymentTokenId = tokenId;
  $('pay-modal-title').textContent = `Payment · Token #${t.tokenNumber}`;
  $('modal-orig-fee-input').value = getEffectiveOriginalFee(t);
  $('modal-discount-input').value = t.discountAmount || 0;
  $('modal-discount-reason').value = t.discountReason || '';
  $('modal-status-select').value = t.paymentStatus;
  $('modal-paid-input').value = getEffectivePaid(t);
  $('modal-refund-input').value = getEffectiveRefund(t) || getEffectivePaid(t) || t.feeAmount;
  $('modal-refund-reason').value = t.refundReason || '';
  $('modal-method-select').value = t.paymentMethod === 'NONE' ? 'CASH' : t.paymentMethod;

  const due = getDueAmount(t);
  const fullBtn = $('modal-collect-full-btn');
  fullBtn.classList.toggle('hidden', due <= 0);
  fullBtn.textContent = `Collect Full Due (Rs ${due})`;
  syncPaymentModalFields();
  $('payment-modal').classList.remove('hidden');
}

async function applyPaymentUpdate(tokenId, billingPatch) {
  const existing = state.tokens.find((x) => x.id === tokenId);
  const billing = normalizeBilling({
    ...billingPatch,
    existingRefundedAtMillis: existing?.refundedAtMillis ?? null,
  });
  const payload = {
    feeAmount: billing.feeAmount,
    originalFee: billing.originalFee,
    discountAmount: billing.discountAmount,
    discountReason: billing.discountReason,
    paidAmount: billing.paidAmount,
    refundAmount: billing.refundAmount,
    refundReason: billing.refundReason,
    paymentStatus: billing.paymentStatus,
    paymentMethod: billing.paymentMethod,
    updatedAt: serverTimestamp(),
  };
  if (billing.refundedAtMillis != null) {
    payload.refundedAtMillis = billing.refundedAtMillis;
  } else {
    payload.refundedAtMillis = deleteField();
  }
  await updateDoc(clinicRefs().tokenDoc(tokenId), payload);
}

async function savePaymentModal() {
  const id = state.editingPaymentTokenId;
  if (!id) return;
  const existing = state.tokens.find((x) => x.id === id);
  const status = $('modal-status-select').value;
  const orig = Number($('modal-orig-fee-input').value || 0);
  const disc = Number($('modal-discount-input').value || 0);
  const net = Math.max(0, orig - Math.min(disc, orig));
  const paidInput = status === 'PARTIAL'
    ? Number($('modal-paid-input').value || 0)
    : status === 'REFUNDED'
      ? Math.max(getEffectivePaid(existing || {}), Number($('modal-refund-input').value || 0))
      : -1;
  const refundInput = status === 'REFUNDED' ? Number($('modal-refund-input').value || 0) : 0;

  try {
    await applyPaymentUpdate(id, {
      originalFee: orig,
      discountAmount: disc,
      discountReason: $('modal-discount-reason').value,
      feeAmount: net,
      paidAmount: paidInput,
      refundAmount: refundInput,
      refundReason: $('modal-refund-reason').value,
      paymentStatus: status,
      paymentMethod: $('modal-method-select').value,
    });
    $('payment-modal').classList.add('hidden');
    setSyncStatus('live');
    showToast('Payment updated & synced');
  } catch (err) {
    reportError('Payment update failed', err);
  }
}

async function collectFullDue(tokenId) {
  const t = state.tokens.find((x) => x.id === tokenId);
  if (!t) return;
  const method = $('payment-modal').classList.contains('hidden')
    ? (t.paymentMethod === 'NONE' ? 'CASH' : t.paymentMethod)
    : $('modal-method-select').value;
  try {
    await applyPaymentUpdate(tokenId, {
      originalFee: getEffectiveOriginalFee(t),
      discountAmount: t.discountAmount || 0,
      discountReason: t.discountReason || '',
      feeAmount: t.feeAmount,
      paidAmount: t.feeAmount,
      refundAmount: 0,
      refundReason: '',
      paymentStatus: 'PAID',
      paymentMethod: method,
    });
    $('payment-modal').classList.add('hidden');
    setSyncStatus('live');
    showToast(`Token #${t.tokenNumber} paid in full (Rs ${t.feeAmount})`);
  } catch (err) {
    reportError('Collect due failed', err);
  }
}

/* ─── Expenses & Daily Closing Mutations ─── */
async function addExpense(e) {
  e.preventDefault();
  const title = $('exp-title').value.trim().slice(0, 100);
  const amount = clampInt($('exp-amount').value, 0, 10_000_000);
  const category = $('exp-category').value;
  const paymentMethod = $('exp-method').value;
  const notes = $('exp-notes').value.trim().slice(0, 200);
  if (!title || amount <= 0) {
    showToast('Enter title and amount > 0');
    return;
  }
  const id = genId();
  try {
    await setDoc(clinicRefs().expenseDoc(id), {
      expenseId: id,
      title,
      category,
      amount,
      paymentMethod,
      notes,
      spentAtMillis: Date.now(),
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    $('expense-form').reset();
    setSyncStatus('live');
    showToast(`Expense recorded: ${title} (Rs ${amount})`);
  } catch (err) {
    reportError('Add expense failed', err);
  }
}

async function deleteExpense(id) {
  if (!confirm('Delete this expense entry?')) return;
  try {
    await deleteDoc(clinicRefs().expenseDoc(id));
    setSyncStatus('live');
    showToast('Expense removed');
  } catch (err) {
    reportError('Delete expense failed', err);
  }
}

async function saveDailyClosing(e) {
  e.preventDefault();
  const dateKey = $('cls-date').value.trim();
  if (!dateKeyToStartMillis(dateKey)) {
    showToast('Select a valid date');
    return;
  }
  const openingCash = clampInt($('cls-opening').value, 0, 100_000_000);
  const actualRaw = $('cls-actual').value.trim();
  if (actualRaw === '') {
    showToast('Enter actual drawer cash counted');
    return;
  }
  const actualCash = clampInt(actualRaw, 0, 100_000_000);
  const notes = $('cls-notes').value.trim();
  const rec = buildDailyClosing(dateKey, openingCash, actualCash, notes);
  const ref = clinicRefs().closingDoc(dateKey);

  try {
    const existing = await getDoc(ref);
    const payload = {
      dateKey: rec.dateKey,
      openingCash: rec.openingCash,
      grossCollected: rec.grossCollected,
      cashCollected: rec.cashCollected,
      easypaisaCollected: rec.easypaisaCollected,
      jazzcashCollected: rec.jazzcashCollected,
      cardCollected: rec.cardCollected,
      totalDiscounts: rec.totalDiscounts,
      totalRefunds: rec.totalRefunds,
      totalExpenses: rec.totalExpenses,
      cashExpenses: rec.cashExpenses,
      pendingDues: rec.pendingDues,
      expectedDrawerCash: rec.expectedDrawerCash,
      actualDrawerCash: rec.actualDrawerCash,
      variance: rec.variance,
      tokenCount: rec.tokenCount,
      notes: rec.notes,
      closedAtMillis: rec.closedAtMillis,
      updatedAt: serverTimestamp(),
    };
    if (existing.exists()) {
      await updateDoc(ref, payload);
    } else {
      await setDoc(ref, { ...payload, createdAt: serverTimestamp() });
    }
    $('cls-actual').value = '';
    $('cls-notes').value = '';
    setSyncStatus('live');
    showToast(`Daily closing saved for ${dateKey}`);
  } catch (err) {
    reportError('Save closing failed', err);
  }
}

async function deleteClosing(dateKey) {
  if (!confirm(`Delete daily closing report for ${dateKey}?`)) return;
  try {
    await deleteDoc(clinicRefs().closingDoc(dateKey));
    setSyncStatus('live');
    showToast(`Closing ${dateKey} deleted`);
  } catch (err) {
    reportError('Delete closing failed', err);
  }
}

/* ─── Edit Desk Modal ─── */
function openDeskModal(deskId) {
  const desk = state.desks.find((d) => d.id === deskId);
  if (!desk) return;
  state.editingDeskId = deskId;
  $('dm-name').value = desk.name;
  $('dm-urdu').value = desk.urduName || '';
  $('dm-fee').value = desk.defaultFee != null ? desk.defaultFee : '';
  $('dm-commission').value = desk.commissionPercent != null ? desk.commissionPercent : 0;
  $('desk-modal').classList.remove('hidden');
}

async function saveDeskModal() {
  const id = state.editingDeskId;
  if (!id) return;
  const name = $('dm-name').value.trim().slice(0, 80);
  if (!name) { showToast('Room name cannot be empty'); return; }
  const feeRaw = $('dm-fee').value.trim();
  const commRaw = $('dm-commission').value.trim();
  const payload = {
    name,
    urduName: $('dm-urdu').value.trim().slice(0, 80),
    updatedAt: serverTimestamp(),
  };
  if (feeRaw === '') payload.defaultFee = deleteField();
  else payload.defaultFee = clampInt(feeRaw, 0, 1_000_000);
  if (commRaw === '') payload.commissionPercent = 0;
  else payload.commissionPercent = clampInt(commRaw, 0, 100);
  try {
    await updateDoc(clinicRefs().deskDoc(id), payload);
    $('desk-modal').classList.add('hidden');
    setSyncStatus('live');
    showToast(`Updated "${name}"`);
  } catch (err) {
    reportError('Update room failed', err);
  }
}

/* ─── Print Receipt, Excel CSV & Printable PDF Report ─── */
function printReceipt(token) {
  const win = window.open('', '_blank', 'width=360,height=560');
  if (!win) { showToast('Allow pop-ups to print receipt'); return; }
  const payText = formatPaymentLabel(token);
  const ahead = state.tokens.filter((t) => t.status === 'WAITING' && t.tokenNumber < token.tokenNumber).length;
  const orig = getEffectiveOriginalFee(token);
  const paid = getEffectivePaid(token);
  const due = getDueAmount(token);
  const refund = getEffectiveRefund(token);
  const billingLines = [];
  if (token.discountAmount > 0) {
    billingLines.push(`Orig Rs ${orig} · Disc -Rs ${token.discountAmount}${token.discountReason ? ' (' + escapeHtml(token.discountReason) + ')' : ''}`);
  }
  if (token.paymentStatus === 'PARTIAL') {
    billingLines.push(`Paid Rs ${paid} · Due Rs ${due}`);
  } else if (token.paymentStatus === 'REFUNDED' && refund > 0) {
    billingLines.push(`Refunded Rs ${refund}${token.refundReason ? ' (' + escapeHtml(token.refundReason) + ')' : ''}`);
  }
  win.document.write(`<!DOCTYPE html><html><head><title>Token #${token.tokenNumber}</title>
    <style>body{font-family:sans-serif;text-align:center;padding:18px;max-width:270px;margin:auto;border:1px dashed #333}
    .big{font-size:52px;font-weight:900;margin:6px 0}.pay{border:1px solid #333;padding:4px 10px;display:inline-block;margin-top:8px;font-weight:700;font-size:12px}
    .meta{font-size:11px;color:#444;margin-top:5px}hr{border:none;border-top:1px dashed #999;margin:10px 0}</style></head>
    <body onload="window.print();setTimeout(()=>window.close(),300)">
    <div style="font-size:13px;font-weight:800;letter-spacing:1px">${escapeHtml(state.settings.clinicName.toUpperCase())}</div>
    <hr/><div style="font-size:12px;color:#555">TOKEN NUMBER</div>
    <div class="big">#${token.tokenNumber}</div>
    ${token.patientName ? `<div style="font-size:15px;font-weight:700">${escapeHtml(token.patientName)}</div>` : ''}
    ${formatPatientAgeGender(token) ? `<div class="meta">${escapeHtml(formatPatientAgeGender(token))}</div>` : ''}
    ${token.patientPhone ? `<div class="meta">Tel: ${escapeHtml(token.patientPhone)}</div>` : ''}
    <div style="font-size:15px;font-weight:700;margin-top:6px">${escapeHtml(token.deskName)}</div>
    <div style="font-size:12px;color:#555">${escapeHtml(token.category)}</div>
    <div class="pay">${escapeHtml(payText)}</div>
    ${billingLines.map((l) => `<div class="meta">${l}</div>`).join('')}
    <hr/>
    <div style="font-size:11px;color:#555">${escapeHtml(new Date(token.issuedAtMillis).toLocaleString())}</div>
    <div style="font-size:12px;font-weight:700;margin-top:4px">Patients ahead: ${ahead}</div>
    </body></html>`);
  win.document.close();
}

function csvCell(v) {
  return `"${String(v ?? '').replaceAll('"', '""')}"`;
}

function exportPaymentsCsv() {
  const { tokens, expenses, summary, doctorShares } = getFilteredPeriodData();
  const lines = [
    '\uFEFFCLINIC QUEUE - FINANCIAL REPORT',
    `Clinic,${csvCell(state.settings.clinicName)}`,
    `Period,${csvCell(summary.rangeLabel)}`,
    '',
    'SUMMARY,AMOUNT (PKR)',
    `Total Tokens,${summary.tokenCount}`,
    `Gross Collected,${summary.grossCollected}`,
    `Total Refunds,${summary.totalRefunds}`,
    `Net Collected,${summary.netCollected}`,
    `Total Discounts,${summary.totalDiscounts}`,
    `Pending Dues,${summary.pendingDues}`,
    `Total Expenses,${summary.totalExpenses}`,
    `Net Profit,${summary.netProfit}`,
    `Cash Collected,${summary.cashCollected}`,
    `Easypaisa Collected,${summary.easypaisaCollected}`,
    `JazzCash Collected,${summary.jazzcashCollected}`,
    `Card Collected,${summary.cardCollected}`,
    `Cash Refunds,${summary.cashRefunds}`,
    `Cash Expenses,${summary.cashExpenses}`,
    '',
    'DOCTOR / ROOM COMMISSION SHARE',
    'Room,Category,Total Patients,Completed,Gross PKR,Refunds PKR,Net Collected PKR,Share %,Doctor Share PKR,Clinic Share PKR',
    ...doctorShares.map((r) => [
      csvCell(r.deskName), csvCell(r.category), r.totalPatients, r.completedCount,
      r.grossCollected, r.refunds, r.netCollected, r.commissionPercent, r.doctorShare, r.clinicShare,
    ].join(',')),
    '',
    'TOKENS & PAYMENTS LEDGER',
    'Token #,Patient,Age,Gender,Phone,Category,Room,Queue Status,Original Fee,Discount,Discount Reason,Net Fee,Paid,Due,Refund,Refund Reason,Payment Status,Method,Issued At',
    ...tokens.map((t) => [
      t.tokenNumber, csvCell(t.patientName), csvCell(t.patientAge), csvCell(t.patientGender), csvCell(t.patientPhone), csvCell(t.category), csvCell(t.deskName), t.status,
      getEffectiveOriginalFee(t), t.discountAmount || 0, csvCell(t.discountReason), t.feeAmount,
      getEffectivePaid(t), getDueAmount(t), getEffectiveRefund(t), csvCell(t.refundReason),
      t.paymentStatus, t.paymentMethod, csvCell(new Date(t.issuedAtMillis).toISOString()),
    ].join(',')),
    '',
    'EXPENSES (CASHBOOK)',
    'Date,Title,Category,Method,Amount PKR,Notes',
    ...expenses.slice().reverse().map((e) => [
      csvCell(new Date(e.spentAtMillis).toISOString()), csvCell(e.title),
      csvCell(EXPENSE_LABELS[e.category] || e.category), e.paymentMethod, e.amount, csvCell(e.notes),
    ].join(',')),
  ];
  const blob = new Blob([lines.join('\n')], { type: 'text/csv;charset=utf-8;' });
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = `clinic-report-${todayDateKey()}.csv`;
  a.click();
  showToast('Excel CSV report downloaded');
}

function printFinancialReport() {
  const { tokens, expenses, summary, doctorShares } = getFilteredPeriodData();
  const dues = tokens.filter((t) => getDueAmount(t) > 0);
  const latestClosing = state.closings[0] || null;
  const win = window.open('', '_blank', 'width=900,height=700');
  if (!win) { showToast('Allow pop-ups to print / save PDF report'); return; }

  const shareRows = doctorShares.length
    ? doctorShares.map((r) => `<tr>
        <td>${escapeHtml(r.deskName)}</td>
        <td class="num">${r.totalPatients} (${r.completedCount})</td>
        <td class="num">Rs ${r.grossCollected}</td>
        <td class="num">Rs ${r.refunds}</td>
        <td class="num">${r.commissionPercent}%</td>
        <td class="num"><strong>Rs ${r.doctorShare}</strong></td>
        <td class="num">Rs ${r.clinicShare}</td>
      </tr>`).join('')
    : '<tr><td colspan="7" class="muted">No room activity in this period</td></tr>';

  const duesRows = dues.length
    ? dues.map((t) => `<tr>
        <td>#${t.tokenNumber}</td>
        <td>${escapeHtml(t.patientName || 'Walk-in')}</td>
        <td>${escapeHtml(t.deskName)}</td>
        <td class="num">Rs ${getEffectivePaid(t)} / ${t.feeAmount}</td>
        <td class="num"><strong>Rs ${getDueAmount(t)}</strong></td>
      </tr>`).join('')
    : '<tr><td colspan="5" class="muted">No pending dues</td></tr>';

  const expRows = expenses.length
    ? expenses.map((e) => `<tr>
        <td>${escapeHtml(formatDateTime(e.spentAtMillis))}</td>
        <td>${escapeHtml(e.title)}</td>
        <td>${escapeHtml(EXPENSE_LABELS[e.category] || e.category)}</td>
        <td>${escapeHtml(e.paymentMethod)}</td>
        <td class="num">Rs ${e.amount}</td>
      </tr>`).join('')
    : '<tr><td colspan="5" class="muted">No expenses recorded</td></tr>';

  const closingHtml = latestClosing ? `
    <h3>Latest Cashbook Closing (${escapeHtml(latestClosing.dateKey)})</h3>
    <table>
      <tr><th>Opening Cash</th><th>Cash In</th><th>Cash Exp</th><th>Expected</th><th>Actual</th><th>Variance</th></tr>
      <tr>
        <td class="num">Rs ${latestClosing.openingCash}</td>
        <td class="num">Rs ${latestClosing.cashCollected}</td>
        <td class="num">Rs ${latestClosing.cashExpenses}</td>
        <td class="num"><strong>Rs ${latestClosing.expectedDrawerCash}</strong></td>
        <td class="num">Rs ${latestClosing.actualDrawerCash}</td>
        <td class="num"><strong>Rs ${latestClosing.variance}</strong></td>
      </tr>
    </table>
    ${latestClosing.notes ? `<p class="muted">Note: ${escapeHtml(latestClosing.notes)}</p>` : ''}
  ` : '';

  win.document.write(`<!DOCTYPE html><html><head><meta charset="utf-8"/>
    <title>${escapeHtml(state.settings.clinicName)} - Financial Report</title>
    <style>
      body{font-family:Arial,sans-serif;color:#0F172A;margin:24px;font-size:12px}
      h1{margin:0;font-size:20px;color:#165A8A}
      h3{margin:18px 0 8px;font-size:13px;color:#165A8A;border-bottom:1px solid #CBD5E1;padding-bottom:4px}
      .sub{color:#64748B;font-size:11px;margin-top:3px}
      .kpis{display:grid;grid-template-columns:repeat(6,1fr);gap:8px;margin:14px 0}
      .kpi{border:1px solid #CBD5E1;border-radius:6px;padding:10px;background:#F8FAFC}
      .kpi .lbl{font-size:9px;color:#64748B;text-transform:uppercase;font-weight:bold}
      .kpi .val{font-size:15px;font-weight:bold;margin-top:4px}
      table{width:100%;border-collapse:collapse;margin-top:6px}
      th,td{border:1px solid #CBD5E1;padding:6px 8px;text-align:left}
      th{background:#E8F4FC;font-size:11px;color:#165A8A}
      .num{text-align:right;font-family:monospace}
      .muted{color:#64748B}
    </style></head>
    <body onload="window.print()">
      <h1>${escapeHtml(state.settings.clinicName)}</h1>
      <div class="sub">Financial Summary Report · Period: <strong>${escapeHtml(summary.rangeLabel)}</strong> · Generated: ${escapeHtml(new Date().toLocaleString())}</div>
      <div class="kpis">
        <div class="kpi"><div class="lbl">Net Collected</div><div class="val">Rs ${summary.netCollected}</div></div>
        <div class="kpi"><div class="lbl">Pending Dues</div><div class="val">Rs ${summary.pendingDues}</div></div>
        <div class="kpi"><div class="lbl">Discounts</div><div class="val">Rs ${summary.totalDiscounts}</div></div>
        <div class="kpi"><div class="lbl">Refunds</div><div class="val">Rs ${summary.totalRefunds}</div></div>
        <div class="kpi"><div class="lbl">Expenses</div><div class="val">Rs ${summary.totalExpenses}</div></div>
        <div class="kpi"><div class="lbl">Net Profit</div><div class="val">Rs ${summary.netProfit}</div></div>
      </div>
      <h3>Payment Method Breakdown</h3>
      <table>
        <tr><th>Cash</th><th>Easypaisa</th><th>JazzCash</th><th>Card</th><th>Cash Refunds</th><th>Total Tokens</th></tr>
        <tr>
          <td class="num">Rs ${summary.cashCollected}</td>
          <td class="num">Rs ${summary.easypaisaCollected}</td>
          <td class="num">Rs ${summary.jazzcashCollected}</td>
          <td class="num">Rs ${summary.cardCollected}</td>
          <td class="num">Rs ${summary.cashRefunds}</td>
          <td class="num">${summary.tokenCount}</td>
        </tr>
      </table>
      <h3>Doctor / Room Commission Share</h3>
      <table>
        <tr><th>Doctor / Room</th><th class="num">Patients (Done)</th><th class="num">Gross</th><th class="num">Refunds</th><th class="num">Share %</th><th class="num">Doctor Share</th><th class="num">Clinic Share</th></tr>
        ${shareRows}
      </table>
      <h3>Pending Dues (${dues.length})</h3>
      <table>
        <tr><th>Token</th><th>Patient</th><th>Room</th><th class="num">Paid / Fee</th><th class="num">Due</th></tr>
        ${duesRows}
      </table>
      <h3>Expenses / Cashbook (${expenses.length})</h3>
      <table>
        <tr><th>Date</th><th>Title</th><th>Category</th><th>Method</th><th class="num">Amount</th></tr>
        ${expRows}
      </table>
      ${closingHtml}
    </body></html>`);
  win.document.close();
}

/* ─── Renderers ─── */
function renderClosingPreview() {
  const dateKey = $('cls-date').value || todayDateKey();
  const opening = Number($('cls-opening').value || 0);
  const actualRaw = $('cls-actual').value.trim();
  const rec = buildDailyClosing(dateKey, opening, Number(actualRaw || 0));
  $('cls-cash-in').textContent = `Rs ${rec.cashCollected}`;
  $('cls-cash-refunds').textContent = `- Rs ${rec.cashRefunds}`;
  $('cls-cash-exp').textContent = `- Rs ${rec.cashExpenses}`;
  $('cls-digital-in').textContent = `Rs ${rec.easypaisaCollected + rec.jazzcashCollected + rec.cardCollected}`;
  $('cls-expected').textContent = `Rs ${rec.expectedDrawerCash}`;

  const banner = $('cls-variance-banner');
  if (actualRaw === '') {
    banner.classList.add('hidden');
  } else {
    banner.classList.remove('hidden', 'exact', 'excess', 'short');
    if (rec.variance === 0) {
      banner.classList.add('exact');
      banner.textContent = 'Exact Match (Variance Rs 0)';
    } else if (rec.variance > 0) {
      banner.classList.add('excess');
      banner.textContent = `Cash Excess: +Rs ${rec.variance}`;
    } else {
      banner.classList.add('short');
      banner.textContent = `Cash Short: -Rs ${-rec.variance}`;
    }
  }
}

function renderAll() {
  $('sidebar-clinic-name').textContent = state.settings.clinicName;
  $('tv-clinic-name').textContent = state.settings.clinicName.toUpperCase();
  $('cfg-next-num').textContent = state.settings.nextTokenNumber;

  const waiting = state.tokens.filter((t) => t.status === 'WAITING');
  const done = state.tokens.filter((t) => t.status === 'DONE');
  const noshow = state.tokens.filter((t) => t.status === 'NO_SHOW');
  const serving = state.tokens.find((t) => t.status === 'SERVING');

  // Topbar shows overall live totals matching Android header
  const allSummary = summarizeAccounting('All', state.tokens, state.expenses);
  $('stat-waiting').textContent = waiting.length;
  $('stat-collected').textContent = `Rs ${allSummary.netCollected}`;
  $('stat-pending').textContent = `Rs ${allSummary.pendingDues}`;
  $('qf-waiting').textContent = waiting.length;
  $('qf-done').textContent = done.length;
  $('qf-noshow').textContent = noshow.length;

  // Period-filtered Accounts tab
  const { label, tokens: pTokens, expenses: pExpenses, summary: pSum, doctorShares } = getFilteredPeriodData();
  $('ledger-period-sub').textContent = label;
  $('rev-collected').textContent = `Rs ${pSum.netCollected}`;
  $('rev-methods-sub').textContent = `Cash Rs ${pSum.cashCollected} · Digital Rs ${pSum.digitalCollected}`;
  $('rev-pending').textContent = `Rs ${pSum.pendingDues}`;
  const pDuesCount = pTokens.filter((t) => getDueAmount(t) > 0).length;
  $('rev-pending-sub').textContent = `${pDuesCount} token(s) due`;
  $('subtab-dues-count').textContent = pDuesCount;
  $('rev-discounts').textContent = `Rs ${pSum.totalDiscounts}`;
  $('rev-refunds').textContent = `Rs ${pSum.totalRefunds}`;
  $('rev-refunds-sub').textContent = `${pSum.refundedCount} refunded`;
  $('rev-expenses').textContent = `Rs ${pSum.totalExpenses}`;
  $('rev-expenses-sub').textContent = `${pExpenses.length} cashbook items`;
  $('rev-profit').textContent = `Rs ${pSum.netProfit}`;
  const profitCard = $('kpi-profit-card');
  profitCard.classList.toggle('emerald', pSum.netProfit >= 0);
  profitCard.classList.toggle('crimson', pSum.netProfit < 0);

  // Serving card
  if (serving) {
    const servingMetaParts = [serving.deskName];
    if (serving.patientName) servingMetaParts.push(serving.patientName);
    const ag = formatPatientAgeGender(serving);
    if (ag) servingMetaParts.push(ag);
    $('serving-number').textContent = `#${serving.tokenNumber}`;
    $('serving-meta').textContent = servingMetaParts.join(' · ');
    $('serving-payment').textContent = formatPaymentLabel(serving);
    $('serving-payment').style.color = serving.paymentStatus === 'PAID' ? '#059669' : serving.paymentStatus === 'REFUNDED' ? '#DC2626' : (serving.paymentStatus === 'PENDING' || serving.paymentStatus === 'PARTIAL') ? '#D97706' : '#2E93CF';
    $('serving-write-rx-btn').disabled = false;
  } else {
    $('serving-number').textContent = '—';
    $('serving-meta').textContent = 'No patient currently at desk';
    $('serving-payment').textContent = '';
    $('serving-write-rx-btn').disabled = false;
  }
  renderRxHistory();

  // Queue list
  const search = $('queue-search').value.trim().toLowerCase();
  const baseList = state.queueFilter === 'WAITING' ? waiting : state.queueFilter === 'DONE' ? done.slice().reverse() : noshow.slice().reverse();
  const filtered = !search ? baseList : baseList.filter((t) =>
    String(t.tokenNumber).includes(search) ||
    t.patientName.toLowerCase().includes(search) ||
    (t.patientPhone || '').toLowerCase().includes(search) ||
    t.deskName.toLowerCase().includes(search)
  );
  const qEl = $('queue-list');
  if (!filtered.length) {
    qEl.innerHTML = '<div class="empty-msg">No tokens in this list.</div>';
  } else {
    qEl.innerHTML = filtered.map((t) => {
      const numCls = t.status === 'DONE' ? 'done' : t.status === 'NO_SHOW' ? 'noshow' : '';
      const payCls = t.paymentStatus.toLowerCase();
      const due = getDueAmount(t);
      const patientExtra = [formatPatientAgeGender(t), t.patientPhone].filter(Boolean).join(' · ');
      return `<div class="q-item">
        <div class="q-left">
          <div class="q-num ${numCls}">#${t.tokenNumber}</div>
          <div>
            <div class="q-title">${escapeHtml(t.deskName)}${t.patientName ? ' · ' + escapeHtml(t.patientName) : ''}</div>
            ${patientExtra ? `<div class="q-sub" style="color:#2E93CF;font-weight:600">${escapeHtml(patientExtra)}</div>` : ''}
            <div class="q-sub">${escapeHtml(t.category)} · ${formatTime(t.issuedAtMillis)}</div>
            <span class="pay-tag ${payCls}" data-pay="${t.id}">${escapeHtml(formatPaymentLabel(t))}</span>
          </div>
        </div>
        <div class="q-actions">
          ${due > 0 ? `<button class="btn btn-emerald" data-collectfull="${t.id}">Collect Rs ${due}</button>` : ''}
          ${t.status === 'WAITING' ? `<button class="btn btn-outline" data-noshow="${t.id}">Skip</button>` : ''}
          ${t.status === 'NO_SHOW' ? `<button class="btn btn-outline" data-recall="${t.id}">Recall</button>` : ''}
          <button class="btn btn-primary" data-call="${t.id}">Call</button>
        </div>
      </div>`;
    }).join('');
  }

  // Payments Ledger & Dues Table
  const payFilter = $('pay-filter-select').value;
  const pList = pTokens.slice().reverse().filter((t) => {
    if (payFilter === 'ALL') return true;
    if (payFilter === 'DUES') return getDueAmount(t) > 0;
    return t.paymentStatus === payFilter;
  });
  $('payments-tbody').innerHTML = pList.length ? pList.map((t) => {
    const due = getDueAmount(t);
    const paid = getEffectivePaid(t);
    const refund = getEffectiveRefund(t);
    const pMeta = [formatPatientAgeGender(t), t.patientPhone].filter(Boolean).join(' · ');
    return `<tr>
      <td class="mono"><strong>#${t.tokenNumber}</strong><div class="q-sub">${formatTime(t.issuedAtMillis)}</div></td>
      <td>${escapeHtml(t.patientName || '—')}${pMeta ? `<div class="q-sub">${escapeHtml(pMeta)}</div>` : ''}</td>
      <td>${escapeHtml(t.deskName)}</td>
      <td class="num">Rs ${t.feeAmount}${t.discountAmount > 0 ? `<div class="q-sub" title="${escapeHtml(t.discountReason)}">-${t.discountAmount} disc</div>` : ''}</td>
      <td class="num">Rs ${paid}${due > 0 ? `<div style="color:var(--amber);font-size:11px;font-weight:700">Due ${due}</div>` : ''}${refund > 0 ? `<div style="color:var(--crimson);font-size:11px;font-weight:700">Ref ${refund}</div>` : ''}</td>
      <td><span class="pay-tag ${t.paymentStatus.toLowerCase()}" data-pay="${t.id}">${escapeHtml(t.paymentStatus)}${(t.paymentStatus === 'PAID' || t.paymentStatus === 'PARTIAL' || t.paymentStatus === 'REFUNDED') ? ' · ' + escapeHtml(t.paymentMethod) : ''}</span></td>
      <td>
        <div class="row-actions">
          ${due > 0 ? `<button class="btn btn-emerald" style="padding:5px 9px;font-size:12px" data-collectfull="${t.id}">Collect</button>` : ''}
          <button class="btn btn-outline" style="padding:5px 9px;font-size:12px" data-pay="${t.id}">Edit</button>
        </div>
      </td>
    </tr>`;
  }).join('') : '<tr><td colspan="7" class="empty-msg">No payment records in this period.</td></tr>';

  // Expenses Table
  $('exp-list-total').textContent = `Rs ${pSum.totalExpenses}`;
  $('expenses-tbody').innerHTML = pExpenses.length ? pExpenses.map((e) => `
    <tr>
      <td class="mono">${escapeHtml(formatDateTime(e.spentAtMillis))}</td>
      <td><strong>${escapeHtml(e.title)}</strong></td>
      <td>${escapeHtml(EXPENSE_LABELS[e.category] || e.category)}</td>
      <td>${escapeHtml(e.paymentMethod)}</td>
      <td class="num" style="color:var(--crimson);font-weight:700">Rs ${e.amount}</td>
      <td>${escapeHtml(e.notes || '—')}</td>
      <td><button class="btn btn-outline" style="padding:5px 9px;font-size:12px" data-delexp="${e.id}">Delete</button></td>
    </tr>
  `).join('') : '<tr><td colspan="7" class="empty-msg">No expenses recorded in this period.</td></tr>';

  // Saved Closings Table
  $('closings-tbody').innerHTML = state.closings.length ? state.closings.map((c) => `
    <tr>
      <td class="mono"><strong>${escapeHtml(c.dateKey)}</strong></td>
      <td class="num">Rs ${c.openingCash}</td>
      <td class="num">Rs ${c.cashCollected}</td>
      <td class="num">Rs ${c.cashExpenses}</td>
      <td class="num"><strong>Rs ${c.expectedDrawerCash}</strong></td>
      <td class="num">Rs ${c.actualDrawerCash}</td>
      <td class="num" style="font-weight:700;color:${c.variance === 0 ? 'var(--emerald)' : c.variance > 0 ? 'var(--blue)' : 'var(--crimson)'}">${c.variance >= 0 ? '+Rs ' + c.variance : '-Rs ' + (-c.variance)}</td>
      <td><button class="btn btn-outline" style="padding:5px 9px;font-size:12px" data-delclosing="${escapeHtml(c.dateKey)}">Delete</button></td>
    </tr>
  `).join('') : '<tr><td colspan="8" class="empty-msg">No daily closings saved yet.</td></tr>';

  // Doctor Commission Share Table
  $('doctor-shares-tbody').innerHTML = doctorShares.length ? doctorShares.map((r) => `
    <tr>
      <td><strong>${escapeHtml(r.deskName)}</strong></td>
      <td>${escapeHtml(r.category)}</td>
      <td class="num">${r.totalPatients} (${r.completedCount})</td>
      <td class="num">Rs ${r.grossCollected}</td>
      <td class="num" style="color:${r.refunds > 0 ? 'var(--crimson)' : 'var(--muted)'}">Rs ${r.refunds}</td>
      <td class="num" style="color:var(--blue);font-weight:700">Rs ${r.netCollected}</td>
      <td class="num">${r.commissionPercent}%</td>
      <td class="num" style="color:var(--emerald);font-weight:700">Rs ${r.doctorShare}</td>
      <td class="num">Rs ${r.clinicShare}</td>
    </tr>
  `).join('') : '<tr><td colspan="9" class="empty-msg">No doctor/room activity in this period.</td></tr>';

  // TV Display
  $('tv-serving-num').textContent = serving ? serving.tokenNumber : '—';
  $('tv-serving-room').textContent = serving ? serving.deskName : 'Waiting for call...';
  $('tv-serving-patient').textContent = serving?.patientName || '';
  $('tv-waiting-count').textContent = waiting.length;
  const recent = done.slice().sort((a, b) => (b.calledAtMillis || 0) - (a.calledAtMillis || 0)).slice(0, 5);
  $('tv-recent-list').innerHTML = recent.length
    ? recent.map((t) => `<div class="tv-recent-item"><span class="mono">#${t.tokenNumber}</span><span>${escapeHtml(t.deskName)}</span></div>`).join('')
    : '<div class="empty-msg" style="color:#94A3B8">No previous calls yet</div>';

  renderClosingPreview();
  renderSlip();
  updateSyncMeta();
}

function renderDesks() {
  const opts = state.desks.map((d) => `<option value="${d.id}">${escapeHtml(d.name)} (${escapeHtml(d.category)})</option>`).join('');
  $('active-desk-select').innerHTML = opts;
  $('active-desk-select').value = String(getActiveDesk().id);
  $('issue-desk-select').innerHTML = opts;

  $('desks-list').innerHTML = state.desks.map((d) => `
    <div class="desk-row">
      <div>
        <strong>${escapeHtml(d.name)}</strong>
        <div class="q-sub">${escapeHtml(d.category)}${d.urduName ? ' · Urdu: ' + escapeHtml(d.urduName) : ''}${d.defaultFee != null ? ' · Fee: Rs ' + d.defaultFee : ''} · Share: ${d.commissionPercent ?? 0}%</div>
      </div>
      <div class="desk-actions">
        <button class="btn btn-outline" style="padding:6px 10px;font-size:12px" data-editdesk="${d.id}">Edit</button>
        ${state.desks.length > 1 ? `<button class="btn btn-outline" style="padding:6px 10px;font-size:12px" data-deldesk="${d.id}">Remove</button>` : ''}
      </div>
    </div>
  `).join('');
}

function renderSlip() {
  const token = state.tokens.find((t) => t.id === state.latestSlipTokenId) || state.tokens.filter((t) => t.status === 'WAITING').slice(-1)[0];
  if (!token) {
    $('slip-preview').innerHTML = '<div class="empty-msg">Issue a token to preview &amp; print its receipt slip.</div>';
    $('print-slip-btn').disabled = true;
    $('call-slip-btn').disabled = true;
    return;
  }
  const ahead = state.tokens.filter((t) => t.status === 'WAITING' && t.tokenNumber < token.tokenNumber).length;
  $('slip-preview').innerHTML = `
    <div class="slip-clinic">${escapeHtml(state.settings.clinicName)}</div>
    <div class="slip-big">#${token.tokenNumber}</div>
    ${token.patientName ? `<div style="font-weight:700;color:#2E93CF">${escapeHtml(token.patientName)}</div>` : ''}
    ${[formatPatientAgeGender(token), token.patientPhone ? 'Tel: ' + token.patientPhone : ''].filter(Boolean).length ? `<div class="q-sub">${escapeHtml([formatPatientAgeGender(token), token.patientPhone ? 'Tel: ' + token.patientPhone : ''].filter(Boolean).join(' · '))}</div>` : ''}
    <div style="font-weight:700;margin-top:4px">${escapeHtml(token.deskName)}</div>
    <div class="q-sub">${escapeHtml(token.category)} · ${formatTime(token.issuedAtMillis)}</div>
    <div class="slip-pay-badge">${escapeHtml(formatPaymentLabel(token))}</div>
    ${token.discountAmount > 0 ? `<div class="q-sub">Orig Rs ${getEffectiveOriginalFee(token)} · Disc -Rs ${token.discountAmount}${token.discountReason ? ' (' + escapeHtml(token.discountReason) + ')' : ''}</div>` : ''}
    <div class="q-sub">Patients ahead: <strong>${ahead}</strong></div>
  `;
  $('print-slip-btn').disabled = false;
  $('call-slip-btn').disabled = false;
  $('print-slip-btn').onclick = () => printReceipt(token);
  $('call-slip-btn').onclick = () => callTokenById(token.id);
}

function syncSettingsForm() {
  if (document.activeElement?.closest('#tab-settings')) return;
  $('cfg-clinic-name').value = state.settings.clinicName;
  $('cfg-fee-doctor').value = state.settings.defaultDoctorFee;
  $('cfg-fee-lab').value = state.settings.defaultLabFee;
  $('cfg-fee-pharmacy').value = state.settings.defaultPharmacyFee;
  $('cfg-voice-lang').value = state.settings.voiceLanguage;
  $('cfg-voice-speed').value = state.settings.voiceSpeed;
  $('cfg-speed-label').textContent = `${state.settings.voiceSpeed}x`;
  $('cfg-chime-enabled').checked = state.settings.chimeEnabled;
}

function updateIssueFeeDefault() {
  const desk = state.desks.find((d) => d.id === Number($('issue-desk-select').value));
  $('issue-fee-input').value = defaultFeeFor(state.issueCategory, desk);
  updateIssueBillingPreview();
}

/* ─── Wire Events ─── */
$('toggle-config-btn').onclick = () => {
  $('web-app-id-input').value = getSavedWebAppId();
  $('setup-notice').classList.toggle('hidden');
};
$('save-config-btn').onclick = () => {
  const val = $('web-app-id-input').value.trim();
  if (!val.includes(':web:')) {
    showAuthError('Please paste a valid Firebase Web App ID (contains ":web:").');
    return;
  }
  localStorage.setItem(STORAGE_APP_ID_KEY, val);
  showAuthError('');
  location.reload();
};
$('google-signin-btn').onclick = async () => {
  if (!state.auth) {
    $('setup-notice').classList.remove('hidden');
    showAuthError('Please enter your Firebase Web App ID first.');
    return;
  }
  try {
    showAuthError('');
    await signInWithPopup(state.auth, new GoogleAuthProvider());
  } catch (err) {
    showAuthError(`Sign-in error: ${err.message}`);
  }
};
$('signout-btn').onclick = () => signOut(state.auth);
$('force-refresh-btn').onclick = forceRefreshFromServer;
$('sync-retry-btn').onclick = forceRefreshFromServer;
$('user-uid').onclick = async () => {
  if (!state.user?.uid) return;
  try {
    await navigator.clipboard.writeText(state.user.uid);
    showToast('Full Sync Account ID copied');
  } catch {
    showToast(`Account ID: ${state.user.uid}`);
  }
};

// Nav tabs
document.querySelectorAll('.nav-item').forEach((btn) => {
  btn.onclick = () => {
    const tab = btn.dataset.tab;
    document.querySelectorAll('.nav-item').forEach((b) => b.classList.toggle('active', b === btn));
    document.querySelectorAll('.tab-panel').forEach((p) => p.classList.toggle('hidden', p.id !== `tab-${tab}`));
    $('page-title').textContent = btn.textContent;
  };
});

// Report range chips & custom dates
document.querySelectorAll('#report-range-chips .chip').forEach((c) => {
  c.onclick = () => {
    state.reportRange = c.dataset.range;
    document.querySelectorAll('#report-range-chips .chip').forEach((x) => x.classList.toggle('active', x === c));
    $('custom-range-row').classList.toggle('hidden', state.reportRange !== 'CUSTOM');
    renderAll();
  };
});
$('report-from-date').onchange = (e) => { state.customFrom = e.target.value; renderAll(); };
$('report-to-date').onchange = (e) => { state.customTo = e.target.value; renderAll(); };

// Payments sub-tabs
document.querySelectorAll('.subtab-btn').forEach((btn) => {
  btn.onclick = () => {
    state.paySubTab = btn.dataset.paysub;
    document.querySelectorAll('.subtab-btn').forEach((b) => b.classList.toggle('active', b === btn));
    $('paysub-ledger').classList.toggle('hidden', state.paySubTab !== 'ledger');
    $('paysub-cashbook').classList.toggle('hidden', state.paySubTab !== 'cashbook');
    $('paysub-doctors').classList.toggle('hidden', state.paySubTab !== 'doctors');
  };
});

// Call controls
$('active-desk-select').onchange = async (e) => {
  try {
    await upsertSettings({ activeDeskId: Number(e.target.value) });
    setSyncStatus('live');
  } catch (err) {
    reportError('Change room failed', err);
  }
};
$('call-next-btn').onclick = callNext;
$('call-again-btn').onclick = callAgain;
$('mark-done-btn').onclick = () => updateCurrentStatus('DONE');
$('mark-noshow-btn').onclick = () => updateCurrentStatus('NO_SHOW');
$('call-specific-btn').onclick = callSpecificNumber;
$('queue-search').oninput = renderAll;
$('pay-filter-select').onchange = renderAll;
document.querySelectorAll('.seg-btn').forEach((btn) => {
  btn.onclick = () => {
    state.queueFilter = btn.dataset.qfilter;
    document.querySelectorAll('.seg-btn').forEach((b) => b.classList.toggle('active', b === btn));
    renderAll();
  };
});

// Delegated clicks for queue/payments/expenses/closings/desks
document.body.addEventListener('click', async (e) => {
  const t = e.target.closest('button, .pay-tag');
  if (!t) return;
  try {
    if (t.dataset.call) await callTokenById(Number(t.dataset.call));
    else if (t.dataset.noshow) {
      await updateDoc(clinicRefs().tokenDoc(t.dataset.noshow), { status: 'NO_SHOW', completedAtMillis: Date.now(), updatedAt: serverTimestamp() });
      setSyncStatus('live');
      showToast('Token marked No-Show');
    } else if (t.dataset.recall) {
      await updateDoc(clinicRefs().tokenDoc(t.dataset.recall), { status: 'WAITING', calledAtMillis: deleteField(), completedAtMillis: deleteField(), updatedAt: serverTimestamp() });
      setSyncStatus('live');
      showToast('Token returned to queue');
    } else if (t.dataset.collectfull) await collectFullDue(Number(t.dataset.collectfull));
    else if (t.dataset.pay) openPaymentModal(Number(t.dataset.pay));
    else if (t.dataset.delexp) await deleteExpense(Number(t.dataset.delexp));
    else if (t.dataset.delclosing) await deleteClosing(t.dataset.delclosing);
    else if (t.dataset.editdesk) openDeskModal(Number(t.dataset.editdesk));
    else if (t.dataset.deldesk && confirm('Remove this room?')) {
      await deleteDoc(clinicRefs().deskDoc(t.dataset.deldesk));
      setSyncStatus('live');
      showToast('Room removed');
    } else if (t.dataset.admExtend) {
      const [id, daysStr] = t.dataset.admExtend.split('|');
      await adminExtendLicense(id, Number(daysStr));
    } else if (t.dataset.admReset) {
      await adminResetDevice(t.dataset.admReset);
    } else if (t.dataset.admToggle) {
      await adminToggleBlock(t.dataset.admToggle);
    } else if (t.dataset.admEdit) {
      openAdminLicenseModal(t.dataset.admEdit);
    } else if (t.dataset.admCopyKey) {
      await copyText(t.dataset.admCopyKey, 'License key copied');
    } else if (t.dataset.admDelKey) {
      await adminDeleteKey(t.dataset.admDelKey);
    }
  } catch (err) {
    reportError('Action failed', err);
  }
});

// Issue form chips & live billing math
document.querySelectorAll('#issue-cat-chips .chip').forEach((c) => {
  c.onclick = () => {
    state.issueCategory = c.dataset.cat;
    document.querySelectorAll('#issue-cat-chips .chip').forEach((x) => x.classList.toggle('active', x === c));
    const match = state.desks.find((d) => d.category.toLowerCase() === state.issueCategory.toLowerCase());
    if (match) $('issue-desk-select').value = String(match.id);
    updateIssueFeeDefault();
  };
});
$('issue-desk-select').onchange = updateIssueFeeDefault;
$('issue-fee-input').oninput = updateIssueBillingPreview;
$('issue-discount-input').oninput = updateIssueBillingPreview;
$('issue-paid-now-input').oninput = updateIssueBillingPreview;
document.querySelectorAll('#issue-pay-status-chips .chip').forEach((c) => {
  c.onclick = () => {
    state.issuePayStatus = c.dataset.pstatus;
    document.querySelectorAll('#issue-pay-status-chips .chip').forEach((x) => x.classList.toggle('active', x === c));
    updateIssueBillingPreview();
  };
});
document.querySelectorAll('#issue-pay-method-chips .chip').forEach((c) => {
  c.onclick = () => {
    state.issuePayMethod = c.dataset.pmethod;
    document.querySelectorAll('#issue-pay-method-chips .chip').forEach((x) => x.classList.toggle('active', x === c));
  };
});
$('issue-form').onsubmit = (e) => { e.preventDefault(); issueToken(false); };
$('issue-and-print-btn').onclick = () => issueToken(true);
$('export-csv-btn').onclick = exportPaymentsCsv;
$('print-report-btn').onclick = printFinancialReport;

// Cashbook forms
$('expense-form').onsubmit = addExpense;
$('closing-form').onsubmit = saveDailyClosing;
$('cls-date').onchange = renderClosingPreview;
$('cls-opening').oninput = renderClosingPreview;
$('cls-actual').oninput = renderClosingPreview;

// Payment modal
$('modal-orig-fee-input').oninput = syncPaymentModalFields;
$('modal-discount-input').oninput = syncPaymentModalFields;
$('modal-status-select').onchange = syncPaymentModalFields;
$('modal-collect-full-btn').onclick = () => {
  if (state.editingPaymentTokenId) collectFullDue(state.editingPaymentTokenId);
};
$('modal-cancel-btn').onclick = () => $('payment-modal').classList.add('hidden');
$('modal-save-btn').onclick = savePaymentModal;

// Desk edit modal
$('dm-cancel-btn').onclick = () => $('desk-modal').classList.add('hidden');
$('dm-save-btn').onclick = saveDeskModal;

// Settings
$('cfg-voice-speed').oninput = (e) => { $('cfg-speed-label').textContent = `${e.target.value}x`; };
$('save-settings-btn').onclick = async () => {
  try {
    await upsertSettings({
      clinicName: $('cfg-clinic-name').value.trim().slice(0, 80) || 'My Clinic',
      defaultDoctorFee: Math.max(0, Math.round(Number($('cfg-fee-doctor').value || 0))),
      defaultLabFee: Math.max(0, Math.round(Number($('cfg-fee-lab').value || 0))),
      defaultPharmacyFee: Math.max(0, Math.round(Number($('cfg-fee-pharmacy').value || 0))),
      voiceLanguage: $('cfg-voice-lang').value,
      voiceSpeed: Math.min(1.4, Math.max(0.6, Number($('cfg-voice-speed').value || 0.95))),
      chimeEnabled: $('cfg-chime-enabled').checked,
    });
    setSyncStatus('live');
    showToast('Settings saved & synced live');
  } catch (err) {
    reportError('Save settings failed', err);
  }
};
$('test-voice-btn').onclick = () => {
  state.audioEnabled = true;
  const active = getActiveDesk();
  announceToken({ tokenNumber: Math.max(1, state.settings.nextTokenNumber - 1), deskName: active.name, urduDeskName: active.urduName });
};
$('reset-counter-only-btn').onclick = async () => {
  if (!confirm('Reset next token counter to #1?')) return;
  try {
    await upsertSettings({ nextTokenNumber: 1 });
    setSyncStatus('live');
    showToast('Token counter reset to #1');
  } catch (err) {
    reportError('Counter reset failed', err);
  }
};
$('reset-all-btn').onclick = async () => {
  if (!confirm('Delete ALL today\'s tokens & reset counter to #1? (Expenses & daily closings will remain saved.)')) return;
  try {
    const refs = clinicRefs();
    const snap = await getDocs(refs.tokensCol);
    const settingsSnap = await getDoc(refs.settingsDoc);
    const batch = writeBatch(state.db);
    snap.docs.forEach((d) => batch.delete(d.ref));
    if (settingsSnap.exists()) {
      batch.update(refs.settingsDoc, { nextTokenNumber: 1, updatedAt: serverTimestamp() });
    } else {
      batch.set(refs.settingsDoc, { ...state.settings, nextTokenNumber: 1, updatedAt: serverTimestamp() });
    }
    await batch.commit();
    setSyncStatus('live');
    showToast('Queue cleared & counter reset to #1');
  } catch (err) {
    reportError('Queue reset failed', err);
  }
};
$('add-desk-form').onsubmit = async (e) => {
  e.preventDefault();
  const name = $('new-desk-name').value.trim().slice(0, 80);
  if (!name) return;
  const id = genId();
  const feeRaw = $('new-desk-fee').value.trim();
  const commRaw = $('new-desk-commission').value.trim();
  const data = {
    deskId: id,
    name,
    urduName: $('new-desk-urdu').value.trim().slice(0, 80),
    category: $('new-desk-cat').value,
    commissionPercent: commRaw !== '' ? clampInt(commRaw, 0, 100) : 0,
    updatedAt: serverTimestamp(),
  };
  if (feeRaw !== '') data.defaultFee = Math.max(0, Math.round(Number(feeRaw)));
  try {
    await setDoc(clinicRefs().deskDoc(id), data);
    $('add-desk-form').reset();
    setSyncStatus('live');
    showToast(`Room "${name}" added`);
  } catch (err) {
    reportError('Add room failed', err);
  }
};

// TV Controls
$('tv-sound-btn').onclick = () => {
  state.audioEnabled = !state.audioEnabled;
  $('tv-sound-btn').textContent = state.audioEnabled ? 'Audio ON' : 'Enable Audio';
  if (state.audioEnabled) playChime();
};
$('tv-fullscreen-btn').onclick = () => {
  const board = $('tv-board');
  if (document.fullscreenElement) document.exitFullscreen();
  else board.requestFullscreen?.();
};

setInterval(() => {
  $('tv-clock').textContent = new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}, 1000);

/* ─── Admin Panel (Verified Admin Only) ─── */
const PRIMARY_ADMIN_EMAIL = 'adebutt51@gmail.com';

async function copyText(text, okMsg = 'Copied') {
  try {
    await navigator.clipboard.writeText(text);
    showToast(okMsg);
  } catch {
    showToast(text);
  }
}

function toMillis(ts) {
  if (!ts) return 0;
  if (typeof ts.toMillis === 'function') return ts.toMillis();
  if (typeof ts.seconds === 'number') return ts.seconds * 1000;
  const n = Number(ts);
  return Number.isFinite(n) ? n : 0;
}

function isLicenseExpired(lic) {
  return lic.expiresAtMillis > 0 && lic.expiresAtMillis < Date.now();
}

function formatDateShort(ms) {
  if (!ms) return '—';
  return new Date(ms).toLocaleDateString('en-GB', { day: '2-digit', month: 'short', year: 'numeric' });
}

function generateSecureCode() {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  const rand = (len) => {
    const arr = new Uint8Array(len);
    crypto.getRandomValues(arr);
    return Array.from(arr, (b) => chars[b % chars.length]).join('');
  };
  return `CQ-${rand(4)}-${rand(4)}`;
}

async function checkAndStartAdmin(user) {
  try {
    const emailMatch = user.emailVerified && String(user.email || '').toLowerCase() === PRIMARY_ADMIN_EMAIL;
    let isListed = false;
    if (!emailMatch) {
      const snap = await getDoc(doc(state.db, 'admins', user.uid));
      isListed = snap.exists();
    }
    if (emailMatch || isListed) {
      state.isAdmin = true;
      $('nav-admin-btn')?.classList.remove('hidden');
      startAdminListeners();
    }
  } catch {
    // Non-admin or lookup failed; keep Admin Panel hidden.
  }
}

function startAdminListeners() {
  if (!state.isAdmin || !state.db) return;
  state.unsubs.push(
    onSnapshot(collection(state.db, 'licenses'), (snap) => {
      state.adminLicenses = snap.docs.map((d) => {
        const data = d.data();
        return {
          id: d.id,
          userId: data.userId || d.id,
          email: data.email || '',
          clinicName: data.clinicName || 'Clinic',
          licenseKey: data.licenseKey || '',
          status: data.status || 'TRIAL',
          boundDeviceId: data.boundDeviceId || '',
          maxDevices: Number(data.maxDevices || 1),
          notes: data.notes || '',
          expiresAtMillis: toMillis(data.expiresAt),
          updatedAtMillis: toMillis(data.updatedAt),
        };
      }).sort((a, b) => b.updatedAtMillis - a.updatedAtMillis);
      renderAdminPanel();
    }, (err) => reportError('Admin licenses error', err))
  );

  state.unsubs.push(
    onSnapshot(collection(state.db, 'license_codes'), (snap) => {
      state.adminCodes = snap.docs.map((d) => {
        const data = d.data();
        return {
          code: d.id,
          clinicLabel: data.clinicLabel || '',
          durationDays: Number(data.durationDays || 30),
          used: Boolean(data.used),
          usedByUid: data.usedByUid || '',
          createdAtMillis: toMillis(data.createdAt),
        };
      }).sort((a, b) => b.createdAtMillis - a.createdAtMillis);
      renderAdminPanel();
    }, (err) => reportError('Admin keys error', err))
  );

  state.unsubs.push(
    onSnapshot(doc(state.db, 'app_config', 'latest'), (snap) => {
      if (snap.exists()) {
        const data = snap.data();
        state.adminUpdateConfig = {
          latestVersionCode: Number(data.latestVersionCode || 1),
          latestVersionName: data.latestVersionName || '1.0',
          githubRepo: data.githubRepo || '',
          apkUrl: data.apkUrl || '',
          releaseNotes: data.releaseNotes || '',
          forceUpdate: Boolean(data.forceUpdate),
        };
        if (!document.activeElement?.closest('#adm-update-form')) {
          $('adm-upd-code').value = state.adminUpdateConfig.latestVersionCode;
          $('adm-upd-name').value = state.adminUpdateConfig.latestVersionName;
          $('adm-upd-repo').value = state.adminUpdateConfig.githubRepo;
          $('adm-upd-url').value = state.adminUpdateConfig.apkUrl;
          $('adm-upd-notes').value = state.adminUpdateConfig.releaseNotes;
          $('adm-upd-force').checked = state.adminUpdateConfig.forceUpdate;
        }
        $('adm-upd-status').textContent = `Live: v${state.adminUpdateConfig.latestVersionName} (code ${state.adminUpdateConfig.latestVersionCode})`;
      }
    }, (err) => reportError('App config error', err))
  );
}

function renderAdminPanel() {
  if (!state.isAdmin) return;
  const activeCount = state.adminLicenses.filter((l) => l.status === 'ACTIVE' && !isLicenseExpired(l)).length;
  const trialCount = state.adminLicenses.filter((l) => l.status === 'TRIAL' && !isLicenseExpired(l)).length;
  const attentionCount = state.adminLicenses.filter((l) => l.status === 'BLOCKED' || l.status === 'EXPIRED' || isLicenseExpired(l)).length;
  const unusedKeys = state.adminCodes.filter((c) => !c.used).length;

  $('adm-kpi-total').textContent = state.adminLicenses.length;
  $('adm-kpi-active').textContent = activeCount;
  $('adm-kpi-trial').textContent = trialCount;
  $('adm-kpi-attention').textContent = attentionCount;
  $('adm-kpi-keys').textContent = unusedKeys;

  const q = ($('adm-search').value || '').trim().toLowerCase();
  const filter = $('adm-filter').value || 'ALL';
  const filtered = state.adminLicenses.filter((l) => {
    const expired = isLicenseExpired(l);
    const matchF = filter === 'ALL'
      || (filter === 'ACTIVE' && l.status === 'ACTIVE' && !expired)
      || (filter === 'TRIAL' && l.status === 'TRIAL' && !expired)
      || (filter === 'ATTENTION' && (l.status === 'BLOCKED' || l.status === 'EXPIRED' || expired));
    const matchQ = !q
      || l.clinicName.toLowerCase().includes(q)
      || l.email.toLowerCase().includes(q)
      || l.licenseKey.toLowerCase().includes(q)
      || l.boundDeviceId.toLowerCase().includes(q);
    return matchF && matchQ;
  });

  $('adm-licenses-tbody').innerHTML = filtered.length ? filtered.map((l) => {
    const expired = isLicenseExpired(l);
    const badgeCls = l.status === 'BLOCKED' ? 'blocked' : (expired || l.status === 'EXPIRED') ? 'expired' : l.status === 'ACTIVE' ? 'active' : 'trial';
    const badgeLabel = l.status === 'BLOCKED' ? 'BLOCKED' : (expired && l.status !== 'BLOCKED') ? `${l.status} (EXPIRED)` : l.status;
    return `<tr>
      <td><strong>${escapeHtml(l.clinicName)}</strong><div class="q-sub mono">${escapeHtml(l.licenseKey)}</div></td>
      <td>${escapeHtml(l.email || '—')}</td>
      <td><span class="status-badge ${badgeCls}">${escapeHtml(badgeLabel)}</span></td>
      <td class="mono">${escapeHtml(formatDateShort(l.expiresAtMillis))}</td>
      <td class="mono">${l.boundDeviceId ? escapeHtml(l.boundDeviceId.slice(0, 14)) : '<span class="q-sub">Unlocked</span>'}</td>
      <td>${l.maxDevices} dev${l.notes ? `<div class="q-sub">${escapeHtml(l.notes)}</div>` : ''}</td>
      <td>
        <div class="adm-actions">
          <button class="btn btn-emerald" data-adm-extend="${escapeHtml(l.id)}|30">+30d</button>
          <button class="btn btn-secondary" data-adm-extend="${escapeHtml(l.id)}|365">+1y</button>
          ${l.boundDeviceId ? `<button class="btn btn-outline" data-adm-reset="${escapeHtml(l.id)}">Reset Dev</button>` : ''}
          <button class="btn ${l.status === 'BLOCKED' ? 'btn-primary' : 'btn-crimson'}" data-adm-toggle="${escapeHtml(l.id)}">${l.status === 'BLOCKED' ? 'Unblock' : 'Block'}</button>
          <button class="btn btn-outline" data-adm-edit="${escapeHtml(l.id)}">Edit</button>
        </div>
      </td>
    </tr>`;
  }).join('') : '<tr><td colspan="7" class="empty-msg">No matching clinics found.</td></tr>';

  $('adm-keys-tbody').innerHTML = state.adminCodes.length ? state.adminCodes.map((c) => `
    <tr>
      <td class="mono"><strong>${escapeHtml(c.code)}</strong></td>
      <td>${escapeHtml(c.clinicLabel || '—')}</td>
      <td class="num">${c.durationDays}</td>
      <td><span class="status-badge ${c.used ? 'used' : 'unused'}">${c.used ? 'USED' : 'UNUSED'}</span></td>
      <td class="mono">${c.usedByUid ? escapeHtml(c.usedByUid.slice(0, 10)) : '—'}</td>
      <td>
        <div class="adm-actions">
          <button class="btn btn-outline" data-adm-copy-key="${escapeHtml(c.code)}">Copy</button>
          <button class="btn btn-crimson" data-adm-del-key="${escapeHtml(c.code)}">Delete</button>
        </div>
      </td>
    </tr>
  `).join('') : '<tr><td colspan="6" class="empty-msg">No license keys generated yet.</td></tr>';
}

async function adminExtendLicense(id, addDays) {
  const lic = state.adminLicenses.find((l) => l.id === id);
  if (!lic) return;
  const now = Date.now();
  const base = lic.expiresAtMillis > now ? lic.expiresAtMillis : now;
  const nextExp = base + addDays * 86_400_000;
  await updateDoc(doc(state.db, 'licenses', id), {
    expiresAt: Timestamp.fromMillis(nextExp),
    status: 'ACTIVE',
    updatedAt: serverTimestamp(),
  });
  showToast(`Extended ${lic.clinicName} by +${addDays} days`);
}

async function adminToggleBlock(id) {
  const lic = state.adminLicenses.find((l) => l.id === id);
  if (!lic) return;
  const next = lic.status === 'BLOCKED' ? 'ACTIVE' : 'BLOCKED';
  if (!confirm(`${next === 'BLOCKED' ? 'Block' : 'Unblock'} ${lic.clinicName}?`)) return;
  await updateDoc(doc(state.db, 'licenses', id), {
    status: next,
    updatedAt: serverTimestamp(),
  });
  showToast(`${lic.clinicName} marked ${next}`);
}

async function adminResetDevice(id) {
  const lic = state.adminLicenses.find((l) => l.id === id);
  if (!lic) return;
  if (!confirm(`Reset device lock for ${lic.clinicName}? They will be able to sign in on a new phone.`)) return;
  await updateDoc(doc(state.db, 'licenses', id), {
    boundDeviceId: '',
    updatedAt: serverTimestamp(),
  });
  showToast(`Device lock cleared for ${lic.clinicName}`);
}

function openAdminLicenseModal(id) {
  const lic = state.adminLicenses.find((l) => l.id === id);
  if (!lic) return;
  state.editingLicenseId = id;
  $('adm-modal-title').textContent = `Edit · ${lic.clinicName}`;
  $('adm-modal-sub').textContent = lic.email || lic.id;
  $('adm-lic-notes').value = lic.notes || '';
  $('adm-lic-maxdev').value = lic.maxDevices || 1;
  $('admin-lic-modal').classList.remove('hidden');
}

async function saveAdminLicenseModal() {
  const id = state.editingLicenseId;
  if (!id) return;
  const notes = ($('adm-lic-notes').value || '').trim().slice(0, 250);
  const maxDevices = clampInt($('adm-lic-maxdev').value, 1, 20);
  try {
    await updateDoc(doc(state.db, 'licenses', id), {
      notes,
      maxDevices,
      updatedAt: serverTimestamp(),
    });
    $('admin-lic-modal').classList.add('hidden');
    showToast('License details updated');
  } catch (err) {
    reportError('Update license failed', err);
  }
}

async function adminGenerateKey(e) {
  e.preventDefault();
  const label = ($('adm-key-label').value || '').trim().slice(0, 80);
  const days = clampInt($('adm-key-days').value, 1, 3650);
  const code = generateSecureCode();
  try {
    await setDoc(doc(state.db, 'license_codes', code), {
      clinicLabel: label,
      durationDays: days,
      used: false,
      usedByUid: '',
      createdByUid: state.user.uid,
      createdAt: serverTimestamp(),
    });
    state.adminGeneratedCode = code;
    $('adm-generated-code').textContent = code;
    $('adm-generated-banner').classList.remove('hidden');
    $('adm-key-label').value = '';
    showToast(`Generated key ${code} (${days} days)`);
  } catch (err) {
    reportError('Generate key failed', err);
  }
}

async function adminDeleteKey(code) {
  if (!confirm(`Delete license key ${code}?`)) return;
  await deleteDoc(doc(state.db, 'license_codes', code));
  showToast(`Deleted ${code}`);
}

async function adminPublishUpdate(e) {
  e.preventDefault();
  const code = clampInt($('adm-upd-code').value, 1, 100000);
  const name = ($('adm-upd-name').value || '').trim().slice(0, 32) || '1.1';
  const repo = ($('adm-upd-repo').value || '').trim().replace(/^https:\/\/github\.com\//i, '').replace(/\/+$/, '').slice(0, 120);
  const url = ($('adm-upd-url').value || '').trim().slice(0, 500);
  const notes = ($('adm-upd-notes').value || '').trim().slice(0, 400);
  const force = $('adm-upd-force').checked;

  if (!url && !repo) {
    showToast('Enter either GitHub repo (owner/repo) or HTTPS APK URL');
    return;
  }
  if (url && !url.startsWith('https://')) {
    showToast('APK URL must start with https://');
    return;
  }
  if (repo && !/^[a-zA-Z0-9._-]+\/[a-zA-Z0-9._-]+$/.test(repo)) {
    showToast('GitHub repo must be in owner/repo format');
    return;
  }

  try {
    await setDoc(doc(state.db, 'app_config', 'latest'), {
      latestVersionCode: code,
      latestVersionName: name,
      apkUrl: url,
      githubRepo: repo,
      releaseNotes: notes,
      forceUpdate: force,
      updatedByUid: state.user.uid,
      updatedAt: serverTimestamp(),
    });
    showToast(`Published update v${name} (code ${code})`);
  } catch (err) {
    reportError('Publish update failed', err);
  }
}

// Wire Admin Panel UI controls
document.querySelectorAll('[data-admsub]').forEach((btn) => {
  btn.onclick = () => {
    state.adminSubTab = btn.dataset.admsub;
    document.querySelectorAll('[data-admsub]').forEach((b) => b.classList.toggle('active', b === btn));
    $('admsub-licenses').classList.toggle('hidden', state.adminSubTab !== 'licenses');
    $('admsub-keys').classList.toggle('hidden', state.adminSubTab !== 'keys');
    $('admsub-updates').classList.toggle('hidden', state.adminSubTab !== 'updates');
  };
});
$('adm-search').oninput = renderAdminPanel;
$('adm-filter').onchange = renderAdminPanel;
$('adm-gen-key-form').onsubmit = adminGenerateKey;
$('adm-copy-generated-btn').onclick = () => {
  if (state.adminGeneratedCode) copyText(state.adminGeneratedCode, 'License key copied');
};
document.querySelectorAll('[data-keydays]').forEach((btn) => {
  btn.onclick = () => { $('adm-key-days').value = btn.dataset.keydays; };
});
$('adm-update-form').onsubmit = adminPublishUpdate;
$('adm-modal-cancel-btn').onclick = () => $('admin-lic-modal').classList.add('hidden');
$('adm-modal-save-btn').onclick = saveAdminLicenseModal;

/* ─── Prescription & Medicine Advisory (Synced + Thermal & Full-Page A4 PDF) ─── */
function getRxDraft() {
  const meds = state.rxDraftMeds.slice();
  const pendingName = ($('rx-med-name')?.value || '').trim();
  if (pendingName) {
    meds.push({
      name: pendingName.slice(0, 100),
      dosage: ($('rx-med-dosage')?.value || '').trim().slice(0, 60),
      frequency: ($('rx-med-freq')?.value || '1-0-1').trim().slice(0, 40),
      duration: ($('rx-med-duration')?.value || '5 Days').trim().slice(0, 40),
      instruction: ($('rx-med-inst')?.value || '').trim().slice(0, 120),
    });
  }
  const tokNum = clampInt($('rx-token-num-input')?.value || 0, 0, 999999);
  const existing = state.rxEditingId > 0 ? state.prescriptions.find((x) => x.id === state.rxEditingId) : null;
  return {
    id: state.rxEditingId || 0,
    tokenId: Math.max(0, Number(state.rxLinkedTokenId || 0)),
    tokenNumber: tokNum,
    deskId: getActiveDesk().id || 1,
    doctorName: ($('rx-doctor-input')?.value || '').trim().slice(0, 80) || getActiveDesk().name,
    patientName: ($('rx-patient-input')?.value || '').trim().slice(0, 100) || (tokNum > 0 ? `Token #${tokNum} Patient` : 'Patient'),
    patientAgeGender: ($('rx-age-gender-input')?.value || '').trim().slice(0, 40),
    vitals: ($('rx-vitals-input')?.value || '').trim().slice(0, 120),
    diagnosis: ($('rx-diagnosis-input')?.value || '').trim().slice(0, 300),
    medicines: meds.slice(0, 25),
    advisoryNotes: ($('rx-advisory-input')?.value || '').trim().slice(0, 800),
    labTests: ($('rx-labs-input')?.value || '').trim().slice(0, 300),
    followUpDate: ($('rx-followup-input')?.value || '').trim().slice(0, 40),
    issuedAtMillis: existing ? existing.issuedAtMillis : Date.now(),
  };
}

function buildRxShareText(rx) {
  const lines = [];
  lines.push(`*${state.settings.clinicName.toUpperCase()}*`);
  if (rx.doctorName) lines.push(`Doctor: ${rx.doctorName}`);
  lines.push(`Date: ${new Date(rx.issuedAtMillis).toLocaleString()}`);
  if (rx.tokenNumber > 0) lines.push(`Token #: ${rx.tokenNumber}`);
  lines.push(`Patient: ${rx.patientName}${rx.patientAgeGender ? ` (${rx.patientAgeGender})` : ''}`);
  if (rx.vitals) lines.push(`Vitals: ${rx.vitals}`);
  if (rx.diagnosis) lines.push(`Diagnosis: ${rx.diagnosis}`);
  lines.push('', '*Rx / Medicines:*');
  if (!rx.medicines.length) lines.push('— None listed —');
  rx.medicines.forEach((m, i) => {
    const meta = [m.dosage, m.frequency, m.duration].filter(Boolean).join(' · ');
    lines.push(`${i + 1}. ${m.name}${meta ? ` (${meta})` : ''}`);
    if (m.instruction) lines.push(`   ↳ ${m.instruction}`);
  });
  if (rx.labTests) lines.push('', `*Lab Tests:* ${rx.labTests}`);
  if (rx.advisoryNotes) lines.push('', '*Medicine Advisory / Advice:*', rx.advisoryNotes);
  if (rx.followUpDate) lines.push('', `*Follow-Up:* ${rx.followUpDate}`);
  lines.push('', 'Powered by ML Med Lab · Because We Care');
  return lines.join('\n');
}

function printRxThermalWindow(rx) {
  const win = window.open('', '_blank', 'width=360,height=720');
  if (!win) { showToast('Allow popups to print thermal receipt'); return; }
  const medsHtml = rx.medicines.length
    ? rx.medicines.map((m, i) => {
        const meta = [m.dosage, m.frequency, m.duration].filter(Boolean).join(' | ');
        return `<div class="med">
          <div class="med-name">${i + 1}. ${escapeHtml(m.name)}</div>
          ${meta ? `<div class="med-meta">${escapeHtml(meta)}</div>` : ''}
          ${m.instruction ? `<div class="med-inst">&rarr; ${escapeHtml(m.instruction)}</div>` : ''}
        </div>`;
      }).join('')
    : '<div class="muted">No medicines listed.</div>';

  const logoSrc = new URL('./medlab_logo.png', window.location.href).href;
  win.document.write(`<!DOCTYPE html><html><head><meta charset="utf-8"/>
    <title>Rx_Thermal_${rx.tokenNumber > 0 ? rx.tokenNumber : rx.id}</title>
    <style>
      @page{size:80mm auto;margin:2mm}
      *{box-sizing:border-box}
      body{font-family:'Courier New',Arial,sans-serif;color:#000;margin:0 auto;padding:8px 6px;max-width:74mm;font-size:11px;line-height:1.35}
      .center{text-align:center}.clinic{font-size:14px;font-weight:900;text-transform:uppercase}.sub{font-size:10px;font-weight:700}
      .tag{display:inline-block;border:1px solid #000;padding:2px 8px;font-weight:900;font-size:10px;margin:5px 0}
      hr{border:none;border-top:1px dashed #000;margin:7px 0}
      .row{display:flex;justify-content:space-between;gap:6px;font-size:10.5px}
      .sec{font-size:11px;font-weight:900;text-transform:uppercase;border-bottom:1px solid #000;padding-bottom:2px;margin:5px 0 3px}
      .med{padding:4px 0;border-bottom:1px dotted #555}.med:last-child{border-bottom:none}
      .med-name{font-weight:900;font-size:11.5px}.med-meta{font-size:10px;font-weight:700}.med-inst{font-size:10px}
      .box{border:1px dashed #000;padding:5px 6px;white-space:pre-wrap;font-size:10.5px}
      .muted{color:#333;font-size:10px}.footer{text-align:center;margin-top:8px;font-size:9.5px}
    </style></head><body onload="window.print()">
    <div class="center">
      <img src="${logoSrc}" alt="ML Med Lab" style="max-height:26px;max-width:150px;object-fit:contain;margin-bottom:4px" />
      <div class="clinic">${escapeHtml(state.settings.clinicName)}</div>
      ${rx.doctorName ? `<div class="sub">${escapeHtml(rx.doctorName)}</div>` : ''}
      <div class="tag">PRESCRIPTION / ADVISORY</div>
    </div>
    <hr/>
    <div class="row"><span><strong>Token:</strong> ${rx.tokenNumber > 0 ? '#' + rx.tokenNumber : 'Walk-in'}</span><span>${escapeHtml(new Date(rx.issuedAtMillis).toLocaleString())}</span></div>
    <div><strong>Patient:</strong> ${escapeHtml(rx.patientName)}${rx.patientAgeGender ? ` (${escapeHtml(rx.patientAgeGender)})` : ''}</div>
    ${rx.vitals ? `<div><strong>Vitals:</strong> ${escapeHtml(rx.vitals)}</div>` : ''}
    ${rx.diagnosis ? `<div><strong>Diagnosis:</strong> ${escapeHtml(rx.diagnosis)}</div>` : ''}
    <hr/>
    <div class="sec">&#8478; Medicines</div>
    ${medsHtml}
    ${rx.labTests ? `<div class="sec">Recommended Lab Tests</div><div style="white-space:pre-wrap">${escapeHtml(rx.labTests)}</div>` : ''}
    ${rx.advisoryNotes ? `<div class="sec">Medicine Advisory &amp; Advice</div><div class="box">${escapeHtml(rx.advisoryNotes)}</div>` : ''}
    ${rx.followUpDate ? `<hr/><div class="center"><strong>Follow-Up: ${escapeHtml(rx.followUpDate)}</strong></div>` : ''}
    <hr/>
    <div class="footer">
      <div style="margin-bottom:14px">Doctor Signature: ________________</div>
      <div><strong>Get Well Soon!</strong></div>
      <div>ML Med Lab &middot; Because We Care</div>
    </div>
    </body></html>`);
  win.document.close();
}

function printRxFullPageWindow(rx) {
  const win = window.open('', '_blank', 'width=920,height=980');
  if (!win) { showToast('Allow popups to print full-page PDF'); return; }
  const logoSrc = new URL('./medlab_logo.png', window.location.href).href;
  const rows = rx.medicines.length
    ? rx.medicines.map((m, i) => `<tr>
        <td style="text-align:center;font-weight:700">${i + 1}</td>
        <td><strong>${escapeHtml(m.name)}</strong>${m.dosage ? `<div class="sm">${escapeHtml(m.dosage)}</div>` : ''}</td>
        <td class="mono">${escapeHtml(m.frequency || '—')}</td>
        <td>${escapeHtml(m.duration || '—')}</td>
        <td>${escapeHtml(m.instruction || '—')}</td>
      </tr>`).join('')
    : '<tr><td colspan="5" style="text-align:center;color:#64748B;padding:16px">No medicines listed on this prescription.</td></tr>';

  win.document.write(`<!DOCTYPE html><html><head><meta charset="utf-8"/>
    <title>Prescription_${rx.tokenNumber > 0 ? rx.tokenNumber : rx.id}</title>
    <style>
      @page{size:A4;margin:12mm}
      *{box-sizing:border-box}
      body{font-family:Arial,'Segoe UI',sans-serif;color:#0F172A;margin:0;font-size:12.5px;line-height:1.45}
      .page{min-height:268mm;display:flex;flex-direction:column;border:1.5px solid #DCE8F2;border-radius:10px;overflow:hidden}
      .header{background:linear-gradient(135deg,#165A8A 0%,#2E93CF 100%);color:#fff;padding:18px 22px;display:flex;justify-content:space-between;align-items:center}
      .clinic{font-size:22px;font-weight:800}.doc{font-size:13px;opacity:.92;margin-top:3px;font-weight:600}
      .logo-box{background:#fff;padding:6px 12px;border-radius:8px;display:flex;align-items:center}
      .meta{display:grid;grid-template-columns:2fr 1.2fr 1fr 1.3fr;gap:10px;background:#F2F7FB;border-bottom:1.5px solid #DCE8F2;padding:12px 22px}
      .lbl{font-size:10px;font-weight:700;text-transform:uppercase;color:#64748B;letter-spacing:.5px}
      .val{font-size:13px;font-weight:700;margin-top:2px}
      .content{padding:18px 22px;flex:1}
      .info-row{display:grid;grid-template-columns:1fr 1fr;gap:14px;margin-bottom:16px}
      .card{border:1px solid #DCE8F2;background:#FAFCFE;border-radius:8px;padding:10px 14px}
      .card .lbl{color:#165A8A}
      .card .txt{margin-top:4px;white-space:pre-wrap}
      .rx-head{display:flex;align-items:baseline;gap:8px;border-bottom:2px solid #2E93CF;padding-bottom:5px;margin:8px 0}
      .rx-sym{font-size:28px;font-weight:900;color:#2E93CF;line-height:1}
      .rx-ttl{font-size:14px;font-weight:800;color:#165A8A;text-transform:uppercase;letter-spacing:.7px}
      table{width:100%;border-collapse:collapse;margin-top:6px}
      th{background:#E8F4FC;color:#165A8A;font-size:11px;text-transform:uppercase;padding:9px 10px;border:1px solid #B7DDF3;text-align:left}
      td{border:1px solid #DCE8F2;padding:9px 10px;vertical-align:top}
      .mono{font-family:'Courier New',monospace;font-weight:700}.sm{font-size:11px;color:#64748B;margin-top:2px}
      .adv{margin-top:18px;border:1.5px solid #2E93CF;background:#F2F7FB;border-radius:8px;padding:12px 14px}
      .adv-ttl{font-size:11px;font-weight:800;color:#165A8A;text-transform:uppercase;margin-bottom:5px}
      .follow{margin-top:14px;display:flex;justify-content:space-between;background:#ECFDF5;border:1px solid #A7F3D0;color:#065F46;border-radius:8px;padding:10px 14px;font-weight:700}
      .footer{border-top:1.5px solid #DCE8F2;padding:16px 22px;display:flex;justify-content:space-between;align-items:flex-end;background:#FAFCFE}
      .sig{text-align:center;min-width:190px}.sig-line{border-top:1.5px solid #0F172A;margin-top:32px;padding-top:5px;font-size:11.5px;font-weight:700}
      .foot-brand{font-size:11px;color:#64748B}
    </style></head><body onload="window.print()">
    <div class="page">
      <div class="header">
        <div>
          <div class="clinic">${escapeHtml(state.settings.clinicName)}</div>
          <div class="doc">${escapeHtml(rx.doctorName || 'Medical Consultation & Prescription')}</div>
        </div>
        <div class="logo-box"><img src="${logoSrc}" alt="ML Med Lab" style="max-height:44px;max-width:185px;object-fit:contain" /></div>
      </div>
      <div class="meta">
        <div><div class="lbl">Patient Name</div><div class="val">${escapeHtml(rx.patientName)}</div></div>
        <div><div class="lbl">Age / Gender</div><div class="val">${escapeHtml(rx.patientAgeGender || '—')}</div></div>
        <div><div class="lbl">Token #</div><div class="val mono">${rx.tokenNumber > 0 ? '#' + rx.tokenNumber : 'Walk-in'}</div></div>
        <div><div class="lbl">Date &amp; Time</div><div class="val">${escapeHtml(new Date(rx.issuedAtMillis).toLocaleString())}</div></div>
      </div>
      <div class="content">
        ${(rx.vitals || rx.diagnosis) ? `<div class="info-row">
          <div class="card"><div class="lbl">Clinical Vitals</div><div class="txt">${escapeHtml(rx.vitals || 'Not recorded')}</div></div>
          <div class="card"><div class="lbl">Symptoms / Diagnosis</div><div class="txt">${escapeHtml(rx.diagnosis || 'Not specified')}</div></div>
        </div>` : ''}
        <div class="rx-head"><span class="rx-sym">&#8478;</span><span class="rx-ttl">Prescribed Medicines</span></div>
        <table>
          <thead><tr><th style="width:38px;text-align:center">#</th><th>Medicine &amp; Strength</th><th style="width:95px">Frequency</th><th style="width:90px">Duration</th><th>Instructions / Timing</th></tr></thead>
          <tbody>${rows}</tbody>
        </table>
        ${rx.labTests ? `<div class="card" style="margin-top:16px"><div class="lbl">Recommended Laboratory Tests</div><div class="txt">${escapeHtml(rx.labTests)}</div></div>` : ''}
        ${rx.advisoryNotes ? `<div class="adv"><div class="adv-ttl">Medicine Advisory &amp; Patient Precautions</div><div style="white-space:pre-wrap">${escapeHtml(rx.advisoryNotes)}</div></div>` : ''}
        ${rx.followUpDate ? `<div class="follow"><span>Recommended Follow-Up Visit</span><span>${escapeHtml(rx.followUpDate)}</span></div>` : ''}
      </div>
      <div class="footer">
        <div class="foot-brand"><strong>Rx ID:</strong> #${rx.id}<br/>Clinic Queue &middot; <strong>ML Med Lab — Because We Care</strong></div>
        <div class="sig"><div class="sig-line">${escapeHtml(rx.doctorName || 'Authorized Doctor Signature')}</div></div>
      </div>
    </div></body></html>`);
  win.document.close();
}

function renderRxDraftMeds() {
  const list = $('rx-meds-list');
  if (!list) return;
  $('rx-med-count').textContent = state.rxDraftMeds.length;
  if (!state.rxDraftMeds.length) {
    list.innerHTML = '';
  } else {
    list.innerHTML = state.rxDraftMeds.map((m, i) => `
      <div class="rx-med-row">
        <div>
          <strong>${i + 1}. ${escapeHtml(m.name)}${m.dosage ? ' · ' + escapeHtml(m.dosage) : ''}</strong>
          <div class="q-sub">${escapeHtml([m.frequency, m.duration, m.instruction].filter(Boolean).join(' · '))}</div>
        </div>
        <button type="button" class="btn btn-outline" data-rxdelmed="${i}" style="padding:4px 8px;font-size:11px">Remove</button>
      </div>`).join('');
    list.querySelectorAll('[data-rxdelmed]').forEach((b) => {
      b.onclick = () => {
        state.rxDraftMeds.splice(Number(b.dataset.rxdelmed), 1);
        renderRxDraftMeds();
      };
    });
  }
  renderRxLivePreview();
}

function renderRxLivePreview() {
  const box = $('rx-live-preview');
  if (!box) return;
  const rx = getRxDraft();
  if (state.rxPreviewMode === 'thermal') {
    box.innerHTML = `<div class="rx-preview-thermal">
      <div style="text-align:center">
        <strong>${escapeHtml(state.settings.clinicName.toUpperCase())}</strong><br/>
        ${rx.doctorName ? `<span>${escapeHtml(rx.doctorName)}</span><br/>` : ''}
        <span style="display:inline-block;border:1px solid #000;padding:1px 6px;margin:4px 0;font-weight:700">RX / ADVISORY</span>
      </div>
      <div style="border-top:1px dashed #334155;margin:6px 0"></div>
      <div><strong>Token:</strong> ${rx.tokenNumber > 0 ? '#' + rx.tokenNumber : 'Walk-in'}</div>
      <div><strong>Patient:</strong> ${escapeHtml(rx.patientName)}${rx.patientAgeGender ? ' (' + escapeHtml(rx.patientAgeGender) + ')' : ''}</div>
      ${rx.vitals ? `<div><strong>Vitals:</strong> ${escapeHtml(rx.vitals)}</div>` : ''}
      ${rx.diagnosis ? `<div><strong>Dx:</strong> ${escapeHtml(rx.diagnosis)}</div>` : ''}
      <div style="border-top:1px dashed #334155;margin:6px 0"></div>
      <strong>&#8478; Medicines (${rx.medicines.length})</strong>
      ${rx.medicines.map((m, i) => `<div style="margin-top:4px"><strong>${i + 1}. ${escapeHtml(m.name)}</strong> ${escapeHtml([m.dosage, m.frequency, m.duration].filter(Boolean).join(' | '))}<br/><span>&rarr; ${escapeHtml(m.instruction)}</span></div>`).join('') || '<div class="muted">No medicines yet</div>'}
      ${rx.advisoryNotes ? `<div style="border:1px dashed #334155;padding:4px;margin-top:6px;white-space:pre-wrap">${escapeHtml(rx.advisoryNotes)}</div>` : ''}
      ${rx.followUpDate ? `<div style="text-align:center;margin-top:6px"><strong>Follow-Up: ${escapeHtml(rx.followUpDate)}</strong></div>` : ''}
    </div>`;
  } else {
    box.innerHTML = `<div class="rx-preview-a4">
      <div class="rx-preview-a4-head">
        <div><strong>${escapeHtml(state.settings.clinicName)}</strong><div style="font-size:11px;opacity:.9">${escapeHtml(rx.doctorName || 'Consultation')}</div></div>
        <img src="./medlab_logo.png" alt="ML Med Lab" class="rx-preview-a4-logo" />
      </div>
      <div class="rx-preview-a4-body">
        <div style="display:flex;justify-content:space-between;flex-wrap:wrap;gap:6px;margin-bottom:8px">
          <span><strong>Patient:</strong> ${escapeHtml(rx.patientName)} ${rx.patientAgeGender ? '(' + escapeHtml(rx.patientAgeGender) + ')' : ''}</span>
          <span class="mono"><strong>${rx.tokenNumber > 0 ? 'Token #' + rx.tokenNumber : 'Walk-in'}</strong></span>
        </div>
        ${rx.vitals ? `<div class="q-sub"><strong>Vitals:</strong> ${escapeHtml(rx.vitals)}</div>` : ''}
        ${rx.diagnosis ? `<div class="q-sub" style="margin-bottom:8px"><strong>Diagnosis:</strong> ${escapeHtml(rx.diagnosis)}</div>` : ''}
        <div style="font-weight:800;color:var(--indigo);border-bottom:2px solid var(--blue);padding-bottom:2px;margin-bottom:6px">&#8478; Prescribed Medicines</div>
        ${rx.medicines.map((m, i) => `<div style="padding:3px 0;border-bottom:1px solid var(--border)"><strong>${i + 1}. ${escapeHtml(m.name)}</strong> ${escapeHtml(m.dosage)} — <span class="mono">${escapeHtml(m.frequency)}</span> · ${escapeHtml(m.duration)} <span class="q-sub">(${escapeHtml(m.instruction)})</span></div>`).join('') || '<div class="q-sub">No medicines added yet.</div>'}
        ${rx.advisoryNotes ? `<div style="margin-top:8px;padding:6px 8px;background:var(--blue-soft);border-left:3px solid var(--blue);white-space:pre-wrap;font-size:11px"><strong>Advisory:</strong> ${escapeHtml(rx.advisoryNotes)}</div>` : ''}
        ${rx.followUpDate ? `<div style="margin-top:6px;font-weight:700;color:var(--emerald);font-size:11px">Follow-Up: ${escapeHtml(rx.followUpDate)}</div>` : ''}
      </div>
    </div>`;
  }
}

function renderRxHistory() {
  const list = $('rx-history-list');
  if (!list) return;
  const q = ($('rx-search')?.value || '').trim().toLowerCase();
  const filtered = !q ? state.prescriptions : state.prescriptions.filter((rx) =>
    rx.patientName.toLowerCase().includes(q) ||
    rx.diagnosis.toLowerCase().includes(q) ||
    rx.doctorName.toLowerCase().includes(q) ||
    (rx.tokenNumber > 0 && String(rx.tokenNumber).includes(q))
  );
  $('rx-history-count').textContent = filtered.length;
  if (!filtered.length) {
    list.innerHTML = '<div class="empty-msg">No saved prescriptions yet.</div>';
    return;
  }
  list.innerHTML = filtered.map((rx) => `<div class="q-item">
    <div class="q-left">
      <div class="q-num">${rx.tokenNumber > 0 ? '#' + rx.tokenNumber : 'Rx'}</div>
      <div>
        <div class="q-title">${escapeHtml(rx.patientName)}${rx.patientAgeGender ? ' (' + escapeHtml(rx.patientAgeGender) + ')' : ''}</div>
        <div class="q-sub">${escapeHtml(rx.doctorName)} · ${rx.medicines.length} med(s) · ${formatTime(rx.issuedAtMillis)}</div>
        ${rx.diagnosis ? `<div class="q-sub">Dx: ${escapeHtml(rx.diagnosis)}</div>` : ''}
      </div>
    </div>
    <div class="q-actions">
      <button type="button" class="btn btn-outline" data-rxedit="${rx.id}">Edit</button>
      <button type="button" class="btn btn-secondary" data-rxthermal="${rx.id}">Thermal</button>
      <button type="button" class="btn btn-dark" data-rxa4="${rx.id}">A4 PDF</button>
      <button type="button" class="btn btn-crimson" data-rxdel="${rx.id}">Del</button>
    </div>
  </div>`).join('');

  list.querySelectorAll('[data-rxedit]').forEach((b) => {
    b.onclick = () => {
      const rx = state.prescriptions.find((x) => x.id === Number(b.dataset.rxedit));
      if (!rx) return;
      state.rxEditingId = rx.id;
      state.rxLinkedTokenId = rx.tokenId || 0;
      $('rx-form-heading').textContent = 'Edit Prescription';
      $('rx-linked-badge').textContent = rx.tokenNumber > 0 ? `Linked to Token #${rx.tokenNumber}` : 'Walk-in prescription';
      $('rx-doctor-input').value = rx.doctorName;
      $('rx-token-num-input').value = rx.tokenNumber > 0 ? rx.tokenNumber : '';
      $('rx-patient-input').value = rx.patientName;
      $('rx-age-gender-input').value = rx.patientAgeGender;
      $('rx-vitals-input').value = rx.vitals;
      $('rx-diagnosis-input').value = rx.diagnosis;
      $('rx-advisory-input').value = rx.advisoryNotes;
      $('rx-labs-input').value = rx.labTests;
      $('rx-followup-input').value = rx.followUpDate;
      state.rxDraftMeds = rx.medicines.map((m) => ({ ...m }));
      renderRxDraftMeds();
      $('rx-save-btn').textContent = 'Update Prescription (Cloud Sync)';
    };
  });
  list.querySelectorAll('[data-rxthermal]').forEach((b) => {
    b.onclick = () => {
      const rx = state.prescriptions.find((x) => x.id === Number(b.dataset.rxthermal));
      if (rx) printRxThermalWindow(rx);
    };
  });
  list.querySelectorAll('[data-rxa4]').forEach((b) => {
    b.onclick = () => {
      const rx = state.prescriptions.find((x) => x.id === Number(b.dataset.rxa4));
      if (rx) printRxFullPageWindow(rx);
    };
  });
  list.querySelectorAll('[data-rxdel]').forEach((b) => {
    b.onclick = async () => {
      const id = Number(b.dataset.rxdel);
      if (!confirm('Delete this prescription from cloud records?')) return;
      try {
        await deleteDoc(clinicRefs().prescriptionDoc(id));
        if (state.rxEditingId === id) clearRxForm();
        showToast('Prescription deleted');
      } catch (err) {
        reportError('Delete prescription failed', err);
      }
    };
  });
}

function clearRxForm() {
  state.rxEditingId = 0;
  state.rxLinkedTokenId = 0;
  state.rxDraftMeds = [];
  $('rx-form').reset();
  $('rx-doctor-input').value = getActiveDesk().name;
  $('rx-med-inst').value = 'After meal / کھانے کے بعد';
  $('rx-form-heading').textContent = 'New Prescription & Advisory';
  $('rx-linked-badge').textContent = 'Walk-in / Manual entry';
  $('rx-save-btn').textContent = 'Save Prescription (Cloud Sync)';
  renderRxDraftMeds();
}

function loadServingIntoRx() {
  const serving = state.tokens.find((t) => t.status === 'SERVING');
  if (!serving) {
    showToast('No token currently serving — enter patient manually');
    return;
  }
  state.rxEditingId = 0;
  state.rxLinkedTokenId = serving.id;
  $('rx-form-heading').textContent = 'New Prescription & Advisory';
  $('rx-linked-badge').textContent = `Linked to Token #${serving.tokenNumber}`;
  $('rx-doctor-input').value = serving.deskName || getActiveDesk().name;
  $('rx-token-num-input').value = serving.tokenNumber;
  $('rx-patient-input').value = serving.patientName || `Token #${serving.tokenNumber} Patient`;
  if ($('rx-age-gender-input')) $('rx-age-gender-input').value = formatPatientAgeGender(serving);
  renderRxLivePreview();
  showToast(`Loaded Token #${serving.tokenNumber} into Prescription`);
}

// Wire Prescription Tab events
$('serving-write-rx-btn').onclick = () => {
  loadServingIntoRx();
  document.querySelector('.nav-item[data-tab="rx"]')?.click();
};
$('rx-load-serving-btn').onclick = loadServingIntoRx;
$('rx-clear-btn').onclick = clearRxForm;
$('rx-add-med-btn').onclick = () => {
  const name = $('rx-med-name').value.trim();
  if (!name) { showToast('Enter medicine name'); return; }
  if (state.rxDraftMeds.length >= 25) { showToast('Maximum 25 medicines per prescription'); return; }
  state.rxDraftMeds.push({
    name: name.slice(0, 100),
    dosage: $('rx-med-dosage').value.trim().slice(0, 60),
    frequency: $('rx-med-freq').value,
    duration: $('rx-med-duration').value,
    instruction: $('rx-med-inst').value.trim().slice(0, 120),
  });
  $('rx-med-name').value = '';
  $('rx-med-dosage').value = '';
  renderRxDraftMeds();
};
document.querySelectorAll('#rx-inst-chips .chip').forEach((c) => {
  c.onclick = () => {
    $('rx-med-inst').value = c.dataset.inst;
    renderRxLivePreview();
  };
});
document.querySelectorAll('#rx-advice-chips .chip').forEach((c) => {
  c.onclick = () => {
    const el = $('rx-advisory-input');
    const txt = c.dataset.adv;
    if (!el.value.includes(txt)) {
      const next = el.value.trim() ? `${el.value.trim()}\n• ${txt}` : txt;
      if (next.length <= 800) el.value = next;
    }
    renderRxLivePreview();
  };
});
['rx-doctor-input', 'rx-token-num-input', 'rx-patient-input', 'rx-age-gender-input', 'rx-vitals-input', 'rx-diagnosis-input', 'rx-advisory-input', 'rx-labs-input', 'rx-followup-input', 'rx-med-name', 'rx-med-dosage', 'rx-med-inst'].forEach((id) => {
  $(id)?.addEventListener('input', renderRxLivePreview);
});
$('rx-prev-thermal-btn').onclick = () => {
  state.rxPreviewMode = 'thermal';
  $('rx-prev-thermal-btn').classList.add('active');
  $('rx-prev-a4-btn').classList.remove('active');
  renderRxLivePreview();
};
$('rx-prev-a4-btn').onclick = () => {
  state.rxPreviewMode = 'a4';
  $('rx-prev-a4-btn').classList.add('active');
  $('rx-prev-thermal-btn').classList.remove('active');
  renderRxLivePreview();
};
$('rx-search').oninput = renderRxHistory;
$('rx-print-thermal-btn').onclick = () => printRxThermalWindow(getRxDraft());
$('rx-print-a4-btn').onclick = () => printRxFullPageWindow(getRxDraft());
$('rx-copy-text-btn').onclick = () => copyText(buildRxShareText(getRxDraft()), 'Prescription text copied');
$('rx-form').onsubmit = async (e) => {
  e.preventDefault();
  const draft = getRxDraft();
  const isNew = draft.id <= 0;
  const rxId = isNew ? genId() : draft.id;
  const payload = {
    rxId,
    tokenId: draft.tokenId,
    tokenNumber: draft.tokenNumber,
    deskId: draft.deskId,
    doctorName: draft.doctorName,
    patientName: draft.patientName,
    patientAgeGender: draft.patientAgeGender,
    vitals: draft.vitals,
    diagnosis: draft.diagnosis,
    medicines: draft.medicines,
    advisoryNotes: draft.advisoryNotes,
    labTests: draft.labTests,
    followUpDate: draft.followUpDate,
    issuedAtMillis: draft.issuedAtMillis,
    updatedAt: serverTimestamp(),
  };
  try {
    const ref = clinicRefs().prescriptionDoc(rxId);
    if (isNew) {
      await setDoc(ref, { ...payload, createdAt: serverTimestamp() });
    } else {
      await updateDoc(ref, payload);
    }
    state.rxEditingId = rxId;
    if ($('rx-med-name').value.trim()) {
      state.rxDraftMeds = draft.medicines;
      $('rx-med-name').value = '';
      $('rx-med-dosage').value = '';
      renderRxDraftMeds();
    }
    $('rx-save-btn').textContent = 'Update Prescription (Cloud Sync)';
    showToast(`Prescription saved for ${draft.patientName}`);
  } catch (err) {
    reportError('Save prescription failed', err);
  }
};

initFirebase();
