import router from '@system.router';
import bridge from '../../common/bridge.js';
import geo from '../../common/geo.js';
import store from '../../common/store.js';
import sensors from '../../common/sensors.js';
import battery from '../../common/battery.js';

var TITLES = ['GRIDS & DIAG', 'GREEN TORCH', 'RED NVG TORCH', 'WHITE TORCH'];
var LEVEL_LABELS = ['OFF', '10%', '35%', '70%', '100%'];
var GREEN_SHADES = ['#000000', '#00330e', '#007a22', '#00c838', '#00ff48'];
var RED_SHADES = ['#000000', '#2a0000', '#660000', '#b80000', '#ff1a1a'];
var WHITE_SHADES = ['#000000', '#242424', '#666666', '#bbbbbb', '#ffffff'];

export default {
    data: {
        nvg: false,
        nvgBright: 5,
        stealth: false,
        gpsMode: 'oneshot',
        battPct: -1,
        lightMode: 0,
        levelIdx: 2,
        bgColor: '#000000',
        fgMain: '#4cff82',
        fgSub: '#9cb8a4',
        btnBg: '#163520',
        btnFg: '#e8ffe8',
        modeTitle: TITLES[0],
        levelLabel: '35%',
        drainText: '',
        mgrsText: 'MGRS: --',
        utmText: 'UTM: --',
        diagGps: 'GPS: ready',
        diagSensors: 'CMP/BARO: probing...',
        diagFile: 'FILE: probing...',
        diagBatt: 'BATT: --',
        showDiag: true,
        showTorch: false,
        cmpOk: false,
        baroOk: false,
        fileOk: null
    },
    onInit: function () {
        var self = this;
        store.loadState(function (st) {
            self.nvg = !!st.nvg;
            self.nvgBright = st.nvgBright || 5;
            self.stealth = !!st.stealth;
            self.gpsMode = st.gpsMode || 'oneshot';
            if (!self.stealth && st.lat && st.lon) {
                self.mgrsText = 'MGRS: ' + geo.toMgrs(st.lat, st.lon, 5);
                self.utmText = 'UTM: ' + geo.toUtm(st.lat, st.lon).text;
            }
            self.applyVisuals();
        });
        store.probeFileApi(function (ok) {
            self.fileOk = !!ok;
            self.updateFileDiag();
        });
        bridge.listen(function (msg) {
            if (!msg || !msg.t || self.stealth) return;
            if (msg.t === 'tactix_gps') {
                var glat = Number(msg.lat);
                var glon = Number(msg.lon);
                if (isFinite(glat) && isFinite(glon) && (Math.abs(glat) > 0.0001 || Math.abs(glon) > 0.0001)) {
                    self.mgrsText = 'MGRS: ' + geo.toMgrs(glat, glon, 5);
                    self.utmText = 'UTM: ' + geo.toUtm(glat, glon).text;
                    self.diagGps = 'GPS: PHONE ASSIST';
                }
            }
        });
    },
    onShow: function () {
        var self = this;
        self.applyVisuals();
        sensors.applyDisplayProfile(self.nvg, self.nvgBright);
        if (!self.stealth) {
            bridge.start(function (err) {
                if (!err) {
                    self.updateFileDiag();
                    bridge.send({ t: 'tactix_gps_req' });
                }
            });
        }
        store.loadState(function (st) {
            var prevStealth = self.stealth;
            self.nvg = !!st.nvg;
            self.nvgBright = st.nvgBright || 5;
            self.stealth = !!st.stealth;
            self.gpsMode = st.gpsMode || 'oneshot';
            bridge.setStealth(self.stealth);
            self.applyVisuals();
            sensors.applyDisplayProfile(self.nvg, self.nvgBright);
            if (!self.stealth && self.stealth !== prevStealth) {
                bridge.start();
            }
        });
        sensors.getBattery(function (info) {
            self.battPct = info.pct;
            var est = battery.estimate(info.pct >= 0 ? info.pct : 100, {
                nvg: self.nvg,
                stealth: self.stealth,
                sensorsOff: self.nvg || self.stealth,
                btOff: self.stealth,
                gpsMode: self.gpsMode,
                torchLevel: 0
            });
            self.diagBatt = 'BATT: ' + (info.pct >= 0 ? (info.pct + '%') : '--%') + ' (' + est.shortText + ')';
            self.updateDrainText();
        });
        if (self.gpsMode !== 'off') {
            sensors.getSingleGpsFix(function (d) {
                self.mgrsText = 'MGRS: ' + geo.toMgrs(d.latitude, d.longitude, 5);
                self.utmText = 'UTM: ' + geo.toUtm(d.latitude, d.longitude).text;
                self.diagGps = 'GPS: OK (' + Math.round(d.accuracy || 0) + 'm)';
            }, function (err) {
                self.diagGps = 'GPS: ' + err;
            });
        } else {
            self.diagGps = 'GPS: OFF (OPSEC)';
        }
        sensors.subscribeCompass(function () {
            self.cmpOk = true;
            self.updateSensorDiag();
        }, function () {
            self.updateSensorDiag();
        });
        sensors.subscribeBarometer(function () {
            self.baroOk = true;
            self.updateSensorDiag();
        }, function () {
            self.updateSensorDiag();
        });
    },
    onHide: function () {
        sensors.setKeepScreenOn(false);
        sensors.applyDisplayProfile(this.nvg, this.nvgBright);
        sensors.unsubscribeGps();
        sensors.unsubscribeCompass();
        sensors.unsubscribeBarometer();
        bridge.stop();
    },
    updateFileDiag: function () {
        var f = this.fileOk === null ? 'probing' : (this.fileOk ? 'OK' : 'FAIL');
        var p2p = this.stealth ? 'STEALTH' : (bridge.isReady() ? 'OK' : 'OFF');
        this.diagFile = 'FILE: ' + f + ' | P2P: ' + p2p;
    },
    updateSensorDiag: function () {
        this.diagSensors = 'CMP: ' + (this.cmpOk ? 'OK' : 'NO') + ' | BARO: ' + (this.baroOk ? 'OK' : 'NO');
    },
    updateDrainText: function () {
        if (this.lightMode === 0) {
            this.drainText = '';
            return;
        }
        var est = battery.estimate(this.battPct >= 0 ? this.battPct : 100, {
            nvg: this.nvg,
            stealth: this.stealth,
            sensorsOff: this.nvg || this.stealth,
            btOff: this.stealth,
            gpsMode: this.gpsMode,
            torchLevel: this.levelIdx
        });
        this.drainText = est.detailText;
    },
    applyVisuals: function () {
        this.modeTitle = TITLES[this.lightMode];
        this.levelLabel = LEVEL_LABELS[this.levelIdx] || '35%';
        this.showDiag = (this.lightMode === 0);
        this.showTorch = (this.lightMode !== 0);
        if (this.lightMode === 0) {
            this.bgColor = '#000000';
            if (this.nvg) {
                this.fgMain = '#ff3b30';
                this.fgSub = '#9e231c';
                this.btnBg = '#1f0606';
                this.btnFg = '#ff4f45';
            } else {
                this.fgMain = '#4cff82';
                this.fgSub = '#9cb8a4';
                this.btnBg = '#163520';
                this.btnFg = '#e8ffe8';
            }
            sensors.setKeepScreenOn(false);
            sensors.applyDisplayProfile(this.nvg, this.nvgBright);
        } else {
            if (this.lightMode === 1) this.bgColor = GREEN_SHADES[this.levelIdx];
            else if (this.lightMode === 2) this.bgColor = RED_SHADES[this.levelIdx];
            else this.bgColor = WHITE_SHADES[this.levelIdx];
            var darkText = (this.lightMode === 3 && this.levelIdx >= 2) || (this.lightMode === 1 && this.levelIdx >= 3);
            this.fgMain = darkText ? '#111111' : '#cccccc';
            this.fgSub = darkText ? '#222222' : '#aaaaaa';
            this.btnBg = darkText ? '#222222' : '#1a1a1a';
            this.btnFg = '#ffffff';
            sensors.setKeepScreenOn(true);
            sensors.setTorchBrightness(this.levelIdx);
        }
        this.updateDrainText();
    },
    cycleTorch: function () {
        this.lightMode = (this.lightMode + 1) % TITLES.length;
        if (this.lightMode > 0 && this.levelIdx === 0) this.levelIdx = 2;
        this.applyVisuals();
        sensors.vibrate('short');
    },
    dimDown: function () {
        if (this.lightMode === 0) return;
        if (this.levelIdx > 1) this.levelIdx -= 1;
        this.applyVisuals();
    },
    dimUp: function () {
        if (this.lightMode === 0) return;
        if (this.levelIdx < 4) this.levelIdx += 1;
        this.applyVisuals();
    },
    onRootSwipe: function (e) { if (e && e.direction === 'right') this.goBack(); },
    goBack: function () { router.replace({ uri: 'pages/main/main' }); }
};
