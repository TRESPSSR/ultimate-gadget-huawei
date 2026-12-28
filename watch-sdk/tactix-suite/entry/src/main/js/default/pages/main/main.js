import router from '@system.router';
import bridge from '../../common/bridge.js';
import geo from '../../common/geo.js';
import store from '../../common/store.js';
import sensors from '../../common/sensors.js';
import battery from '../../common/battery.js';

export default {
    data: {
        localTime: '00:00',
        zuluTime: '00:00',
        lat: 0,
        lon: 0,
        alt: 0,
        gpsOk: false,
        gpsSource: '',
        gpsLabel: '1-FIX WAIT',
        p2pLabel: 'P2P INIT',
        battPct: -1,
        battText: '--% --',
        mgrsText: 'NO GPS FIX',
        coordText: '0.00000, 0.00000',
        status: 'Ready v2.1',
        nvg: false,
        nvgBright: 5,
        stealth: false,
        gpsMode: 'oneshot',
        sensorsOff: false,
        zoom: 14,
        qnh: 1013.25,
        wps: [],
        nvgBtnLabel: 'NVG OFF',
        stlthBtnLabel: 'STLTH OFF',
        bgColor: '#000000',
        fgMain: '#e8ffe8',
        fgAccent: '#4cff82',
        fgSub: '#8eb89b',
        fgGps: '#ffaa33',
        fgLink: '#8eb89b',
        btnBg: '#163520',
        btnFg: '#e8ffe8',
        btnWarnBg: '#4a3008',
        btnWarnFg: '#ffd988',
        btnAlertBg: '#4d1410',
        btnAlertFg: '#ff8a80',
        timerId: null
    },
    onInit: function () {
        var self = this;
        store.loadState(function (st) {
            self.applyStateObj(st);
        });
        store.loadWaypoints(function (list) {
            self.wps = list;
        });
        bridge.listen(function (msg) {
            if (!msg || !msg.t) return;
            if (msg.t === 'tactix_kill_switch') {
                self.handleRemoteWipe();
                return;
            }
            if (self.stealth) return;
            if (msg.t === 'tactix_ack') {
                self.status = 'Maps:' + (msg.maps || 0) + ' WP:' + (msg.wps || 0);
            } else if (msg.t === 'tactix_tile_meta') {
                store.saveTileMeta(msg);
                self.status = 'Tile Z' + msg.z + ' synced';
            } else if (msg.t === 'tactix_wps' && Array.isArray(msg.wps)) {
                self.wps = msg.wps;
                store.saveWaypoints(msg.wps);
                self.status = 'Synced ' + msg.wps.length + ' WPs';
            } else if (msg.t === 'tactix_wp_ok') {
                self.status = 'Phone saved ' + (msg.name || 'WP');
            } else if (msg.t === 'tactix_gps') {
                var glat = Number(msg.lat);
                var glon = Number(msg.lon);
                if (isFinite(glat) && isFinite(glon) && (Math.abs(glat) > 0.0001 || Math.abs(glon) > 0.0001)) {
                    if (self.gpsSource !== 'watch' || !self.gpsOk) {
                        self.lat = glat;
                        self.lon = glon;
                        self.alt = Number(msg.alt) || self.alt;
                        self.gpsOk = true;
                        self.gpsSource = 'phone';
                        self.gpsLabel = 'PHN GPS';
                        self.updateCoords();
                        self.refreshTheme();
                        self.persistState();
                        self.status = 'Phone GPS synced';
                    }
                }
            } else if (msg.t === 'tactix_sys_state') {
                if (typeof msg.leds !== 'undefined') {
                    self.sensorsOff = !msg.leds;
                    self.refreshBattery();
                    self.status = 'Sys: LED ' + (msg.leds ? 'ON' : 'OFF');
                }
            } else if (msg.t === 'tactix_cfg') {
                if (typeof msg.nvg !== 'undefined') self.nvg = !!msg.nvg;
                if (typeof msg.nvgBright === 'number') self.nvgBright = msg.nvgBright;
                if (typeof msg.stealth !== 'undefined') self.stealth = !!msg.stealth;
                if (typeof msg.sensorsOff !== 'undefined') self.sensorsOff = !!msg.sensorsOff;
                if (msg.gpsMode) self.gpsMode = msg.gpsMode;
                bridge.setStealth(self.stealth);
                self.persistState();
                self.refreshTheme();
                sensors.applyDisplayProfile(self.nvg, self.nvgBright);
                self.applyGpsMode();
                self.refreshBattery();
                sensors.vibrate('short');
                self.status = self.stealth ? 'STEALTH ARMED' : (self.nvg ? 'NVG ARMED' : 'CFG SYNCED');
            } else if (msg.t === 'tactix_timer_set') {
                var sec = msg.sec || 1800;
                var rep = !!msg.repeat;
                var t = {
                    durationSec: sec,
                    endAtMs: Date.now() + (sec * 1000),
                    repeat: rep,
                    shiftCount: 0,
                    running: true
                };
                store.saveTimers(t);
                sensors.vibrate('short');
                self.status = 'Timer ' + Math.round(sec / 60) + 'm set';
            }
        });
        bridge.listenFile(function (f) {
            if (!self.stealth) {
                self.status = 'File: ' + (f.name || 'tile');
            }
        });
    },
    onShow: function () {
        var self = this;
        self.refreshTheme();
        sensors.applyDisplayProfile(self.nvg, self.nvgBright);
        self.startLink();
        self.applyGpsMode();
        self.refreshBattery();
        store.loadState(function (st) {
            var prevGpsMode = self.gpsMode;
            var prevStealth = self.stealth;
            var prevNvg = self.nvg;
            var prevBright = self.nvgBright;
            self.applyStateObj(st);
            self.refreshTheme();
            if (self.nvg !== prevNvg || self.nvgBright !== prevBright) {
                sensors.applyDisplayProfile(self.nvg, self.nvgBright);
            }
            if (self.stealth !== prevStealth) {
                self.startLink();
            }
            if (self.gpsMode !== prevGpsMode || self.stealth !== prevStealth) {
                self.applyGpsMode();
            }
            self.refreshBattery();
        });
        store.loadWaypoints(function (list) {
            self.wps = list;
        });
        self.updateClock();
        self.timerId = setInterval(function () {
            self.updateClock();
        }, 15000);
    },
    onHide: function () {
        if (this.timerId) {
            clearInterval(this.timerId);
            this.timerId = null;
        }
        sensors.unsubscribeGps();
        bridge.stop();
    },
    onDestroy: function () {
        this.onHide();
    },
    applyStateObj: function (st) {
        if (!st) return;
        this.nvg = !!st.nvg;
        this.nvgBright = st.nvgBright || 5;
        this.stealth = !!st.stealth;
        this.gpsMode = st.gpsMode || 'oneshot';
        this.sensorsOff = !!st.sensorsOff;
        this.zoom = st.zoom || 14;
        this.qnh = st.qnh || 1013.25;
        bridge.setStealth(this.stealth);
        if (!this.stealth && st.lat && st.lon && !this.gpsOk) {
            this.lat = st.lat;
            this.lon = st.lon;
            this.alt = st.alt || 0;
            this.updateCoords();
        } else if (this.stealth && !this.gpsOk) {
            this.mgrsText = 'STEALTH NO-LOG';
            this.coordText = 'FLASH COORDS OFF';
        }
        this.refreshTheme();
    },
    persistState: function () {
        store.saveState({
            nvg: this.nvg,
            nvgBright: this.nvgBright,
            stealth: this.stealth,
            gpsMode: this.gpsMode,
            sensorsOff: this.sensorsOff,
            zoom: this.zoom,
            qnh: this.qnh,
            lat: this.stealth ? 0 : this.lat,
            lon: this.stealth ? 0 : this.lon,
            alt: this.stealth ? 0 : this.alt,
            mgrsPrec: 5
        });
    },
    refreshTheme: function () {
        this.bgColor = '#000000';
        this.nvgBtnLabel = this.nvg ? 'NVG ON' : 'NVG OFF';
        this.stlthBtnLabel = this.stealth ? 'STLTH ON' : 'STLTH OFF';
        if (this.nvg) {
            this.fgMain = '#ff3b30';
            this.fgAccent = '#d93025';
            this.fgSub = '#9e231c';
            this.fgGps = this.gpsOk ? '#ff3b30' : '#b83227';
            this.fgLink = this.stealth ? '#ff3b30' : '#9e231c';
            this.btnBg = '#1f0606';
            this.btnFg = '#ff4f45';
            this.btnWarnBg = '#2b0806';
            this.btnWarnFg = '#ff6b61';
            this.btnAlertBg = '#3b0907';
            this.btnAlertFg = '#ff7b72';
        } else {
            this.fgMain = '#e8ffe8';
            this.fgAccent = '#4cff82';
            this.fgSub = '#8eb89b';
            this.fgGps = this.gpsOk ? '#4cff82' : '#ffaa33';
            this.fgLink = this.stealth ? '#ff8a80' : '#73c68a';
            this.btnBg = '#163520';
            this.btnFg = '#e8ffe8';
            this.btnWarnBg = '#4a3008';
            this.btnWarnFg = '#ffd988';
            this.btnAlertBg = '#4d1410';
            this.btnAlertFg = '#ff948b';
        }
    },
    startLink: function () {
        var self = this;
        if (self.stealth) {
            self.p2pLabel = 'STEALTH';
            self.refreshTheme();
            return;
        }
        bridge.start(function (err) {
            if (err) {
                self.p2pLabel = err === 'stealth' ? 'STEALTH' : 'OFFLINE';
            } else {
                self.p2pLabel = 'P2P OK';
                bridge.send({
                    t: 'tactix_hello',
                    ver: '2.1',
                    gps: self.gpsOk,
                    batt: self.battPct,
                    nvg: self.nvg ? 1 : 0,
                    stealth: self.stealth ? 1 : 0,
                    gpsMode: self.gpsMode
                });
            }
            self.refreshTheme();
        });
    },
    applyGpsMode: function () {
        var self = this;
        sensors.unsubscribeGps();
        if (self.gpsMode === 'off') {
            self.gpsLabel = 'GPS OFF';
            self.refreshTheme();
            return;
        }
        if (self.gpsMode === 'oneshot') {
            self.gpsLabel = '1-FIX...';
            sensors.getSingleGpsFix(function (d) {
                self.onGpsFix(d);
            }, function (err) {
                self.gpsLabel = err;
            });
            return;
        }
        self.gpsLabel = 'CONT...';
        sensors.subscribeGps(function (d) {
            self.onGpsFix(d);
        }, function (err) {
            self.gpsLabel = err;
        });
    },
    onGpsFix: function (d) {
        this.lat = d.latitude || 0;
        this.lon = d.longitude || 0;
        this.alt = d.altitude || 0;
        this.gpsOk = true;
        this.gpsSource = 'watch';
        var modeTag = this.gpsMode === 'cont' ? 'C ' : '1F ';
        this.gpsLabel = modeTag + Math.round(d.accuracy || 0) + 'm';
        this.updateCoords();
        this.refreshTheme();
        if (!this.stealth) {
            this.persistState();
        }
    },
    refreshGps: function () {
        var self = this;
        self.status = 'Refreshing GPS...';
        self.gpsSource = '';
        self.applyGpsMode();
        if (!self.stealth) {
            bridge.send({ t: 'tactix_gps_req' });
        }
        sensors.vibrate('short');
    },
    refreshBattery: function () {
        var self = this;
        sensors.getBattery(function (info) {
            self.battPct = info.pct;
            var est = battery.estimate(info.pct >= 0 ? info.pct : 100, {
                nvg: self.nvg,
                stealth: self.stealth,
                sensorsOff: self.sensorsOff || self.nvg || self.stealth,
                btOff: self.stealth,
                gpsMode: self.gpsMode,
                torchLevel: 0
            });
            self.battText = (info.pct >= 0 ? (info.pct + '%') : '--%') + ' ' + est.shortText;
            battery.recordAndCalcObserved(info.pct, info.charging, Date.now(), store);
        });
    },
    updateClock: function () {
        var d = new Date();
        this.localTime = geo.pad(d.getHours(), 2) + ':' + geo.pad(d.getMinutes(), 2);
        this.zuluTime = geo.pad(d.getUTCHours(), 2) + ':' + geo.pad(d.getUTCMinutes(), 2);
    },
    updateCoords: function () {
        this.mgrsText = geo.toMgrs(this.lat, this.lon, 5);
        this.coordText = this.lat.toFixed(5) + ', ' + this.lon.toFixed(5);
    },
    handleRemoteWipe: function () {
        var self = this;
        self.wps = [];
        self.lat = 0;
        self.lon = 0;
        self.alt = 0;
        self.gpsOk = false;
        self.mgrsText = 'DATA WIPED';
        self.coordText = '0.00000, 0.00000';
        store.wipeAll(function () {
            sensors.vibrate('double');
            self.status = 'DATA WIPED';
        });
    },
    toggleNvg: function () {
        this.nvg = !this.nvg;
        if (this.nvg) this.sensorsOff = true;
        this.persistState();
        this.refreshTheme();
        sensors.applyDisplayProfile(this.nvg, this.nvgBright);
        this.refreshBattery();
        sensors.vibrate('short');
        if (!this.stealth) {
            bridge.send({ t: 'tactix_opsec', nvg: this.nvg ? 1 : 0, stealth: 0, gpsMode: this.gpsMode });
        }
    },
    toggleStealth: function () {
        this.stealth = !this.stealth;
        bridge.setStealth(this.stealth);
        if (this.stealth) {
            this.nvg = true;
            this.sensorsOff = true;
            this.gpsMode = 'off';
            this.p2pLabel = 'STEALTH';
            this.status = 'Cut BT in QS!';
            sensors.unsubscribeGps();
        } else {
            this.status = 'Stealth OFF';
            this.startLink();
        }
        this.persistState();
        this.refreshTheme();
        sensors.applyDisplayProfile(this.nvg, this.nvgBright);
        this.applyGpsMode();
        this.refreshBattery();
        sensors.vibrate('double');
    },
    markWaypoint: function () {
        var self = this;
        if (!self.gpsOk && self.gpsMode !== 'off') {
            self.status = 'Getting GPS fix...';
            sensors.getSingleGpsFix(function (d) {
                self.onGpsFix(d);
                self.saveNewWaypoint();
            }, function () {
                self.status = 'No GPS fix';
            });
            return;
        }
        self.saveNewWaypoint();
    },
    saveNewWaypoint: function () {
        var self = this;
        var name = 'WP-' + (self.wps.length + 1);
        var wp = { n: name, la: Number(self.lat.toFixed(6)), lo: Number(self.lon.toFixed(6)), el: Math.round(self.alt) };
        self.wps.unshift(wp);
        if (!self.stealth) {
            store.saveWaypoints(self.wps);
            bridge.send({ t: 'tactix_wp_add', name: name, lat: wp.la, lon: wp.lo, ele: wp.el });
            self.status = 'Marked ' + name;
        } else {
            self.status = 'RAM WP ' + name;
        }
        sensors.vibrate('short');
    },
    openMap: function () { router.replace({ uri: 'pages/map/map' }); },
    openWaypoints: function () { router.replace({ uri: 'pages/waypoints/waypoints' }); },
    openCompass: function () { router.replace({ uri: 'pages/compass/compass' }); },
    openTimers: function () { router.replace({ uri: 'pages/timers/timers' }); },
    openTools: function () { router.replace({ uri: 'pages/tools/tools' }); },
    openOpsec: function () { router.replace({ uri: 'pages/opsec/opsec' }); }
};
