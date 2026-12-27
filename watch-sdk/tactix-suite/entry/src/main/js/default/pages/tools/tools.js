import router from '@system.router';
import bridge from '../../common/bridge.js';
import geo from '../../common/geo.js';
import store from '../../common/store.js';
import sensors from '../../common/sensors.js';

var COLORS = ['#0b120d', '#ff1a1a', '#00e640', '#ffffff'];
var TITLES = ['GRIDS & DIAG', 'RED NVG TORCH', 'GREEN TORCH', 'WHITE TORCH'];

export default {
    data: {
        lightMode: 0,
        bgColor: COLORS[0],
        modeTitle: TITLES[0],
        mgrsText: 'MGRS: --',
        utmText: 'UTM: --',
        diagGps: 'GPS: probing...',
        diagSensors: 'CMP/BARO: probing...',
        diagFile: 'FILE: probing...',
        cmpOk: false,
        baroOk: false
    },
    onInit: function () {
        var self = this;
        store.loadState(function (st) {
            if (st.lat && st.lon) {
                self.mgrsText = 'MGRS: ' + geo.toMgrs(st.lat, st.lon, 5);
                self.utmText = 'UTM: ' + geo.toUtm(st.lat, st.lon).text;
            }
        });
        store.probeFileApi(function (ok) {
            self.diagFile = 'FILE: ' + (ok ? 'OK' : 'FAIL') + ' | P2P: ' + (bridge.isReady() ? 'OK' : 'OFF');
        });
    },
    onShow: function () {
        var self = this;
        sensors.subscribeGps(function (d) {
            self.mgrsText = 'MGRS: ' + geo.toMgrs(d.latitude, d.longitude, 5);
            self.utmText = 'UTM: ' + geo.toUtm(d.latitude, d.longitude).text;
            self.diagGps = 'GPS: OK (' + Math.round(d.accuracy || 0) + 'm)';
        }, function (err) {
            self.diagGps = 'GPS: ' + err;
        });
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
        sensors.setMaxBrightness(false);
        sensors.unsubscribeGps();
        sensors.unsubscribeCompass();
        sensors.unsubscribeBarometer();
    },
    updateSensorDiag: function () {
        this.diagSensors = 'CMP: ' + (this.cmpOk ? 'OK' : 'NO') + ' | BARO: ' + (this.baroOk ? 'OK' : 'NO');
    },
    cycleTorch: function () {
        this.lightMode = (this.lightMode + 1) % COLORS.length;
        this.bgColor = COLORS[this.lightMode];
        this.modeTitle = TITLES[this.lightMode];
        sensors.setKeepScreenOn(this.lightMode > 0);
        sensors.setMaxBrightness(this.lightMode > 0);
    },
    goBack: function () { router.back(); }
};
