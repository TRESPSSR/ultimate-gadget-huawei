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
    readJson(STATE_URI, { nvg: false, zoom: 14, activeWp: 0, lat: 0, lon: 0 }, cb);
}

function saveState(st, cb) {
    writeJson(STATE_URI, st, cb);
}

function probeFileApi(cb) {
    writeJson('internal://app/tactix_probe.json', { ok: 1 }, function (wrote) {
        if (!wrote) { cb(false); return; }
        readJson('internal://app/tactix_probe.json', null, function (val, ok) {
            cb(ok && val && val.ok === 1);
        });
    });
}

export default {
    WPS_URI: WPS_URI,
    META_URI: META_URI,
    STATE_URI: STATE_URI,
    loadWaypoints: loadWaypoints,
    saveWaypoints: saveWaypoints,
    loadTileMeta: loadTileMeta,
    saveTileMeta: saveTileMeta,
    loadState: loadState,
    saveState: saveState,
    probeFileApi: probeFileApi
};
