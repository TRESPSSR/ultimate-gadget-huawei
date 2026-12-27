// Safe hardware sensor wrappers for HarmonyOS Lite Wearable (GT 5 Pro).
function loadMod(name) {
    try {
        return typeof requireModule === 'function' ? requireModule(name) : null;
    } catch (e) {
        return null;
    }
}

function subscribeGps(onFix, onErr) {
    var geo = loadMod('@system.geolocation');
    if (!geo) {
        if (onErr) onErr('no geo API');
        return false;
    }
    try {
        if (geo.subscribe) {
            geo.subscribe({
                coordType: 'wgs84',
                success: function (d) {
                    if (onFix) onFix(d);
                },
                fail: function (data, code) {
                    if (onErr) onErr('gps ' + (code || data || 'err'));
                }
            });
            return true;
        }
        if (geo.getLocation) {
            geo.getLocation({
                coordType: 'wgs84',
                success: function (d) { if (onFix) onFix(d); },
                fail: function (data, code) { if (onErr) onErr('gps ' + (code || data || 'err')); }
            });
            return true;
        }
    } catch (e) {
        if (onErr) onErr('gps exc');
    }
    return false;
}

function unsubscribeGps() {
    var geo = loadMod('@system.geolocation');
    try {
        if (geo && geo.unsubscribe) geo.unsubscribe();
    } catch (e) {}
}

function subscribeCompass(onHeading, onErr) {
    var s = loadMod('@system.sensor');
    if (!s || !s.subscribeCompass) {
        if (onErr) onErr('no compass');
        return false;
    }
    try {
        s.subscribeCompass({
            success: function (d) {
                if (onHeading) onHeading(d.direction || 0);
            },
            fail: function (data, code) {
                if (onErr) onErr('cmp ' + (code || data || 'err'));
            }
        });
        return true;
    } catch (e) {
        if (onErr) onErr('cmp exc');
        return false;
    }
}

function unsubscribeCompass() {
    var s = loadMod('@system.sensor');
    try {
        if (s && s.unsubscribeCompass) s.unsubscribeCompass();
    } catch (e) {}
}

function subscribeBarometer(onPressure, onErr) {
    var s = loadMod('@system.sensor');
    if (!s || !s.subscribeBarometer) {
        if (onErr) onErr('no baro');
        return false;
    }
    try {
        s.subscribeBarometer({
            success: function (d) {
                if (onPressure) onPressure(d.pressure || 0);
            },
            fail: function (data, code) {
                if (onErr) onErr('baro ' + (code || data || 'err'));
            }
        });
        return true;
    } catch (e) {
        if (onErr) onErr('baro exc');
        return false;
    }
}

function unsubscribeBarometer() {
    var s = loadMod('@system.sensor');
    try {
        if (s && s.unsubscribeBarometer) s.unsubscribeBarometer();
    } catch (e) {}
}

function setKeepScreenOn(on) {
    var b = loadMod('@system.brightness');
    try {
        if (b && b.setKeepScreenOn) b.setKeepScreenOn({ keepScreenOn: !!on });
    } catch (e) {}
}

function setMaxBrightness(on) {
    var b = loadMod('@system.brightness');
    try {
        if (b && b.setValue) b.setValue({ value: on ? 255 : 140 });
    } catch (e) {}
}

export default {
    subscribeGps: subscribeGps,
    unsubscribeGps: unsubscribeGps,
    subscribeCompass: subscribeCompass,
    unsubscribeCompass: unsubscribeCompass,
    subscribeBarometer: subscribeBarometer,
    unsubscribeBarometer: unsubscribeBarometer,
    setKeepScreenOn: setKeepScreenOn,
    setMaxBrightness: setMaxBrightness
};
