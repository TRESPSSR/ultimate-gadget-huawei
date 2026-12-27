// Safe @system.file storage wrapper for Lite Wearable (avoids @system.storage 128-char value cap).
var fileApi = null;
var memCache = {};

function getFileApi() {
    if (fileApi !== null) return fileApi || null;
    try {
        fileApi = (typeof requireModule === 'function' ? requireModule('@system.file') : null) || false;
    } catch (e) {
        fileApi = false;
    }
    return fileApi || null;
}

function writeJson(uri, obj, done) {
    var text = '';
    try {
        text = JSON.stringify(obj);
    } catch (e) {
        if (done) done(false);
        return;
    }
    memCache[uri] = text;
    var api = getFileApi();
    if (!api || !api.writeText) {
        if (done) done(false);
        return;
    }
    try {
        api.writeText({
            uri: uri,
            text: text,
            success: function () { if (done) done(true); },
            fail: function () { if (done) done(false); }
        });
    } catch (e2) {
        if (done) done(false);
    }
}

function readJson(uri, fallback, done) {
    var api = getFileApi();
    if (!api || !api.readText) {
        if (memCache[uri]) {
            try { done(JSON.parse(memCache[uri]), true); return; } catch (e) {}
        }
        done(fallback, false);
        return;
    }
    try {
        api.readText({
            uri: uri,
            success: function (data) {
                try {
                    var txt = data && data.text ? data.text : '';
                    memCache[uri] = txt;
                    done(txt ? JSON.parse(txt) : fallback, true);
                } catch (e2) {
                    done(fallback, false);
                }
            },
            fail: function () {
                if (memCache[uri]) {
                    try { done(JSON.parse(memCache[uri]), true); return; } catch (e3) {}
                }
                done(fallback, false);
            }
        });
    } catch (e4) {
        done(fallback, false);
    }
}

var WPS_URI = 'internal://app/tactix_wps.json';
var META_URI = 'internal://app/tactix_meta.json';
var STATE_URI = 'internal://app/tactix_state.json';
var TIMERS_URI = 'internal://app/tactix_timers.json';
var BATT_URI = 'internal://app/tactix_batt.json';
var PROBE_URI = 'internal://app/tactix_probe.json';

function defaultState() {
    return {
        nvg: false,
        nvgBright: 5,
        stealth: false,
        gpsMode: 'oneshot',
        sensorsOff: false,
        zoom: 14,
        qnh: 1013.25,
        lat: 0,
        lon: 0,
        alt: 0,
        mgrsPrec: 5
    };
}

function cloneObj(src) {
    var out = {};
    if (!src) return out;
    for (var k in src) {
        if (Object.prototype.hasOwnProperty.call(src, k)) {
            out[k] = src[k];
        }
    }
    return out;
}

function loadWaypoints(cb) {
    readJson(WPS_URI, [], function (val, ok) {
        cb(Array.isArray(val) ? val : [], ok);
    });
}

function saveWaypoints(wps, cb) {
    writeJson(WPS_URI, wps || [], cb);
}

function loadTileMeta(cb) {
    readJson(META_URI, { file: 'tile_cur.jpg', lat: 0, lon: 0, z: 14, spanM: 1500 }, cb);
}

function saveTileMeta(meta, cb) {
    writeJson(META_URI, meta, cb);
}

function loadState(cb) {
    readJson(STATE_URI, defaultState(), function (val, ok) {
        var merged = defaultState();
        if (val && typeof val === 'object') {
            for (var k in val) {
                if (Object.prototype.hasOwnProperty.call(val, k)) {
                    merged[k] = val[k];
                }
            }
        }
        cb(merged, ok);
    });
}

function saveState(st, cb) {
    var payload = cloneObj(defaultState());
    if (st && typeof st === 'object') {
        for (var k in st) {
            if (Object.prototype.hasOwnProperty.call(st, k)) {
                payload[k] = st[k];
            }
        }
    }
    // Stealth OPSEC guarantee: never persist coordinates or altitude to flash.
    if (payload.stealth) {
        payload.lat = 0;
        payload.lon = 0;
        payload.alt = 0;
    }
    writeJson(STATE_URI, payload, cb);
}

function loadTimers(cb) {
    readJson(TIMERS_URI, { durationSec: 1800, endAtMs: 0, repeat: false, shiftCount: 0, running: false }, cb);
}

function saveTimers(t, cb) {
    writeJson(TIMERS_URI, t || { durationSec: 1800, endAtMs: 0, repeat: false, shiftCount: 0, running: false }, cb);
}

function loadBatt(cb) {
    readJson(BATT_URI, { ts: 0, pct: -1 }, cb);
}

function saveBatt(b, cb) {
    writeJson(BATT_URI, b || { ts: 0, pct: -1 }, cb);
}

function deleteUri(api, uri) {
    if (!api) return;
    if (api.writeText && uri.indexOf('.json') !== -1) {
        try {
            api.writeText({ uri: uri, text: '{}', success: function () {}, fail: function () {} });
        } catch (e) {}
    }
    if (api.delete) {
        try {
            api.delete({ uri: uri, success: function () {}, fail: function () {} });
        } catch (e2) {}
    }
}

function wipeAll(cb) {
    memCache = {};
    var api = getFileApi();
    var targets = [
        WPS_URI, META_URI, STATE_URI, TIMERS_URI, BATT_URI, PROBE_URI,
        'internal://app/tile_cur.jpg',
        'internal://app/pack_index.json'
    ];
    for (var r = 0; r < 3; r++) {
        for (var c = 0; c < 3; c++) {
            targets.push('internal://app/tile_' + r + '_' + c + '.jpg');
        }
    }
    var i;
    for (i = 0; i < targets.length; i++) {
        deleteUri(api, targets[i]);
    }
    var called = false;
    function finish(ok) {
        if (called) return;
        called = true;
        if (cb) cb(ok);
    }
    if (api && api.list) {
        try {
            api.list({
                uri: 'internal://app/',
                success: function (data) {
                    var list = (data && data.fileList) ? data.fileList : [];
                    for (var j = 0; j < list.length; j++) {
                        var u = list[j] && list[j].uri ? String(list[j].uri) : '';
                        if (u && (u.indexOf('tactix_') !== -1 || u.indexOf('tile_') !== -1 || u.indexOf('pack_') !== -1)) {
                            deleteUri(api, u);
                        }
                    }
                    finish(true);
                },
                fail: function () { finish(true); }
            });
        } catch (e3) {
            finish(true);
        }
    }
    setTimeout(function () { finish(true); }, 600);
}

function probeFileApi(cb) {
    writeJson(PROBE_URI, { ok: 1 }, function (wrote) {
        if (!wrote) { cb(false); return; }
        readJson(PROBE_URI, null, function (val, ok) {
            cb(ok && val && val.ok === 1);
        });
    });
}

export default {
    WPS_URI: WPS_URI,
    META_URI: META_URI,
    STATE_URI: STATE_URI,
    TIMERS_URI: TIMERS_URI,
    BATT_URI: BATT_URI,
    defaultState: defaultState,
    loadWaypoints: loadWaypoints,
    saveWaypoints: saveWaypoints,
    loadTileMeta: loadTileMeta,
    saveTileMeta: saveTileMeta,
    loadState: loadState,
    saveState: saveState,
    loadTimers: loadTimers,
    saveTimers: saveTimers,
    loadBatt: loadBatt,
    saveBatt: saveBatt,
    wipeAll: wipeAll,
    probeFileApi: probeFileApi
};
