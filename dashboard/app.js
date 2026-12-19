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
  queueFilter: 'WAITING',
  issueCategory: 'Doctor',
  issuePayStatus: 'PAID',
  issuePayMethod: 'CASH',
  latestSlipTokenId: null,
  lastServedKey: null,
  initialTokensLoaded: false,
  audioEnabled: false,
  editingPaymentTokenId: null,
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

function showToast(msg) {
  const el = $('toast');
  el.textContent = msg;
  el.classList.remove('hidden');
  clearTimeout(showToast._timer);
  showToast._timer = setTimeout(() => el.classList.add('hidden'), 3000);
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
  el.textContent = `${state.tokens.length} tokens · ${timeStr}`;
}

function reportError(prefix, err) {
  const msg = `${prefix}: ${err?.message || err || 'Unknown error'}`;
  console.error(msg, err);
  setSyncStatus('error', msg);
  showToast(msg);
}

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
    if (!user) {
      $('auth-screen').classList.remove('hidden');
      $('app-shell').classList.add('hidden');
      return;
    }
    $('auth-screen').classList.add('hidden');
    $('app-shell').classList.remove('hidden');
    $('user-email').textContent = user.email || user.uid;
    $('user-uid').textContent = `ID: ${user.uid.slice(0, 8)}`;
    $('user-uid').title = `Full Sync Account ID: ${user.uid} (click to copy)`;
    setSyncStatus('connecting');
    await ensureSeeded();
    startListeners();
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
    deskDoc: (id) => doc(state.db, 'clinics', uid, 'desks', String(id)),
    tokenDoc: (id) => doc(state.db, 'clinics', uid, 'tokens', String(id)),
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
      await setDoc(refs.settingsDoc, {
        ...state.settings,
        updatedAt: serverTimestamp(),
      });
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
    await setDoc(refs.settingsDoc, {
      ...state.settings,
      ...patch,
      updatedAt: serverTimestamp(),
    });
  }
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
    const [sSnap, dSnap, tSnap] = await Promise.all([
      getDoc(refs.settingsDoc),
      getDocsFromServer(refs.desksCol),
      getDocsFromServer(refs.tokensCol),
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
    cleanupListeners();
    startListeners();
    renderDesks();
    renderAll();
    syncSettingsForm();
    setSyncStatus('live');
    showToast(`Cloud synced · ${state.tokens.length} tokens loaded`);
  } catch (err) {
    reportError('Cloud refresh failed', err);
  } finally {
    btn.disabled = false;
    retryBtn.disabled = false;
    btn.textContent = 'Refresh Sync';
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
  };
}

function parseTokenDoc(docSnap) {
  const d = docSnap.data();
  return {
    id: Number(d.tokenId || docSnap.id),
    tokenNumber: Number(d.tokenNumber || 0),
    patientName: d.patientName || '',
    category: d.category || 'Doctor',
    deskId: Number(d.deskId || 1),
    deskName: d.deskName || 'Room',
    urduDeskName: d.urduDeskName || '',
    status: d.status || 'WAITING',
    feeAmount: Number(d.feeAmount || 0),
    paymentStatus: d.paymentStatus || 'PAID',
    paymentMethod: d.paymentMethod || 'NONE',
    issuedAtMillis: Number(d.issuedAtMillis || Date.now()),
    calledAtMillis: d.calledAtMillis != null ? Number(d.calledAtMillis) : null,
    completedAtMillis: d.completedAtMillis != null ? Number(d.completedAtMillis) : null,
  };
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
}

function getActiveDesk() {
  return state.desks.find((d) => d.id === state.settings.activeDeskId) || state.desks[0] || {
    id: 1, name: 'Doctor Room 1', urduName: 'ڈاکٹر روم 1', category: 'Doctor', defaultFee: null,
  };
}

