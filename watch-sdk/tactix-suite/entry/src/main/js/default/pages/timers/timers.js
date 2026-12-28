import router from '@system.router';
import bridge from '../../common/bridge.js';
import geo from '../../common/geo.js';
import store from '../../common/store.js';
import sensors from '../../common/sensors.js';

function formatCountdown(sec) {
    var s = Math.max(0, Math.floor(sec));
    var h = Math.floor(s / 3600);
    var m = Math.floor((s % 3600) / 60);
    var rem = s % 60;
    if (h > 0) return geo.pad(h, 2) + ':' + geo.pad(m, 2) + ':' + geo.pad(rem, 2);
    return geo.pad(m, 2) + ':' + geo.pad(rem, 2);
}

export default {
    data: {
        nvg: false,
        nvgBright: 5,
        stealth: false,
        durationSec: 1800,
        remainingSec: 1800,
        endAtMs: 0,
        running: false,
        repeat: false,
        shiftCount: 0,
        timeText: '30:00',
        shiftText: 'SHIFT #0 · SILENT',
        startBtnLabel: 'START',
        repeatBtnLabel: 'REPEAT OFF',
        bgColor: '#000000',
        fgMain: '#e8ffe8',
        fgAccent: '#4cff82',
        fgSub: '#8eb89b',
        btnBg: '#163520',
        btnFg: '#e8ffe8',
        tickId: null
    },
    onInit: function () {
        var self = this;
        store.loadState(function (st) {
            self.nvg = !!st.nvg;
            self.nvgBright = st.nvgBright || 5;
            self.stealth = !!st.stealth;
            bridge.setStealth(self.stealth);
            self.refreshTheme();
        });
        store.loadTimers(function (t) {
            self.loadTimerObj(t);
        });
        bridge.listen(function (msg) {
            if (!msg || !msg.t) return;
            if (msg.t === 'tactix_alarm_ok') {
                self.shiftText = msg.ok ? (msg.msg || 'WATCH ALM SET') : 'ALM FAIL';
                sensors.vibrate('short');
            }
        });
    },
    onShow: function () {
        var self = this;
        self.refreshTheme();
        sensors.applyDisplayProfile(self.nvg, self.nvgBright);
        if (!self.stealth) {
            bridge.start();
        }
        store.loadState(function (st) {
            self.nvg = !!st.nvg;
            self.nvgBright = st.nvgBright || 5;
            self.stealth = !!st.stealth;
            bridge.setStealth(self.stealth);
            self.refreshTheme();
            sensors.applyDisplayProfile(self.nvg, self.nvgBright);
            if (!self.stealth) bridge.start();
        });
        store.loadTimers(function (t) {
            self.loadTimerObj(t);
            self.updateTick();
        });
        self.tickId = setInterval(function () {
            self.updateTick();
        }, 1000);
    },
    onHide: function () {
        if (this.tickId) {
            clearInterval(this.tickId);
            this.tickId = null;
        }
        bridge.stop();
    },
    onDestroy: function () {
        this.onHide();
    },
    loadTimerObj: function (t) {
        if (!t) return;
        this.durationSec = t.durationSec || 1800;
        this.endAtMs = t.endAtMs || 0;
        this.repeat = !!t.repeat;
        this.shiftCount = t.shiftCount || 0;
        this.running = !!t.running;
        if (this.running && this.endAtMs > 0) {
            this.remainingSec = Math.max(0, Math.ceil((this.endAtMs - Date.now()) / 1000));
        } else {
            this.remainingSec = this.durationSec;
        }
        this.syncLabels();
    },
    saveTimerObj: function () {
        store.saveTimers({
            durationSec: this.durationSec,
            endAtMs: this.endAtMs,
            repeat: this.repeat,
            shiftCount: this.shiftCount,
            running: this.running
        });
    },
    refreshTheme: function () {
        this.bgColor = '#000000';
        if (this.nvg) {
            this.fgMain = '#ff3b30';
            this.fgAccent = '#d93025';
            this.fgSub = '#9e231c';
            this.btnBg = '#1f0606';
            this.btnFg = '#ff4f45';
        } else {
            this.fgMain = '#e8ffe8';
            this.fgAccent = '#4cff82';
            this.fgSub = '#8eb89b';
            this.btnBg = '#163520';
            this.btnFg = '#e8ffe8';
        }
    },
    syncLabels: function () {
        this.timeText = formatCountdown(this.remainingSec);
        this.startBtnLabel = this.running ? 'STOP' : 'START';
        this.repeatBtnLabel = this.repeat ? 'REPEAT ON' : 'REPEAT OFF';
        this.shiftText = 'SHIFT #' + this.shiftCount + ' · SILENT';
    },
    updateTick: function () {
        if (!this.running) {
            this.syncLabels();
            return;
        }
        var rem = Math.ceil((this.endAtMs - Date.now()) / 1000);
        if (rem <= 0) {
            if (this.repeat) {
                this.shiftCount += 1;
                this.endAtMs = Date.now() + (this.durationSec * 1000);
                this.remainingSec = this.durationSec;
                sensors.vibrate('triple');
            } else {
                this.running = false;
                this.endAtMs = 0;
                this.remainingSec = 0;
                sensors.vibrate('alarm');
            }
            this.saveTimerObj();
        } else {
            this.remainingSec = rem;
        }
        this.syncLabels();
    },
    setPreset: function (sec) {
        this.durationSec = sec;
        this.remainingSec = sec;
        this.endAtMs = this.running ? (Date.now() + sec * 1000) : 0;
        this.saveTimerObj();
        this.syncLabels();
        sensors.vibrate('short');
    },
    preset5m: function () { this.setPreset(300); },
    preset15m: function () { this.setPreset(900); },
    preset30m: function () { this.setPreset(1800); },
    preset1h: function () { this.setPreset(3600); },
    preset2h: function () { this.setPreset(7200); },
    toggleRun: function () {
        if (this.running) {
            this.running = false;
            this.endAtMs = 0;
            this.durationSec = Math.max(60, this.remainingSec);
        } else {
            var base = this.remainingSec > 0 ? this.remainingSec : this.durationSec;
            this.running = true;
            this.endAtMs = Date.now() + (base * 1000);
            this.remainingSec = base;
        }
        this.saveTimerObj();
        this.syncLabels();
        sensors.vibrate('short');
    },
    resetTimer: function () {
        this.running = false;
        this.endAtMs = 0;
        this.shiftCount = 0;
        this.remainingSec = this.durationSec;
        this.saveTimerObj();
        this.syncLabels();
    },
    toggleRepeat: function () {
        this.repeat = !this.repeat;
        this.saveTimerObj();
        this.syncLabels();
        sensors.vibrate('short');
    },
    setWatchAlarm: function () {
        if (this.stealth) {
            this.shiftText = 'Stealth: offline';
            return;
        }
        var base = this.remainingSec > 0 ? this.remainingSec : this.durationSec;
        var mins = Math.max(1, Math.round(base / 60));
        bridge.send({ t: 'tactix_alarm_set', mins: mins, label: 'TACTIX +' + mins + 'm' });
        this.shiftText = 'ALM +' + mins + 'm SENT';
        sensors.vibrate('short');
    },
    testVib: function () {
        sensors.vibrate('triple');
    },
    onRootSwipe: function (e) { if (e && e.direction === 'right') this.goBack(); },
    goBack: function () { router.replace({ uri: 'pages/main/main' }); }
};
