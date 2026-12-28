import router from '@system.router';
import bridge from '../../common/bridge.js';
import geo from '../../common/geo.js';
import store from '../../common/store.js';
import sensors from '../../common/sensors.js';

export default {
    data: {
        nvg: false,
        nvgBright: 5,
        stealth: false,
        gpsMode: 'oneshot',
        wps: [],
        idx: 0,
        lat: 0,
        lon: 0,
        heading: 0,
        activeName: 'No Waypoints',
        distText: '--',
        bearingText: 'BRG --',
        indexText: '0 / 0',
        bgColor: '#000000',
        fgMain: '#e8ffe8',
        fgAccent: '#4cff82',
        fgSub: '#8eb89b',
        btnBg: '#163520',
        btnFg: '#e8ffe8'
    },
    onInit: function () {
        var self = this;
        store.loadState(function (st) {
            self.loadFromState(st);
        });
        store.loadWaypoints(function (list) {
            self.wps = list;
            self.updateHud();
        });
        bridge.listen(function (msg) {
            if (!msg || !msg.t || self.stealth) return;
            if (msg.t === 'tactix_wps' && Array.isArray(msg.wps)) {
                self.wps = msg.wps;
                store.saveWaypoints(msg.wps);
                self.updateHud();
            } else if (msg.t === 'tactix_wp_ok') {
                self.indexText = 'Saved: ' + (msg.name || 'WP');
            } else if (msg.t === 'tactix_gps') {
                var glat = Number(msg.lat);
                var glon = Number(msg.lon);
                if (isFinite(glat) && isFinite(glon) && (Math.abs(glat) > 0.0001 || Math.abs(glon) > 0.0001)) {
                    self.lat = glat;
                    self.lon = glon;
                    self.updateHud();
                }
            }
        });
    },
    onShow: function () {
        var self = this;
        sensors.applyDisplayProfile(self.nvg, self.nvgBright);
        if (!self.stealth) {
            bridge.start();
        }
        store.loadState(function (st) {
            var prevStealth = self.stealth;
            self.loadFromState(st);
            sensors.applyDisplayProfile(self.nvg, self.nvgBright);
            if (!self.stealth && self.stealth !== prevStealth) {
                bridge.start();
            }
            if (self.gpsMode === 'cont') {
                sensors.subscribeGps(function (d) {
                    self.lat = d.latitude || self.lat;
                    self.lon = d.longitude || self.lon;
                    self.updateHud();
                });
            } else if (self.gpsMode === 'oneshot') {
                sensors.getSingleGpsFix(function (d) {
                    self.lat = d.latitude || self.lat;
                    self.lon = d.longitude || self.lon;
                    self.updateHud();
                });
            }
        });
        sensors.subscribeCompass(function (deg) {
            self.heading = deg;
            self.updateHud();
        });
    },
    onHide: function () {
        sensors.unsubscribeGps();
        sensors.unsubscribeCompass();
        bridge.stop();
    },
    loadFromState: function (st) {
        if (!st) return;
        this.nvg = !!st.nvg;
        this.nvgBright = st.nvgBright || 5;
        this.stealth = !!st.stealth;
        this.gpsMode = st.gpsMode || 'oneshot';
        if (!this.stealth) {
            this.lat = st.lat || 0;
            this.lon = st.lon || 0;
        }
        bridge.setStealth(this.stealth);
        this.refreshTheme();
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
    updateHud: function () {
        if (!this.wps || this.wps.length === 0) {
            this.activeName = 'No Waypoints';
            this.distText = '--';
            this.bearingText = 'Mark or Sync';
            this.indexText = '0 / 0';
            return;
        }
        if (this.idx >= this.wps.length) this.idx = 0;
        if (this.idx < 0) this.idx = this.wps.length - 1;
        var wp = this.wps[this.idx];
        var d = geo.distanceMeters(this.lat, this.lon, wp.la, wp.lo);
        var b = Math.round(geo.bearingDeg(this.lat, this.lon, wp.la, wp.lo));
        var rel = Math.round(((b - this.heading) + 540) % 360 - 180);
        var turn = Math.abs(rel) < 15 ? 'AHEAD' : (rel > 0 ? ('R ' + rel + '°') : ('L ' + (-rel) + '°'));
        this.activeName = wp.n || 'WP';
        this.distText = geo.formatDist(d);
        this.bearingText = b + '° ' + geo.cardinal(b) + ' · ' + turn;
        this.indexText = (this.idx + 1) + ' / ' + this.wps.length + ' · ' + geo.toMgrs(wp.la, wp.lo, 3);
    },
    prevWp: function () { this.idx -= 1; this.updateHud(); },
    nextWp: function () { this.idx += 1; this.updateHud(); },
    markHere: function () {
        var name = 'WP-' + (this.wps.length + 1);
        var wp = { n: name, la: Number(this.lat.toFixed(6)), lo: Number(this.lon.toFixed(6)), el: 0 };
        this.wps.unshift(wp);
        this.idx = 0;
        if (!this.stealth) {
            store.saveWaypoints(this.wps);
            bridge.send({ t: 'tactix_wp_add', name: name, lat: wp.la, lon: wp.lo, ele: 0 });
        }
        sensors.vibrate('short');
        this.updateHud();
    },
    syncPhone: function () {
        if (this.stealth) {
            this.indexText = 'Stealth: offline';
            return;
        }
        bridge.send({ t: 'tactix_wps_req' });
        this.indexText = 'Sync requested...';
    },
    deleteWp: function () {
        if (this.wps.length === 0) return;
        this.wps.splice(this.idx, 1);
        if (this.idx >= this.wps.length) this.idx = 0;
        if (!this.stealth) store.saveWaypoints(this.wps);
        this.updateHud();
    },
    onRootSwipe: function (e) { if (e && e.direction === 'right') this.goBack(); },
    goBack: function () { router.replace({ uri: 'pages/main/main' }); }
};
