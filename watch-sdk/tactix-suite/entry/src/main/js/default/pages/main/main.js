import router from '@system.router';
import bridge from '../../common/bridge.js';
import geo from '../../common/geo.js';
import store from '../../common/store.js';
import sensors from '../../common/sensors.js';

export default {
    data: {
        localTime: '00:00',
        zuluTime: '00:00',
        lat: 0,
        lon: 0,
        alt: 0,
        gpsOk: false,
        gpsLabel: 'GPS WAIT',
        p2pOk: false,
        p2pLabel: 'P2P INIT',
        mgrsText: 'NO GPS FIX',
        coordText: '0.00000, 0.00000',
        status: 'Ready',
        nvg: false,
        zoom: 14,
        wps: [],
        timerId: null
    },
    onInit: function () {
        var self = this;
        store.loadState(function (st) {
            self.nvg = !!st.nvg;
            self.zoom = st.zoom || 14;
            if (st.lat && st.lon && !self.gpsOk) {
                self.lat = st.lat;
                self.lon = st.lon;
                self.updateCoords();
            }
        });
        store.loadWaypoints(function (list) {
            self.wps = list;
        });
        bridge.listen(function (msg) {
            if (!msg || !msg.t) return;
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
            }
        });
        bridge.listenFile(function (f) {
            self.status = 'File: ' + (f.name || 'tile');
        });
    },
    onShow: function () {
        var self = this;
        self.updateClock();
        self.timerId = setInterval(function () {
            self.updateClock();
        }, 15000);
        bridge.start(function (err) {
            if (err) {
                self.p2pOk = false;
                self.p2pLabel = 'OFFLINE';
            } else {
                self.p2pOk = true;
                self.p2pLabel = 'P2P OK';
                bridge.send({ t: 'tactix_hello', ver: '1.0', gps: self.gpsOk });
            }
        });
        sensors.subscribeGps(function (d) {
            self.lat = d.latitude || 0;
            self.lon = d.longitude || 0;
            self.alt = d.altitude || 0;
            self.gpsOk = true;
            self.gpsLabel = 'GPS ' + Math.round(d.accuracy || 0) + 'm';
            self.updateCoords();
            store.saveState({ nvg: self.nvg, zoom: self.zoom, lat: self.lat, lon: self.lon });
        }, function (err) {
            self.gpsLabel = err;
        });
    },
    onHide: function () {
        if (this.timerId) {
            clearInterval(this.timerId);
            this.timerId = null;
        }
        sensors.unsubscribeGps();
    },
    onDestroy: function () {
        this.onHide();
    },
    updateClock: function () {
        var d = new Date();
        this.localTime = geo.pad(d.getHours(), 2) + ':' + geo.pad(d.getMinutes(), 2);
        this.zuluTime = geo.pad(d.getUTCHours(), 2) + ':' + geo.pad(d.getUTCMinutes(), 2);
    },
    updateCoords: function () {
        this.mgrsText = geo.toMgrs(this.lat, this.lon, 4);
        this.coordText = this.lat.toFixed(5) + ', ' + this.lon.toFixed(5);
    },
    toggleNvg: function () {
        this.nvg = !this.nvg;
        store.saveState({ nvg: this.nvg, zoom: this.zoom, lat: this.lat, lon: this.lon });
    },
    markWaypoint: function () {
        var self = this;
        var name = 'WP-' + (self.wps.length + 1);
        var wp = { n: name, la: Number(self.lat.toFixed(6)), lo: Number(self.lon.toFixed(6)), el: Math.round(self.alt) };
        self.wps.unshift(wp);
        store.saveWaypoints(self.wps);
        self.status = 'Marked ' + name;
        bridge.send({ t: 'tactix_wp_add', name: name, lat: wp.la, lon: wp.lo, ele: wp.el });
    },
    openMap: function () { router.push({ uri: 'pages/map/map' }); },
    openWaypoints: function () { router.push({ uri: 'pages/waypoints/waypoints' }); },
    openCompass: function () { router.push({ uri: 'pages/compass/compass' }); },
    openTools: function () { router.push({ uri: 'pages/tools/tools' }); }
};
