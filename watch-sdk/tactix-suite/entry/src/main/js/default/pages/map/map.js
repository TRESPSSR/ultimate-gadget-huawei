import router from '@system.router';
import bridge from '../../common/bridge.js';
import geo from '../../common/geo.js';
import store from '../../common/store.js';
import sensors from '../../common/sensors.js';

export default {
    data: {
        lat: 0,
        lon: 0,
        heading: 0,
        zoom: 14,
        nvg: false,
        nvgBright: 5,
        stealth: false,
        gpsMode: 'oneshot',
        hasTile: false,
        tileSrc: 'internal://app/tile_cur.jpg',
        meta: { lat: 0, lon: 0, z: 14, spanM: 1500 },
        wps: [],
        hudText: 'Radar ready',
        nvgBtnLabel: 'NVG',
        bgColor: '#000000',
        fgAccent: '#4cff82',
        boxBg: '#0a0f0c',
        btnBg: '#163520',
        btnFg: '#e8ffe8'
    },
    onInit: function () {
        var self = this;
        store.loadState(function (st) {
            self.loadFromState(st);
        });
        store.loadTileMeta(function (m, ok) {
            if (m) self.meta = m;
            self.hasTile = !!ok;
            self.drawOverlay();
        });
        store.loadWaypoints(function (list) {
            self.wps = list;
            self.drawOverlay();
        });
        bridge.listen(function (msg) {
            if (!msg || !msg.t || self.stealth) return;
            if (msg.t === 'tactix_tile_meta') {
                self.meta = msg;
                self.hasTile = true;
                self.tileSrc = 'internal://app/' + (msg.file || 'tile_cur.jpg');
                store.saveTileMeta(msg);
                self.hudText = 'Tile Z' + msg.z + ' ' + msg.spanM + 'm';
                self.drawOverlay();
            } else if (msg.t === 'tactix_wps' && Array.isArray(msg.wps)) {
                self.wps = msg.wps;
                store.saveWaypoints(msg.wps);
                self.drawOverlay();
            } else if (msg.t === 'tactix_gps') {
                var glat = Number(msg.lat);
                var glon = Number(msg.lon);
                if (isFinite(glat) && isFinite(glon) && (Math.abs(glat) > 0.0001 || Math.abs(glon) > 0.0001)) {
                    self.lat = glat;
                    self.lon = glon;
                    self.save();
                    self.hudText = 'PHN Z' + self.zoom + ' ' + geo.toMgrs(self.lat, self.lon, 3).slice(-9);
                    self.drawOverlay();
                }
            }
        });
    },
    onShow: function () {
        var self = this;
        sensors.applyDisplayProfile(self.nvg, self.nvgBright);
        if (!self.stealth) {
            bridge.start(function (err) {
                if (!err && self.lat === 0 && self.lon === 0) {
                    bridge.send({ t: 'tactix_gps_req' });
                }
            });
        }
        store.loadState(function (st) {
            var prevStealth = self.stealth;
            self.loadFromState(st);
            sensors.applyDisplayProfile(self.nvg, self.nvgBright);
            if (self.gpsMode === 'cont') {
                sensors.subscribeGps(function (d) {
                    self.lat = d.latitude || self.lat;
                    self.lon = d.longitude || self.lon;
                    self.hudText = 'Z' + self.zoom + ' ' + geo.toMgrs(self.lat, self.lon, 3).slice(-9);
                    self.drawOverlay();
                });
            } else if (self.gpsMode === 'oneshot') {
                sensors.getSingleGpsFix(function (d) {
                    self.lat = d.latitude || self.lat;
                    self.lon = d.longitude || self.lon;
                    self.hudText = 'Z' + self.zoom + ' ' + geo.toMgrs(self.lat, self.lon, 3).slice(-9);
                    self.drawOverlay();
                });
            } else {
                self.hudText = 'GPS OFF · Z' + self.zoom;
            }
            if (!self.stealth && self.stealth !== prevStealth) {
                bridge.start();
            }
            if (!self.stealth && self.lat === 0 && self.lon === 0) {
                bridge.send({ t: 'tactix_gps_req' });
            }
        });
        sensors.subscribeCompass(function (deg) {
            self.heading = deg;
            self.drawOverlay();
        });
        setTimeout(function () { self.drawOverlay(); }, 150);
    },
    onHide: function () {
        sensors.unsubscribeGps();
        sensors.unsubscribeCompass();
        bridge.stop();
    },
    onDestroy: function () {
        this.onHide();
    },
    loadFromState: function (st) {
        if (!st) return;
        this.nvg = !!st.nvg;
        this.nvgBright = st.nvgBright || 5;
        this.stealth = !!st.stealth;
        this.gpsMode = st.gpsMode || 'oneshot';
        this.zoom = st.zoom || 14;
        if (!this.stealth) {
            this.lat = st.lat || 0;
            this.lon = st.lon || 0;
        }
        bridge.setStealth(this.stealth);
        this.refreshTheme();
    },
    save: function () {
        store.saveState({
            nvg: this.nvg,
            nvgBright: this.nvgBright,
            stealth: this.stealth,
            gpsMode: this.gpsMode,
            zoom: this.zoom,
            lat: this.stealth ? 0 : this.lat,
            lon: this.stealth ? 0 : this.lon
        });
    },
    refreshTheme: function () {
        this.bgColor = '#000000';
        this.nvgBtnLabel = this.nvg ? 'DAY' : 'NVG';
        if (this.nvg) {
            this.fgAccent = '#ff3b30';
            this.boxBg = '#0a0000';
            this.btnBg = '#1f0606';
            this.btnFg = '#ff4f45';
        } else {
            this.fgAccent = '#4cff82';
            this.boxBg = '#0a0f0c';
            this.btnBg = '#163520';
            this.btnFg = '#e8ffe8';
        }
    },
    drawOverlay: function () {
        var el = this.$refs && this.$refs.overlay;
        if (!el || !el.getContext) return;
        var ctx = el.getContext('2d');
        var size = 280;
        var half = size / 2;
        ctx.clearRect(0, 0, size, size);

        var accent = this.nvg ? '#ff3b30' : '#4cff82';
        ctx.strokeStyle = this.nvg ? '#59120e' : '#264d32';
        ctx.lineWidth = 1;
        if (!this.hasTile) {
            ctx.beginPath();
            ctx.arc(half, half, 60, 0, Math.PI * 2);
            ctx.stroke();
            ctx.beginPath();
            ctx.arc(half, half, 120, 0, Math.PI * 2);
            ctx.stroke();
            ctx.beginPath();
            ctx.moveTo(half, 0);
            ctx.lineTo(half, size);
            ctx.moveTo(0, half);
            ctx.lineTo(size, half);
            ctx.stroke();
        }

        var cLat = (this.hasTile && this.meta.lat) ? this.meta.lat : this.lat;
        var cLon = (this.hasTile && this.meta.lon) ? this.meta.lon : this.lon;
        var z = (this.hasTile && this.meta.z) ? this.meta.z : this.zoom;
        var cMerc = geo.latLonToMercator(cLat, cLon, z);

        ctx.fillStyle = this.nvg ? '#ff6655' : '#00e5ff';
        for (var i = 0; i < this.wps.length && i < 16; i++) {
            var wp = this.wps[i];
            var pm = geo.latLonToMercator(wp.la, wp.lo, z);
            var sx = half + (pm.x - cMerc.x);
            var sy = half + (pm.y - cMerc.y);
            if (sx >= 6 && sx <= size - 6 && sy >= 6 && sy <= size - 6) {
                ctx.fillRect(sx - 4, sy - 4, 8, 8);
            }
        }

        var gm = geo.latLonToMercator(this.lat, this.lon, z);
        var gx = half + (gm.x - cMerc.x);
        var gy = half + (gm.y - cMerc.y);
        if (gx < 12 || gx > size - 12 || gy < 12 || gy > size - 12) {
            gx = half;
            gy = half;
        }
        var rad = (this.heading - 90) * Math.PI / 180;
        ctx.strokeStyle = accent;
        ctx.lineWidth = 3;
        ctx.beginPath();
        ctx.moveTo(gx, gy);
        ctx.lineTo(gx + Math.cos(rad) * 20, gy + Math.sin(rad) * 20);
        ctx.stroke();
        ctx.fillStyle = accent;
        ctx.fillRect(gx - 3, gy - 3, 6, 6);
    },
    zoomIn: function () {
        if (this.zoom < 18) this.zoom += 1;
        this.hudText = 'Zoom ' + this.zoom;
        this.save();
        this.drawOverlay();
    },
    zoomOut: function () {
        if (this.zoom > 6) this.zoom -= 1;
        this.hudText = 'Zoom ' + this.zoom;
        this.save();
        this.drawOverlay();
    },
    pullTile: function () {
        var self = this;
        if (self.stealth) {
            self.hudText = 'Stealth: offline';
            return;
        }
        self.hudText = 'Requesting tile...';
        bridge.send({
            t: 'tactix_tile_req',
            lat: self.lat,
            lon: self.lon,
            z: self.zoom,
            nvg: self.nvg ? 1 : 0
        }, function (ok) {
            if (!ok) self.hudText = 'Phone offline';
        });
    },
    markHere: function () {
        var name = 'WP-' + (this.wps.length + 1);
        var wp = { n: name, la: Number(this.lat.toFixed(6)), lo: Number(this.lon.toFixed(6)), el: 0 };
        this.wps.unshift(wp);
        if (!this.stealth) {
            store.saveWaypoints(this.wps);
            bridge.send({ t: 'tactix_wp_add', name: name, lat: wp.la, lon: wp.lo, ele: 0 });
            this.hudText = 'Saved ' + name;
        } else {
            this.hudText = 'RAM WP ' + name;
        }
        sensors.vibrate('short');
        this.drawOverlay();
    },
    toggleNvg: function () {
        this.nvg = !this.nvg;
        this.save();
        this.refreshTheme();
        sensors.applyDisplayProfile(this.nvg, this.nvgBright);
        this.drawOverlay();
    },
    onRootSwipe: function (e) { if (e && e.direction === 'right') this.goBack(); },
    goBack: function () { router.replace({ uri: 'pages/main/main' }); }
};
