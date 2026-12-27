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

function getSingleGpsFix(onFix, onErr) {
    var geo = loadMod('@system.geolocation');
    if (!geo) {
        if (onErr) onErr('no geo API');
        return false;
    }
    var done = false;
    var timer = null;
    function finishOk(d) {
        if (done) return;
        done = true;
        if (timer) { clearTimeout(timer); timer = null; }
        unsubscribeGps();
        if (onFix) onFix(d);
    }
    function finishErr(msg) {
        if (done) return;
        done = true;
        if (timer) { clearTimeout(timer); timer = null; }
        unsubscribeGps();
        if (onErr) onErr(msg);
    }
    try {
        timer = setTimeout(function () {
            finishErr('gps timeout');
        }, 20000);
        if (geo.getLocation) {
            geo.getLocation({
                coordType: 'wgs84',
                success: function (d) { finishOk(d); },
                fail: function (data, code) { finishErr('gps ' + (code || data || 'err')); }
            });
            return true;
        }
        if (geo.subscribe) {
            geo.subscribe({
                coordType: 'wgs84',
                success: function (d) { finishOk(d); },
                fail: function (data, code) { finishErr('gps ' + (code || data || 'err')); }
            });
            return true;
        }
    } catch (e) {
        finishErr('gps exc');
        return false;
    }
    finishErr('no geo API');
    return false;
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

function setBrightnessValue(val) {
    var b = loadMod('@system.brightness');
    if (!b) return;
    var clamped = Math.max(1, Math.min(255, Math.round(val)));
    try {
        if (b.setMode) b.setMode({ mode: 0 });
    } catch (e) {}
    try {
        if (b.setValue) b.setValue({ value: clamped });
    } catch (e2) {}
}

function setNvgBrightness(level) {
    var v = level ? level : 5;
    setBrightnessValue(v);
}

function setNormalBrightness() {
    setBrightnessValue(140);
}

function setMaxBrightness(on) {
    setBrightnessValue(on ? 255 : 140);
}

var TORCH_VALUES = [140, 10, 80, 175, 255];

function setTorchBrightness(levelIdx) {
    var idx = Math.max(0, Math.min(TORCH_VALUES.length - 1, levelIdx || 0));
    setBrightnessValue(TORCH_VALUES[idx]);
}

function applyDisplayProfile(nvg, nvgBright) {
    if (nvg) {
        setNvgBrightness(nvgBright || 5);
    } else {
        setNormalBrightness();
    }
}

function fireVib(v, mode) {
    try {
        v.vibrate({ mode: mode });
    } catch (e) {}
}

function vibrate(pattern) {
    var v = loadMod('@system.vibrator');
    if (!v || !v.vibrate) return false;
    var p = pattern || 'short';
    if (p === 'short') {
        fireVib(v, 'short');
    } else if (p === 'long') {
        fireVib(v, 'long');
    } else if (p === 'double') {
        fireVib(v, 'short');
        setTimeout(function () { fireVib(v, 'short'); }, 220);
    } else if (p === 'triple') {
        fireVib(v, 'long');
        setTimeout(function () { fireVib(v, 'long'); }, 650);
        setTimeout(function () { fireVib(v, 'long'); }, 1300);
    } else if (p === 'alarm') {
        fireVib(v, 'long');
        setTimeout(function () { fireVib(v, 'short'); }, 600);
        setTimeout(function () { fireVib(v, 'long'); }, 950);
        setTimeout(function () { fireVib(v, 'short'); }, 1550);
        setTimeout(function () { fireVib(v, 'long'); }, 1900);
    } else {
        fireVib(v, 'short');
    }
    return true;
}

function getBattery(cb) {
    var bat = loadMod('@system.battery');
    if (!bat || !bat.getStatus) {
        if (cb) cb({ pct: -1, charging: false, supported: false });
        return;
    }
    try {
        bat.getStatus({
            success: function (d) {
                var raw = d && typeof d.level === 'number' ? d.level : -1;
                var pct = raw < 0 ? -1 : (raw <= 1 ? Math.round(raw * 100) : Math.round(raw));
                if (pct > 100) pct = 100;
                if (cb) cb({ pct: pct, charging: !!(d && d.charging), supported: pct >= 0 });
            },
            fail: function () {
                if (cb) cb({ pct: -1, charging: false, supported: false });
            }
        });
    } catch (e) {
        if (cb) cb({ pct: -1, charging: false, supported: false });
    }
}

export default {
    subscribeGps: subscribeGps,
    unsubscribeGps: unsubscribeGps,
    getSingleGpsFix: getSingleGpsFix,
    subscribeCompass: subscribeCompass,
    unsubscribeCompass: unsubscribeCompass,
    subscribeBarometer: subscribeBarometer,
    unsubscribeBarometer: unsubscribeBarometer,
    setKeepScreenOn: setKeepScreenOn,
    setNvgBrightness: setNvgBrightness,
    setNormalBrightness: setNormalBrightness,
    setMaxBrightness: setMaxBrightness,
    setTorchBrightness: setTorchBrightness,
    applyDisplayProfile: applyDisplayProfile,
    vibrate: vibrate,
    getBattery: getBattery
};
