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
        hasTile: false,
        tileSrc: 'internal://app/tile_cur.jpg',
        meta: { lat: 0, lon: 0, z: 14, spanM: 1500 },
        wps: [],
        hudText: 'Radar ready'
    },
    onInit: function () {
        var self = this;
        store.loadState(function (st) {
            self.nvg = !!st.nvg;
            self.zoom = st.zoom || 14;
            self.lat = st.lat || 0;
            self.lon = st.lon || 0;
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
            if (!msg || !msg.t) return;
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
            }
        });
    },
    onShow: function () {
        var self = this;
        sensors.subscribeGps(function (d) {
            self.lat = d.latitude || self.lat;
            self.lon = d.longitude || self.lon;
            self.hudText = 'Z' + self.zoom + ' ' + geo.toMgrs(self.lat, self.lon, 3).slice(-9);
            self.drawOverlay();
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
    },
    onDestroy: function () {
        this.onHide();
    },
    drawOverlay: function () {
        var el = this.$refs && this.$refs.overlay;
        if (!el || !el.getContext) return;
        var ctx = el.getContext('2d');
        var size = 280;
        var half = size / 2;
        ctx.clearRect(0, 0, size, size);

        var accent = this.nvg ? '#ff4433' : '#4cff82';
        ctx.strokeStyle = this.nvg ? '#661812' : '#264d32';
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

        // Draw saved waypoints relative to center
        var cLat = (this.hasTile && this.meta.lat) ? this.meta.lat : this.lat;
        var cLon = (this.hasTile && this.meta.lon) ? this.meta.lon : this.lon;
        var z = (this.hasTile && this.meta.z) ? this.meta.z : this.zoom;
        var cMerc = geo.latLonToMercator(cLat, cLon, z);

        ctx.fillStyle = this.nvg ? '#ff8866' : '#00e5ff';
        for (var i = 0; i < this.wps.length && i < 16; i++) {
            var wp = this.wps[i];
            var pm = geo.latLonToMercator(wp.la, wp.lo, z);
            var sx = half + (pm.x - cMerc.x);
            var sy = half + (pm.y - cMerc.y);
            if (sx >= 6 && sx <= size - 6 && sy >= 6 && sy <= size - 6) {
                ctx.fillRect(sx - 4, sy - 4, 8, 8);
            }
        }

        // Draw GPS reticle + heading pointer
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
        store.saveState({ nvg: this.nvg, zoom: this.zoom, lat: this.lat, lon: this.lon });
        this.drawOverlay();
    },
    zoomOut: function () {
        if (this.zoom > 6) this.zoom -= 1;
        this.hudText = 'Zoom ' + this.zoom;
        store.saveState({ nvg: this.nvg, zoom: this.zoom, lat: this.lat, lon: this.lon });
        this.drawOverlay();
    },
    pullTile: function () {
        var self = this;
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
        store.saveWaypoints(this.wps);
        bridge.send({ t: 'tactix_wp_add', name: name, lat: wp.la, lon: wp.lo, ele: 0 });
        this.hudText = 'Saved ' + name;
        this.drawOverlay();
    },
    toggleNvg: function () {
        this.nvg = !this.nvg;
        store.saveState({ nvg: this.nvg, zoom: this.zoom, lat: this.lat, lon: this.lon });
        this.drawOverlay();
    },
    goBack: function () { router.back(); }
};
