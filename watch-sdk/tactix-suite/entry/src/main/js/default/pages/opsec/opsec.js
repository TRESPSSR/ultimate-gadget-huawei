import router from '@system.router';
import bridge from '../../common/bridge.js';
import store from '../../common/store.js';
import sensors from '../../common/sensors.js';
import battery from '../../common/battery.js';

var GPS_MODES = ['off', 'oneshot', 'cont'];
var GPS_LABELS = { off: 'GPS: OFF', oneshot: 'GPS: 1-FIX', cont: 'GPS: CONT' };

export default {
    data: {
        nvg: false,
        nvgBright: 5,
        stealth: false,
        sensorsOff: false,
        gpsMode: 'oneshot',
        zoom: 14,
        qnh: 1013.25,
        lat: 0,
        lon: 0,
        alt: 0,
        ledsOn: false,
        liftOn: false,
        dndOn: false,
        notifOn: false,
        ledsLabel: 'LED --',
        liftLabel: 'LIFT --',
        dndLabel: 'DND --',
        notifLabel: 'NTF --',
        battPct: -1,
        charging: false,
        battHeader: 'BATT: --%',
        estDetail: 'EST: --',
        obsDetail: '',
        nvgLabel: 'NVG OFF',
        brightLabel: 'LVL 5',
        stealthLabel: 'STLTH OFF',
        gpsLabel: 'GPS: 1-FIX',
        noteText: 'Cut BT in Watch QS for full RF off',
        killArmed: false,
        killTimer: null,
        killBtnLabel: 'KILL SWITCH',
        bgColor: '#000000',
        fgMain: '#e8ffe8',
        fgAccent: '#4cff82',
        fgSub: '#8eb89b',
        btnBg: '#163520',
        btnFg: '#e8ffe8',
        killBg: '#5c1410',
        killFg: '#ffb4ad'
    },
    onInit: function () {
        var self = this;
        store.loadState(function (st) {
            self.loadFromState(st);
        });
        bridge.listen(function (msg) {
            if (!msg || !msg.t || self.stealth) return;
            if (msg.t === 'tactix_sys_state') {
                if (typeof msg.leds !== 'undefined') {
                    self.ledsOn = !!msg.leds;
                    self.sensorsOff = !self.ledsOn;
                }
                if (typeof msg.lift !== 'undefined') self.liftOn = !!msg.lift;
                if (typeof msg.dnd !== 'undefined') self.dndOn = !!msg.dnd;
                if (typeof msg.notif !== 'undefined') self.notifOn = !!msg.notif;
                self.refreshUi();
                self.noteText = 'Watch sys state synced';
            } else if (msg.t === 'tactix_gps') {
                self.noteText = 'Phone GPS+Time synced';
            }
        });
    },
    onShow: function () {
        var self = this;
        sensors.applyDisplayProfile(self.nvg, self.nvgBright);
        self.refreshBattery();
        self.startBridge();
        store.loadState(function (st) {
            var prevStealth = self.stealth;
            self.loadFromState(st);
            sensors.applyDisplayProfile(self.nvg, self.nvgBright);
            self.refreshBattery();
            if (self.stealth !== prevStealth) {
                self.startBridge();
            }
        });
    },
    startBridge: function () {
        var self = this;
        if (self.stealth) return;
        bridge.start(function (err) {
            if (!err) {
                bridge.send({ t: 'tactix_sys_req' });
            }
        });
    },
    onHide: function () {
        if (this.killTimer) {
            clearTimeout(this.killTimer);
            this.killTimer = null;
        }
        this.killArmed = false;
        this.killBtnLabel = 'KILL SWITCH';
        bridge.stop();
    },
    loadFromState: function (st) {
        if (!st) return;
        this.nvg = !!st.nvg;
        this.nvgBright = st.nvgBright || 5;
        this.stealth = !!st.stealth;
        this.sensorsOff = !!st.sensorsOff;
        this.gpsMode = st.gpsMode || 'oneshot';
        this.zoom = st.zoom || 14;
        this.qnh = st.qnh || 1013.25;
        if (!this.stealth) {
            this.lat = st.lat || 0;
            this.lon = st.lon || 0;
            this.alt = st.alt || 0;
        }
        bridge.setStealth(this.stealth);
        this.refreshUi();
    },
    save: function () {
        store.saveState({
            nvg: this.nvg,
            nvgBright: this.nvgBright,
            stealth: this.stealth,
            sensorsOff: this.sensorsOff,
            gpsMode: this.gpsMode,
            zoom: this.zoom,
            qnh: this.qnh,
            lat: this.stealth ? 0 : this.lat,
            lon: this.stealth ? 0 : this.lon,
            alt: this.stealth ? 0 : this.alt,
            mgrsPrec: 5
        });
    },
    refreshUi: function () {
        this.nvgLabel = this.nvg ? 'NVG ON' : 'NVG OFF';
        this.brightLabel = 'LVL ' + this.nvgBright;
        this.stealthLabel = this.stealth ? 'STLTH ON' : 'STLTH OFF';
        this.gpsLabel = GPS_LABELS[this.gpsMode] || 'GPS: 1-FIX';
        this.ledsLabel = this.ledsOn ? 'LED ON' : 'LED OFF';
        this.liftLabel = this.liftOn ? 'LIFT ON' : 'LIFT OFF';
        this.dndLabel = this.dndOn ? 'DND ON' : 'DND OFF';
        this.notifLabel = this.notifOn ? 'NTF ON' : 'NTF OFF';
        this.bgColor = '#000000';
        if (this.nvg) {
            this.fgMain = '#ff3b30';
            this.fgAccent = '#d93025';
            this.fgSub = '#9e231c';
            this.btnBg = '#1f0606';
            this.btnFg = '#ff4f45';
            this.killBg = '#3b0907';
            this.killFg = '#ff7b72';
        } else {
            this.fgMain = '#e8ffe8';
            this.fgAccent = '#4cff82';
            this.fgSub = '#8eb89b';
            this.btnBg = '#163520';
            this.btnFg = '#e8ffe8';
            this.killBg = '#6e1410';
            this.killFg = '#ffcac4';
        }
        this.recalcEst();
    },
    recalcEst: function () {
        var pct = this.battPct >= 0 ? this.battPct : 100;
        var est = battery.estimate(pct, {
            nvg: this.nvg,
            stealth: this.stealth,
            sensorsOff: this.sensorsOff || this.nvg || this.stealth,
            btOff: this.stealth,
            gpsMode: this.gpsMode,
            torchLevel: 0
        });
        var chg = this.charging ? ' CHG' : '';
        this.battHeader = 'GT5 PRO BATT: ' + (this.battPct >= 0 ? (this.battPct + '%') : 'EST 100%') + chg;
        this.estDetail = est.detailText;
    },
    refreshBattery: function () {
        var self = this;
        sensors.getBattery(function (info) {
            self.battPct = info.pct;
            self.charging = info.charging;
            self.recalcEst();
            battery.recordAndCalcObserved(info.pct, info.charging, Date.now(), store, function (obs) {
                self.obsDetail = obs ? obs.text : '';
            });
        });
    },
    toggleNvg: function () {
        this.nvg = !this.nvg;
        if (this.nvg) this.sensorsOff = true;
        this.save();
        sensors.applyDisplayProfile(this.nvg, this.nvgBright);
        this.refreshUi();
        sensors.vibrate('short');
        if (!this.stealth) {
            bridge.send({ t: 'tactix_opsec', nvg: this.nvg ? 1 : 0, stealth: 0, gpsMode: this.gpsMode });
        }
    },
    brightDown: function () {
        if (this.nvgBright > 1) this.nvgBright -= 2;
        if (this.nvgBright < 1) this.nvgBright = 1;
        this.save();
        if (this.nvg) sensors.setNvgBrightness(this.nvgBright);
        this.refreshUi();
    },
    brightUp: function () {
        if (this.nvgBright < 20) this.nvgBright += 2;
        if (this.nvgBright > 20) this.nvgBright = 20;
        this.save();
        if (this.nvg) sensors.setNvgBrightness(this.nvgBright);
        this.refreshUi();
    },
    toggleStealth: function () {
        this.stealth = !this.stealth;
        bridge.setStealth(this.stealth);
        if (this.stealth) {
            this.nvg = true;
            this.sensorsOff = true;
            this.gpsMode = 'off';
            this.noteText = 'Now toggle BT OFF in Watch Quick Settings';
        } else {
            this.noteText = 'Stealth OFF (reconnect phone if cut)';
        }
        this.save();
        sensors.applyDisplayProfile(this.nvg, this.nvgBright);
        this.refreshUi();
        sensors.vibrate('double');
    },
    cycleGps: function () {
        var i = GPS_MODES.indexOf(this.gpsMode);
        this.gpsMode = GPS_MODES[(i + 1) % GPS_MODES.length];
        this.save();
        this.refreshUi();
        sensors.vibrate('short');
    },
    sendSysSetting: function (key, nextVal) {
        if (this.stealth) {
            this.noteText = 'Stealth ON: P2P disabled';
            return;
        }
        bridge.send({ t: 'tactix_sys_set', key: key, val: nextVal ? 1 : 0 });
        this.noteText = 'Sent ' + key + '=' + (nextVal ? 'ON' : 'OFF');
        sensors.vibrate('short');
    },
    toggleLeds: function () {
        this.ledsOn = !this.ledsOn;
        this.sensorsOff = !this.ledsOn;
        this.refreshUi();
        this.save();
        this.sendSysSetting('optical_leds', this.ledsOn);
    },
    toggleLift: function () {
        this.liftOn = !this.liftOn;
        this.refreshUi();
        this.sendSysSetting('lift_wake', this.liftOn);
    },
    toggleDnd: function () {
        this.dndOn = !this.dndOn;
        this.refreshUi();
        this.sendSysSetting('dnd', this.dndOn);
    },
    toggleNotif: function () {
        this.notifOn = !this.notifOn;
        this.refreshUi();
        this.sendSysSetting('notifications', this.notifOn);
    },
    requestPhoneGps: function () {
        if (this.stealth) {
            this.noteText = 'Stealth ON: GPS assist off';
            return;
        }
        bridge.send({ t: 'tactix_gps_req' });
        this.noteText = 'Requesting Phone GPS+Time...';
        sensors.vibrate('short');
    },
    tapKillSwitch: function () {
        var self = this;
        if (!self.killArmed) {
            self.killArmed = true;
            self.killBtnLabel = 'CONFIRM WIPE';
            self.noteText = 'Tap again within 5s to wipe all data';
            sensors.vibrate('short');
            if (self.killTimer) clearTimeout(self.killTimer);
            self.killTimer = setTimeout(function () {
                self.killArmed = false;
                self.killBtnLabel = 'KILL SWITCH';
                self.noteText = 'Kill switch cancelled';
            }, 5000);
            return;
        }
        if (self.killTimer) {
            clearTimeout(self.killTimer);
            self.killTimer = null;
        }
        self.killArmed = false;
        self.killBtnLabel = 'WIPED';
        if (!self.stealth) {
            bridge.send({ t: 'tactix_wiped' });
        }
        store.wipeAll(function () {
            sensors.vibrate('double');
            self.noteText = 'ALL DATA WIPED';
        });
    },
    cancelKill: function () {
        if (this.killTimer) {
            clearTimeout(this.killTimer);
            this.killTimer = null;
        }
        this.killArmed = false;
        this.killBtnLabel = 'KILL SWITCH';
        this.noteText = 'Cancelled';
    },
    onRootSwipe: function (e) { if (e && e.direction === 'right') this.goBack(); },
    goBack: function () { router.replace({ uri: 'pages/main/main' }); }
};
