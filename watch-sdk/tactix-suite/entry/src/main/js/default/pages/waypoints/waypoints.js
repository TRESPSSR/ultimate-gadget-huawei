import router from '@system.router';
import bridge from '../../common/bridge.js';
import geo from '../../common/geo.js';
import store from '../../common/store.js';
import sensors from '../../common/sensors.js';

export default {
    data: {
        nvg: false,
        wps: [],
        idx: 0,
        lat: 0,
        lon: 0,
        heading: 0,
        activeName: 'No Waypoints',
        distText: '--',
        bearingText: 'BRG --',
        indexText: '0 / 0'
    },
    onInit: function () {
        var self = this;
        store.loadState(function (st) {
            self.nvg = !!st.nvg;
            self.lat = st.lat || 0;
            self.lon = st.lon || 0;
        });
        store.loadWaypoints(function (list) {
            self.wps = list;
            self.updateHud();
        });
    },
    onShow: function () {
        var self = this;
        sensors.subscribeGps(function (d) {
            self.lat = d.latitude || self.lat;
            self.lon = d.longitude || self.lon;
            self.updateHud();
        });
        sensors.subscribeCompass(function (deg) {
            self.heading = deg;
            self.updateHud();
        });
    },
    onHide: function () {
        sensors.unsubscribeGps();
        sensors.unsubscribeCompass();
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
        this.indexText = (this.idx + 1) + ' / ' + this.wps.length + ' · ' + wp.la.toFixed(4) + ',' + wp.lo.toFixed(4);
    },
    prevWp: function () { this.idx -= 1; this.updateHud(); },
    nextWp: function () { this.idx += 1; this.updateHud(); },
    markHere: function () {
        var name = 'WP-' + (this.wps.length + 1);
        var wp = { n: name, la: Number(this.lat.toFixed(6)), lo: Number(this.lon.toFixed(6)), el: 0 };
        this.wps.unshift(wp);
        this.idx = 0;
        store.saveWaypoints(this.wps);
        bridge.send({ t: 'tactix_wp_add', name: name, lat: wp.la, lon: wp.lo, ele: 0 });
        this.updateHud();
    },
    syncPhone: function () {
        bridge.send({ t: 'tactix_wps_req' });
        this.indexText = 'Sync requested...';
    },
    deleteWp: function () {
        if (this.wps.length === 0) return;
        this.wps.splice(this.idx, 1);
        if (this.idx >= this.wps.length) this.idx = 0;
        store.saveWaypoints(this.wps);
        this.updateHud();
    },
    goBack: function () { router.back(); }
};
