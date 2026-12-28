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
        zoom: 14,
        qnh: 1013.25,
        lat: 0,
        lon: 0,
        alt: 0,
        headingDeg: 0,
        lastHpa: 0,
        prevHpa: 0,
        trendChar: '→',
        headingText: '---°',
        milsText: '---- mils · N',
        baroText: 'Baro: wait',
        sunText: 'Sun: --:-- / --:--',
        moonText: 'Dawn --:-- · Moon --',
        drActive: false,
        drLat: 0,
        drLon: 0,
        drBrg: 0,
        drDist: 0,
        drText: 'DR: tap LOCK to dead-reckon',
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
        bridge.listen(function (msg) {
            if (!msg || !msg.t || self.stealth) return;
            if (msg.t === 'tactix_gps') {
                var glat = Number(msg.lat);
                var glon = Number(msg.lon);
                if (isFinite(glat) && isFinite(glon) && (Math.abs(glat) > 0.0001 || Math.abs(glon) > 0.0001)) {
                    self.lat = glat;
                    self.lon = glon;
                    if (typeof msg.alt === 'number' && isFinite(msg.alt)) self.alt = msg.alt;
                    self.updateCelestial();
                    if (self.lastHpa > 0) {
                        self.qnh = self.lastHpa / Math.pow(1 - self.alt / 44330.0, 5.255);
                        if (self.qnh < 940) self.qnh = 940;
                        if (self.qnh > 1060) self.qnh = 1060;
                        self.updateBaroText();
                    }
                    self.drText = 'PHN GPS @ ' + Math.round(self.alt) + 'm';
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
        });
        sensors.subscribeCompass(function (deg) {
            var norm = ((deg % 360) + 360) % 360;
            self.headingDeg = norm;
            var r = Math.round(norm) % 360;
            self.headingText = geo.pad(r, 3) + '°';
            self.milsText = geo.pad(geo.degToMils(norm), 4) + ' mils · ' + geo.cardinal(r);
        }, function (err) {
            self.headingText = err;
        });
        sensors.subscribeBarometer(function (pa) {
            var hpa = pa > 2000 ? (pa / 100.0) : pa;
            if (self.prevHpa === 0) self.prevHpa = hpa;
            else if (hpa - self.prevHpa >= 0.3) { self.trendChar = '↑'; self.prevHpa = hpa; }
            else if (self.prevHpa - hpa >= 0.3) { self.trendChar = '↓'; self.prevHpa = hpa; }
            self.lastHpa = hpa;
            self.updateBaroText();
        }, function (err) {
            self.baroText = 'Baro: ' + err;
        });
        self.updateCelestial();
    },
    onHide: function () {
        sensors.unsubscribeCompass();
        sensors.unsubscribeBarometer();
        bridge.stop();
    },
    loadFromState: function (st) {
        if (!st) return;
        this.nvg = !!st.nvg;
        this.nvgBright = st.nvgBright || 5;
        this.stealth = !!st.stealth;
        this.gpsMode = st.gpsMode || 'oneshot';
        this.zoom = st.zoom || 14;
        this.qnh = st.qnh || 1013.25;
        if (!this.stealth) {
            this.lat = st.lat || 0;
            this.lon = st.lon || 0;
            this.alt = st.alt || 0;
        }
        this.refreshTheme();
        this.updateCelestial();
        this.updateBaroText();
    },
    save: function () {
        store.saveState({
            nvg: this.nvg,
            nvgBright: this.nvgBright,
            stealth: this.stealth,
            gpsMode: this.gpsMode,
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
    updateBaroText: function () {
        if (!this.lastHpa) return;
        var altM = Math.round(44330 * (1 - Math.pow(this.lastHpa / this.qnh, 0.1903)));
        this.baroText = this.lastHpa.toFixed(1) + ' hPa ' + this.trendChar + ' ~' + altM + 'm (Q' + Math.round(this.qnh) + ')';
    },
    qnhDown: function () {
        this.qnh = Math.max(940, this.qnh - 1);
        this.save();
        this.updateBaroText();
    },
    qnhUp: function () {
        this.qnh = Math.min(1060, this.qnh + 1);
        this.save();
        this.updateBaroText();
    },
    calQnhFromGps: function () {
        var self = this;
        self.drText = 'Calibrating QNH...';
        sensors.getSingleGpsFix(function (d) {
            self.lat = d.latitude || self.lat;
            self.lon = d.longitude || self.lon;
            self.alt = d.altitude || 0;
            if (self.lastHpa > 0) {
                self.qnh = self.lastHpa / Math.pow(1 - self.alt / 44330.0, 5.255);
                if (self.qnh < 940) self.qnh = 940;
                if (self.qnh > 1060) self.qnh = 1060;
            }
            if (!self.stealth) self.save();
            self.updateBaroText();
            self.updateCelestial();
            self.drText = 'QNH cal @ ' + Math.round(self.alt) + 'm';
            sensors.vibrate('short');
        }, function (err) {
            if (!self.stealth) {
                bridge.send({ t: 'tactix_gps_req' });
                self.drText = 'CAL: asking Phone GPS...';
            } else {
                self.drText = 'CAL fail: ' + err;
            }
        });
    },
    lockDr: function () {
        this.drActive = true;
        this.drLat = this.lat;
        this.drLon = this.lon;
        this.drBrg = this.headingDeg;
        this.drDist = 0;
        this.drText = 'DR LOCK ' + geo.pad(Math.round(this.drBrg), 3) + '° · 0m';
        sensors.vibrate('short');
    },
    addDrDist: function (stepM) {
        if (!this.drActive) {
            this.lockDr();
        }
        this.drDist += stepM;
        var p = geo.projectPoint(this.drLat, this.drLon, this.drBrg, this.drDist);
        var mgrs = geo.toMgrs(p.lat, p.lon, 4);
        this.drText = 'DR +' + this.drDist + 'm: ' + mgrs;
    },
    drPlus50: function () { this.addDrDist(50); },
    drPlus200: function () { this.addDrDist(200); },
    markDrWp: function () {
        var self = this;
        var p = self.drActive ? geo.projectPoint(self.drLat, self.drLon, self.drBrg, self.drDist) : { lat: self.lat, lon: self.lon };
        store.loadWaypoints(function (list) {
            var name = 'DR-' + (list.length + 1);
            var wp = { n: name, la: Number(p.lat.toFixed(6)), lo: Number(p.lon.toFixed(6)), el: Math.round(self.alt) };
            list.unshift(wp);
            if (!self.stealth) store.saveWaypoints(list);
            self.drText = 'Saved ' + name + ' (' + geo.toMgrs(p.lat, p.lon, 3) + ')';
            sensors.vibrate('short');
        });
    },
    updateCelestial: function () {
        var info = geo.sunMoonInfo(this.lat, this.lon, new Date());
        this.sunText = 'Rise ' + info.sunrise + ' · Set ' + info.sunset;
        this.moonText = 'Dawn ' + info.dawn + ' · ' + info.moon;
    },
    onRootSwipe: function (e) { if (e && e.direction === 'right') this.goBack(); },
    goBack: function () { router.replace({ uri: 'pages/main/main' }); }
};