function defaultFeeFor(category, desk) {
  if (desk && desk.defaultFee != null && desk.defaultFee >= 0) return desk.defaultFee;
  if (category.toLowerCase() === 'lab') return state.settings.defaultLabFee;
  if (category.toLowerCase() === 'pharmacy') return state.settings.defaultPharmacyFee;
  return state.settings.defaultDoctorFee;
}

function formatPaymentLabel(t) {
  if (t.paymentStatus === 'FREE') return 'FREE';
  if (t.paymentStatus === 'PENDING') return `Pending · Rs ${t.feeAmount}`;
  return `Paid · Rs ${t.feeAmount} (${t.paymentMethod})`;
}

function formatTime(ms) {
  if (!ms) return '—';
  return new Date(ms).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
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

/* ─── Firestore Mutations ─── */
async function issueToken(printAfter = false) {
  const refs = clinicRefs();
  const deskId = Number($('issue-desk-select').value || getActiveDesk().id);
  const desk = state.desks.find((d) => d.id === deskId) || getActiveDesk();
  const patientName = $('issue-patient-name').value.trim().slice(0, 100);
  const rawFee = Number($('issue-fee-input').value || 0);
  const paymentStatus = state.issuePayStatus;
  const feeAmount = paymentStatus === 'FREE' ? 0 : Math.max(0, Math.min(1000000, Math.round(rawFee)));
  const paymentMethod = paymentStatus === 'PAID' ? state.issuePayMethod : 'NONE';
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
        category: state.issueCategory,
        deskId: desk.id,
        deskName: desk.name.slice(0, 80),
        urduDeskName: (desk.urduName || '').slice(0, 80),
        status: 'WAITING',
        feeAmount,
        paymentStatus,
        paymentMethod,
        issuedAtMillis: now,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      };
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
      feeAmount: defaultFeeFor(desk.category, desk),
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

function openPaymentModal(tokenId) {
  const t = state.tokens.find((x) => x.id === tokenId);
  if (!t) return;
  state.editingPaymentTokenId = tokenId;
  $('pay-modal-title').textContent = `Payment · Token #${t.tokenNumber}`;
  $('modal-fee-input').value = t.feeAmount;
  $('modal-status-select').value = t.paymentStatus;
  $('modal-method-select').value = t.paymentMethod === 'NONE' ? 'CASH' : t.paymentMethod;
  $('modal-method-group').classList.toggle('hidden', t.paymentStatus !== 'PAID');
  $('payment-modal').classList.remove('hidden');
}

async function savePaymentModal() {
  const id = state.editingPaymentTokenId;
  if (!id) return;
  const status = $('modal-status-select').value;
  const fee = status === 'FREE' ? 0 : Math.max(0, Math.min(1000000, Math.round(Number($('modal-fee-input').value || 0))));
  const method = status === 'PAID' ? $('modal-method-select').value : 'NONE';
  try {
    await updateDoc(clinicRefs().tokenDoc(id), {
      feeAmount: fee,
      paymentStatus: status,
      paymentMethod: method,
      updatedAt: serverTimestamp(),
    });
    $('payment-modal').classList.add('hidden');
    setSyncStatus('live');
    showToast('Payment updated & synced');
  } catch (err) {
    reportError('Payment update failed', err);
  }
}

async function quickMarkPaid(tokenId) {
  const t = state.tokens.find((x) => x.id === tokenId);
  if (!t) return;
  try {
    await updateDoc(clinicRefs().tokenDoc(tokenId), {
      paymentStatus: 'PAID',
      paymentMethod: t.paymentMethod === 'NONE' ? 'CASH' : t.paymentMethod,
      updatedAt: serverTimestamp(),
    });
    setSyncStatus('live');
    showToast(`Token #${t.tokenNumber} marked Paid (Rs ${t.feeAmount})`);
  } catch (err) {
    reportError('Mark paid failed', err);
  }
}

function printReceipt(token) {
  const win = window.open('', '_blank', 'width=360,height=520');
  if (!win) { showToast('Allow pop-ups to print receipt'); return; }
  const payText = formatPaymentLabel(token);
  const ahead = state.tokens.filter((t) => t.status === 'WAITING' && t.tokenNumber < token.tokenNumber).length;
  win.document.write(`<!DOCTYPE html><html><head><title>Token #${token.tokenNumber}</title>
    <style>body{font-family:sans-serif;text-align:center;padding:18px;max-width:270px;margin:auto;border:1px dashed #333}
    .big{font-size:52px;font-weight:900;margin:6px 0}.pay{border:1px solid #333;padding:4px 10px;display:inline-block;margin-top:8px;font-weight:700;font-size:12px}
    hr{border:none;border-top:1px dashed #999;margin:10px 0}</style></head>
    <body onload="window.print();setTimeout(()=>window.close(),300)">
    <div style="font-size:13px;font-weight:800;letter-spacing:1px">${escapeHtml(state.settings.clinicName.toUpperCase())}</div>
    <hr/><div style="font-size:12px;color:#555">TOKEN NUMBER</div>
    <div class="big">#${token.tokenNumber}</div>
    ${token.patientName ? `<div style="font-size:15px;font-weight:700">${escapeHtml(token.patientName)}</div>` : ''}
    <div style="font-size:15px;font-weight:700;margin-top:6px">${escapeHtml(token.deskName)}</div>
    <div style="font-size:12px;color:#555">${escapeHtml(token.category)}</div>
    <div class="pay">${escapeHtml(payText)}</div><hr/>
    <div style="font-size:11px;color:#555">${escapeHtml(new Date(token.issuedAtMillis).toLocaleString())}</div>
    <div style="font-size:12px;font-weight:700;margin-top:4px">Patients ahead: ${ahead}</div>
    </body></html>`);
  win.document.close();
}

function exportPaymentsCsv() {
  const header = ['TokenNumber', 'PatientName', 'Category', 'Room', 'QueueStatus', 'FeePKR', 'PaymentStatus', 'PaymentMethod', 'IssuedAt'];
  const rows = state.tokens.map((t) => [
    t.tokenNumber,
    `"${(t.patientName || '').replaceAll('"', '""')}"`,
    t.category,
    `"${(t.deskName || '').replaceAll('"', '""')}"`,
    t.status,
    t.feeAmount,
    t.paymentStatus,
    t.paymentMethod,
    `"${new Date(t.issuedAtMillis).toISOString()}"`,
  ]);
  const csv = [header.join(','), ...rows.map((r) => r.join(','))].join('\n');
  const blob = new Blob([csv], { type: 'text/csv;charset=utf-8;' });
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = `clinic-payments-${new Date().toISOString().slice(0, 10)}.csv`;
  a.click();
}

/* ─── Renderers ─── */
function renderAll() {
  $('sidebar-clinic-name').textContent = state.settings.clinicName;
  $('tv-clinic-name').textContent = state.settings.clinicName.toUpperCase();
  $('cfg-next-num').textContent = state.settings.nextTokenNumber;

  const waiting = state.tokens.filter((t) => t.status === 'WAITING');
  const done = state.tokens.filter((t) => t.status === 'DONE');
  const noshow = state.tokens.filter((t) => t.status === 'NO_SHOW');
  const serving = state.tokens.find((t) => t.status === 'SERVING');

  const collected = state.tokens.filter((t) => t.paymentStatus === 'PAID').reduce((s, t) => s + t.feeAmount, 0);
  const pending = state.tokens.filter((t) => t.paymentStatus === 'PENDING').reduce((s, t) => s + t.feeAmount, 0);
  const cash = state.tokens.filter((t) => t.paymentStatus === 'PAID' && t.paymentMethod === 'CASH').reduce((s, t) => s + t.feeAmount, 0);
  const digital = collected - cash;

  $('stat-waiting').textContent = waiting.length;
  $('stat-collected').textContent = `Rs ${collected}`;
  $('stat-pending').textContent = `Rs ${pending}`;
  $('qf-waiting').textContent = waiting.length;
  $('qf-done').textContent = done.length;
  $('qf-noshow').textContent = noshow.length;
  $('rev-collected').textContent = `Rs ${collected}`;
  $('rev-pending').textContent = `Rs ${pending}`;
  $('rev-cash').textContent = `Rs ${cash}`;
  $('rev-digital').textContent = `Rs ${digital}`;

  // Serving card
  if (serving) {
    $('serving-number').textContent = `#${serving.tokenNumber}`;
    $('serving-meta').textContent = serving.patientName ? `${serving.deskName} · ${serving.patientName}` : serving.deskName;
    $('serving-payment').textContent = formatPaymentLabel(serving);
    $('serving-payment').style.color = serving.paymentStatus === 'PAID' ? '#059669' : serving.paymentStatus === 'PENDING' ? '#D97706' : '#2563EB';
  } else {
    $('serving-number').textContent = '—';
    $('serving-meta').textContent = 'No patient currently at desk';
    $('serving-payment').textContent = '';
  }

  // Queue list
  const search = $('queue-search').value.trim().toLowerCase();
  const baseList = state.queueFilter === 'WAITING' ? waiting : state.queueFilter === 'DONE' ? done.slice().reverse() : noshow.slice().reverse();
  const filtered = !search ? baseList : baseList.filter((t) =>
    String(t.tokenNumber).includes(search) || t.patientName.toLowerCase().includes(search) || t.deskName.toLowerCase().includes(search)
  );
  const qEl = $('queue-list');
  if (!filtered.length) {
    qEl.innerHTML = '<div class="empty-msg">No tokens in this list.</div>';
  } else {
    qEl.innerHTML = filtered.map((t) => {
      const numCls = t.status === 'DONE' ? 'done' : t.status === 'NO_SHOW' ? 'noshow' : '';
      const payCls = t.paymentStatus === 'PAID' ? 'paid' : t.paymentStatus === 'PENDING' ? 'pending' : 'free';
      return `<div class="q-item">
        <div class="q-left">
          <div class="q-num ${numCls}">#${t.tokenNumber}</div>
          <div>
            <div class="q-title">${escapeHtml(t.deskName)}${t.patientName ? ' · ' + escapeHtml(t.patientName) : ''}</div>
            <div class="q-sub">${escapeHtml(t.category)} · ${formatTime(t.issuedAtMillis)}</div>
            <span class="pay-tag ${payCls}" data-pay="${t.id}">${escapeHtml(formatPaymentLabel(t))}</span>
          </div>
        </div>
        <div class="q-actions">
          ${t.paymentStatus === 'PENDING' ? `<button class="btn btn-emerald" data-markpaid="${t.id}">Mark Paid</button>` : ''}
          ${t.status === 'WAITING' ? `<button class="btn btn-outline" data-noshow="${t.id}">Skip</button>` : ''}
          ${t.status === 'NO_SHOW' ? `<button class="btn btn-outline" data-recall="${t.id}">Recall</button>` : ''}
          <button class="btn btn-primary" data-call="${t.id}">Call</button>
        </div>
      </div>`;
    }).join('');
  }

  // Payments Table
  const payFilter = $('pay-filter-select').value;
  const pList = state.tokens.slice().reverse().filter((t) => payFilter === 'ALL' || t.paymentStatus === payFilter);
  const tbody = $('payments-tbody');
  tbody.innerHTML = pList.length ? pList.map((t) => `
    <tr>
      <td class="mono"><strong>#${t.tokenNumber}</strong></td>
      <td>${escapeHtml(t.patientName || '—')}</td>
      <td>${escapeHtml(t.deskName)}</td>
      <td>${escapeHtml(t.status)}</td>
      <td class="mono">Rs ${t.feeAmount}</td>
      <td><span class="pay-tag ${t.paymentStatus.toLowerCase()}" data-pay="${t.id}">${escapeHtml(t.paymentStatus)}${t.paymentStatus === 'PAID' ? ' · ' + escapeHtml(t.paymentMethod) : ''}</span></td>
      <td>
        ${t.paymentStatus === 'PENDING' ? `<button class="btn btn-emerald" style="padding:5px 9px;font-size:12px" data-markpaid="${t.id}">Mark Paid</button>` : `<button class="btn btn-outline" style="padding:5px 9px;font-size:12px" data-pay="${t.id}">Edit</button>`}
      </td>
    </tr>
  `).join('') : '<tr><td colspan="7" class="empty-msg">No payment records yet.</td></tr>';

  // TV Display
  $('tv-serving-num').textContent = serving ? serving.tokenNumber : '—';
  $('tv-serving-room').textContent = serving ? serving.deskName : 'Waiting for call...';
  $('tv-serving-patient').textContent = serving?.patientName || '';
  $('tv-waiting-count').textContent = waiting.length;
  const recent = done.slice().sort((a, b) => (b.calledAtMillis || 0) - (a.calledAtMillis || 0)).slice(0, 5);
  $('tv-recent-list').innerHTML = recent.length
    ? recent.map((t) => `<div class="tv-recent-item"><span class="mono">#${t.tokenNumber}</span><span>${escapeHtml(t.deskName)}</span></div>`).join('')
    : '<div class="empty-msg" style="color:#94A3B8">No previous calls yet</div>';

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
        <div class="q-sub">${escapeHtml(d.category)}${d.urduName ? ' · Urdu: ' + escapeHtml(d.urduName) : ''}${d.defaultFee != null ? ' · Fee: Rs ' + d.defaultFee : ''}</div>
      </div>
      ${state.desks.length > 1 ? `<button class="btn btn-outline" data-deldesk="${d.id}">Remove</button>` : ''}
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
    ${token.patientName ? `<div style="font-weight:700;color:#2563EB">${escapeHtml(token.patientName)}</div>` : ''}
    <div style="font-weight:700;margin-top:4px">${escapeHtml(token.deskName)}</div>
    <div class="q-sub">${escapeHtml(token.category)} · ${formatTime(token.issuedAtMillis)}</div>
    <div class="slip-pay-badge">${escapeHtml(formatPaymentLabel(token))}</div>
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

// Delegated clicks for queue/payments/desks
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
    } else if (t.dataset.markpaid) await quickMarkPaid(Number(t.dataset.markpaid));
    else if (t.dataset.pay) openPaymentModal(Number(t.dataset.pay));
    else if (t.dataset.deldesk && confirm('Remove this room?')) {
      await deleteDoc(clinicRefs().deskDoc(t.dataset.deldesk));
      setSyncStatus('live');
      showToast('Room removed');
    }
  } catch (err) {
    reportError('Action failed', err);
  }
});

// Issue form chips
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
document.querySelectorAll('#issue-pay-status-chips .chip').forEach((c) => {
  c.onclick = () => {
    state.issuePayStatus = c.dataset.pstatus;
    document.querySelectorAll('#issue-pay-status-chips .chip').forEach((x) => x.classList.toggle('active', x === c));
    $('issue-fee-input').disabled = state.issuePayStatus === 'FREE';
    $('issue-method-group').classList.toggle('hidden', state.issuePayStatus !== 'PAID');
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

// Payment modal
$('modal-status-select').onchange = (e) => {
  $('modal-method-group').classList.toggle('hidden', e.target.value !== 'PAID');
};
$('modal-cancel-btn').onclick = () => $('payment-modal').classList.add('hidden');
$('modal-save-btn').onclick = savePaymentModal;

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
  if (!confirm('Delete ALL today\'s tokens & reset counter to #1?')) return;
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
  const data = {
    deskId: id,
    name,
    urduName: $('new-desk-urdu').value.trim().slice(0, 80),
    category: $('new-desk-cat').value,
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

initFirebase();
