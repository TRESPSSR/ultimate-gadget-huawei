import router from '@system.router';
import geo from '../../common/geo.js';
import store from '../../common/store.js';
import sensors from '../../common/sensors.js';

export default {
    data: {
        nvg: false,
        lat: 0,
        lon: 0,
        headingText: '---°',
        cardinalText: 'N',
        baroText: 'Baro: wait',
        sunText: 'Sun: --:-- / --:--',
        dawnText: 'Dawn: --:--',
        moonText: 'Moon: --'
    },
    onInit: function () {
        var self = this;
        store.loadState(function (st) {
            self.nvg = !!st.nvg;
            self.lat = st.lat || 0;
            self.lon = st.lon || 0;
            self.updateCelestial();
        });
    },
    onShow: function () {
        var self = this;
        sensors.subscribeCompass(function (deg) {
            var r = Math.round(((deg % 360) + 360) % 360);
            self.headingText = geo.pad(r, 3) + '°';
            self.cardinalText = geo.cardinal(r);
        }, function (err) {
            self.headingText = err;
        });
        sensors.subscribeBarometer(function (pa) {
            var hpa = pa > 2000 ? (pa / 100.0) : pa;
            var altM = Math.round(44330 * (1 - Math.pow(hpa / 1013.25, 0.1903)));
            self.baroText = hpa.toFixed(1) + ' hPa · ~' + altM + 'm';
        }, function (err) {
            self.baroText = 'Baro: ' + err;
        });
        self.updateCelestial();
    },
    onHide: function () {
        sensors.unsubscribeCompass();
        sensors.unsubscribeBarometer();
    },
    updateCelestial: function () {
        var info = geo.sunMoonInfo(this.lat, this.lon, new Date());
        this.sunText = 'Rise ' + info.sunrise + ' · Set ' + info.sunset;
        this.dawnText = 'Twilight Dawn ' + info.dawn;
        this.moonText = 'Moon: ' + info.moon;
    },
    goBack: function () { router.back(); }
};
