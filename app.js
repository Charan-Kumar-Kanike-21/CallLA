(() => {
  'use strict';

  const STORAGE_KEYS = {
    enabled: 'voxcall_enabled_v1',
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
    pauseMicWhileSpeaking: true,
    keepAwake: false
  };

  const state = {
    enabled: loadJSON(STORAGE_KEYS.enabled, true),
    contacts: loadJSON(STORAGE_KEYS.contacts, DEFAULT_CONTACTS),
    settings: { ...DEFAULT_SETTINGS, ...loadJSON(STORAGE_KEYS.settings, {}) },
    history: loadJSON(STORAGE_KEYS.history, []),
    callStatus: 'idle', // 'idle' | 'ringing' | 'active'
    currentCall: null,
    speechMuted: false,
    announceCount: 0,
    repeatTimer: null,
    ringContext: null,
    bridgeTimer: null,
    callTimer: null,
    micTestMode: false,
    isSpeaking: false,
    recognition: null,
    micError: '',
    utterance: null,
    deferredPrompt: null,
    wakeLock: null,
    requestingWakeLock: false
  };

  const $ = (id) => document.getElementById(id);
  let toastTimer;

  function notify(message) {
    clearTimeout(toastTimer);
    $('toast').textContent = message;
    toastTimer = setTimeout(() => { $('toast').textContent = ''; }, 3200);
  }

  function element(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text) node.textContent = text;
    return node;
  }

  function icon(name) {
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    const use = document.createElementNS(svg.namespaceURI, 'use');
    use.setAttribute('href', '#i-' + name);
    svg.setAttribute('aria-hidden', 'true');
    svg.append(use);
    return svg;
  }

  function confirmDelete(title, detail, onConfirm) {
    const dialog = $('confirmDialog');
    $('confirmTitle').textContent = title;
    $('confirmDetail').textContent = detail;
    dialog.returnValue = 'cancel';
    dialog.addEventListener('close', () => {
      if (dialog.returnValue === 'confirm') onConfirm();
    }, { once: true });
    dialog.showModal();
  }

  // Interpolate two cubic paths for each ribbon, keeping the drawing scalable.
  function drawWaves() {
    const ribbons = [
      [
        [-8, 82, 75, 170, 114, 24, 185, 85, 255, 153, 287, 112, 320, 105, 416, 77, 395, 179, 486, 112, 553, 62, 589, 99, 648, 119],
        [-8, 119, 73, 73, 117, 181, 186, 106, 243, 45, 267, 116, 320, 105, 392, 100, 429, 40, 486, 82, 551, 129, 585, 119, 648, 76],
        .34
      ],
      [
        [-8, 86, 69, 116, 105, 60, 170, 112, 248, 174, 253, 94, 320, 105, 397, 124, 415, 151, 503, 82, 557, 40, 605, 120, 648, 107],
        [-8, 112, 51, 124, 103, 136, 177, 70, 232, 20, 268, 102, 320, 105, 400, 107, 441, 68, 505, 120, 573, 175, 594, 92, 648, 99],
        .21
      ]
    ];
    for (const [from, to, opacity] of ribbons) {
      for (let i = 0; i <= 30; i++) {
        const t = i / 30;
        const points = from.map((a, j) => (a + t * (to[j] - a)).toFixed(1));
        const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
        path.setAttribute('d', `M${points.slice(0, 2)} C${points.slice(2)}`);
        path.setAttribute('opacity', opacity * (.6 + Math.pow(t, 4)));
        path.setAttribute('stroke-width', '.8');
        $('ribbons').append(path);
      }
    }
  }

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
      } else if (Object.hasOwn(NUMBER_WORDS, tok)) {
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
      return { action: 'answer' };
    }
    if (expectedReject && normalizedTranscript.includes(expectedReject)) {
      return { action: 'reject' };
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

  // Only the recognizer needs the actual code. Keep it out of labels and the log.
  function displayPhrase(phrase, withCode) {
    const label = phrase.charAt(0).toUpperCase() + phrase.slice(1);
    return '“' + label + '”' + (withCode ? ' + code' : '');
  }

  function updateCommands() {
    const { triggerPhrase, rejectPhrase, secretCode, requireCodeForReject } = state.settings;
    $('expectedCommandBadge').textContent = displayPhrase(triggerPhrase, secretCode);
    $('rejectCommand').textContent = displayPhrase(rejectPhrase, secretCode && requireCodeForReject);
  }

  // Speech Synthesis
  function populateVoices() {
    if (!('speechSynthesis' in window)) return;
    const voices = window.speechSynthesis.getVoices();
    const current = $('voiceSelect').options.length > 1 ? $('voiceSelect').value : state.settings.voiceURI;
    $('voiceSelect').innerHTML = '<option value="">System default</option>';
    for (const v of voices) {
      const opt = document.createElement('option');
      opt.value = v.voiceURI;
      opt.textContent = `${v.name} (${v.lang})`;
      if (v.voiceURI === current) opt.selected = true;
      $('voiceSelect').appendChild(opt);
    }
  }

  function stopSpeaking() {
    if (state.ringContext) {
      state.ringContext.close().catch(() => {});
      state.ringContext = null;
    }
    state.utterance = null;
    state.isSpeaking = false;
    if ('speechSynthesis' in window) window.speechSynthesis.cancel();
  }

  function speakText(text, onDone, settings = state.settings) {
    if (!('speechSynthesis' in window)) {
      onDone?.();
      return;
    }
    stopSpeaking();
    if (settings.pauseMicWhileSpeaking) stopRecognition();
    const utterance = new SpeechSynthesisUtterance(text);
    utterance.rate = Number(settings.speechRate) || 1;
    const voice = window.speechSynthesis.getVoices().find(v => v.voiceURI === settings.voiceURI);
    if (voice) utterance.voice = voice;

    state.utterance = utterance;
    state.isSpeaking = true;
    const finish = () => {
      if (state.utterance !== utterance) return;
      state.utterance = null;
      state.isSpeaking = false;
      onDone?.();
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
      state.ringContext = ctx;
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
      setTimeout(() => {
        if (state.ringContext !== ctx) return;
        state.ringContext = null;
        ctx.close().catch(() => {});
      }, 700);
    } catch {
      // Autoplay or audio context unavailable
    }
  }

  // Speech Recognition
  function getSpeechRecognitionCtor() {
    return window.SpeechRecognition || window.webkitSpeechRecognition || null;
  }

  function updateMicStatus(label = 'Mic off', status = '') {
    $('micStatusBadge').textContent = label;
    $('micStatusBadge').parentElement.className = ('mic-status ' + status).trim();
    $('micIcon').setAttribute('href', status === 'live' ? '#i-mic' : '#i-mic-off');
  }

  function micUnavailable(reason) {
    stopRecognition();
    state.micError = reason;
    if (state.micTestMode) {
      state.micTestMode = false;
      renderCallStage();
    }
    updateMicStatus('Mic unavailable', 'error');
    $('liveTranscript').textContent = reason;
  }

  function shouldListen() {
    return state.enabled && !state.micError && (state.micTestMode || state.callStatus === 'ringing')
      && !(state.settings.pauseMicWhileSpeaking && state.isSpeaking);
  }

  function startRecognition() {
    if (!shouldListen() || state.recognition) return;
    const Ctor = getSpeechRecognitionCtor();
    if (!Ctor) {
      micUnavailable('Voice recognition needs a supported browser. Try Chrome or use the call buttons.');
      return;
    }
    const rec = new Ctor();
    state.recognition = rec;
    rec.lang = 'en-US';
    rec.continuous = true;
    rec.interimResults = true;
    rec.maxAlternatives = 3;
    updateMicStatus('Starting mic');
    rec.onstart = () => updateMicStatus('Listening', 'live');
    rec.onresult = (event) => {
      for (let i = event.resultIndex; i < event.results.length; i++) {
        const result = event.results[i];
        for (let a = 0; a < result.length; a++) {
          const { action } = evaluateTranscript(result[a].transcript);
          if (!action) continue;
          if (action === 'missing_code') {
            $('liveTranscript').textContent = 'Include your code after the answer phrase.';
            continue;
          }
          if (state.micTestMode) {
            const labels = { answer: 'Answer', reject: 'Decline', silence: 'Mute' };
            $('liveTranscript').textContent = labels[action] + ' command recognized.';
          } else if (action === 'answer') {
            answerCurrentCall('Voice');
          } else if (action === 'reject') {
            rejectCurrentCall('Voice');
          } else if (action === 'silence') {
            muteAnnouncement();
          }
          return;
        }
        if (!state.settings.secretCode) {
          $('liveTranscript').textContent = 'Heard “' + result[0].transcript.trim() + '”';
        }
      }
    };
    rec.onerror = ({ error }) => {
      if (error === 'no-speech' || error === 'aborted') return;
      const blocked = error === 'not-allowed' || error === 'service-not-allowed';
      micUnavailable(blocked
        ? 'Allow microphone access in your browser to use voice commands.'
        : 'Couldn’t start voice recognition. Check your microphone and connection.');
    };
    rec.onend = () => {
      state.recognition = null;
      updateMicStatus();
      if (shouldListen()) setTimeout(startRecognition, 250);
    };
    try {
      rec.start();
    } catch {
      micUnavailable('Couldn’t start the microphone. Try again or use the call buttons.');
    }
  }

  function stopRecognition() {
    const rec = state.recognition;
    state.recognition = null;
    if (rec) {
      rec.onstart = rec.onresult = rec.onend = rec.onerror = null;
      try { rec.abort(); } catch { /* Already stopped. */ }
    }
    if (!state.micError) updateMicStatus();
  }

  function toggleMicTest() {
    if (!state.enabled) return;
    state.micError = '';
    stopSpeaking();
    stopRecognition();
    state.micTestMode = !state.micTestMode;
    renderCallStage();
    if (state.micTestMode) startRecognition();
  }

  // Call Flow
  function setAssistantEnabled(enabled) {
    if (enabled === state.enabled) return;
    state.enabled = enabled;
    state.micError = '';
    state.micTestMode = false;
    clearTimeout(state.repeatTimer);
    stopSpeaking();
    stopRecognition();
    renderCallStage();
    if (enabled && state.callStatus === 'ringing') beginAnnouncements();
  }

  function clearCallTimers() {
    clearTimeout(state.bridgeTimer);
    if (state.repeatTimer) {
      clearTimeout(state.repeatTimer);
      state.repeatTimer = null;
    }
    if (state.callTimer) {
      clearInterval(state.callTimer);
      state.callTimer = null;
    }
  }

  function startIncomingCall(number, fromBridge = false) {
    if (state.currentCall) {
      switchTab('call');
      notify('Finish the current call before starting another.');
      return;
    }
    state.micError = '';
    state.micTestMode = false;
    clearCallTimers();
    stopSpeaking();
    stopRecognition();
    const contact = findContactByNumber(number);
    state.currentCall = {
      number,
      fromBridge,
      name: contact?.name,
      isKnown: Boolean(contact),
      lastTwo: getLastTwoDigits(number)
    };
    state.callStatus = 'ringing';
    $('simNumberInput').setCustomValidity('');
    $('simNumberInput').value = number;
    switchTab('call');
    renderCallStage();
    $('answerManualBtn').focus({ preventScroll: true });
    if (fromBridge) {
      // URL launches have no native hang-up event. Bound unattended listening.
      state.bridgeTimer = setTimeout(() => {
        if (state.callStatus !== 'ringing') return;
        addHistoryEntry(state.currentCall, 'Missed', 'Timeout');
        endActiveCall('Missed call');
      }, 60000);
    }
    if (state.enabled) beginAnnouncements();
  }

  function beginAnnouncements() {
    state.speechMuted = false;
    state.announceCount = 0;
    const announcement = buildAnnouncementText(state.currentCall);
    $('announcementPreview').textContent = '“' + announcement + '”';
    if (!state.settings.pauseMicWhileSpeaking) startRecognition();
    runAnnouncementCycle(announcement);
  }

  function runAnnouncementCycle(announcement) {
    if (!state.enabled || state.callStatus !== 'ringing' || state.speechMuted) return;
    const maxRepeats = Math.max(1, Number(state.settings.maxRepeats) || 4);
    const intervalMs = Math.max(2, Number(state.settings.repeatInterval) || 5) * 1000;
    state.announceCount++;
    speakText(announcement, () => {
      if (state.callStatus !== 'ringing') return;
      startRecognition();
      if (!state.speechMuted && state.announceCount < maxRepeats) {
        state.repeatTimer = setTimeout(() => runAnnouncementCycle(announcement), intervalMs);
      }
    });
    // A real phone already rings. Use the extra chime only for simulations.
    if (!state.currentCall.fromBridge) playRingTone();
  }

  function muteAnnouncement() {
    state.speechMuted = true;
    clearTimeout(state.repeatTimer);
    stopSpeaking();
    $('announcementPreview').textContent = 'Announcements muted';
    $('silenceSpeechBtn').disabled = true;
    startRecognition();
  }

  function answerCurrentCall(method) {
    if (state.callStatus !== 'ringing') return;
    state.micError = '';
    clearCallTimers();
    stopSpeaking();
    stopRecognition();
    state.callStatus = 'active';
    addHistoryEntry(state.currentCall, 'Answered', method);
    renderCallStage();
    $('endCallBtn').focus({ preventScroll: true });
    if (state.enabled && !state.speechMuted && !state.currentCall.fromBridge) {
      speakText(state.currentCall.isKnown ? 'Call connected with ' + state.currentCall.name + '.' : 'Call connected.');
    }
    const start = Date.now();
    state.callTimer = setInterval(() => {
      const elapsed = Math.floor((Date.now() - start) / 1000);
      const mins = String(Math.floor(elapsed / 60)).padStart(2, '0');
      const secs = String(elapsed % 60).padStart(2, '0');
      $('activeCallTimer').textContent = mins + ':' + secs;
    }, 1000);
  }

  function rejectCurrentCall(method) {
    if (state.callStatus !== 'ringing') return;
    addHistoryEntry(state.currentCall, 'Declined', method);
    endActiveCall('Call declined');
  }

  function endActiveCall(message = 'Call ended') {
    state.micError = '';
    clearCallTimers();
    stopSpeaking();
    stopRecognition();
    state.callStatus = 'idle';
    state.currentCall = null;
    renderCallStage();
    notify(message);
    $(state.enabled ? 'toggleMicTestBtn' : 'assistantToggle').focus({ preventScroll: true });
  }

  function renderCallStage() {
    const call = state.currentCall;
    updateReturnButton();
    syncWakeLock();
    $('browserNotice').hidden = Boolean(call?.fromBridge) || loadJSON(STORAGE_KEYS.noticeDismissed, false);
    $('bridgeNotice').hidden = !call?.fromBridge;
    $('assistantToggle').setAttribute('aria-checked', String(state.enabled));
    $('assistantLabel').textContent = state.enabled ? 'Assistant on' : 'Assistant off';
    const classes = $('tab-call').classList;
    classes.toggle('manual', !state.enabled);
    classes.toggle('in-call', Boolean(call));
    classes.toggle('connected', state.callStatus === 'active');
    const mode = state.micTestMode ? 'testing' : state.callStatus;
    const labels = {
      idle: state.enabled ? 'Standby' : 'Manual mode',
      testing: 'Mic test',
      ringing: 'Incoming call',
      active: call?.fromBridge ? 'Answered in app' : 'Connected'
    };
    $('callStage').className = 'call-stage state-' + mode;
    $('callStateLabel').textContent = labels[mode];
    $('incomingActions').hidden = mode !== 'ringing';
    $('activeCallActions').hidden = mode !== 'active';
    if (mode !== 'active' || !state.callTimer) $('activeCallTimer').textContent = '00:00';
    $('silenceSpeechBtn').disabled = false;
    $('silenceSpeechBtn').hidden = !state.enabled;
    $('announcementPreview').textContent = '';
    $('liveTranscript').textContent = '';
    $('toggleMicTestBtn').hidden = Boolean(call) || !state.enabled;
    $('toggleMicTestBtn').setAttribute('aria-pressed', String(state.micTestMode));
    $('toggleMicTestBtn').querySelector('span').textContent = state.micTestMode ? 'Stop test' : 'Test microphone';
    $('testSpeechBtn').disabled = Boolean(call) || !state.enabled;
    $('testDeepLinkBtn').disabled = Boolean(call);
    $('callerAvatar').textContent = '';
    if (call) {
      $('callerAvatar').textContent = call.isKnown ? initials(call.name) : call.lastTwo;
      $('callerDisplayName').textContent = call.name || 'Unknown caller';
      $('callerDisplayNumber').textContent = call.number;
    } else if (!state.enabled) {
      $('callerDisplayName').textContent = 'Voice assistant is off';
      $('callerDisplayNumber').textContent = 'You can still simulate calls and answer manually.';
    } else if (state.micTestMode) {
      $('callerDisplayName').textContent = 'Test your microphone';
      $('callerDisplayNumber').textContent = 'Try saying ' + $('expectedCommandBadge').textContent + '.';
    } else {
      $('callerDisplayName').textContent = 'Waiting for a call';
      $('callerDisplayNumber').textContent = state.micError ? '' : 'Simulate an incoming call to get started.';
    }
  }

  // Contacts Management
  function addOrUpdateContact(name, phone) {
    const cleanName = String(name || '').trim();
    const cleanPhone = String(phone || '').trim();
    if (!cleanName || !normalizeDigits(cleanPhone)) return false;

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
    return true;
  }

  function saveContacts() {
    saveJSON(STORAGE_KEYS.contacts, state.contacts);
    renderContacts();
  }

  function initials(name) {
    return name.trim().split(/\s+/).slice(0, 2).map(word => Array.from(word)[0]).join('').toUpperCase();
  }

  function contactInfo(title, subtitle) {
    const info = element('span', 'list-main');
    info.append(element('span', 'list-title', title), element('span', 'list-sub', subtitle));
    return info;
  }

  function testButton(number, name) {
    const button = element('button', 'secondary');
    button.setAttribute('aria-label', 'Simulate a call from ' + name);
    button.append(icon('incoming'), element('span', '', 'Test call'));
    button.onclick = () => startIncomingCall(number);
    return button;
  }

  function renderContacts(picking = false) {
    const query = $(picking ? 'pickerSearch' : 'contactSearchInput').value.trim().toLowerCase();
    const digits = /^[+()\d.\s-]+$/.test(query) && normalizeDigits(query);
    const filtered = state.contacts.filter(c =>
      c.name.toLowerCase().includes(query) || (digits && normalizeDigits(c.phone).includes(digits))
    );
    $('contactCount').textContent = String(state.contacts.length);
    const list = $(picking ? 'pickerList' : 'contactsList');
    list.replaceChildren();
    if (!filtered.length) {
      list.append(element('li', 'empty-state', query ? 'No matching contacts.' : 'No saved contacts yet.'));
      return;
    }

    const fragment = document.createDocumentFragment();
    for (const contact of filtered) {
      const li = element('li');
      const avatar = element('span', 'disc mint', initials(contact.name));
      avatar.setAttribute('aria-hidden', 'true');
      const info = contactInfo(contact.name, contact.phone);
      if (picking) {
        const button = element('button', 'pick');
        button.append(avatar, info, icon('incoming'));
        button.onclick = () => {
          $('pickerDialog').close();
          startIncomingCall(contact.phone);
        };
        li.append(button);
      } else {
        const remove = element('button', 'icon-btn');
        remove.append(icon('trash'));
        remove.setAttribute('aria-label', 'Delete ' + contact.name);
        remove.onclick = () => confirmDelete('Delete contact?', 'Remove ' + contact.name + ' from VoxCall?', () => {
          state.contacts = state.contacts.filter(c => c.id !== contact.id);
          saveContacts();
          notify('Contact deleted');
        });
        li.append(avatar, info, testButton(contact.phone, contact.name), remove);
      }
      fragment.append(li);
    }
    list.append(fragment);
  }

  function pickSavedContact() {
    if (!state.contacts.length) {
      switchTab('contacts');
      $('addDialog').showModal();
      return;
    }
    $('pickerSearch').value = '';
    renderContacts(true);
    $('pickerDialog').showModal();
  }

  async function handlePickPhoneContacts() {
    if (!('contacts' in navigator) || !('select' in navigator.contacts)) {
      $('contactSyncStatus').textContent =
        'This browser can’t open phone contacts. Import a .vcf file or add a contact manually.';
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
      if (imported) saveContacts();
      $('contactSyncStatus').textContent = `Imported ${imported} ${imported === 1 ? 'number' : 'numbers'} from your phone.`;
    } catch (err) {
      if (err.name !== 'AbortError') $('contactSyncStatus').textContent = 'Couldn’t open phone contacts. Try importing a .vcf file.';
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
      id: 'h_' + Date.now(),
      caller: callInfo.name || 'Unknown caller',
      number: callInfo.number,
      outcome,
      method,
      timestamp: new Date().toISOString()
    });
    state.history = state.history.slice(0, 50);
    saveJSON(STORAGE_KEYS.history, state.history);
    if ($('tab-history').classList.contains('active')) renderHistory();
  }

  function renderHistory() {
    const list = $('historyList');
    list.replaceChildren();
    $('clearHistoryBtn').disabled = !state.history.length;
    if (!state.history.length) {
      const empty = element('li', 'empty-state');
      empty.append(icon('history'), element('strong', '', 'No calls yet'),
        element('span', '', 'Answered and declined calls will appear here.'));
      list.append(empty);
    }
    for (const item of state.history) {
      const li = element('li');
      const answered = item.outcome === 'Answered';
      const badge = element('span', answered ? 'disc mint' : 'disc coral');
      badge.append(icon(answered ? 'phone' : 'end'));
      const method = item.method === 'Timeout' ? '' : item.method?.startsWith('Voice') ? 'Voice' : 'Manual';
      // Older entries already store a local date string. Keep that format intact.
      const time = element('time', '', item.timestamp);
      if (/^\d{4}-\d\d-\d\dT/.test(item.timestamp)) {
        const date = new Date(item.timestamp);
        time.dateTime = item.timestamp;
        time.title = date.toLocaleString();
        const today = new Date().toDateString() === date.toDateString();
        time.textContent = date.toLocaleString(undefined, {
          ...(!today && { month: 'short', day: 'numeric' }), hour: 'numeric', minute: '2-digit'
        });
      }
      li.append(badge, contactInfo(item.caller, [item.number, item.outcome, method].filter(Boolean).join(' · ')),
        time, testButton(item.number, item.caller));
      list.append(li);
    }
  }

  // Settings UI
  function syncSettingsUI() {
    $('triggerPhraseInput').value = state.settings.triggerPhrase;
    $('secretCodeInput').value = state.settings.secretCode;
    $('rejectPhraseInput').value = state.settings.rejectPhrase;
    $('requireCodeForReject').checked = Boolean(state.settings.requireCodeForReject);
    $('speechRateInput').value = String(state.settings.speechRate);
    $('speechRateVal').textContent = Number(state.settings.speechRate).toFixed(2) + '×';
    $('repeatIntervalInput').value = String(state.settings.repeatInterval);
    $('maxRepeatsInput').value = String(state.settings.maxRepeats);
    $('pauseMicWhileSpeaking').checked = Boolean(state.settings.pauseMicWhileSpeaking);
    $('keepAwake').checked = Boolean(state.settings.keepAwake);
    updateCodePreview();
    updateCommands();
  }

  function updateCodePreview() {
    const phrase = $('triggerPhraseInput').value.trim() || 'answer it';
    const coded = Boolean($('secretCodeInput').value.trim());
    $('codePreview').textContent = coded
      ? 'Say “' + phrase + '” followed by your code.'
      : 'Leave blank to answer with the phrase alone.';
    $('clearCodeBtn').disabled = !coded;
    $('requireCodeForReject').disabled = !coded;
  }

  function saveSettingsFromForm() {
    state.settings = {
      triggerPhrase: $('triggerPhraseInput').value.trim() || 'answer it',
      secretCode: $('secretCodeInput').value.trim(),
      rejectPhrase: $('rejectPhraseInput').value.trim() || 'reject it',
      requireCodeForReject: !$('requireCodeForReject').disabled && $('requireCodeForReject').checked,
      voiceURI: $('voiceSelect').value,
      speechRate: Number($('speechRateInput').value) || 1.0,
      repeatInterval: Math.max(2, Number($('repeatIntervalInput').value) || 5),
      maxRepeats: Math.max(1, Number($('maxRepeatsInput').value) || 4),
      pauseMicWhileSpeaking: $('pauseMicWhileSpeaking').checked,
      keepAwake: $('keepAwake').checked
    };
    saveJSON(STORAGE_KEYS.settings, state.settings);
    syncSettingsUI();
    syncWakeLock();
  }

  function switchTab(tabName) {
    if (tabName === 'contacts') renderContacts();
    if (tabName === 'history') renderHistory();
    clearTimeout(toastTimer);
    $('toast').textContent = '';
    if (tabName !== 'call' && state.micTestMode) toggleMicTest();
    document.querySelectorAll('.tab-panel').forEach(panel => {
      panel.classList.toggle('active', panel.id === 'tab-' + tabName);
    });
    document.querySelectorAll('.nav-btn').forEach(btn => {
      const current = btn.dataset.tab === tabName;
      btn.classList.toggle('active', current);
      if (current) btn.setAttribute('aria-current', 'page');
      else btn.removeAttribute('aria-current');
    });
    const heading = $('tab-' + tabName).querySelector('h1');
    document.title = 'VoxCall — ' + heading.firstChild.textContent.trim();
    updateReturnButton();
    window.scrollTo(0, 0);
  }

  function updateReturnButton() {
    $('returnCallBtn').hidden = !state.currentCall || $('tab-call').classList.contains('active');
    $('returnCallBtn').querySelector('span').textContent =
      state.callStatus === 'ringing' ? 'Return to incoming call' : 'Return to active call';
  }

  function renderTheme() {
    const dark = document.documentElement.dataset.theme === 'dark';
    $('themeBtn').setAttribute('aria-pressed', String(dark));
    $('themeBtn').querySelector('use').setAttribute('href', dark ? '#i-sun' : '#i-moon');
    document.querySelector('meta[name="theme-color"]').content = dark ? '#151f2b' : '#ffffff';
  }

  function needsWakeLock() {
    return state.enabled && state.settings.keepAwake && state.currentCall && !document.hidden;
  }

  async function syncWakeLock() {
    if (!navigator.wakeLock || state.requestingWakeLock) return;
    try {
      if (!needsWakeLock()) {
        await state.wakeLock?.release();
        return;
      }
      if (state.wakeLock) return;
      state.requestingWakeLock = true;
      const lock = await navigator.wakeLock.request('screen');
      state.wakeLock = lock;
      lock.addEventListener('release', () => {
        if (state.wakeLock === lock) state.wakeLock = null;
      });
      if (!needsWakeLock()) await lock.release();
    } catch {
      notify('Your device blocked the screen wake lock.');
    } finally {
      state.requestingWakeLock = false;
    }
  }

  function setupPWAInstall() {
    if ('serviceWorker' in navigator) {
      navigator.serviceWorker.register('./sw.js').catch(() => {});
    }

    window.addEventListener('beforeinstallprompt', (e) => {
      e.preventDefault();
      state.deferredPrompt = e;
    });

    $('installBtn').addEventListener('click', async () => {
      if (state.deferredPrompt) {
        state.deferredPrompt.prompt();
        await state.deferredPrompt.userChoice;
        state.deferredPrompt = null;
      } else if (typeof $('installDialog').showModal === 'function') {
        $('installDialog').showModal();
      }
    });
  }

  function checkDeepLinkIncoming() {
    const baseHref = window.location.href.split(/[?#]/)[0];
    $('deepLinkExample').textContent = `${baseHref}?incoming=%CALL_NUMBER%&autostart=1`;

    const params = new URLSearchParams(window.location.search);
    const incoming = params.get('incoming');
    if (incoming) {
      $('simNumberInput').value = incoming;
      if (params.get('autostart') === '1') {
        startIncomingCall(incoming, true);
        // Refreshing or reopening the app should not replay the same call.
        const url = new URL(window.location.href);
        url.searchParams.delete('incoming');
        url.searchParams.delete('autostart');
        history.replaceState(history.state, '', url);
      }
    }
  }

  function validPhone(input) {
    input.setCustomValidity(normalizeDigits(input.value) ? '' : 'Enter a phone number with at least one digit.');
    return input.reportValidity();
  }

  function setupSimulator() {
    $('simForm').onsubmit = event => {
      event.preventDefault();
      if (validPhone($('simNumberInput'))) startIncomingCall($('simNumberInput').value.trim());
    };
    $('presetSavedBtn').onclick = pickSavedContact;
    $('presetUnknownBtn').onclick = () => {
      let number;
      do {
        number = '+1 555 ' + Math.floor(1000000 + Math.random() * 9000000);
      } while (findContactByNumber(number));
      startIncomingCall(number);
    };
    const input = $('padNumber');
    $('openKeypad').onclick = () => {
      input.value = $('simNumberInput').value;
      input.setCustomValidity('');
      $('padDialog').showModal();
    };
    for (const digit of '123456789+0#') {
      const key = element('button', '', digit);
      key.type = 'button';
      key.onclick = () => {
        input.value += digit;
        input.setCustomValidity('');
        input.scrollLeft = input.scrollWidth;
      };
      $('digits').append(key);
    }
    $('eraseDigit').onclick = () => {
      input.value = input.value.slice(0, -1);
      input.setCustomValidity('');
    };
    $('padForm').onsubmit = event => {
      event.preventDefault();
      if (!validPhone(input)) return;
      $('padDialog').close();
      startIncomingCall(input.value.trim());
    };
    $('toggleMicTestBtn').onclick = toggleMicTest;
    $('answerManualBtn').onclick = () => answerCurrentCall('Manual');
    $('rejectManualBtn').onclick = () => rejectCurrentCall('Manual');
    $('silenceSpeechBtn').onclick = muteAnnouncement;
    $('endCallBtn').onclick = () => endActiveCall();
  }

  function setupContacts() {
    $('pickContactsBtn').onclick = handlePickPhoneContacts;
    $('importBtn').onclick = () => $('vcfFileInput').click();
    $('vcfFileInput').onchange = async ({ target }) => {
      const file = target.files?.[0];
      if (!file) return;
      try {
        const count = parseVcfContent(await file.text());
        if (count) saveContacts();
        $('contactSyncStatus').textContent = count
          ? `Imported ${count} ${count === 1 ? 'number' : 'numbers'} from ${file.name}.`
          : 'No contacts with phone numbers found in that file.';
      } catch {
        $('contactSyncStatus').textContent = 'Couldn’t read that file. Try a different .vcf file.';
      }
      target.value = '';
    };
    $('addContactBtn').onclick = () => $('addDialog').showModal();
    $('contactNameInput').oninput = () => $('contactNameInput').setCustomValidity('');
    $('addContactForm').onsubmit = event => {
      event.preventDefault();
      const name = $('contactNameInput');
      name.setCustomValidity(name.value.trim() ? '' : 'Enter a name.');
      if (!name.reportValidity() || !validPhone($('contactPhoneInput'))) return;
      if (addOrUpdateContact(name.value, $('contactPhoneInput').value)) {
        $('contactSearchInput').value = '';
        saveContacts();
        $('addDialog').close();
        $('addContactForm').reset();
        $('contactSyncStatus').textContent = '';
        notify('Contact saved');
      }
    };
    $('contactSearchInput').oninput = () => renderContacts();
    $('pickerSearch').oninput = () => renderContacts(true);
  }

  function setupSettings() {
    if (!navigator.wakeLock) {
      $('keepAwake').disabled = true;
      $('keepAwake').parentElement.append(' (unavailable)');
    }
    $('triggerPhraseInput').oninput = $('secretCodeInput').oninput = updateCodePreview;
    $('speechRateInput').oninput = () => {
      $('speechRateVal').textContent = Number($('speechRateInput').value).toFixed(2) + '×';
    };
    $('clearCodeBtn').onclick = () => {
      $('secretCodeInput').value = '';
      updateCodePreview();
      $('secretCodeInput').focus();
    };
    $('settingsForm').onsubmit = event => {
      event.preventDefault();
      saveSettingsFromForm();
      notify('Settings saved');
    };
    $('testSpeechBtn').onclick = () => {
      if (!('speechSynthesis' in window)) {
        notify('Voice playback isn’t supported in this browser.');
        return;
      }
      const sample = state.contacts[0]?.name || 'Alex';
      speakText('Incoming call from ' + sample + '. Last two digits 4 7, unknown user.', null, {
        voiceURI: $('voiceSelect').value,
        speechRate: $('speechRateInput').value
      });
    };
  }

  function init() {
    drawWaves();
    renderTheme();
    $('themeBtn').onclick = () => {
      const theme = document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark';
      document.documentElement.dataset.theme = theme;
      renderTheme();
      try { localStorage.setItem('voxcall_theme', theme); } catch { /* Session only. */ }
    };
    document.querySelectorAll('[data-tab], [data-go]').forEach(button => {
      button.onclick = () => switchTab(button.dataset.tab || button.dataset.go);
    });
    document.querySelectorAll('[data-close]').forEach(button => {
      button.onclick = () => button.closest('dialog').close();
    });
    document.querySelectorAll('input[type=tel]').forEach(input => {
      input.oninput = () => input.setCustomValidity('');
    });
    $('dismissNoticeBtn').onclick = () => {
      $('browserNotice').hidden = true;
      saveJSON(STORAGE_KEYS.noticeDismissed, true);
    };
    $('assistantToggle').onclick = () => {
      setAssistantEnabled(!state.enabled);
      saveJSON(STORAGE_KEYS.enabled, state.enabled);
    };
    window.addEventListener('storage', event => {
      if (event.key === STORAGE_KEYS.enabled) setAssistantEnabled(loadJSON(STORAGE_KEYS.enabled, true));
    });
    document.addEventListener('visibilitychange', syncWakeLock);
    $('testDeepLinkBtn').onclick = () => startIncomingCall('+1 555 901 3489');
    $('clearHistoryBtn').onclick = () => confirmDelete('Clear call history?', 'This removes all calls from your VoxCall history.', () => {
      state.history = [];
      saveJSON(STORAGE_KEYS.history, state.history);
      renderHistory();
      notify('Call history cleared');
    });
    if ('speechSynthesis' in window) {
      populateVoices();
      window.speechSynthesis.addEventListener('voiceschanged', populateVoices);
    }
    syncSettingsUI();
    renderCallStage();
    setupSimulator();
    setupContacts();
    setupSettings();
    setupPWAInstall();
    checkDeepLinkIncoming();
  }

  init();
})();
