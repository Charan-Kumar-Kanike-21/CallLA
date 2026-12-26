(() => {
  'use strict';

  const STORAGE_KEYS = {
    contacts: 'voxcall_contacts_v1',
    settings: 'voxcall_settings_v1',
    history: 'voxcall_history_v1',
    noticeDismissed: 'voxcall_notice_dismissed_v1'
  };

  const DEFAULT_CONTACTS = [
    { id: 'c1', name: 'Mom', phone: '+1 555 234 5678' },
    { id: 'c2', name: 'Alex Work', phone: '+1 555 876 5432' }
  ];

  const DEFAULT_SETTINGS = {
    triggerPhrase: 'answer it',
    secretCode: '',
    rejectPhrase: 'reject it',
    requireCodeForReject: false,
    voiceURI: '',
    speechRate: 1.0,
    repeatInterval: 5,
    maxRepeats: 4,
    pauseMicWhileSpeaking: true
  };

  const state = {
    contacts: loadJSON(STORAGE_KEYS.contacts, DEFAULT_CONTACTS),
    settings: { ...DEFAULT_SETTINGS, ...loadJSON(STORAGE_KEYS.settings, {}) },
    history: loadJSON(STORAGE_KEYS.history, []),
    callStatus: 'idle', // 'idle' | 'ringing' | 'active'
    currentCall: null,
    speechMuted: false,
    announceCount: 0,
    repeatTimer: null,
    callTimer: null,
    callSeconds: 0,
    micTestMode: false,
    isSpeaking: false,
    recognition: null,
    recognitionRunning: false,
    deferredPrompt: null,
    wakeLock: null
  };

  // DOM helpers
  const $ = (id) => document.getElementById(id);
  const els = {
    micStatusBadge: $('micStatusBadge'),
    wakeLockBtn: $('wakeLockBtn'),
    wakeLockLabel: $('wakeLockLabel'),
    installBtn: $('installBtn'),
    browserNotice: $('browserNotice'),
    dismissNoticeBtn: $('dismissNoticeBtn'),
    callStage: $('callStage'),
    callerAvatar: $('callerAvatar'),
    callStateLabel: $('callStateLabel'),
    callerDisplayName: $('callerDisplayName'),
    callerDisplayNumber: $('callerDisplayNumber'),
    announcementPreview: $('announcementPreview'),
    expectedCommandBadge: $('expectedCommandBadge'),
    micListeningDot: $('micListeningDot'),
    liveTranscript: $('liveTranscript'),
    incomingActions: $('incomingActions'),
    activeCallActions: $('activeCallActions'),
    activeCallTimer: $('activeCallTimer'),
    answerManualBtn: $('answerManualBtn'),
    silenceSpeechBtn: $('silenceSpeechBtn'),
    rejectManualBtn: $('rejectManualBtn'),
    endCallBtn: $('endCallBtn'),
    simNumberInput: $('simNumberInput'),
    simCallBtn: $('simCallBtn'),
    presetSavedBtn: $('presetSavedBtn'),
    presetUnknownBtn: $('presetUnknownBtn'),
    toggleMicTestBtn: $('toggleMicTestBtn'),
    pickContactsBtn: $('pickContactsBtn'),
    vcfFileInput: $('vcfFileInput'),
    contactSyncStatus: $('contactSyncStatus'),
    addContactForm: $('addContactForm'),
    contactNameInput: $('contactNameInput'),
    contactPhoneInput: $('contactPhoneInput'),
    contactCount: $('contactCount'),
    contactSearchInput: $('contactSearchInput'),
    contactsList: $('contactsList'),
    settingsForm: $('settingsForm'),
    triggerPhraseInput: $('triggerPhraseInput'),
    secretCodeInput: $('secretCodeInput'),
    clearCodeBtn: $('clearCodeBtn'),
    previewTrigger: $('previewTrigger'),
    previewCode: $('previewCode'),
    rejectPhraseInput: $('rejectPhraseInput'),
    requireCodeForReject: $('requireCodeForReject'),
    voiceSelect: $('voiceSelect'),
    speechRateInput: $('speechRateInput'),
    speechRateVal: $('speechRateVal'),
    repeatIntervalInput: $('repeatIntervalInput'),
    maxRepeatsInput: $('maxRepeatsInput'),
    pauseMicWhileSpeaking: $('pauseMicWhileSpeaking'),
    testSpeechBtn: $('testSpeechBtn'),
    historyList: $('historyList'),
    clearHistoryBtn: $('clearHistoryBtn'),
    deepLinkExample: $('deepLinkExample'),
    testDeepLinkBtn: $('testDeepLinkBtn'),
    installDialog: $('installDialog'),
    closeInstallDialogBtn: $('closeInstallDialogBtn')
  };

  function loadJSON(key, fallback) {
    try {
      const raw = localStorage.getItem(key);
      return raw ? JSON.parse(raw) : fallback;
    } catch {
      return fallback;
    }
  }

  function saveJSON(key, value) {
    try {
      localStorage.setItem(key, JSON.stringify(value));
    } catch {
      // Ignore storage quota errors
    }
  }

  // Phone & Contact matching
  function normalizeDigits(phone) {
    return String(phone || '').replace(/\D/g, '');
  }

  function findContactByNumber(rawNumber) {
    const target = normalizeDigits(rawNumber);
    if (!target) return null;

    const targetTail = target.length > 10 ? target.slice(-10) : target;
    for (const contact of state.contacts) {
      const digits = normalizeDigits(contact.phone);
      if (!digits) continue;
      if (digits === target) return contact;
      const contactTail = digits.length > 10 ? digits.slice(-10) : digits;
      if (targetTail.length >= 7 && contactTail === targetTail) {
        return contact;
      }
    }
    return null;
  }

  function getLastTwoDigits(rawNumber) {
    const digits = normalizeDigits(rawNumber);
    if (digits.length >= 2) return digits.slice(-2);
    if (digits.length === 1) return `0${digits}`;
    return '00';
  }

  function formatSpokenDigits(twoDigits) {
    return twoDigits.split('').join(' ');
  }

  function buildAnnouncementText(callInfo) {
    if (callInfo.isKnown && callInfo.name) {
      return `Incoming call from ${callInfo.name}.`;
    }
    const spokenDigits = formatSpokenDigits(callInfo.lastTwo);
    return `Last two digits ${spokenDigits}, unknown user.`;
  }

  // Speech & Phrase normalization
  const NUMBER_WORDS = {
    oh: '0',
    zero: '0',
    one: '1',
    two: '2',
    three: '3',
    four: '4',
    five: '5',
    six: '6',
    seven: '7',
    eight: '8',
    nine: '9',
    ten: '1 0',
    eleven: '1 1',
    twelve: '1 2',
    thirteen: '1 3',
    fourteen: '1 4',
    fifteen: '1 5',
    sixteen: '1 6',
    seventeen: '1 7',
    eighteen: '1 8',
    nineteen: '1 9',
    twenty: '20',
    thirty: '30',
    forty: '40',
    fifty: '50',
    sixty: '60',
    seventy: '70',
    eighty: '80',
    ninety: '90'
  };

  function normalizeSpokenText(text) {
    const cleaned = String(text || '')
      .toLowerCase()
      .replace(/[^\w\s]/g, ' ')
      .replace(/\s+/g, ' ')
      .trim();

    if (!cleaned) return '';

    const tokens = cleaned.split(' ');
    const mapped = [];
    for (let i = 0; i < tokens.length; i += 1) {
      const tok = tokens[i];
      if (/^\d+$/.test(tok)) {
        mapped.push(...tok.split(''));
      } else if (NUMBER_WORDS[tok]) {
        const val = NUMBER_WORDS[tok];
        if (val.endsWith('0') && val.length === 2 && i + 1 < tokens.length && NUMBER_WORDS[tokens[i + 1]] && NUMBER_WORDS[tokens[i + 1]].length === 1) {
          mapped.push(val[0], NUMBER_WORDS[tokens[i + 1]]);
          i += 1;
        } else {
          mapped.push(...val.replace(/\s+/g, '').split(''));
        }
      } else {
        mapped.push(tok);
      }
    }
    return mapped.join(' ');
  }

  function getExpectedAnswerPhrase() {
    const trigger = (state.settings.triggerPhrase || 'answer it').trim();
    const code = (state.settings.secretCode || '').trim();
    return code ? `${trigger} ${code}` : trigger;
  }

  function getExpectedRejectPhrase() {
    const trigger = (state.settings.rejectPhrase || 'reject it').trim();
    const code = (state.settings.secretCode || '').trim();
    return state.settings.requireCodeForReject && code ? `${trigger} ${code}` : trigger;
  }

  function evaluateTranscript(rawTranscript) {
    const normalizedTranscript = normalizeSpokenText(rawTranscript);
    if (!normalizedTranscript) return { action: null };

    const expectedAnswer = normalizeSpokenText(getExpectedAnswerPhrase());
    const triggerOnly = normalizeSpokenText(state.settings.triggerPhrase || 'answer it');
    const expectedReject = normalizeSpokenText(getExpectedRejectPhrase());
    const hasCode = Boolean((state.settings.secretCode || '').trim());

    if (expectedAnswer && normalizedTranscript.includes(expectedAnswer)) {
      return { action: 'answer', matched: getExpectedAnswerPhrase() };
    }
    if (expectedReject && normalizedTranscript.includes(expectedReject)) {
      return { action: 'reject', matched: getExpectedRejectPhrase() };
    }
    if (
      normalizedTranscript.includes('quiet') ||
      normalizedTranscript.includes('stop speaking') ||
      normalizedTranscript.includes('mute voice')
    ) {
      return { action: 'silence' };
    }
    if (hasCode && triggerOnly && normalizedTranscript.includes(triggerOnly)) {
      return { action: 'missing_code' };
    }
    return { action: null };
  }

  // Speech Synthesis
  function populateVoices() {
    if (!('speechSynthesis' in window)) return;
    const voices = window.speechSynthesis.getVoices();
    const current = state.settings.voiceURI;
    els.voiceSelect.innerHTML = '<option value="">System Default Voice</option>';
    for (const v of voices) {
      const opt = document.createElement('option');
      opt.value = v.voiceURI;
      opt.textContent = `${v.name} (${v.lang})`;
      if (v.voiceURI === current) opt.selected = true;
      els.voiceSelect.appendChild(opt);
    }
  }

  function stopSpeaking() {
    if ('speechSynthesis' in window) {
      window.speechSynthesis.cancel();
    }
    state.isSpeaking = false;
  }

  function speakText(text, onDone) {
    if (!('speechSynthesis' in window)) {
      if (onDone) onDone();
      return;
    }

    stopSpeaking();

    if (state.settings.pauseMicWhileSpeaking && state.recognitionRunning) {
      stopRecognition();
    }

    const utterance = new SpeechSynthesisUtterance(text);
    utterance.rate = Number(state.settings.speechRate) || 1.0;
    utterance.pitch = 1.0;

    if (state.settings.voiceURI) {
      const match = window.speechSynthesis
        .getVoices()
        .find((v) => v.voiceURI === state.settings.voiceURI);
      if (match) utterance.voice = match;
    }

    state.isSpeaking = true;
    const finish = () => {
      state.isSpeaking = false;
      if (onDone) onDone();
    };

    utterance.onend = finish;
    utterance.onerror = finish;

    window.speechSynthesis.speak(utterance);
  }

  function playRingTone() {
    try {
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      if (!AudioCtx) return;
      const ctx = new AudioCtx();
      const now = ctx.currentTime;
      [0, 0.22].forEach((offset) => {
        const osc = ctx.createOscillator();
        const gain = ctx.createGain();
        osc.type = 'sine';
        osc.frequency.setValueAtTime(660, now + offset);
        gain.gain.setValueAtTime(0.06, now + offset);
        gain.gain.exponentialRampToValueAtTime(0.001, now + offset + 0.16);
        osc.connect(gain);
        gain.connect(ctx.destination);
        osc.start(now + offset);
        osc.stop(now + offset + 0.18);
      });
      setTimeout(() => ctx.close().catch(() => {}), 700);
    } catch {
      // Autoplay or audio context unavailable
    }
  }

  // Speech Recognition
  function getSpeechRecognitionCtor() {
    return window.SpeechRecognition || window.webkitSpeechRecognition || null;
  }

  function updateMicStatus(label, statusClass, dotLive) {
    els.micStatusBadge.textContent = label;
    els.micStatusBadge.className = `status-pill ${statusClass}`;
    els.micListeningDot.textContent = dotLive ? 'Mic listening' : 'Mic off';
    els.micListeningDot.className = dotLive ? 'mic-dot live' : 'mic-dot';
  }

  function startRecognition() {
    const Ctor = getSpeechRecognitionCtor();
    if (!Ctor) {
      updateMicStatus('Mic API N/A', 'status-error', false);
      els.liveTranscript.textContent =
        'Speech Recognition is not supported in this browser. Try Chrome on Android/Desktop, or use manual buttons.';
      return;
    }

    if (state.recognitionRunning) return;

    const rec = new Ctor();
    rec.lang = 'en-US';
    rec.continuous = true;
    rec.interimResults = true;
    rec.maxAlternatives = 3;

    rec.onstart = () => {
      state.recognitionRunning = true;
      updateMicStatus('Listening', 'status-listening', true);
    };

    rec.onresult = (event) => {
      let combined = '';
      for (let i = event.resultIndex; i < event.results.length; i += 1) {
        const result = event.results[i];
        // Check all alternatives for better code recognition
        for (let a = 0; a < result.length; a += 1) {
          const transcript = result[a].transcript;
          if (a === 0) combined += `${transcript} `;
          const outcome = evaluateTranscript(transcript);
          if (outcome.action === 'answer') {
            els.liveTranscript.textContent = `Heard: "${transcript.trim()}" — Answering call!`;
            if (state.callStatus === 'ringing') {
              answerCurrentCall(`Voice ("${outcome.matched}")`);
              return;
            }
          } else if (outcome.action === 'reject') {
            els.liveTranscript.textContent = `Heard: "${transcript.trim()}" — Declining call.`;
            if (state.callStatus === 'ringing') {
              rejectCurrentCall(`Voice ("${outcome.matched}")`);
              return;
            }
          } else if (outcome.action === 'silence') {
            state.speechMuted = true;
            stopSpeaking();
            els.liveTranscript.textContent = 'Voice announcer muted. Listening for answer command...';
            return;
          } else if (outcome.action === 'missing_code' && state.callStatus === 'ringing') {
            els.liveTranscript.textContent = `Heard "${transcript.trim()}" — waiting for your secret code ("${state.settings.secretCode}")...`;
            return;
          }
        }
      }
      if (combined.trim()) {
        els.liveTranscript.textContent = `Heard: "${combined.trim()}"`;
      }
    };

    rec.onerror = (event) => {
      state.recognitionRunning = false;
      if (event.error === 'not-allowed' || event.error === 'service-not-allowed') {
        updateMicStatus('Mic Blocked', 'status-error', false);
        els.liveTranscript.textContent =
          'Microphone permission denied. Allow mic access in browser site settings.';
        state.micTestMode = false;
        els.toggleMicTestBtn.textContent = 'Test Mic Listener';
      }
    };

    rec.onend = () => {
      state.recognitionRunning = false;
      const shouldKeepListening =
        (state.callStatus === 'ringing' && !(state.settings.pauseMicWhileSpeaking && state.isSpeaking)) ||
        state.micTestMode;

      if (shouldKeepListening) {
        setTimeout(() => startRecognition(), 250);
      } else {
        updateMicStatus(
          state.callStatus === 'ringing' ? 'Announcing' : 'Voice Ready',
          state.callStatus === 'ringing' ? 'status-ringing' : 'status-idle',
          false
        );
      }
    };

    state.recognition = rec;
    try {
      rec.start();
    } catch {
      state.recognitionRunning = false;
    }
  }

  function stopRecognition() {
    if (state.recognition) {
      try {
        state.recognition.onend = null;
        state.recognition.stop();
      } catch {
        // ignore
      }
      state.recognition = null;
    }
    state.recognitionRunning = false;
    updateMicStatus(
      state.callStatus === 'ringing' ? 'Announcing' : 'Voice Ready',
      state.callStatus === 'ringing' ? 'status-ringing' : 'status-idle',
      false
    );
  }

  // Call Flow
  function clearCallTimers() {
    if (state.repeatTimer) {
      clearTimeout(state.repeatTimer);
      state.repeatTimer = null;
    }
    if (state.callTimer) {
      clearInterval(state.callTimer);
      state.callTimer = null;
    }
  }

  function startIncomingCall(rawNumber) {
    const cleanedNumber = String(rawNumber || '').trim();
    if (!cleanedNumber) {
      els.simNumberInput.focus();
      return;
    }

    clearCallTimers();
    stopSpeaking();
    state.micTestMode = false;
    els.toggleMicTestBtn.textContent = 'Test Mic Listener';

    const contact = findContactByNumber(cleanedNumber);
    const lastTwo = getLastTwoDigits(cleanedNumber);
    const callInfo = {
      number: cleanedNumber,
      name: contact ? contact.name : null,
      isKnown: Boolean(contact),
      lastTwo,
      startedAt: new Date().toISOString()
    };

    state.currentCall = callInfo;
    state.callStatus = 'ringing';
    state.speechMuted = false;
    state.announceCount = 0;

    renderCallStage();
    switchTab('call');

    const announcement = buildAnnouncementText(callInfo);
    els.announcementPreview.textContent = `Announcing: "${announcement}"`;
    els.liveTranscript.textContent = `Listening for "${getExpectedAnswerPhrase()}"...`;

    runAnnouncementCycle(announcement);
  }

  function runAnnouncementCycle(announcement) {
    if (state.callStatus !== 'ringing') return;

    const maxRepeats = Math.max(1, Number(state.settings.maxRepeats) || 4);
    const intervalMs = Math.max(2, Number(state.settings.repeatInterval) || 5) * 1000;

    if (state.speechMuted || state.announceCount >= maxRepeats) {
      startRecognition();
      return;
    }

    state.announceCount += 1;
    playRingTone();
    updateMicStatus('Announcing', 'status-ringing', state.recognitionRunning);

    speakText(announcement, () => {
      if (state.callStatus !== 'ringing') return;
      startRecognition();
      if (!state.speechMuted && state.announceCount < maxRepeats) {
        state.repeatTimer = setTimeout(() => {
          runAnnouncementCycle(announcement);
        }, intervalMs);
      }
    });
  }

  function answerCurrentCall(methodLabel) {
    if (!state.currentCall || state.callStatus !== 'ringing') return;
    clearCallTimers();
    stopSpeaking();
    stopRecognition();

    state.callStatus = 'active';
    state.callSeconds = 0;
    addHistoryEntry(state.currentCall, 'Answered', methodLabel);
    renderCallStage();

    speakText(
      state.currentCall.isKnown
        ? `Call connected with ${state.currentCall.name}.`
        : 'Call connected.'
    );

    state.callTimer = setInterval(() => {
      state.callSeconds += 1;
      const mins = String(Math.floor(state.callSeconds / 60)).padStart(2, '0');
      const secs = String(state.callSeconds % 60).padStart(2, '0');
      els.activeCallTimer.textContent = `${mins}:${secs}`;
    }, 1000);
  }

  function rejectCurrentCall(methodLabel) {
    if (!state.currentCall || state.callStatus !== 'ringing') return;
    clearCallTimers();
    stopSpeaking();
    stopRecognition();

    addHistoryEntry(state.currentCall, 'Declined', methodLabel);
    state.callStatus = 'idle';
    state.currentCall = null;
    renderCallStage();
    els.liveTranscript.textContent = `Call declined (${methodLabel}).`;
  }

  function endActiveCall() {
    clearCallTimers();
    stopSpeaking();
    stopRecognition();
    state.callStatus = 'idle';
    state.currentCall = null;
    renderCallStage();
    els.liveTranscript.textContent = 'Call ended. Ready for next call.';
  }

  function renderCallStage() {
    els.expectedCommandBadge.textContent = `"${getExpectedAnswerPhrase()}"`;

    if (state.callStatus === 'idle' || !state.currentCall) {
      els.callStage.className = 'card call-stage state-idle';
      els.callerAvatar.textContent = '?';
      els.callStateLabel.textContent = 'No Active Call';
      els.callerDisplayName.textContent = 'Waiting for call...';
      els.callerDisplayNumber.textContent = 'Enter or pick a caller below to test';
      els.announcementPreview.textContent = '';
      els.incomingActions.classList.add('hidden');
      els.activeCallActions.classList.add('hidden');
      return;
    }

    const { isKnown, name, number, lastTwo } = state.currentCall;
    els.callerAvatar.textContent = isKnown ? name.charAt(0).toUpperCase() : lastTwo;
    els.callerDisplayName.textContent = isKnown ? name : `Unknown User (••${lastTwo})`;
    els.callerDisplayNumber.textContent = number;

    if (state.callStatus === 'ringing') {
      els.callStage.className = 'card call-stage state-ringing';
      els.callStateLabel.textContent = 'Incoming Call';
      els.incomingActions.classList.remove('hidden');
      els.activeCallActions.classList.add('hidden');
    } else if (state.callStatus === 'active') {
      els.callStage.className = 'card call-stage state-active';
      els.callStateLabel.textContent = 'Call Lifted / Active';
      els.announcementPreview.textContent = '';
      els.incomingActions.classList.add('hidden');
      els.activeCallActions.classList.remove('hidden');
      els.activeCallTimer.textContent = '00:00';
    }
  }

  // Contacts Management
  function addOrUpdateContact(name, phone) {
    const cleanName = String(name || '').trim();
    const cleanPhone = String(phone || '').trim();
    if (!cleanName || !cleanPhone) return false;

    const existing = findContactByNumber(cleanPhone);
    if (existing) {
      existing.name = cleanName;
      existing.phone = cleanPhone;
    } else {
      state.contacts.unshift({
        id: `c_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
        name: cleanName,
        phone: cleanPhone
      });
    }
    saveJSON(STORAGE_KEYS.contacts, state.contacts);
    renderContacts();
    return true;
  }

  function renderContacts() {
    const query = (els.contactSearchInput.value || '').trim().toLowerCase();
    const filtered = state.contacts.filter(
      (c) =>
        c.name.toLowerCase().includes(query) ||
        c.phone.toLowerCase().includes(query) ||
        normalizeDigits(c.phone).includes(normalizeDigits(query))
    );

    els.contactCount.textContent = String(state.contacts.length);
    els.contactsList.innerHTML = '';

    if (!filtered.length) {
      const li = document.createElement('li');
      li.className = 'empty-state';
      li.textContent = query ? 'No contacts match your search.' : 'No contacts saved yet.';
      els.contactsList.appendChild(li);
      return;
    }

    for (const contact of filtered) {
      const li = document.createElement('li');
      li.className = 'list-item';

      const main = document.createElement('div');
      main.className = 'list-main';
      const title = document.createElement('div');
      title.className = 'list-title';
      title.textContent = contact.name;
      const sub = document.createElement('div');
      sub.className = 'list-sub';
      sub.textContent = contact.phone;
      main.append(title, sub);

      const actions = document.createElement('div');
      actions.className = 'list-actions';

      const callBtn = document.createElement('button');
      callBtn.type = 'button';
      callBtn.className = 'btn-primary btn-sm';
      callBtn.textContent = 'Test Call';
      callBtn.addEventListener('click', () => {
        els.simNumberInput.value = contact.phone;
        startIncomingCall(contact.phone);
      });

      const delBtn = document.createElement('button');
      delBtn.type = 'button';
      delBtn.className = 'btn-secondary btn-sm';
      delBtn.textContent = 'Delete';
      delBtn.addEventListener('click', () => {
        state.contacts = state.contacts.filter((c) => c.id !== contact.id);
        saveJSON(STORAGE_KEYS.contacts, state.contacts);
        renderContacts();
      });

      actions.append(callBtn, delBtn);
      li.append(main, actions);
      els.contactsList.appendChild(li);
    }
  }

  async function handlePickPhoneContacts() {
    if (!('contacts' in navigator) || !('select' in navigator.contacts)) {
      els.contactSyncStatus.textContent =
        'Contact Picker API is only available on supported mobile browsers (like Android Chrome). Export your contacts as a .vcf file and use "Import .VCF File" instead.';
      return;
    }

    try {
      const selected = await navigator.contacts.select(['name', 'tel'], { multiple: true });
      let imported = 0;
      for (const entry of selected) {
        const name = entry.name && entry.name[0] ? entry.name[0] : '';
        const phones = entry.tel || [];
        for (const tel of phones) {
          if (addOrUpdateContact(name || tel, tel)) imported += 1;
        }
      }
      els.contactSyncStatus.textContent = `Imported ${imported} phone number(s) from your mobile contacts.`;
    } catch (err) {
      els.contactSyncStatus.textContent = `Could not pick contacts: ${err.message}`;
    }
  }

  function parseVcfContent(vcfText) {
    const unfolded = String(vcfText || '').replace(/\r\n[ \t]|\n[ \t]/g, '');
    const cards = unfolded.split(/BEGIN:VCARD/i);
    let imported = 0;

    for (const card of cards) {
      if (!/END:VCARD/i.test(card)) continue;
      const lines = card.split(/\r?\n/);
      let fullName = '';
      const phones = [];

      for (const line of lines) {
        if (/^FN[;:]/i.test(line)) {
          fullName = line.split(':').slice(1).join(':').trim();
        } else if (!fullName && /^N[;:]/i.test(line)) {
          const parts = line.split(':').slice(1).join(':').split(';').filter(Boolean);
          fullName = parts.reverse().join(' ').trim();
        } else if (/^TEL[;:]/i.test(line)) {
          const tel = line.split(':').slice(1).join(':').trim();
          if (tel) phones.push(tel);
        }
      }

      if (fullName && phones.length) {
        for (const phone of phones) {
          if (addOrUpdateContact(fullName, phone)) imported += 1;
        }
      }
    }
    return imported;
  }

  // Call History
  function addHistoryEntry(callInfo, outcome, method) {
    state.history.unshift({
      id: `h_${Date.now()}`,
      caller: callInfo.isKnown ? callInfo.name : `Unknown User (••${callInfo.lastTwo})`,
      number: callInfo.number,
      outcome,
      method,
      timestamp: new Date().toLocaleString()
    });
    state.history = state.history.slice(0, 50);
    saveJSON(STORAGE_KEYS.history, state.history);
    renderHistory();
  }

  function renderHistory() {
    els.historyList.innerHTML = '';
    if (!state.history.length) {
      const li = document.createElement('li');
      li.className = 'empty-state';
      li.textContent = 'No calls handled yet.';
      els.historyList.appendChild(li);
      return;
    }

    for (const item of state.history) {
      const li = document.createElement('li');
      li.className = 'list-item';
      const main = document.createElement('div');
      main.className = 'list-main';
      const title = document.createElement('div');
      title.className = 'list-title';
      title.textContent = `${item.caller} — ${item.outcome}`;
      const sub = document.createElement('div');
      sub.className = 'list-sub';
      sub.textContent = `${item.number} • ${item.method} • ${item.timestamp}`;
      main.append(title, sub);
      li.appendChild(main);
      els.historyList.appendChild(li);
    }
  }

  // Settings UI
  function syncSettingsUI() {
    els.triggerPhraseInput.value = state.settings.triggerPhrase;
    els.secretCodeInput.value = state.settings.secretCode;
    els.rejectPhraseInput.value = state.settings.rejectPhrase;
    els.requireCodeForReject.checked = Boolean(state.settings.requireCodeForReject);
    els.speechRateInput.value = String(state.settings.speechRate);
    els.speechRateVal.textContent = Number(state.settings.speechRate).toFixed(2);
    els.repeatIntervalInput.value = String(state.settings.repeatInterval);
    els.maxRepeatsInput.value = String(state.settings.maxRepeats);
    els.pauseMicWhileSpeaking.checked = Boolean(state.settings.pauseMicWhileSpeaking);
    updateCodePreview();
    els.expectedCommandBadge.textContent = `"${getExpectedAnswerPhrase()}"`;
  }

  function updateCodePreview() {
    els.previewTrigger.textContent = els.triggerPhraseInput.value.trim() || 'answer it';
    els.previewCode.textContent = els.secretCodeInput.value.trim() || '(no code)';
  }

  function saveSettingsFromForm() {
    state.settings = {
      triggerPhrase: els.triggerPhraseInput.value.trim() || 'answer it',
      secretCode: els.secretCodeInput.value.trim(),
      rejectPhrase: els.rejectPhraseInput.value.trim() || 'reject it',
      requireCodeForReject: els.requireCodeForReject.checked,
      voiceURI: els.voiceSelect.value,
      speechRate: Number(els.speechRateInput.value) || 1.0,
      repeatInterval: Math.max(2, Number(els.repeatIntervalInput.value) || 5),
      maxRepeats: Math.max(1, Number(els.maxRepeatsInput.value) || 4),
      pauseMicWhileSpeaking: els.pauseMicWhileSpeaking.checked
    };
    saveJSON(STORAGE_KEYS.settings, state.settings);
    syncSettingsUI();
  }

  // Navigation & PWA Helpers
  function switchTab(tabName) {
    document.querySelectorAll('.tab-panel').forEach((panel) => {
      panel.classList.toggle('active', panel.id === `tab-${tabName}`);
    });
    document.querySelectorAll('.nav-btn').forEach((btn) => {
      btn.classList.toggle('active', btn.dataset.tab === tabName);
    });
  }

  async function toggleWakeLock() {
    if (!('wakeLock' in navigator)) {
      els.wakeLockLabel.textContent = 'Awake: N/A';
      return;
    }
    if (state.wakeLock) {
      await state.wakeLock.release();
      state.wakeLock = null;
      els.wakeLockLabel.textContent = 'Awake: Off';
      return;
    }
    try {
      state.wakeLock = await navigator.wakeLock.request('screen');
      els.wakeLockLabel.textContent = 'Awake: On';
      state.wakeLock.addEventListener('release', () => {
        state.wakeLock = null;
        els.wakeLockLabel.textContent = 'Awake: Off';
      });
    } catch {
      els.wakeLockLabel.textContent = 'Awake: Blocked';
    }
  }

  function setupPWAInstall() {
    if ('serviceWorker' in navigator) {
      navigator.serviceWorker.register('./sw.js').catch(() => {});
    }

    window.addEventListener('beforeinstallprompt', (e) => {
      e.preventDefault();
      state.deferredPrompt = e;
      els.installBtn.textContent = 'Install App';
    });

    els.installBtn.addEventListener('click', async () => {
      if (state.deferredPrompt) {
        state.deferredPrompt.prompt();
        await state.deferredPrompt.userChoice;
        state.deferredPrompt = null;
      } else if (typeof els.installDialog.showModal === 'function') {
        els.installDialog.showModal();
      }
    });

    els.closeInstallDialogBtn.addEventListener('click', () => {
      els.installDialog.close();
    });
  }

  function checkDeepLinkIncoming() {
    const baseHref = window.location.href.split('?')[0];
    els.deepLinkExample.textContent = `${baseHref}?incoming=%CALL_NUMBER%&autostart=1`;

    const params = new URLSearchParams(window.location.search);
    const incoming = params.get('incoming');
    if (incoming) {
      els.simNumberInput.value = incoming;
      if (params.get('autostart') === '1') {
        startIncomingCall(incoming);
      }
    }
  }

  function bindEvents() {
    document.querySelectorAll('.nav-btn').forEach((btn) => {
      btn.addEventListener('click', () => switchTab(btn.dataset.tab));
    });

    els.dismissNoticeBtn.addEventListener('click', () => {
      els.browserNotice.classList.add('hidden');
      saveJSON(STORAGE_KEYS.noticeDismissed, true);
    });

    els.wakeLockBtn.addEventListener('click', toggleWakeLock);

    els.simCallBtn.addEventListener('click', () => {
      startIncomingCall(els.simNumberInput.value);
    });

    els.presetSavedBtn.addEventListener('click', () => {
      const sample = state.contacts[0]?.phone || '+1 555 234 5678';
      els.simNumberInput.value = sample;
      startIncomingCall(sample);
    });

    els.presetUnknownBtn.addEventListener('click', () => {
      const suffix = String(Math.floor(10 + Math.random() * 89));
      const number = `+91 98000 123${suffix}`;
      els.simNumberInput.value = number;
      startIncomingCall(number);
    });

    els.toggleMicTestBtn.addEventListener('click', () => {
      if (state.micTestMode) {
        state.micTestMode = false;
        stopRecognition();
        els.toggleMicTestBtn.textContent = 'Test Mic Listener';
        els.liveTranscript.textContent = 'Mic test stopped.';
      } else {
        state.micTestMode = true;
        els.toggleMicTestBtn.textContent = 'Stop Mic Test';
        els.liveTranscript.textContent = `Speak "${getExpectedAnswerPhrase()}" to test...`;
        startRecognition();
      }
    });

    els.answerManualBtn.addEventListener('click', () => answerCurrentCall('Manual Tap'));
    els.rejectManualBtn.addEventListener('click', () => rejectCurrentCall('Manual Tap'));
    els.silenceSpeechBtn.addEventListener('click', () => {
      state.speechMuted = true;
      stopSpeaking();
      startRecognition();
      els.announcementPreview.textContent = 'Announcer muted for this call.';
    });
    els.endCallBtn.addEventListener('click', endActiveCall);

    els.pickContactsBtn.addEventListener('click', handlePickPhoneContacts);
    els.vcfFileInput.addEventListener('change', async (e) => {
      const file = e.target.files?.[0];
      if (!file) return;
      const text = await file.text();
      const count = parseVcfContent(text);
      els.contactSyncStatus.textContent = `Imported ${count} contact number(s) from ${file.name}.`;
      e.target.value = '';
    });

    els.addContactForm.addEventListener('submit', (e) => {
      e.preventDefault();
      if (addOrUpdateContact(els.contactNameInput.value, els.contactPhoneInput.value)) {
        els.contactNameInput.value = '';
        els.contactPhoneInput.value = '';
      }
    });

    els.contactSearchInput.addEventListener('input', renderContacts);

    els.triggerPhraseInput.addEventListener('input', updateCodePreview);
    els.secretCodeInput.addEventListener('input', updateCodePreview);
    els.speechRateInput.addEventListener('input', () => {
      els.speechRateVal.textContent = Number(els.speechRateInput.value).toFixed(2);
    });

    els.clearCodeBtn.addEventListener('click', () => {
      els.secretCodeInput.value = '';
      updateCodePreview();
      saveSettingsFromForm();
    });

    els.settingsForm.addEventListener('submit', (e) => {
      e.preventDefault();
      saveSettingsFromForm();
      speakText(`Saved. Say ${getExpectedAnswerPhrase()} to lift a call.`);
    });

    els.testSpeechBtn.addEventListener('click', () => {
      saveSettingsFromForm();
      const sampleName = state.contacts[0]?.name || 'Mom';
      speakText(`Incoming call from ${sampleName}. Or for unsaved numbers: Last two digits 4 7, unknown user.`);
    });

    els.clearHistoryBtn.addEventListener('click', () => {
      state.history = [];
      saveJSON(STORAGE_KEYS.history, state.history);
      renderHistory();
    });

    els.testDeepLinkBtn.addEventListener('click', () => {
      els.simNumberInput.value = '+1 555 901 3489';
      startIncomingCall('+1 555 901 3489');
    });
  }

  function init() {
    if (loadJSON(STORAGE_KEYS.noticeDismissed, false)) {
      els.browserNotice.classList.add('hidden');
    }

    if ('speechSynthesis' in window) {
      populateVoices();
      window.speechSynthesis.addEventListener('voiceschanged', populateVoices);
    }

    syncSettingsUI();
    renderContacts();
    renderHistory();
    renderCallStage();
    bindEvents();
    setupPWAInstall();
    checkDeepLinkIncoming();
  }

  init();
})();
